package org.a8043.cwaFX.commands;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyLongProperty;
import javafx.beans.property.ReadOnlyLongWrapper;
import javafx.concurrent.Task;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.CwaPlatform;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.tasks.Tasks;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Application-owned command entry point. Register, unregister, refresh, cancel and query
 * availability on FX. Metadata snapshots and execute may be called from any thread.
 * Handlers receive immutable, validated scalar arguments. Never block FX waiting for a result.
 */
@Slf4j
public final class CommandRegistry implements AutoCloseable {
    private final Tasks tasks;
    private final Object lock = new Object();
    private final Map<String, CommandDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, Invocation> running = new HashMap<>();
    private final Set<CompletableFuture<CommandResult>> pending = new HashSet<>();
    private final ReadOnlyLongWrapper revision = new ReadOnlyLongWrapper(this, "revision");
    private boolean closed;

    public CommandRegistry(CwaFX app, Tasks tasks) {
        this.tasks = Objects.requireNonNull(tasks, "Tasks");
        Objects.requireNonNull(app, "Application").addOnEvent(event -> {
            if (event instanceof DestroyEvent) close();
        });
    }

    public void register(CommandDefinition definition) {
        requireFxThread();
        Objects.requireNonNull(definition, "Definition");
        synchronized (lock) {
            if (closed) throw new IllegalStateException("Command registry is closed.");
            if (definitions.putIfAbsent(definition.descriptor().id(), definition) != null) {
                throw new IllegalArgumentException("Duplicate command: " + definition.descriptor().id());
            }
        }
        refresh();
    }

    public boolean unregister(String id) {
        requireFxThread();
        boolean removed;
        synchronized (lock) { removed = definitions.remove(id) != null; }
        if (removed) refresh();
        return removed;
    }

    /** An immutable snapshot containing no callbacks. */
    public List<CommandDescriptor> getCommands() {
        synchronized (lock) { return definitions.values().stream().map(CommandDefinition::descriptor).toList(); }
    }

    public ReadOnlyLongProperty revisionProperty() { return revision.getReadOnlyProperty(); }

    /** Notify open palettes after application state used by availability predicates changes. */
    public void refresh() {
        requireFxThread();
        revision.set(revision.get() + 1);
    }

    public boolean isAvailable(String id, CommandContext context) {
        requireFxThread();
        Objects.requireNonNull(context, "Context");
        CommandDefinition definition;
        synchronized (lock) {
            if (closed || running.containsKey(id)) return false;
            definition = definitions.get(id);
        }
        if (definition == null || invalidWindow(context)) return false;
        try { return definition.available().test(context); }
        catch (RuntimeException failure) {
            log.error("Command availability failed: {}", id, failure);
            return false;
        }
    }

    public CompletionStage<CommandResult> execute(String id, Map<String, ?> arguments) {
        return execute(id, arguments, CommandContext.EMPTY);
    }

    public CompletionStage<CommandResult> execute(String id, Map<String, ?> arguments, CommandContext context) {
        CompletableFuture<CommandResult> result = new CompletableFuture<>();
        if (id == null || id.isBlank() || arguments == null || context == null) {
            result.complete(CommandResult.of(CommandResult.Code.INVALID_ARGUMENTS));
            return result.minimalCompletionStage();
        }
        Map<String, ?> snapshot = new LinkedHashMap<>(arguments);
        synchronized (lock) {
            if (closed) {
                result.complete(CommandResult.of(CommandResult.Code.CLOSED));
                return result.minimalCompletionStage();
            }
            pending.add(result);
        }
        result.whenComplete((value, failure) -> { synchronized (lock) { pending.remove(result); } });
        try { CwaPlatform.runOnFxThread(() -> {
            try { begin(id, snapshot, context, result); }
            catch (Throwable failure) {
                log.error("Unable to invoke command: {}", id, failure);
                result.complete(CommandResult.of(CommandResult.Code.FAILED));
                if (failure instanceof Error error) throw error;
            }
        }); }
        catch (RuntimeException failure) {
            log.debug("Unable to dispatch command: {}", id, failure);
            result.complete(CommandResult.of(CommandResult.Code.CLOSED));
        }
        return result.minimalCompletionStage();
    }

    private void begin(String id, Map<String, ?> arguments, CommandContext context,
                       CompletableFuture<CommandResult> result) {
        CommandDefinition definition;
        synchronized (lock) {
            if (closed) { result.complete(CommandResult.of(CommandResult.Code.CLOSED)); return; }
            definition = definitions.get(id);
            if (definition == null) { result.complete(CommandResult.of(CommandResult.Code.NOT_FOUND)); return; }
            if (running.containsKey(id)) { result.complete(CommandResult.of(CommandResult.Code.BUSY)); return; }
        }
        Map<String, Object> values = new LinkedHashMap<>();
        Map<String, String> errors = new LinkedHashMap<>();
        Set<String> names = new HashSet<>();
        for (CommandParameter parameter : definition.descriptor().parameters()) {
            names.add(parameter.name());
            Object value = arguments.containsKey(parameter.name()) ? arguments.get(parameter.name()) : parameter.defaultValue();
            try { values.put(parameter.name(), parameter.normalize(value)); }
            catch (IllegalArgumentException failure) { errors.put(parameter.name(), failure.getMessage()); }
        }
        for (String name : arguments.keySet()) {
            if (!names.contains(name)) errors.put(name == null ? "<null>" : name, "command.validation.unknown");
        }
        if (!errors.isEmpty()) {
            result.complete(new CommandResult(CommandResult.Code.INVALID_ARGUMENTS, null, errors));
            return;
        }
        if (invalidWindow(context)) { result.complete(CommandResult.of(CommandResult.Code.UNAVAILABLE)); return; }
        try {
            if (!definition.available().test(context)) {
                result.complete(CommandResult.of(CommandResult.Code.UNAVAILABLE)); return;
            }
        } catch (RuntimeException failure) {
            log.error("Command availability failed: {}", id, failure);
            result.complete(CommandResult.of(CommandResult.Code.FAILED));
            return;
        }
        if (definition.descriptor().requiresConfirmation() && !context.confirmed()) {
            result.complete(CommandResult.of(CommandResult.Code.CONFIRMATION_REQUIRED)); return;
        }
        Invocation invocation = new Invocation(id, result);
        synchronized (lock) {
            // User predicates may have reentered the registry.
            if (closed) { result.complete(CommandResult.of(CommandResult.Code.CLOSED)); return; }
            if (definitions.get(id) != definition) { result.complete(CommandResult.of(CommandResult.Code.NOT_FOUND)); return; }
            if (running.putIfAbsent(id, invocation) != null) {
                result.complete(CommandResult.of(CommandResult.Code.BUSY)); return;
            }
        }
        Map<String, Object> validated = Collections.unmodifiableMap(values);
        if (definition.descriptor().thread() == CommandDescriptor.ExecutionThread.BACKGROUND) {
            Task<Object> task = new Task<>() {
                @Override protected Object call() throws Exception {
                    updateTitle(definition.descriptor().title());
                    return definition.handler().execute(context, validated);
                }
            };
            invocation.task = task;
            task.setOnSucceeded(event -> finish(invocation, CommandResult.success(task.getValue())));
            task.setOnCancelled(event -> finish(invocation, CommandResult.of(CommandResult.Code.CANCELLED)));
            task.setOnFailed(event -> fail(invocation, task.getException()));
            try { tasks.executeTask(task); }
            catch (RuntimeException failure) { fail(invocation, failure); }
            refresh();
        } else {
            refresh();
            synchronized (lock) { if (closed) return; }
            try { finish(invocation, CommandResult.success(definition.handler().execute(context, validated))); }
            catch (Exception failure) { fail(invocation, failure); }
            catch (Error failure) { fail(invocation, failure); throw failure; }
        }
    }

    /** Cooperative cancellation of the current background invocation. Does not undo side effects. */
    public boolean cancel(String id) {
        requireFxThread();
        Invocation invocation;
        synchronized (lock) { invocation = running.get(id); }
        return invocation != null && invocation.task != null && invocation.task.cancel();
    }

    private void fail(Invocation invocation, Throwable failure) {
        log.error("Command execution failed: {}", invocation.id, failure);
        finish(invocation, CommandResult.of(CommandResult.Code.FAILED));
    }

    private void finish(Invocation invocation, CommandResult result) {
        synchronized (lock) { running.remove(invocation.id, invocation); }
        invocation.result.complete(result);
        refresh();
    }

    /** Reject new calls and settle pending results. Tasks owns actual executor shutdown. */
    @Override public void close() {
        List<CompletableFuture<CommandResult>> unfinished;
        synchronized (lock) {
            if (closed) return;
            closed = true;
            definitions.clear();
            unfinished = List.copyOf(pending);
            pending.clear();
            running.clear();
        }
        unfinished.forEach(result -> result.complete(CommandResult.of(CommandResult.Code.CLOSED)));
        try { CwaPlatform.runOnFxThread(this::refresh); }
        catch (IllegalStateException ignored) { /* Toolkit already stopped. */ }
    }

    private static boolean invalidWindow(CommandContext context) {
        return context.window() != null && context.window().isDisposed();
    }

    private static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("This command operation requires the FX thread.");
    }

    private static final class Invocation {
        private final String id;
        private final CompletableFuture<CommandResult> result;
        private Task<?> task;
        private Invocation(String id, CompletableFuture<CommandResult> result) { this.id = id; this.result = result; }
    }
}
