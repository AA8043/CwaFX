package org.a8043.cwaFX;

import javafx.application.Platform;
import javafx.scene.Node;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Initialize;
import org.a8043.cwaFX.container.*;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.a8043.cwaFX.navigation.PageDefinition;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.a8043.cwaFX.startup.StartupProgressReporter;
import org.a8043.cwaFX.window.Window;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Coordinates bean creation and publishes instances after lifecycle callbacks complete.
 * Ordinary background readers wait for readiness; the FX thread fails fast rather than
 * waiting for another lifecycle. Framework callbacks in the same lifecycle may reenter.
 */
@RequiredArgsConstructor
@Getter
public class AppContext {
    /**
     * Application owning this context.
     */
    private final CwaFX cwaFX;
    /**
     * Application argument array supplied at construction.
     */
    private final String[] args;

    /**
     * Scanned annotation metadata and reflective member lookup.
     */
    private final Classes classes = new Classes();
    @Getter(AccessLevel.NONE)
    private final Map<BeanKey, Registration> registrations = new LinkedHashMap<>();
    @Getter(AccessLevel.NONE)
    private final Object lifecycleMonitor = new Object();
    @Getter(AccessLevel.NONE)
    private final BeanEventStreams beanEventStreams = new BeanEventStreams();
    @Getter(AccessLevel.NONE)
    private final Thread bootstrapThread = Thread.currentThread();
    private static final ThreadLocal<Lifecycle> CURRENT = new ThreadLocal<>();
    @Getter(AccessLevel.NONE)
    private Lifecycle activeLifecycle;
    @Getter(AccessLevel.NONE)
    private Lifecycle shutdownLifecycle;
    @Getter(AccessLevel.NONE)
    private Set<Registration> deferredAtShutdown = Set.of();
    private final Map<FieldAccessor, PendingDependency> injectionFailures = new LinkedHashMap<>();
    private final Set<Object> initializedBeans = Collections.newSetFromMap(new IdentityHashMap<>());
    /**
     * Whether the startup readiness gate has opened.
     */
    private volatile boolean initializationComplete;

    private static final class Registration {
        final BeanKey key;
        final CompletableFuture<Object> ready = new CompletableFuture<>();
        volatile Object bean;
        Registration previous;
        boolean removed;
        PageRegistry.Reservation page;

        Registration(BeanKey key) { this.key = key; }
    }

    private static final class Lifecycle {
        final boolean startedOnBootstrapThread;
        final CompletableFuture<Void> finished = new CompletableFuture<>();
        final List<Registration> changed = new ArrayList<>();
        final List<Registration> removed = new ArrayList<>();
        final List<Runnable> undoOnShutdown = new ArrayList<>();
        boolean initializationFinished;
        volatile IllegalStateException cancellation;

        Lifecycle(boolean startedOnBootstrapThread) {
            this.startedOnBootstrapThread = startedOnBootstrapThread;
        }
    }

    /**
     * Captures the current framework lifecycle for a synchronous callback on another thread.
     * The wrapper restores the receiving thread's prior lifecycle after each invocation.
     * Use only for synchronous framework dispatch, not for detached or concurrent work.
     *
     * @param <T> the callback result type
     * @param callback the callback to wrap
     * @return a callback carrying the captured lifecycle
     */
    public static <T> Supplier<T> carryLifecycle(Supplier<T> callback) {
        Lifecycle captured = CURRENT.get();
        return () -> {
            Lifecycle previous = CURRENT.get();
            if (captured != null) CURRENT.set(captured);
            try {
                checkCancellation();
                return callback.get();
            }
            finally {
                if (previous == null) CURRENT.remove();
                else CURRENT.set(previous);
            }
        };
    }

    private boolean ownsLifecycle() {
        return activeLifecycle != null && CURRENT.get() == activeLifecycle;
    }

    static void checkCancellation() {
        Lifecycle current = CURRENT.get();
        if (current != null && current.cancellation != null) throw current.cancellation;
    }

    void checkLifecycleCallback() {
        synchronized (lifecycleMonitor) {
            checkCancellation();
            if (shutdownLifecycle != null && !ownsShutdown()) throw stopping();
        }
    }

    private static IllegalStateException stopping() {
        return new IllegalStateException("The application is stopping.");
    }

    /** Serializes lifecycle changes without holding a monitor while invoking user code. */
    <T> T lifecycle(Supplier<T> action) {
        boolean nested;
        synchronized (lifecycleMonitor) {
            checkCancellation();
            if (shutdownLifecycle != null) throw stopping();
            nested = ownsLifecycle();
        }
        if (!nested) return beginLifecycle(action);
        T result = action.get();
        checkCancellation();
        return result;
    }

    private <T> T beginLifecycle(Supplier<T> action) {
        Lifecycle transaction;
        for (;;) {
            CompletableFuture<Void> pending;
            synchronized (lifecycleMonitor) {
                checkCancellation();
                if (shutdownLifecycle != null) throw stopping();
                if (activeLifecycle == null) {
                    transaction = new Lifecycle(Thread.currentThread() == bootstrapThread);
                    activeLifecycle = transaction;
                    break;
                }
                pending = activeLifecycle.finished;
            }
            await(pending, "another container lifecycle");
        }
        Lifecycle previous = CURRENT.get();
        CURRENT.set(transaction);
        Throwable failure = null;
        try {
            checkCancellation();
            return action.get();
        }
        catch (RuntimeException | Error exception) {
            failure = exception;
            throw exception;
        } finally {
            List<Runnable> streamCleanup = List.of();
            try {
                synchronized (lifecycleMonitor) {
                    checkCancellation();
                    finishLifecycle(transaction, failure);
                    streamCleanup = beanEventStreams.takeCleanup();
                }
            } finally {
                if (previous == null) CURRENT.remove();
                else CURRENT.set(previous);
                streamCleanup.forEach(Runnable::run);
            }
        }
    }

    private void finishLifecycle(Lifecycle transaction, Throwable failure) {
        transaction.removed.forEach(this::finishRemoval);
        if (failure == null && transaction.initializationFinished) {
            initializationComplete = true;
            transaction.changed.addAll(registrations.values().stream()
                .filter(entry -> !entry.ready.isDone() && !transaction.changed.contains(entry)).toList());
        }
        for (Registration registration : transaction.changed.reversed()) {
            if (registration.removed) {
                if (registration.page != null) registration.page.discard();
                continue;
            }
            if (failure != null) {
                registration.ready.completeExceptionally(failure);
                restoreFailedRegistration(registration);
                discardFailedBean(registration.bean);
            } else if (registration.ready.isCompletedExceptionally()) {
                restoreFailedRegistration(registration);
            } else if (!deferred(registration)) {
                if (registration.page != null) {
                    if (registrations.get(registration.key) == registration) registration.page.commit();
                    else registration.page.discard();
                }
                registration.ready.complete(registration.bean);
                for (Registration replaced = registration.previous;
                     replaced != null && !replaced.ready.isDone(); replaced = replaced.previous) {
                    replaced.ready.complete(registration.bean);
                }
                registration.previous = null;
            }
        }
        if (!transaction.changed.isEmpty() || !transaction.removed.isEmpty()) retainRegisteredEventStreams();
        activeLifecycle = null;
        transaction.finished.complete(null);
    }

    private void restoreFailedRegistration(Registration registration) {
        if (registration.page != null) registration.page.discard();
        if (registrations.get(registration.key) != registration) return;
        if (registration.previous != null) registrations.put(registration.key, registration.previous);
        else if (registration.page != null) registrations.remove(registration.key);
    }

    /**
     * Runs destruction on FX without waiting for background callbacks to return.
     */
    void shutdown(Runnable destroy) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Application shutdown requires the JavaFX application thread.");
        }
        Lifecycle cleanup = new Lifecycle(false);
        synchronized (lifecycleMonitor) {
            if (shutdownLifecycle != null) return;
            shutdownLifecycle = cleanup;
            if (activeLifecycle != null) {
                Lifecycle transaction = activeLifecycle;
                IllegalStateException cancellation = stopping();
                transaction.cancellation = cancellation;
                for (Runnable undo : transaction.undoOnShutdown.reversed()) {
                    try {
                        undo.run();
                    } catch (RuntimeException | Error failure) {
                        cancellation.addSuppressed(failure);
                    }
                }
                transaction.changed.forEach(entry -> entry.ready.completeExceptionally(cancellation));
                activeLifecycle = null;
                transaction.finished.complete(null);
            }
            deferredAtShutdown = registrations.values().stream()
                .filter(entry -> !entry.ready.isDone()).collect(Collectors.toUnmodifiableSet());
            IllegalStateException cancellation = stopping();
            for (Registration registration : deferredAtShutdown) {
                for (Registration entry = registration; entry != null; entry = entry.previous) {
                    entry.ready.completeExceptionally(cancellation);
                }
            }
        }
        Lifecycle previous = CURRENT.get();
        CURRENT.set(cleanup);
        try {
            destroy.run();
        } finally {
            synchronized (lifecycleMonitor) {
                deferredAtShutdown = Set.of();
            }
            cleanup.cancellation = stopping();
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    private boolean deferred(Registration registration) {
        return !initializationComplete && registration.bean != null
            && classes.getAnnotation(registration.bean.getClass(), Bean.class) != null;
    }

    private void discardFailedBean(Object bean) {
        for (Registration current : registrations.values()) {
            for (Registration entry = current; entry != null; entry = entry.previous) {
                if (entry.bean == bean && isLiveRegistration(entry)) return;
            }
        }
        initializedBeans.remove(bean);
        injectionFailures.keySet().removeIf(accessor -> accessor.getObject() == bean);
        beanEventStreams.discard(bean);
    }

    private static boolean isLiveRegistration(Registration registration) {
        return registration.bean != null && !registration.removed && !registration.ready.isCompletedExceptionally();
    }

    private Set<Object> eventStreamBeans(boolean includePrevious) {
        Set<Object> beans = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Registration current : registrations.values()) {
            for (Registration entry = current; entry != null; entry = includePrevious ? entry.previous : null) {
                if (isLiveRegistration(entry)) beans.add(entry.bean);
            }
        }
        return beans;
    }

    private void retainRegisteredEventStreams() {
        if (!beanEventStreams.isEmpty()) beanEventStreams.retainBeans(eventStreamBeans(true));
    }

    /**
     * Injects the event stream fields discovered for a managed bean before initialization.
     * Repeated registration of the same instance retains its existing streams.
     *
     * @param bean   the managed instance
     * @param fields the directly declared event stream fields selected for injection
     */
    public void injectEventStreams(Object bean, List<Field> fields) {
        if (fields.isEmpty()) return;
        synchronized (lifecycleMonitor) {
            checkLifecycleCallback();
            beanEventStreams.inject(bean, fields, this);
        }
    }

    void deliverUserEvent(org.a8043.cwaFX.userEvent.Event event) {
        List<Runnable> deliveries;
        synchronized (lifecycleMonitor) {
            checkCancellation();
            if (event == null || beanEventStreams.isEmpty()) return;
            deliveries = beanEventStreams.deliveries(event, eventStreamBeans(false));
        }
        deliveries.forEach(Runnable::run);
    }

    void closeEventStreams() {
        List<Runnable> cleanup;
        synchronized (lifecycleMonitor) {
            beanEventStreams.close();
            cleanup = beanEventStreams.takeCleanup();
        }
        cleanup.forEach(Runnable::run);
    }

    private static <T> T await(CompletableFuture<T> future, String description) {
        if (!future.isDone() && Platform.isFxApplicationThread()) {
            throw new IllegalStateException("JavaFX thread cannot wait for " + description);
        }
        try { return future.get(); }
        catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for " + description, exception);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("Unable to obtain " + description, cause);
        }
    }

    private Object read(Registration registration) {
        if (registration == null) return null;
        synchronized (lifecycleMonitor) {
            checkCancellation();
            if (ownsShutdown() && deferredAtShutdown.contains(registration)) return registration.bean;
            if (!registration.ready.isDone() && (ownsLifecycle()
                                                 || (shutdownLifecycle == null && activeLifecycle == null && !initializationComplete
                                                     && Thread.currentThread() == bootstrapThread))) {
                if (registration.bean == null) {
                    throw new IllegalStateException("Circular bean construction: " + registration.key);
                }
                return registration.bean;
            }
        }
        return await(registration.ready, registration.key.toString());
    }

    private List<Registration> snapshot() {
        synchronized (lifecycleMonitor) {
            checkCancellation();
            if (ownsShutdown()) {
                return registrations.values().stream()
                    .filter(entry -> !entry.ready.isCompletedExceptionally() || deferredAtShutdown.contains(entry))
                    .toList();
            }
            return List.copyOf(registrations.values());
        }
    }

    /**
     * Returns a read-only snapshot of registrations, applying the container readiness rules.
     *
     * @return a snapshot keyed by registration type and normalized name
     */
    public Map<BeanKey, Object> getBeans() {
        Map<BeanKey, Object> result = new LinkedHashMap<>();
        snapshot().forEach(registration -> result.put(registration.key, read(registration)));
        return Collections.unmodifiableMap(result);
    }

    /**
     * Returns a read-only snapshot of unresolved required field injections.
     *
     * @return pending fields and their resolution rules
     */
    public Map<FieldAccessor, PendingDependency> getInjectionFailures() {
        return Collections.unmodifiableMap(pendingInjections());
    }

    /**
     * Returns registered, visible instances marked initialized, comparing instances by identity.
     *
     * @return a read-only identity-set snapshot
     */
    public Set<Object> getInitializedBeans() {
        Collection<Object> visible = getBeans().values();
        synchronized (lifecycleMonitor) {
            Set<Object> result = Collections.newSetFromMap(new IdentityHashMap<>());
            visible.stream().filter(initializedBeans::contains).forEach(result::add);
            return Collections.unmodifiableSet(result);
        }
    }

    /**
     * Finds a registration without creating it. An empty name requires exactly one registration
     * of the declared type; a scanned singleton resolves by its class name. Named lookup is
     * case-insensitive after camel-case normalization. Applies the same readiness rules as {@link #getBean}.
     *
     * @param <T> the requested type
     * @param clazz the exact registration type
     * @param name the lookup name, or an empty string for unique-type resolution; never null
     * @return the matching bean, or {@code null} if missing or ambiguous
     */
    public <T> T findBean(Class<T> clazz, String name) {
        return (T) read(locate(clazz, name, false));
    }

    private Registration locate(Class<?> clazz, String name, boolean creating) {
        if (name.isEmpty()) {
            List<Registration> matches = snapshot().stream()
                .filter(entry -> entry.key.getClazz().equals(clazz)).toList();
            if (matches.size() == 1) return matches.getFirst();
            if (!creating) return null;
        }

        Bean annotation = classes.getAnnotation(clazz, Bean.class);
        String keyName = (annotation != null && annotation.single())
            || (creating && annotation == null && name.isEmpty())
            ? clazz.getSimpleName()
            : name;
        if (creating) {
            BeanKey key = new BeanKey(clazz, keyName);
            return snapshot().stream().filter(entry -> entry.key.equals(key)).findFirst().orElse(null);
        }
        return locateExact(clazz, keyName);
    }

    /**
     * Finds a bean by declared type and explicit name without singleton-name fallback or creation.
     * Name comparison is case-insensitive after camel-case normalization. Readiness rules still apply.
     *
     * @param <T> the requested type
     * @param clazz the exact registration type
     * @param name the explicit name; null and empty names do not match
     * @return the matching bean, or {@code null} if absent
     */
    public <T> T findBeanExact(Class<T> clazz, String name) {
        if (name == null || name.isEmpty()) return null;
        return (T) read(locateExact(clazz, name));
    }

    private Registration locateExact(Class<?> clazz, String name) {
        return snapshot().stream()
            .filter(entry -> entry.key.getClazz().equals(clazz))
            .filter(entry -> entry.key.getName().equalsIgnoreCase(new BeanKey(clazz, name).getName()))
            .findFirst().orElse(null);
    }

    /**
     * Retrieves a cached bean, or creates it through a compatible public constructor.
     * A scanned singleton {@link Bean} uses its class's simple name as the key, regardless
     * of {@code name}. Other beans are cached by type and normalized name; an empty name
     * first selects an existing bean if it is the only registration of that type.
     * Constructor arguments are ignored when an existing registration is found.
     *
     * <p>Matching supports primitive wrapper arguments and null reference arguments.
     * Equally ranked constructors are rejected. Creation and lifecycle failures are
     * retained and propagated without automatically retrying the constructor.
     *
     * <p>Background callers wait for construction and synchronous lifecycle callbacks.
     * The JavaFX thread fails fast if waiting would be required. Before startup completes,
     * the bootstrap thread and callbacks in the same framework lifecycle may access
     * provisional instances; ordinary callers must wait for readiness.
     *
     * <p>The context retains named instances, including non-singletons. Scanned beans
     * receive {@link org.a8043.cwaFX.annotations.bean.PreDestroy} callbacks on application
     * shutdown; they must release their own resources. Arbitrary {@link AutoCloseable}
     * beans are not automatically closed.
     *
     * @param clazz the registered type or concrete class to instantiate
     * @param name the bean name, or an empty string for type-based resolution; never null
     * @param args constructor arguments used only for creation; use {@code (Object) null}
     *             for one null argument, whereas a null varargs array means no arguments
     * @param <T> the requested bean type
     * @return the cached or newly created bean
     * @throws IllegalStateException if no unique public constructor matches, construction
     *         fails (with the original cause), a required dependency is unresolved,
     *         construction is circular, or waiting is interrupted or required on the FX thread
     * @throws RuntimeException if a synchronous lifecycle callback fails
     */
    public <T> T getBean(Class<T> clazz, String name, Object... args) {
        Registration existing = locate(clazz, name, true);
        if (existing != null) return (T) read(existing);
        Bean annotation = classes.getAnnotation(clazz, Bean.class);
        String keyName;
        if (annotation == null && name.isEmpty()) {
            keyName = clazz.getSimpleName();
        } else if (annotation != null && annotation.single()) {
            keyName = clazz.getSimpleName();
        } else {
            keyName = name;
        }

        BeanKey key = new BeanKey(clazz, keyName);
        Registration result = lifecycle(() -> {
            Registration found = locate(clazz, name, true);
            if (found != null) return found;
            Registration registration = reserve(key);
            try {
                assignBean(registration, instantiate(clazz, args, key));
                cwaFX.notifyEvent(new NewBeanEvent(key, registration.bean));
                return registration;
            } catch (RuntimeException | Error failure) {
                failRegistration(registration, failure);
                throw failure;
            }
        });
        return (T) read(result);
    }

    /**
     * Constructs an isolated page controller through its public no-argument constructor.
     * Does not register, inject or initialize it; the page factory owns those steps and its destruction.
     *
     * @param <T> the controller type
     * @param clazz the concrete controller class
     * @return a new, unregistered controller
     * @throws IllegalStateException if no suitable public constructor exists or construction fails
     */
    public <T> T createPageBean(Class<T> clazz) {
        synchronized (lifecycleMonitor) {
            checkCancellation();
            if (shutdownLifecycle != null) throw stopping();
        }
        BeanKey key = new BeanKey(clazz, "page-" + UUID.randomUUID());
        return (T) instantiate(clazz, new Object[0], key);
    }

    /**
     * Commits a prepared settings update on the FX thread during application startup.
     *
     * @param commit the action that publishes prepared settings values
     */
    public void commitSettingsUpdate(Runnable commit) {
        checkLifecycleCallback();
        if (cwaFX.isFxStartupPending()) {
            commit.run();
        } else {
            runOnFxThread(() -> {
                checkLifecycleCallback();
                commit.run();
                return null;
            });
        }
    }

    /**
     * Runs a framework action synchronously on FX for this context, including when
     * the toolkit was started independently of the application.
     *
     * @param action the action to run
     * @param <T>    the result type
     * @return the action result
     */
    public <T> T runOnFxThread(Supplier<T> action) {
        if (Platform.isFxApplicationThread()) {
            checkCancellation();
            return action.get();
        }
        return cwaFX.getFxDispatcher().call(action);
    }

    /** Runs a service action on FX and rejects it if this application is stopping. */
    public <T> T callOnFxThread(Supplier<T> action) {
        return cwaFX.getFxDispatcher().call(action);
    }

    /** Runs a detached action on FX. The stage fails if shutdown prevents it from running. */
    public CompletionStage<Void> dispatchOnFxThread(Runnable action) {
        return cwaFX.getFxDispatcher().<Void>submit(() -> {
            action.run();
            return null;
        }).minimalCompletionStage();
    }

    /** Schedules service cleanup on FX, including during application destruction. */
    public void cleanUpOnFxThread(Runnable action) {
        cwaFX.getFxDispatcher().cleanup(action);
    }

    /** Whether this application has stopped accepting FX work. */
    public boolean isFxStopping() {
        return cwaFX.getFxDispatcher().isStopping();
    }

    /**
     * Returns whether settings should be saved when handling a destruction event.
     *
     * @return whether the context can save settings
     */
    public boolean canSaveSettings() {
        synchronized (lifecycleMonitor) {
            return shutdownLifecycle == null || initializationComplete;
        }
    }

    /**
     * Returns beans whose concrete runtime class exactly matches the supplied class.
     * Waits for matching registrations to become ready under the usual container rules.
     *
     * @param clazz the concrete class to match
     * @return a new list of matching instances
     */
    public List<Object> getBeans(Class<?> clazz) {
        return snapshot().stream()
            .filter(entry -> entry.bean == null ? entry.key.getClazz() == clazz : entry.bean.getClass() == clazz)
            .map(this::read)
            .collect(Collectors.toList());
    }

    /**
     * Returns beans registered under the exact supplied type, including interface and
     * superclass registrations whose concrete instance has a different class. Applies readiness rules.
     *
     * @param clazz the declared registration type
     * @return an unmodifiable list of matching instances
     */
    public List<Object> getBeansByKeyClass(Class<?> clazz) {
        return snapshot().stream()
            .filter(entry -> entry.key.getClazz().equals(clazz))
            .map(this::read)
            .toList();
    }

    /** Returns a read-only snapshot of windows by their registered bean names. */
    public Map<String, Window> getWindows() {
        Map<String, Window> result = new LinkedHashMap<>();
        for (Registration registration : snapshot()) {
            if (registration.key.getClazz() == Window.class && !registration.ready.isCompletedExceptionally()) {
                result.put(registration.key.getName(), (Window) read(registration));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    /** Returns the read-only startup service list for the specified interface, or an empty list. */
    @SuppressWarnings("unchecked")
    public <T> List<T> getServices(Class<T> serviceInterface) {
        Objects.requireNonNull(serviceInterface, "Service interface must not be null.");
        List<?> services = ServiceRegistry.findList(this, serviceInterface);
        return services == null ? List.of() : (List<T>) services;
    }

    /** Registers an FXML page factory together with its template node. */
    public void registerFxmlPage(PageRegistry registry, String name, Node node, Supplier<PageDefinition> factory) {
        Objects.requireNonNull(node, "Page template node must not be null.");
        BeanKey key = new BeanKey(Node.class, name);
        lifecycle(() -> {
            Registration registration;
            synchronized (lifecycleMonitor) {
                checkCancellation();
                Lifecycle transaction = activeLifecycle;
                PageRegistry.Reservation page = registry.reserveFactory(name, factory,
                    () -> CURRENT.get() == transaction && transaction.cancellation == null);
                registration = reserve(key);
                registration.bean = node;
                registration.page = page;
                transaction.undoOnShutdown.add(page::discard);
            }
            try {
                cwaFX.notifyEvent(new NewBeanEvent(key, node));
            } catch (RuntimeException | Error failure) {
                synchronized (lifecycleMonitor) {
                    checkCancellation();
                    failRegistration(registration, failure);
                    restoreFailedRegistration(registration);
                    registration.removed = true;
                }
                throw failure;
            }
            return null;
        });
    }

    /**
     * Registers an instance through the container lifecycle, notifying annotation handlers and listeners.
     * A successful replacement becomes visible after callbacks finish; a failed replacement retains the old entry.
     * The replaced instance is not automatically destroyed.
     *
     * @param key the non-null registration key
     * @param bean the non-null instance
     * @throws IllegalArgumentException if the instance does not match the declared type.
     *         Primitive keys accept their corresponding wrapper types, except for {@code void}.
     * @throws RuntimeException if registration callbacks fail or lifecycle coordination fails
     */
    public void addBean(BeanKey key, Object bean) {
        Objects.requireNonNull(key, "Bean key must not be null.");
        Objects.requireNonNull(bean, "Bean must not be null.");
        Class<?> type = Objects.requireNonNull(key.getClazz(), "Bean key type must not be null.");
        if (!wrap(type).isInstance(bean)) {
            throw new IllegalArgumentException("Cannot register " + bean.getClass().getTypeName() + " as " + key);
        }
        lifecycle(() -> {
            Registration registration = reserve(key);
            assignBean(registration, bean);
            try { cwaFX.notifyEvent(new NewBeanEvent(key, bean)); }
            catch (RuntimeException | Error failure) {
                failRegistration(registration, failure);
                throw failure;
            }
            return null;
        });
    }

    /**
     * Removes a registration only if it still refers to {@code expectedBean} by identity.
     * Does not invoke destruction callbacks or clear references injected into other beans.
     * Lifecycle coordination follows the same thread rules as {@link #addBean}.
     *
     * @param key the non-null registration key
     * @param expectedBean the non-null instance expected at that key
     * @return whether the matching registration was removed
     */
    public boolean removeBean(BeanKey key, Object expectedBean) {
        Objects.requireNonNull(key, "Bean key must not be null.");
        Objects.requireNonNull(expectedBean, "Expected bean must not be null.");
        synchronized (lifecycleMonitor) {
            if (ownsShutdown()) {
                return removeRegistration(key, expectedBean);
            }
        }
        return lifecycle(() -> removeRegistration(key, expectedBean));
    }

    private boolean removeRegistration(BeanKey key, Object expectedBean) {
        synchronized (lifecycleMonitor) {
            checkCancellation();
            Registration registration = registrations.get(key);
            if (registration == null || registration.bean != expectedBean) {
                if (registrations.values().stream().noneMatch(entry -> entry.bean == expectedBean)) {
                    discardFailedBean(expectedBean);
                }
                return false;
            }
            registrations.remove(key);
            for (Registration entry = registration; entry != null; entry = entry.previous) entry.removed = true;
            if (ownsLifecycle()) {
                activeLifecycle.removed.add(registration);
                activeLifecycle.undoOnShutdown.add(() -> {
                    registrations.put(key, registration);
                    for (Registration entry = registration; entry != null; entry = entry.previous)
                        entry.removed = false;
                });
            } else {
                finishRemoval(registration);
            }
            return true;
        }
    }

    private void finishRemoval(Registration registration) {
        IllegalStateException failure = new IllegalStateException("Bean removed: " + registration.key);
        for (Registration entry = registration; entry != null; entry = entry.previous) {
            entry.ready.completeExceptionally(failure);
        }
        registration.previous = null;
        if (registrations.values().stream().noneMatch(entry -> entry.bean == registration.bean)) {
            discardFailedBean(registration.bean);
        }
    }

    private Registration reserve(BeanKey key) {
        synchronized (lifecycleMonitor) {
            checkCancellation();
            Registration registration = new Registration(key);
            registration.previous = registrations.put(key, registration);
            activeLifecycle.changed.add(registration);
            activeLifecycle.undoOnShutdown.add(() -> {
                if (registrations.get(key) != registration) return;
                if (registration.previous == null) registrations.remove(key);
                else registrations.put(key, registration.previous);
            });
            return registration;
        }
    }

    private void assignBean(Registration registration, Object bean) {
        synchronized (lifecycleMonitor) {
            checkCancellation();
            registration.bean = bean;
        }
    }

    private void failRegistration(Registration registration, Throwable failure) {
        synchronized (lifecycleMonitor) {
            checkCancellation();
            registration.ready.completeExceptionally(failure);
            discardFailedBean(registration.bean);
        }
    }

    private boolean ownsShutdown() {
        return shutdownLifecycle != null && CURRENT.get() == shutdownLifecycle && Platform.isFxApplicationThread();
    }

    void completeInitialization() {
        // Initializers can register more beans, including prototypes of their own class.
        // Drain those additions before opening the startup readiness gate.
        for (;;) {
            List<Object> pending = snapshot().stream()
                .filter(entry -> entry.bean != null && !entry.ready.isCompletedExceptionally())
                .map(entry -> entry.bean)
                .filter(bean -> classes.getAnnotation(bean.getClass(), Bean.class) != null)
                .filter(this::needsInitialization)
                .toList();
            if (pending.isEmpty()) break;
            for (Object bean : pending) {
                assertBeanInjected(bean);
                initializeBean(bean);
            }
        }
        synchronized (lifecycleMonitor) {
            checkCancellation();
            activeLifecycle.initializationFinished = true;
        }
    }

    void failInitialization(Throwable failure) {
        List<Runnable> cleanup;
        synchronized (lifecycleMonitor) {
            if (shutdownLifecycle != null) return;
            for (Registration current : registrations.values()) {
                for (Registration entry = current; entry != null; entry = entry.previous) {
                    entry.ready.completeExceptionally(failure);
                }
            }
            retainRegisteredEventStreams();
            cleanup = beanEventStreams.takeCleanup();
        }
        cleanup.forEach(Runnable::run);
    }

    /**
     * Checks that no unresolved required injection is recorded for the instance.
     *
     * @param bean the instance to check
     * @throws IllegalStateException if a required field injection remains unresolved
     */
    public void assertBeanInjected(Object bean) {
        synchronized (lifecycleMonitor) {
            if (injectionFailures.keySet().stream().anyMatch(accessor -> accessor.getObject() == bean)) {
                throw new IllegalStateException("Unresolved required @Autowired dependencies for " + bean.getClass().getName());
            }
        }
    }

    /**
     * Marks an instance as initialized by identity without invoking callbacks.
     *
     * @param bean the instance to mark
     * @return {@code true} if it was not previously marked
     */
    public boolean markBeanInitialized(Object bean) {
        synchronized (lifecycleMonitor) {
            checkLifecycleCallback();
            boolean added = initializedBeans.add(bean);
            if (added && ownsLifecycle()) activeLifecycle.undoOnShutdown.add(() -> initializedBeans.remove(bean));
            return added;
        }
    }

    private boolean needsInitialization(Object bean) {
        synchronized (lifecycleMonitor) {
            return !initializedBeans.contains(bean);
        }
    }

    List<Object> pendingStartupSingletons() {
        return snapshot().stream()
            .filter(entry -> entry.bean != null && !entry.ready.isCompletedExceptionally())
            .map(entry -> entry.bean)
            .filter(bean -> {
                Class<?> type = bean.getClass();
                Bean annotation = classes.getAnnotation(type, Bean.class);
                return annotation != null && annotation.single() && needsInitialization(bean)
                       && !classes.getMethods(type, Initialize.class).isEmpty();
            })
            .toList();
    }

    /**
     * Runs directly declared {@link Initialize} callbacks at most once per instance
     * within a serialized framework lifecycle. Marks the instance before invoking callbacks.
     *
     * @param bean the instance to initialize
     * @throws RuntimeException if a callback or lifecycle coordination fails
     */
    public void initializeBean(Object bean) {
        lifecycle(() -> {
            if (markBeanInitialized(bean)) {
                Class<?> type = bean.getClass();
                List<Method> methods = classes.getMethods(type, Initialize.class);
                Bean annotation = type.getAnnotation(Bean.class);
                StartupProgressReporter progress = CURRENT.get().startedOnBootstrapThread
                    ? cwaFX.getStartupProgress() : null;
                if (progress != null && annotation != null && annotation.single() && !methods.isEmpty()) {
                    progress.initializeBean(bean, methods);
                } else {
                    methods.forEach(method -> BeanLifecycle.invokeInitializer(method, bean, null));
                }
            }
            return null;
        });
    }

    /**
     * Records a field awaiting a required dependency.
     *
     * @param accessor the field and target instance
     * @param name the dependency name
     * @param explicitName whether the annotation supplied the name
     * @param typeFallback whether unique-type lookup is allowed
     */
    public void recordInjectionFailure(FieldAccessor accessor, String name, boolean explicitName,
                                                    boolean typeFallback) {
        synchronized (lifecycleMonitor) {
            checkLifecycleCallback();
            PendingDependency previous = injectionFailures.put(accessor,
                new PendingDependency(name, explicitName, typeFallback));
            if (ownsLifecycle()) activeLifecycle.undoOnShutdown.add(() -> {
                if (previous == null) injectionFailures.remove(accessor);
                else injectionFailures.put(accessor, previous);
            });
        }
    }

    /**
     * Removes a pending dependency after successful injection.
     *
     * @param accessor the field and target instance
     */
    public void clearInjectionFailure(FieldAccessor accessor) {
        synchronized (lifecycleMonitor) {
            checkLifecycleCallback();
            PendingDependency previous = injectionFailures.remove(accessor);
            if (previous != null && ownsLifecycle()) {
                activeLifecycle.undoOnShutdown.add(() -> injectionFailures.put(accessor, previous));
            }
        }
    }

    /**
     * Injects a dependency and records the previous value for shutdown cancellation.
     *
     * @param accessor   the field and target instance
     * @param dependency the resolved bean
     */
    public void injectDependency(FieldAccessor accessor, Object dependency) {
        synchronized (lifecycleMonitor) {
            checkLifecycleCallback();
            if (ownsLifecycle()) {
                Object previous = accessor.get();
                accessor.set(dependency);
                activeLifecycle.undoOnShutdown.add(() -> accessor.set(previous));
            } else {
                accessor.set(dependency);
            }
            clearInjectionFailure(accessor);
        }
    }

    /**
     * Copies pending dependencies for framework injection retries.
     *
     * @return a mutable snapshot; edits do not affect this context
     */
    public Map<FieldAccessor, PendingDependency> pendingInjections() {
        synchronized (lifecycleMonitor) {
            return new LinkedHashMap<>(injectionFailures);
        }
    }

    void assertNoPendingInjections() {
        synchronized (lifecycleMonitor) {
            if (injectionFailures.isEmpty()) return;
            String details = injectionFailures.entrySet().stream()
                .map(entry -> entry.getKey().getObject().getClass().getName() + "."
                              + entry.getKey().getField().getName() + " -> "
                              + entry.getKey().getField().getType().getTypeName() + " named '"
                              + entry.getValue().getName() + "'")
                .sorted()
                .collect(Collectors.joining(", "));
            throw new IllegalStateException("Unresolved required @Autowired dependencies: " + details);
        }
    }

    private Object instantiate(Class<?> clazz, Object[] suppliedArgs, BeanKey key) {
        Object[] args = suppliedArgs == null ? new Object[0] : suppliedArgs;
        List<Constructor<?>> matches = Arrays.stream(clazz.getConstructors())
            .filter(constructor -> constructor.getParameterCount() == args.length)
            .filter(constructor -> compatible(constructor.getParameterTypes(), args))
            .sorted(Comparator.comparingInt(constructor -> matchScore(constructor.getParameterTypes(), args)))
            .toList();
        if (matches.isEmpty()) {
            throw new IllegalStateException("No compatible public constructor for " + key
                + " with argument types " + argumentTypes(args));
        }
        int bestScore = matchScore(matches.getFirst().getParameterTypes(), args);
        List<Constructor<?>> best = matches.stream()
            .filter(constructor -> matchScore(constructor.getParameterTypes(), args) == bestScore)
            .toList();
        if (best.size() != 1) {
            throw new IllegalStateException("Ambiguous public constructors for " + key
                + " with argument types " + argumentTypes(args) + ": " + best);
        }
        Constructor<?> constructor = best.getFirst();
        try {
            return constructor.newInstance(args);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            throw new IllegalStateException("Constructor " + constructor + " failed while creating " + key, cause);
        } catch (ReflectiveOperationException | IllegalArgumentException exception) {
            throw new IllegalStateException("Unable to invoke constructor " + constructor + " for " + key, exception);
        }
    }

    private static boolean compatible(Class<?>[] parameterTypes, Object[] args) {
        for (int index = 0; index < args.length; index++) {
            Class<?> parameter = parameterTypes[index];
            Object argument = args[index];
            if (argument == null) {
                if (parameter.isPrimitive()) return false;
            } else if (!wrap(parameter).isAssignableFrom(argument.getClass())) {
                return false;
            }
        }
        return true;
    }

    private static int matchScore(Class<?>[] parameterTypes, Object[] args) {
        int score = 0;
        for (int index = 0; index < args.length; index++) {
            Class<?> parameter = parameterTypes[index];
            Object argument = args[index];
            if (argument == null) {
                score += 16;
            } else if (parameter.equals(argument.getClass())) {
                score += 0;
            } else if (wrap(parameter).equals(argument.getClass())) {
                score += 1;
            } else {
                score += 4 + inheritanceDistance(argument.getClass(), wrap(parameter));
            }
        }
        return score;
    }

    private static int inheritanceDistance(Class<?> concrete, Class<?> target) {
        if (concrete.equals(target)) return 0;
        if (target.isInterface()) return 1;
        int distance = 0;
        for (Class<?> type = concrete; type != null && !type.equals(target); type = type.getSuperclass()) {
            distance++;
        }
        return distance;
    }

    private static Class<?> wrap(Class<?> type) {
        if (!type.isPrimitive()) return type;
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == double.class) return Double.class;
        if (type == float.class) return Float.class;
        if (type == short.class) return Short.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        if (type == boolean.class) return Boolean.class;
        return Void.class;
    }

    private static List<String> argumentTypes(Object[] args) {
        return Arrays.stream(args).map(arg -> arg == null ? "null" : arg.getClass().getTypeName()).toList();
    }

    /**
     * Resolution information for a field whose required dependency is not yet available.
     */
    @Value
    public static class PendingDependency {
        String name;
        boolean explicitName;
        boolean typeFallback;
    }
}
