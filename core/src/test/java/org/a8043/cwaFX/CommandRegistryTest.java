package org.a8043.cwaFX;

import javafx.application.Platform;
import javafx.scene.control.Label;
import org.a8043.cwaFX.commands.CommandContext;
import org.a8043.cwaFX.commands.CommandDefinition;
import org.a8043.cwaFX.commands.CommandParameter;
import org.a8043.cwaFX.examples.CommandExamples;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.a8043.cwaFX.CommandTestSupport.*;
import static org.a8043.cwaFX.commands.CommandParameter.Type.*;
import static org.a8043.cwaFX.commands.CommandResult.Code.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class CommandRegistryTest {
    @TempDir Path directory;
    @BeforeAll static void setup() throws Exception { startToolkit(); }

    @Test void registrationExposesImmutableSnapshotsAndRejectsDuplicateIds() throws Exception {
        try (var fixture = fixture(directory)) {
            var registry = fixture.registry();
            var definition = CommandDefinition.builder("app.test", "Test").handler((_, _) -> null);
            onFx(() -> {
                registry.register(definition);
                var snapshot = registry.getCommands();
                assertThrows(UnsupportedOperationException.class, snapshot::clear);
                assertThrows(IllegalArgumentException.class, () -> registry.register(definition));
                assertTrue(registry.unregister("app.test"));
                assertFalse(registry.unregister("app.test"));
                assertEquals(1, snapshot.size());
                return null;
            });
            assertEquals(NOT_FOUND, await(registry.execute("app.test", Map.of())).getCode());
            assertThrows(IllegalStateException.class, () -> registry.register(definition));
        }
    }

    @Test void validatesAllArgumentsAndAppliesDefaultsBeforeCallingHandlerOnFx() throws Exception {
        try (var fixture = fixture(directory)) {
            AtomicInteger calls = new AtomicInteger();
            onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("args", "Arguments")
                    .parameters(CommandParameter.getRequired("name", "Name", STRING),
                        CommandParameter.optional("count", "Count", INTEGER, 2),
                        CommandParameter.optional("nullable", "Nullable", BOOLEAN, null))
                    .handler((_, args) -> {
                        assertTrue(Platform.isFxApplicationThread());
                        assertEquals(2L, args.get("count"));
                        assertTrue(args.containsKey("nullable"));
                        assertNull(args.get("nullable"));
                        assertThrows(UnsupportedOperationException.class, () -> args.put("x", 1));
                        calls.incrementAndGet();
                        return args.get("name");
                    }));
                return null;
            });
            var invalid = await(fixture.registry().execute("args", Map.of("extra", "x", "count", "bad")));
            assertEquals(INVALID_ARGUMENTS, invalid.getCode());
            assertEquals(Set.of("name", "count", "extra"), invalid.getParameterErrors().keySet());
            assertEquals(0, calls.get());
            var valid = await(fixture.registry().execute("args", Map.of("name", "Ada")));
            assertEquals(SUCCESS, valid.getCode());
            assertEquals("Ada", valid.getValue());
            assertEquals(1, calls.get());
        }
    }

    @Test void availabilityConfirmationAndFailureAreCheckedByTheCommonEntryPoint() throws Exception {
        try (var fixture = fixture(directory)) {
            AtomicBoolean enabled = new AtomicBoolean(false);
            AtomicInteger calls = new AtomicInteger();
            onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("guarded", "Guarded")
                    .availableWhen(_ -> {
                        assertTrue(Platform.isFxApplicationThread());
                        return enabled.get();
                    })
                    .requiresConfirmation().handler((_, _) -> calls.incrementAndGet()));
                fixture.registry().register(CommandDefinition.builder("failure", "Failure")
                    .handler((_, _) -> {
                        throw new IllegalStateException("secret=should-not-leak");
                    }));
                fixture.registry().register(CommandDefinition.builder("predicate", "Predicate")
                    .availableWhen(_ -> {
                        throw new IllegalStateException("broken");
                    })
                    .handler((_, _) -> null));
                return null;
            });
            assertEquals(UNAVAILABLE, await(fixture.registry().execute("guarded", Map.of())).getCode());
            enabled.set(true);
            assertEquals(CONFIRMATION_REQUIRED, await(fixture.registry().execute("guarded", Map.of())).getCode());
            assertEquals(0, calls.get());
            assertEquals(SUCCESS, await(fixture.registry().execute("guarded", Map.of(), CommandContext.EMPTY.withConfirmation())).getCode());
            assertEquals(1, calls.get());
            var failed = await(fixture.registry().execute("failure", Map.of()));
            assertEquals(FAILED, failed.getCode());
            assertFalse(failed.toString().contains("secret"));
            assertEquals(FAILED, await(fixture.registry().execute("predicate", Map.of())).getCode());
        }
    }

    @Test void backgroundExecutionRejectsDuplicatesAndSurvivesUnregistration() throws Exception {
        try (var fixture = fixture(directory)) {
            CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
            onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("work", "Work").background()
                    .handler((_, _) -> {
                        assertFalse(Platform.isFxApplicationThread());
                        started.countDown();
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                        return 42;
                    }));
                return null;
            });
            try {
                var result = fixture.registry().execute("work", Map.of());
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertEquals(BUSY, await(fixture.registry().execute("work", Map.of())).getCode());
                onFx(() -> {
                    assertFalse(fixture.registry().isAvailable("work", CommandContext.EMPTY));
                    assertEquals(1, fixture.tasks().getTasks().size());
                    fixture.registry().unregister("work");
                    return null;
                });
                assertEquals(NOT_FOUND, await(fixture.registry().execute("work", Map.of())).getCode());
                release.countDown();
                assertEquals(42, await(result).getValue());
                onFx(() -> { assertTrue(fixture.tasks().getTasks().isEmpty()); return null; });
            } finally { release.countDown(); }
        }
    }

    @Test void cancellationAndShutdownSettleResultsWithoutWaitingForWork() throws Exception {
        try (var fixture = fixture(directory)) {
            CountDownLatch started = new CountDownLatch(1);
            onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("wait", "Wait").background()
                    .handler((_, _) -> {
                        started.countDown();
                        new CountDownLatch(1).await();
                        return null;
                    }));
                return null;
            });
            var result = fixture.registry().execute("wait", Map.of());
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertTrue(onFx(() -> fixture.registry().cancel("wait")));
            assertEquals(CANCELLED, await(result).getCode());
            onFx(() -> {
                var queued = CompletableFuture.supplyAsync(() -> fixture.registry().execute("wait", Map.of())).get(2, TimeUnit.SECONDS);
                fixture.registry().close();
                assertEquals(CLOSED, queued.toCompletableFuture().getNow(null).getCode());
                assertThrows(IllegalStateException.class, () -> fixture.registry().register(
                    CommandDefinition.builder("new", "New").handler((_, _) -> null)));
                return null;
            });
            assertEquals(CLOSED, await(fixture.registry().execute("wait", Map.of())).getCode());
        }
    }

    @Test void disposedWindowIsNeverPassedToAHandlerAndUnavailableToolkitFailsPromptly() throws Exception {
        try (var fixture = fixture(directory)) {
            var window = onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("window", "Window").handler((_, _) -> fail()));
                var created = fixture.windows().create("main", "modal.info", 500, 400);
                created.dispose();
                return created;
            });
            assertEquals(UNAVAILABLE, await(fixture.registry().execute("window", Map.of(), new CommandContext(window))).getCode());
            onFx(() -> {
                fixture.app().stopApplication();
                return null;
            });
            assertEquals(CLOSED, await(fixture.registry().execute("window", Map.of())).getCode());
        }
    }

    @Test void stoppingOneApplicationRejectsItsQueuedCommandAndLeavesTheOtherRunning() throws Exception {
        try (var first = fixture(directory.resolve("first")); var second = fixture(directory.resolve("second"))) {
            onFx(() -> {
                first.registry().register(CommandDefinition.builder("run", "First").handler((_, _) -> fail()));
                second.registry().register(CommandDefinition.builder("run", "Second").background().handler((_, _) -> "second"));
                return null;
            });
            CountDownLatch stopping = new CountDownLatch(1);
            CountDownLatch submitted = new CountDownLatch(1);
            CompletableFuture<Void> stopped = new CompletableFuture<>();
            Platform.runLater(() -> {
                stopping.countDown();
                try {
                    assertTrue(submitted.await(5, TimeUnit.SECONDS));
                    first.app().stopApplication();
                    stopped.complete(null);
                } catch (Throwable failure) {
                    stopped.completeExceptionally(failure);
                }
            });
            assertTrue(stopping.await(5, TimeUnit.SECONDS));
            var rejected = first.registry().execute("run", Map.of());
            var accepted = second.registry().execute("run", Map.of());
            submitted.countDown();
            stopped.get(5, TimeUnit.SECONDS);
            assertEquals(CLOSED, await(rejected).getCode());
            assertEquals(SUCCESS, await(accepted).getCode());
        }
    }

    @Test void documentedExamplesNavigateResetAndRunBackgroundOperation() throws Exception {
        try (var fixture = fixture(directory)) {
            AtomicInteger backgroundCalls = new AtomicInteger();
            var window = onFx(() -> {
                var label = new Label("Home");
                fixture.app().getContext().getBean(PageRegistry.class, "PageRegistry").register("home", label, null);
                CommandExamples.register(fixture.registry(), fixture.windows(), () -> {
                    assertFalse(Platform.isFxApplicationThread());
                    backgroundCalls.incrementAndGet();
                    return "done";
                });
                return fixture.windows().create("main", "modal.info", 500, 400);
            });
            var context = new CommandContext(window);
            assertEquals(UNAVAILABLE, await(fixture.registry().execute("app.open-page", Map.of("page", "home"))).getCode());
            assertEquals(SUCCESS, await(fixture.registry().execute("app.open-page", Map.of("page", "home"), context)).getCode());
            onFx(() -> {
                assertEquals("Home", ((Label) window.getPane().getChildren().getFirst()).getText());
                window.getStage().setX(-50000);
                return null;
            });
            assertEquals(SUCCESS, await(fixture.registry().execute("app.reset-window", Map.of(), context)).getCode());
            onFx(() -> { assertNotEquals(-50000, window.getStage().getX()); return null; });
            assertEquals(CONFIRMATION_REQUIRED, await(fixture.registry().execute("app.run-operation", Map.of())).getCode());
            assertEquals("done", await(fixture.registry().execute("app.run-operation", Map.of(), context.withConfirmation())).getValue());
            assertEquals(1, backgroundCalls.get());
        }
    }
}
