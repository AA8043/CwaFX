package org.a8043.cwaFX;

import javafx.application.Platform;
import org.a8043.cwaFX.commands.*;
import org.a8043.cwaFX.examples.CommandExamples;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import static org.a8043.cwaFX.CommandTestSupport.*;
import static org.a8043.cwaFX.commands.CommandResult.Code.*;
import static org.a8043.cwaFX.commands.CommandParameter.Type.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class CommandRegistryTest {
    @TempDir Path directory;
    @BeforeAll static void setup() throws Exception { startToolkit(); }

    @Test void registrationExposesImmutableSnapshotsAndRejectsDuplicateIds() throws Exception {
        try (var fixture = fixture(directory)) {
            var registry = fixture.registry();
            var definition = CommandDefinition.builder("app.test", "Test").handler((context, args) -> null);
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
            assertEquals(NOT_FOUND, await(registry.execute("app.test", Map.of())).code());
            assertThrows(IllegalStateException.class, () -> registry.register(definition));
        }
    }

    @Test void validatesAllArgumentsAndAppliesDefaultsBeforeCallingHandlerOnFx() throws Exception {
        try (var fixture = fixture(directory)) {
            AtomicInteger calls = new AtomicInteger();
            onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("args", "Arguments")
                    .parameters(CommandParameter.required("name", "Name", STRING),
                        CommandParameter.optional("count", "Count", INTEGER, 2),
                        CommandParameter.optional("nullable", "Nullable", BOOLEAN, null))
                    .handler((context, args) -> {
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
            assertEquals(INVALID_ARGUMENTS, invalid.code());
            assertEquals(Set.of("name", "count", "extra"), invalid.parameterErrors().keySet());
            assertEquals(0, calls.get());
            var valid = await(fixture.registry().execute("args", Map.of("name", "Ada")));
            assertEquals(SUCCESS, valid.code());
            assertEquals("Ada", valid.value());
            assertEquals(1, calls.get());
        }
    }

    @Test void availabilityConfirmationAndFailureAreCheckedByTheCommonEntryPoint() throws Exception {
        try (var fixture = fixture(directory)) {
            AtomicBoolean enabled = new AtomicBoolean(false);
            AtomicInteger calls = new AtomicInteger();
            onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("guarded", "Guarded")
                    .availableWhen(context -> { assertTrue(Platform.isFxApplicationThread()); return enabled.get(); })
                    .requiresConfirmation().handler((context, args) -> calls.incrementAndGet()));
                fixture.registry().register(CommandDefinition.builder("failure", "Failure")
                    .handler((context, args) -> { throw new IllegalStateException("secret=should-not-leak"); }));
                fixture.registry().register(CommandDefinition.builder("predicate", "Predicate")
                    .availableWhen(context -> { throw new IllegalStateException("broken"); })
                    .handler((context, args) -> null));
                return null;
            });
            assertEquals(UNAVAILABLE, await(fixture.registry().execute("guarded", Map.of())).code());
            enabled.set(true);
            assertEquals(CONFIRMATION_REQUIRED, await(fixture.registry().execute("guarded", Map.of())).code());
            assertEquals(0, calls.get());
            assertEquals(SUCCESS, await(fixture.registry().execute("guarded", Map.of(), CommandContext.EMPTY.withConfirmation())).code());
            assertEquals(1, calls.get());
            var failed = await(fixture.registry().execute("failure", Map.of()));
            assertEquals(FAILED, failed.code());
            assertFalse(failed.toString().contains("secret"));
            assertEquals(FAILED, await(fixture.registry().execute("predicate", Map.of())).code());
        }
    }

    @Test void backgroundExecutionRejectsDuplicatesAndSurvivesUnregistration() throws Exception {
        try (var fixture = fixture(directory)) {
            CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
            onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("work", "Work").background()
                    .handler((context, args) -> {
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
                assertEquals(BUSY, await(fixture.registry().execute("work", Map.of())).code());
                onFx(() -> {
                    assertFalse(fixture.registry().isAvailable("work", CommandContext.EMPTY));
                    assertEquals(1, fixture.tasks().getTasks().size());
                    fixture.registry().unregister("work");
                    return null;
                });
                assertEquals(NOT_FOUND, await(fixture.registry().execute("work", Map.of())).code());
                release.countDown();
                assertEquals(42, await(result).value());
                onFx(() -> { assertTrue(fixture.tasks().getTasks().isEmpty()); return null; });
            } finally { release.countDown(); }
        }
    }

    @Test void cancellationAndShutdownSettleResultsWithoutWaitingForWork() throws Exception {
        try (var fixture = fixture(directory)) {
            CountDownLatch started = new CountDownLatch(1);
            onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("wait", "Wait").background()
                    .handler((context, args) -> {
                        started.countDown();
                        new CountDownLatch(1).await();
                        return null;
                    }));
                return null;
            });
            var result = fixture.registry().execute("wait", Map.of());
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertTrue(onFx(() -> fixture.registry().cancel("wait")));
            assertEquals(CANCELLED, await(result).code());
            onFx(() -> {
                var queued = CompletableFuture.supplyAsync(() -> fixture.registry().execute("wait", Map.of())).get(2, TimeUnit.SECONDS);
                fixture.registry().close();
                assertEquals(CLOSED, queued.toCompletableFuture().getNow(null).code());
                assertThrows(IllegalStateException.class, () -> fixture.registry().register(
                    CommandDefinition.builder("new", "New").handler((context, args) -> null)));
                return null;
            });
            assertEquals(CLOSED, await(fixture.registry().execute("wait", Map.of())).code());
        }
    }

    @Test void disposedWindowIsNeverPassedToAHandlerAndUnavailableToolkitFailsPromptly() throws Exception {
        try (var fixture = fixture(directory)) {
            var window = onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("window", "Window").handler((context, args) -> fail()));
                var created = fixture.windows().create("main", "modal.info", 500, 400);
                created.dispose();
                return created;
            });
            assertEquals(UNAVAILABLE, await(fixture.registry().execute("window", Map.of(), new CommandContext(window))).code());
            CwaPlatform.markFxUnavailable();
            try { assertEquals(CLOSED, await(fixture.registry().execute("window", Map.of())).code()); }
            finally { CwaPlatform.markFxAvailable(); }
        }
    }

    @Test void documentedExamplesNavigateResetAndRunBackgroundOperation() throws Exception {
        try (var fixture = fixture(directory)) {
            AtomicInteger backgroundCalls = new AtomicInteger();
            var window = onFx(() -> {
                var label = new javafx.scene.control.Label("Home");
                fixture.app().getContext().getBean(PageRegistry.class, "PageRegistry").register("home", label, null);
                CommandExamples.register(fixture.registry(), fixture.windows(), () -> {
                    assertFalse(Platform.isFxApplicationThread());
                    backgroundCalls.incrementAndGet();
                    return "done";
                });
                return fixture.windows().create("main", "modal.info", 500, 400);
            });
            var context = new CommandContext(window);
            assertEquals(UNAVAILABLE, await(fixture.registry().execute("app.open-page", Map.of("page", "home"))).code());
            assertEquals(SUCCESS, await(fixture.registry().execute("app.open-page", Map.of("page", "home"), context)).code());
            onFx(() -> {
                assertEquals("Home", ((javafx.scene.control.Label) window.getPane().getChildren().getFirst()).getText());
                window.getStage().setX(-50000);
                return null;
            });
            assertEquals(SUCCESS, await(fixture.registry().execute("app.reset-window", Map.of(), context)).code());
            onFx(() -> { assertNotEquals(-50000, window.getStage().getX()); return null; });
            assertEquals(CONFIRMATION_REQUIRED, await(fixture.registry().execute("app.run-operation", Map.of())).code());
            assertEquals("done", await(fixture.registry().execute("app.run-operation", Map.of(), context.withConfirmation())).value());
            assertEquals(1, backgroundCalls.get());
        }
    }
}
