package org.a8043.cwaFX.components.form;

import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.components.MaterialTextField;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.a8043.cwaFX.navigation.WindowNavigation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.a8043.cwaFX.components.form.FormTestSupport.*;
import static org.a8043.cwaFX.components.form.FormValuesTest.message;
import static org.a8043.cwaFX.components.form.FormValuesTest.named;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class FormAsyncTest {
    @BeforeAll static void setup() throws Exception { startToolkit(); }

    @Test void preventsDoubleSubmitUsesDetachedSnapshotAndPreservesTaskHandlers() throws Exception {
        try (var fixture = fixture()) {
            ControlledTask task = new ControlledTask(FormSubmitResult.success());
            AtomicInteger created = new AtomicInteger(), succeeded = new AtomicInteger();
            AtomicReference<FormSnapshot> captured = new AtomicReference<>();
            Form form = onFx(() -> {
                Form result = form(fixture);
                result.setValues(Map.of("name", "Ada"));
                task.setOnSucceeded(event -> succeeded.incrementAndGet());
                result.setAsyncSubmitHandler(snapshot -> {
                    assertTrue(Platform.isFxApplicationThread());
                    created.incrementAndGet();
                    captured.set(snapshot);
                    return task;
                });
                return result;
            });
            var done = onFx(() -> {
                var completed = completion(form);
                assertTrue(form.submit());
                assertFalse(form.submit());
                form.getSubmitButton().fire();
                assertTrue(form.isSubmitting());
                assertTrue(form.getSubmitButton().isDisabled());
                assertTrue(form.getItems().getFirst().getControl().isDisabled());
                assertTrue(form.getSubmitButton().isLoading());
                assertTrue(form.getChildren().contains(form.getCancelButton()));
                assertThrows(IllegalStateException.class, form::reset);
                assertThrows(IllegalStateException.class, () -> form.setValues(Map.of("name", "changed")));
                assertThrows(IllegalStateException.class, () -> form.setInitialValues(Map.of("name", "changed")));
                assertThrows(IllegalStateException.class, () -> form.setAsyncSubmitHandler(null));
                assertThrows(IllegalStateException.class, () -> form.setTasks(null));
                return completed;
            });
            assertTrue(task.started.await(5, TimeUnit.SECONDS));
            assertEquals("Ada", captured.get().getValue("name"));
            assertEquals(1, created.get());
            task.release.countDown();
            assertEquals(FormSubmitResult.Status.SUCCESS, done.get(5, TimeUnit.SECONDS).getStatus());
            onFx(() -> {
                assertFalse(form.isSubmitting());
                assertFalse(form.getItems().getFirst().getControl().isDisabled());
                assertFalse(form.getSubmitButton().isDisabled());
                assertFalse(form.getSubmitButton().isLoading());
                assertFalse(form.getChildren().contains(form.getCancelButton()));
                assertEquals("Ada", form.snapshot().getValue("name"));
                assertEquals(1, succeeded.get());
                assertTrue(fixture.tasks().getTasks().isEmpty());
                return null;
            });
        }
    }

    @Test void displaysBusinessErrorsAndAllowsRetryWithoutLosingInput() throws Exception {
        try (var fixture = fixture()) {
            Form form = onFx(() -> {
                Form result = form(fixture);
                result.setValues(Map.of("name", "existing"));
                result.setAsyncSubmitHandler(values -> immediate(FormSubmitResult.invalid(
                    FormValidationResult.fieldError("name", "name.already.exists"))));
                return result;
            });
            assertEquals(FormSubmitResult.Status.INVALID, submitAndWait(form).getStatus());
            onFx(() -> {
                assertEquals("existing", form.snapshot().getValue("name"));
                assertTrue(((MaterialTextField) form.getItems().getFirst().getControl()).isError());
                form.setAsyncSubmitHandler(values -> immediate(FormSubmitResult.success()));
                return null;
            });
            assertEquals(FormSubmitResult.Status.SUCCESS, submitAndWait(form).getStatus());
            onFx(() -> {
                assertFalse(((MaterialTextField) form.getItems().getFirst().getControl()).isError());
                assertEquals("existing", form.snapshot().getValue("name"));
                return null;
            });
        }
    }

    @Test void mapsTaskExceptionsToSafeErrorsAndKeepsFailureHandlers() throws Exception {
        try (var fixture = fixture()) {
            AtomicInteger failures = new AtomicInteger();
            Form form = onFx(() -> {
                Form result = form(fixture);
                result.setAsyncSubmitHandler(values -> {
                    Task<FormSubmitResult> task = new Task<>() {
                        @Override protected FormSubmitResult call() { throw new IllegalStateException("secret=123"); }
                    };
                    task.setOnFailed(event -> failures.incrementAndGet());
                    return task;
                });
                return result;
            });
            assertEquals(FormSubmitResult.Status.FAILED, submitAndWait(form).getStatus());
            onFx(() -> {
                assertEquals(1, failures.get());
                assertFalse(message(form).contains("secret"));
                assertFalse(message(form).isBlank());
                assertFalse(form.isSubmitting());
                return null;
            });
        }
    }

    @Test void cancelsCooperativelyAndIgnoresLateCompletionAfterRetry() throws Exception {
        try (var fixture = fixture()) {
            ControlledTask oldTask = new ControlledTask(FormSubmitResult.invalid(
                FormValidationResult.fieldError("name", "late.error")), true);
            AtomicInteger cancellations = new AtomicInteger();
            Form form = onFx(() -> {
                Form result = form(fixture);
                oldTask.setOnCancelled(event -> cancellations.incrementAndGet());
                result.setAsyncSubmitHandler(values -> oldTask);
                assertTrue(result.submit());
                return result;
            });
            assertTrue(oldTask.started.await(5, TimeUnit.SECONDS));
            onFx(() -> {
                form.getCancelButton().fire();
                assertEquals(FormSubmitResult.Status.CANCELLED, form.getLastResult().getStatus());
                assertFalse(form.isSubmitting());
                assertFalse(form.cancelSubmit());
                assertEquals(1, cancellations.get());
                form.setAsyncSubmitHandler(values -> immediate(FormSubmitResult.success()));
                return null;
            });
            assertEquals(FormSubmitResult.Status.SUCCESS, submitAndWait(form).getStatus());
            oldTask.release.countDown();
            assertTrue(oldTask.exited.await(5, TimeUnit.SECONDS));
            onFx(() -> {
                assertEquals(FormSubmitResult.Status.SUCCESS, form.getLastResult().getStatus());
                assertFalse(((MaterialTextField) form.getItems().getFirst().getControl()).isError());
                return null;
            });
        }
    }

    @Test void enforcesHandlerExclusivityForSettersAndPropertiesInBothDirections() throws Exception {
        onFx(() -> {
            Form form = new Form();
            form.setOnSubmit(event -> {});
            assertThrows(IllegalArgumentException.class, () -> form.setAsyncSubmitHandler(values -> immediate(FormSubmitResult.success())));
            assertNull(form.getAsyncSubmitHandler());
            form.setOnSubmit(null);
            form.asyncSubmitHandlerProperty().set(values -> immediate(FormSubmitResult.success()));
            assertThrows(IllegalArgumentException.class, () -> form.onSubmitProperty().set(event -> {}));
            assertNull(form.getOnSubmit());
            form.setAsyncSubmitHandler(null);
            AtomicInteger events = new AtomicInteger();
            form.setOnSubmit(event -> events.incrementAndGet());
            assertTrue(form.submit());
            assertEquals(1, events.get());
            return null;
        });
    }

    @Test void preservesLegacyHandlerPropertyBinding() throws Exception {
        onFx(() -> {
            Form form = new Form();
            var source = new SimpleObjectProperty<javafx.event.EventHandler<FormSubmitEvent>>();
            form.onSubmitProperty().bind(source);
            assertTrue(form.onSubmitProperty().isBound());
            AtomicInteger events = new AtomicInteger();
            source.set(event -> events.incrementAndGet());
            assertTrue(form.submit());
            assertEquals(1, events.get());
            assertThrows(IllegalArgumentException.class, () -> form.setAsyncSubmitHandler(values -> immediate(FormSubmitResult.success())));
            form.onSubmitProperty().unbind();
            form.setOnSubmit(null);
            form.setAsyncSubmitHandler(values -> immediate(FormSubmitResult.success()));
            return null;
        });
    }

    @Test void rejectsInvalidFactoriesAndMissingOrClosedExecutorsWithoutStayingBusy() throws Exception {
        try (var fixture = fixture()) {
            onFx(() -> {
                Form form = form(fixture);
                for (FormSubmitHandler handler : new FormSubmitHandler[]{values -> null,
                    values -> { throw new IllegalArgumentException("private details"); }, values -> {
                        Task<FormSubmitResult> cancelled = immediate(FormSubmitResult.success());
                        cancelled.cancel();
                        return cancelled;
                    }}) {
                    form.setAsyncSubmitHandler(handler);
                    assertFalse(form.submit());
                    assertFalse(form.isSubmitting());
                    assertFalse(message(form).contains("private details"));
                    assertEquals(FormSubmitResult.Status.FAILED, form.getLastResult().getStatus());
                }
                form.setAsyncSubmitHandler(values -> immediate(FormSubmitResult.success()));
                fixture.tasks().close();
                assertFalse(form.submit());
                assertFalse(form.isSubmitting());
                new CwaFX(FormAsyncTest.class, new String[0]); // Empty context, no registered Tasks.
                form.setTasks(null);
                assertFalse(form.submit());
                assertFalse(form.isSubmitting());
                return null;
            });
        }
    }

    @Test void rejectsNullTaskResultAndReusedCompletedTask() throws Exception {
        try (var fixture = fixture()) {
            Task<FormSubmitResult> task = immediate(null);
            Form form = onFx(() -> {
                Form result = form(fixture);
                result.setAsyncSubmitHandler(values -> task);
                return result;
            });
            assertEquals(FormSubmitResult.Status.FAILED, submitAndWait(form).getStatus());
            onFx(() -> {
                assertFalse(form.submit());
                assertFalse(form.isSubmitting());
                return null;
            });
        }
    }

    @Test void validatesBeforeCreatingAnyBackgroundTask() throws Exception {
        try (var fixture = fixture()) {
            onFx(() -> {
                Form form = form(fixture);
                AtomicInteger calls = new AtomicInteger();
                form.getValidators().add(values -> FormValidationResult.formError("business.invalid"));
                form.setAsyncSubmitHandler(values -> { calls.incrementAndGet(); return immediate(FormSubmitResult.success()); });
                assertFalse(form.submit());
                assertEquals(0, calls.get());
                assertFalse(form.isSubmitting());
                return null;
            });
        }
    }

    @Test void resultObserversCanRefillAndSubmitAgainWithoutUnlockingTheNewTask() throws Exception {
        try (var fixture = fixture()) {
            ControlledTask retry = new ControlledTask(FormSubmitResult.success());
            AtomicInteger outcomes = new AtomicInteger();
            CompletableFuture<Void> finished = new CompletableFuture<>();
            Form form = onFx(() -> {
                Form result = form(fixture);
                result.setAsyncSubmitHandler(values -> immediate(FormSubmitResult.success()));
                result.lastResultProperty().addListener((observable, oldValue, value) -> {
                    if (value == null) return;
                    try {
                        assertFalse(result.isSubmitting());
                        if (outcomes.incrementAndGet() == 1) {
                            result.setValues(Map.of("name", "second submission"));
                            result.setAsyncSubmitHandler(values -> retry);
                            assertTrue(result.submit());
                        } else finished.complete(null);
                    } catch (Throwable failure) { finished.completeExceptionally(failure); }
                });
                assertTrue(result.submit());
                return result;
            });
            assertTrue(retry.started.await(5, TimeUnit.SECONDS));
            onFx(() -> {
                assertTrue(form.isSubmitting());
                assertNull(form.getLastResult());
                assertEquals("second submission", form.snapshot().getValue("name"));
                return null;
            });
            retry.release.countDown();
            finished.get(5, TimeUnit.SECONDS);
            onFx(() -> { assertFalse(form.isSubmitting()); return null; });
        }
    }

    @Test void busyStateObserversCannotCauseAnOldResultToOverwriteANewSubmission() throws Exception {
        try (var fixture = fixture()) {
            ControlledTask retry = new ControlledTask(FormSubmitResult.success());
            AtomicInteger idleTransitions = new AtomicInteger();
            AtomicReference<Form> reference = new AtomicReference<>();
            var done = onFx(() -> {
                Form form = form(fixture);
                reference.set(form);
                form.setAsyncSubmitHandler(values -> immediate(FormSubmitResult.success()));
                form.submittingProperty().addListener((observable, oldValue, busy) -> {
                    if (!busy && idleTransitions.getAndIncrement() == 0) {
                        form.setAsyncSubmitHandler(values -> retry);
                        form.submit();
                    }
                });
                var completed = completion(form);
                assertTrue(form.submit());
                return completed;
            });
            assertTrue(retry.started.await(5, TimeUnit.SECONDS));
            assertFalse(done.isDone());
            onFx(() -> { assertTrue(reference.get().isSubmitting()); return null; });
            retry.release.countDown();
            assertEquals(FormSubmitResult.Status.SUCCESS, done.get(5, TimeUnit.SECONDS).getStatus());
        }
    }

    @Test void continuesAcrossNavigationAndShowsRetainedResultWhenReturning() throws Exception {
        try (var fixture = fixture()) {
            ControlledTask task = new ControlledTask(FormSubmitResult.invalid(FormValidationResult.fieldError("name", "business.error")));
            Form form = onFx(() -> form(fixture));
            AtomicReference<WindowNavigation> navigation = new AtomicReference<>();
            AtomicReference<Stage> stage = new AtomicReference<>();
            var done = onFx(() -> {
                StackPane root = new StackPane();
                Stage window = new Stage();
                window.setScene(new Scene(root));
                window.show();
                stage.set(window);
                PageRegistry pages = new PageRegistry();
                pages.register("edit", form, null);
                pages.register("other", new StackPane(), null);
                navigation.set(new WindowNavigation(pages, page -> root.getChildren().setAll(page)));
                navigation.get().navigate("edit", null);
                form.setValues(Map.of("name", "Ada"));
                form.setAsyncSubmitHandler(values -> task);
                var completed = completion(form);
                assertTrue(form.submit());
                navigation.get().navigate("other", null);
                assertNull(form.getScene());
                return completed;
            });
            try {
                assertTrue(task.started.await(5, TimeUnit.SECONDS));
                assertFalse(task.isCancelled());
                task.release.countDown();
                assertEquals(FormSubmitResult.Status.INVALID, done.get(5, TimeUnit.SECONDS).getStatus());
                onFx(() -> {
                    navigation.get().back();
                    assertNotNull(form.getScene());
                    assertFalse(form.isSubmitting());
                    assertEquals("Ada", form.snapshot().getValue("name"));
                    assertTrue(((MaterialTextField) form.getItems().getFirst().getControl()).isError());
                    return null;
                });
            } finally {
                onFx(() -> { stage.get().close(); navigation.get().close(); return null; });
            }
        }
    }

    @Test void keepsRunningAfterWindowClosesAndDoesNotApplyErrorsToChangedFields() throws Exception {
        try (var fixture = fixture()) {
            ControlledTask task = new ControlledTask(FormSubmitResult.invalid(FormValidationResult.fieldError("name", "old.error")));
            AtomicReference<Stage> stage = new AtomicReference<>();
            Form form = onFx(() -> form(fixture));
            var done = onFx(() -> {
                Stage window = new Stage();
                window.setScene(new Scene(form));
                window.show();
                stage.set(window);
                form.setAsyncSubmitHandler(values -> task);
                var completed = completion(form);
                assertTrue(form.submit());
                form.getItems().setAll(named(new TextFormItem(), "name"));
                window.close();
                return completed;
            });
            assertTrue(task.started.await(5, TimeUnit.SECONDS));
            assertFalse(task.isCancelled());
            task.release.countDown();
            assertEquals(FormSubmitResult.Status.INVALID, done.get(5, TimeUnit.SECONDS).getStatus());
            onFx(() -> {
                assertFalse(stage.get().isShowing());
                assertFalse(form.isSubmitting());
                assertFalse(((MaterialTextField) form.getItems().getFirst().getControl()).isError());
                return null;
            });
        }
    }

    @Test void executorShutdownCancelsMultipleFormsAndClearsTracking() throws Exception {
        try (var fixture = fixture()) {
            onFx(() -> {
                Form first = form(fixture), second = form(fixture);
                first.setAsyncSubmitHandler(values -> new ControlledTask(FormSubmitResult.success()));
                second.setAsyncSubmitHandler(values -> new ControlledTask(FormSubmitResult.success()));
                assertTrue(first.submit());
                assertTrue(second.submit());
                assertEquals(2, fixture.tasks().getTasks().size());
                fixture.tasks().close();
                assertEquals(FormSubmitResult.Status.CANCELLED, first.getLastResult().getStatus());
                assertEquals(FormSubmitResult.Status.CANCELLED, second.getLastResult().getStatus());
                assertFalse(first.isSubmitting());
                assertFalse(second.isSubmitting());
                assertTrue(fixture.tasks().getTasks().isEmpty());
                return null;
            });
        }
    }

    @Test void executorShutdownCanAllowAlreadySubmittedWorkToFinish() throws Exception {
        try (var fixture = fixture(false)) {
            ControlledTask task = new ControlledTask(FormSubmitResult.success());
            Form form = onFx(() -> {
                Form result = form(fixture);
                result.setAsyncSubmitHandler(values -> task);
                return result;
            });
            var done = onFx(() -> {
                var completed = completion(form);
                assertTrue(form.submit());
                fixture.tasks().close();
                assertTrue(form.isSubmitting());
                assertFalse(task.isCancelled());
                assertTrue(fixture.tasks().getTasks().isEmpty());
                return completed;
            });
            task.release.countDown();
            assertEquals(FormSubmitResult.Status.SUCCESS, done.get(5, TimeUnit.SECONDS).getStatus());
            onFx(() -> { assertFalse(form.isSubmitting()); return null; });
        }
    }

    private static Form form(Fixture fixture) {
        Form form = new Form();
        form.setTasks(fixture.tasks());
        form.getItems().add(named(new TextFormItem(), "name"));
        return form;
    }

    private static FormSubmitResult submitAndWait(Form form) throws Exception {
        return onFx(() -> {
            var done = completion(form);
            assertTrue(form.submit());
            return done;
        }).get(5, TimeUnit.SECONDS);
    }

    private static Task<FormSubmitResult> immediate(FormSubmitResult result) {
        return new Task<>() {
            @Override protected FormSubmitResult call() { return result; }
        };
    }

    private static final class ControlledTask extends Task<FormSubmitResult> {
        final CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1), exited = new CountDownLatch(1);
        private final FormSubmitResult result;
        private final boolean ignoreInterrupt;
        ControlledTask(FormSubmitResult result) { this(result, false); }
        ControlledTask(FormSubmitResult result, boolean ignoreInterrupt) { this.result = result; this.ignoreInterrupt = ignoreInterrupt; }
        @Override protected FormSubmitResult call() throws Exception {
            assertFalse(Platform.isFxApplicationThread());
            started.countDown();
            try {
                for (;;) {
                    try {
                        if (!release.await(10, TimeUnit.SECONDS)) throw new TimeoutException("Test did not release task");
                        return result;
                    } catch (InterruptedException interrupted) {
                        if (!ignoreInterrupt) throw interrupted;
                    }
                }
            } finally { exited.countDown(); }
        }
    }
}
