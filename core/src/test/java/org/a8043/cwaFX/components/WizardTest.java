package org.a8043.cwaFX.components;

import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.util.Callback;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class WizardTest {
    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
            assertTrue(started.await(10, TimeUnit.SECONDS));
        } catch (IllegalStateException ignored) {
        }
        onFx(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
    }

    @Test
    void usesMaterialButtonsAndAllowsTheApplicationToControlForwardNavigation() throws Exception {
        onFx(() -> {
            Node initialPage = new Region();
            Wizard wizard = new Wizard(initialPage);
            assertSame(initialPage, wizard.getCurrentPage());
            assertFalse(wizard.isBusy());
            assertFalse(busyPane(wizard).isBusy());
            assertEquals(MaterialButton.Variant.TEXT, previous(wizard).getVariant());
            assertEquals(MaterialButton.Variant.FILLED, next(wizard).getVariant());
            assertEquals("Previous", previous(wizard).getText());
            assertEquals("Next", next(wizard).getText());
            assertTrue(previous(wizard).isDisabled());
            assertTrue(next(wizard).isDisabled());

            wizard.previousTextProperty().bind(new SimpleStringProperty("上一步"));
            wizard.nextTextProperty().set("下一步");
            assertEquals("上一步", previous(wizard).getText());
            assertEquals("下一步", next(wizard).getText());

            SimpleBooleanProperty allowed = new SimpleBooleanProperty(false);
            wizard.nextAllowedProperty().bind(allowed);
            wizard.setNextPageProvider(page -> CompletableFuture.completedFuture(new Region()));
            assertTrue(next(wizard).isDisabled());
            allowed.set(true);
            assertFalse(next(wizard).isDisabled());
            wizard.setNextPageProvider(null);
            assertTrue(next(wizard).isDisabled());
            return null;
        });
    }

    @Test
    void keepsBusyDuringLoadingAndBothAnimationsAndRestoresTheOriginalPage() throws Exception {
        CompletableFuture<Node> pending = new CompletableFuture<>();
        CompletableFuture<TransitionState> forward = new CompletableFuture<>();
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<Node> requestedFrom = new AtomicReference<>();
        TextField initial = onFx(() -> new TextField("saved input"));
        Wizard wizard = onFx(() -> new Wizard(initial));
        Stage stage = onFx(() -> show(new StackPane(wizard)));
        try {
            CompletableFuture<Void> forwardIdle = onFx(() -> {
                CompletableFuture<Void> idle = nextIdle(wizard);
                wizard.currentPageProperty().addListener((observable, oldPage, page) ->
                    forward.complete(transitionState(wizard, page)));
                wizard.setNextPageProvider(page -> {
                    requestedFrom.set(page);
                    return requests.incrementAndGet() == 1 ? pending : CompletableFuture.completedFuture(new Region());
                });
                next(wizard).fire();
                assertTrue(wizard.isBusy());
                assertTrue(busyPane(wizard).isBusy());
                assertTrue(initial.isDisabled());
                assertSame(initial, wizard.getCurrentPage());
                assertTrue(previous(wizard).isDisabled());
                assertTrue(next(wizard).isDisabled());
                next(wizard).fire();
                previous(wizard).fire();
                assertEquals(1, requests.get());
                assertSame(initial, requestedFrom.get());
                return idle;
            });
            Region second = onFx(() -> {
                Region page = new Region();
                page.opacityProperty().bind(new SimpleDoubleProperty(0.6));
                page.translateXProperty().bind(new SimpleDoubleProperty(3));
                return page;
            });
            pending.complete(second);
            TransitionState forwardState = forward.get(5, TimeUnit.SECONDS);
            assertTrue(forwardState.busy());
            assertTrue(forwardState.offset() > 0);
            forwardIdle.get(5, TimeUnit.SECONDS);

            CompletableFuture<Void> backIdle = onFx(() -> {
                assertSame(second, wizard.getCurrentPage());
                assertNull(initial.getParent());
                assertFalse(busyPane(wizard).isBusy());
                assertFalse(second.isDisabled());
                assertEquals(0.6, second.getOpacity());
                assertEquals(3, second.getTranslateX());
                assertFalse(previous(wizard).isDisabled());
                CompletableFuture<Void> idle = nextIdle(wizard);
                previous(wizard).fire();
                assertSame(initial, wizard.getCurrentPage());
                TransitionState backState = transitionState(wizard, initial);
                assertTrue(backState.busy());
                assertTrue(backState.offset() < 0);
                assertTrue(next(wizard).isDisabled());
                assertEquals("saved input", initial.getText());
                assertEquals(1, requests.get());
                return idle;
            });
            backIdle.get(5, TimeUnit.SECONDS);

            CompletableFuture<Void> recalculated = onFx(() -> {
                assertFalse(initial.isDisabled());
                assertTrue(previous(wizard).isDisabled());
                CompletableFuture<Void> idle = nextIdle(wizard);
                next(wizard).fire();
                return idle;
            });
            recalculated.get(5, TimeUnit.SECONDS);
            assertEquals(2, requests.get());
            assertSame(initial, requestedFrom.get());
            assertNotSame(second, onFx(wizard::getCurrentPage));
        } finally {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }

    @Test
    void keepsThePageAndHistoryWhenTheProviderDeclinesOrFails() throws Exception {
        Region initial = onFx(Region::new);
        Region second = onFx(Region::new);
        Wizard wizard = onFx(() -> new Wizard(initial));
        assertNull(attempt(wizard, second, page -> CompletableFuture.completedFuture(second)));

        IllegalStateException directFailure = new IllegalStateException("provider failed");
        assertSame(directFailure, attempt(wizard, second, page -> { throw directFailure; }));
        assertNull(attempt(wizard, second, page -> CompletableFuture.completedFuture(null)));
        assertInstanceOf(NullPointerException.class, attempt(wizard, second, page -> null));
        IllegalStateException asyncFailure = new IllegalStateException("stage failed");
        assertSame(asyncFailure, attempt(wizard, second,
            page -> CompletableFuture.failedFuture(new CompletionException(asyncFailure))));
        CompletableFuture<Node> cancelled = new CompletableFuture<>();
        cancelled.cancel(false);
        assertInstanceOf(CancellationException.class, attempt(wizard, second, page -> cancelled));
        Region occupiedPage = onFx(() -> {
            Region page = new Region();
            new StackPane(page);
            return page;
        });
        assertInstanceOf(IllegalArgumentException.class, attempt(wizard, second,
            page -> CompletableFuture.completedFuture(occupiedPage)));
        Rectangle clip = onFx(() -> {
            Rectangle rectangle = new Rectangle();
            new Region().setClip(rectangle);
            return rectangle;
        });
        assertInstanceOf(IllegalArgumentException.class, attempt(wizard, second,
            page -> CompletableFuture.completedFuture(clip)));
        assertInstanceOf(IllegalArgumentException.class, attempt(wizard, second,
            page -> CompletableFuture.completedFuture(wizard)));

        onFx(() -> {
            previous(wizard).fire();
            assertSame(initial, wizard.getCurrentPage());
            assertTrue(previous(wizard).isDisabled());
            assertFalse(wizard.isBusy());
            assertNull(wizard.getLastError());
            return null;
        });
    }

    @Test
    void settlesTheAnimationImmediatelyWhenDetachedFromTheScene() throws Exception {
        Wizard wizard = onFx(() -> new Wizard(new Region()));
        StackPane root = onFx(() -> new StackPane(wizard));
        Stage stage = onFx(() -> show(root));
        try {
            Region second = onFx(Region::new);
            CompletableFuture<Void> idle = onFx(() -> {
                wizard.currentPageProperty().addListener((observable, oldPage, page) -> root.getChildren().clear());
                wizard.setNextPageProvider(page -> CompletableFuture.completedFuture(second));
                CompletableFuture<Void> finished = nextIdle(wizard);
                next(wizard).fire();
                return finished;
            });
            idle.get(5, TimeUnit.SECONDS);
            onFx(() -> {
                assertNull(wizard.getScene());
                assertSame(second, wizard.getCurrentPage());
                assertFalse(busyPane(wizard).isBusy());
                assertEquals(0, second.getParent().getTranslateX());
                assertEquals(1, second.getParent().getOpacity());
                assertFalse(previous(wizard).isDisabled());
                assertFalse(next(wizard).isDisabled());
                return null;
            });
        } finally {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }

    private static Throwable attempt(Wizard wizard, Node expectedPage,
                                     Callback<Node, CompletionStage<? extends Node>> provider) throws Exception {
        onFx(() -> {
            wizard.setNextPageProvider(provider);
            next(wizard).fire();
            return null;
        });
        return onFx(() -> {
            assertSame(expectedPage, wizard.getCurrentPage());
            assertNotNull(expectedPage.getParent());
            assertFalse(wizard.isBusy());
            assertFalse(busyPane(wizard).isBusy());
            assertFalse(previous(wizard).isDisabled());
            assertFalse(next(wizard).isDisabled());
            return wizard.getLastError();
        });
    }

    private static TransitionState transitionState(Wizard wizard, Node page) {
        return new TransitionState(busyPane(wizard).isBusy(), page.getParent().getTranslateX());
    }

    private record TransitionState(boolean busy, double offset) {
    }

    private static CompletableFuture<Void> nextIdle(Wizard wizard) {
        CompletableFuture<Void> idle = new CompletableFuture<>();
        wizard.busyProperty().addListener((observable, wasBusy, busy) -> {
            if (!busy) idle.complete(null);
        });
        return idle;
    }

    private static Stage show(StackPane root) {
        Stage stage = new Stage();
        stage.setScene(new Scene(root, 360, 200));
        stage.show();
        return stage;
    }

    private static BusyPane busyPane(Wizard wizard) {
        return (BusyPane) wizard.lookup(".busy-pane");
    }

    private static MaterialButton previous(Wizard wizard) {
        return (MaterialButton) wizard.lookup(".wizard-previous");
    }

    private static MaterialButton next(Wizard wizard) {
        return (MaterialButton) wizard.lookup(".wizard-next");
    }

    private static <T> T onFx(Callable<T> callable) throws Exception {
        FutureTask<T> task = new FutureTask<>(callable);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
