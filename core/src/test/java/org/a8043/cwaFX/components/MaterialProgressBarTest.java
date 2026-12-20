package org.a8043.cwaFX.components;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXMLLoader;
import javafx.geometry.NodeOrientation;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.a8043.cwaFX.tasks.TasksView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class MaterialProgressBarTest {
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
    void inheritsProgressBarApiAndSupportsBindingsAndFxml() throws Exception {
        onFx(() -> {
            MaterialProgressBar bar = new MaterialProgressBar();
            assertInstanceOf(ProgressBar.class, bar);
            assertEquals(-1, bar.getProgress());
            assertTrue(bar.isIndeterminate());
            assertFalse(bar.isFocusTraversable());
            assertEquals(AccessibleRole.PROGRESS_INDICATOR, bar.getAccessibleRole());
            assertTrue(bar.getStyleClass().containsAll(List.of("progress-bar", "material-progress-bar")));
            assertTrue(bar.isAnimated());
            assertEquals(Duration.millis(200), bar.getAnimationDuration());
            SimpleDoubleProperty progress = new SimpleDoubleProperty(0.25);
            bar.progressProperty().bind(progress);
            progress.set(0.65);
            assertEquals(0.65, bar.getProgress());
            assertEquals(0.65, bar.queryAccessibleAttribute(AccessibleAttribute.VALUE));
            assertEquals(false, bar.queryAccessibleAttribute(AccessibleAttribute.INDETERMINATE));
            progress.set(-0.3);
            assertTrue(bar.isIndeterminate());
            assertTrue(bar.getPseudoClassStates().stream().anyMatch(p -> p.getPseudoClassName().equals("indeterminate")));
            Tooltip tooltip = new Tooltip("Downloading");
            bar.setTooltip(tooltip);
            assertSame(tooltip, bar.getTooltip());
            SimpleBooleanProperty animated = new SimpleBooleanProperty(false);
            bar.animatedProperty().bind(animated);
            assertFalse(bar.isAnimated());
            animated.set(true);
            assertTrue(bar.isAnimated());
            MaterialProgressBar loaded = new FXMLLoader().load(new ByteArrayInputStream("""
                <?import org.a8043.cwaFX.components.MaterialProgressBar?>
                <?import javafx.util.Duration?>
                <MaterialProgressBar xmlns:fx="http://javafx.com/fxml/1" progress="0.4" animated="false">
                    <animationDuration><Duration fx:value="350ms"/></animationDuration>
                </MaterialProgressBar>
                """.getBytes(StandardCharsets.UTF_8)));
            assertEquals(0.4, loaded.getProgress());
            assertFalse(loaded.isAnimated());
            assertEquals(Duration.millis(350), loaded.getAnimationDuration());
            return null;
        });
    }

    @Test
    void stylesWithoutAnApplicationThemeAndHandlesCssAndInvalidDurations() throws Exception {
        onFx(() -> {
            MaterialProgressBar bar = new MaterialProgressBar(0.25);
            Pane root = new Pane(bar);
            new Scene(root);
            root.applyCss();
            assertInstanceOf(MaterialProgressBarSkin.class, bar.getSkin());
            assertEquals(200, bar.prefWidth(-1));
            assertEquals(4, bar.prefHeight(-1));
            assertEquals(Double.MAX_VALUE, bar.maxWidth(-1));
            bar.setStyle("-fx-progress-animated: false; -fx-progress-animation-duration: 320ms; -fx-accent: #112233;");
            root.applyCss();
            root.layout();
            assertFalse(bar.isAnimated());
            assertEquals(Duration.millis(320), bar.getAnimationDuration());
            assertEquals(Color.web("#112233"), region(bar, ".determinate-bar").getBackground().getFills().getFirst().getFill());
            assertEquals(50, region(bar, ".determinate-bar").getWidth(), 1e-8);
            for (Duration duration : new Duration[]{null, Duration.UNKNOWN, Duration.INDEFINITE, Duration.millis(-1)}) {
                bar.setAnimationDuration(duration);
                assertEquals(200, bar.effectiveAnimationMillis());
            }
            bar.setAnimationDuration(Duration.ZERO);
            assertEquals(0, bar.effectiveAnimationMillis());
            bar.setManaged(false);
            for (double progress : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0, 2}) {
                bar.setProgress(progress);
                bar.resize(200, 4);
                bar.layout();
                assertEquals(progress, bar.getProgress());
                assertTrue(Double.isFinite(region(bar, ".determinate-bar").getWidth()));
            }
            bar.resize(0, 0);
            bar.layout();
            assertEquals(0, region(bar, ".track").getWidth());
            assertEquals(0, region(bar, ".determinate-bar").getWidth());
            return null;
        });
    }

    @Test
    void usesThemeColorsAndMirrorsTheDeterminateBarForRtl() throws Exception {
        onFx(() -> {
            MaterialProgressBar bar = new MaterialProgressBar(0.25);
            bar.setManaged(false);
            Pane root = new Pane(bar);
            Scene scene = new Scene(root, 240, 40);
            for (String theme : List.of("light", "dark")) {
                scene.getStylesheets().setAll(getClass().getResource("/defaultStyles/" + theme + ".css").toExternalForm());
                root.applyCss();
                bar.resizeRelocate(10, 10, 200, 4);
                bar.layout();
                Color trackColor = Color.web(theme.equals("light") ? "#e0e3e7" : "#44474f");
                assertEquals(trackColor, region(bar, ".track").getBackground().getFills().getFirst().getFill());
                assertEquals(Color.web("#4a90d9"), region(bar, ".determinate-bar").getBackground().getFills().getFirst().getFill());
                assertEquals(trackColor, root.snapshot(null, null).getPixelReader().getColor(160, 12));
            }
            Region indicator = region(bar, ".determinate-bar");
            assertEquals(bar.localToScene(bar.getLayoutBounds()).getMinX(),
                indicator.localToScene(indicator.getLayoutBounds()).getMinX(), 1e-8);
            bar.setNodeOrientation(NodeOrientation.RIGHT_TO_LEFT);
            bar.layout();
            assertEquals(bar.localToScene(bar.getLayoutBounds()).getMaxX(),
                indicator.localToScene(indicator.getLayoutBounds()).getMaxX(), 1e-8);
            return null;
        });
    }

    @Test
    void stopsForHiddenAncestorsDetachedScenesAndDisposedSkins() throws Exception {
        onFx(() -> {
            MaterialProgressBar bar = new MaterialProgressBar();
            Pane holder = new Pane(bar);
            Stage stage = new Stage();
            stage.setX(-10000);
            stage.setScene(new Scene(holder, 240, 50));
            try {
                stage.show();
                MaterialProgressBarSkin skin = (MaterialProgressBarSkin) bar.getSkin();
                assertTrue(skin.isAnimationRunning());
                holder.setVisible(false);
                assertFalse(skin.isAnimationRunning());
                holder.setVisible(true);
                assertTrue(skin.isAnimationRunning());
                bar.setAnimated(false);
                assertFalse(skin.isAnimationRunning());
                bar.layout();
                assertTrue(region(bar, ".primary-bar").getWidth() > 0);
                bar.setAnimated(true);
                assertTrue(skin.isAnimationRunning());
                stage.hide();
                assertFalse(skin.isAnimationRunning());
                stage.show();
                assertTrue(skin.isAnimationRunning());
                holder.getChildren().clear();
                assertFalse(skin.isAnimationRunning());
                bar.setProgress(0.7);
                bar.layout();
                assertEquals(bar.getWidth() * 0.7, region(bar, ".determinate-bar").getWidth(), 1e-8);
                holder.getChildren().add(bar);
                bar.setProgress(-1);
                assertTrue(skin.isAnimationRunning());
                MaterialProgressBarSkin replacement = new MaterialProgressBarSkin(bar);
                bar.setSkin(replacement);
                assertFalse(skin.isAnimationRunning());
                assertTrue(replacement.isAnimationRunning());
                replacement.dispose();
                replacement.dispose();
                bar.setProgress(0.9);
                assertFalse(replacement.isAnimationRunning());
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test
    void animatesBurstsAndModeChangesInAnActualShowingWindow() throws Exception {
        Stage stage = onFx(() -> {
            MaterialProgressBar bar = new MaterialProgressBar(0);
            bar.setAnimationDuration(Duration.millis(300));
            Stage window = new Stage();
            window.setX(-10000);
            window.setScene(new Scene(new VBox(bar), 200, 40));
            window.show();
            for (int update = 0; update <= 1000; update++) bar.setProgress(update / 1000.0);
            assertEquals(1, bar.getProgress());
            assertEquals(0, region(bar, ".determinate-bar").getWidth());
            return window;
        });
        try {
            AtomicBoolean sawInterpolation = new AtomicBoolean();
            awaitFx(() -> {
                MaterialProgressBar bar = (MaterialProgressBar) ((VBox) stage.getScene().getRoot()).getChildren().getFirst();
                bar.layout();
                double width = region(bar, ".determinate-bar").getWidth();
                if (width > 0 && width < bar.getWidth()) sawInterpolation.set(true);
                return width == bar.getWidth() && !((MaterialProgressBarSkin) bar.getSkin()).isAnimationRunning();
            });
            assertTrue(sawInterpolation.get());
            onFx(() -> {
                ((MaterialProgressBar) ((VBox) stage.getScene().getRoot()).getChildren().getFirst()).setProgress(-1);
                return null;
            });
            awaitFx(() -> region(stage.getScene().getRoot(), ".primary-bar").getOpacity() == 1);
            onFx(() -> {
                ((MaterialProgressBar) ((VBox) stage.getScene().getRoot()).getChildren().getFirst()).setProgress(0.6);
                return null;
            });
            AtomicBoolean sawCrossfade = new AtomicBoolean();
            awaitFx(() -> {
                MaterialProgressBar bar = (MaterialProgressBar) ((VBox) stage.getScene().getRoot()).getChildren().getFirst();
                bar.layout();
                double opacity = region(bar, ".determinate-bar").getOpacity();
                if (opacity > 0 && opacity < 1) sawCrossfade.set(true);
                return !((MaterialProgressBarSkin) bar.getSkin()).isAnimationRunning();
            });
            assertTrue(sawCrossfade.get());
            onFx(() -> {
                MaterialProgressBar bar = (MaterialProgressBar) ((VBox) stage.getScene().getRoot()).getChildren().getFirst();
                assertEquals(bar.getWidth() * 0.6, region(bar, ".determinate-bar").getWidth(), 1e-8);
                assertFalse(region(bar, ".primary-bar").isVisible());
                return null;
            });
        } finally {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }

    @Test
    void tasksViewBindsTheMaterialBarAndStillCancelsTasks() throws Exception {
        onFx(() -> {
            class Download extends Task<Void> {
                @Override
                protected Void call() {
                    return null;
                }

                void report(double progress) {
                    updateProgress(progress, 1);
                }
            }
            Download task = new Download();
            TasksView view = new TasksView(FXCollections.<Task<?>>observableArrayList(task));
            Pane root = new Pane(view);
            new Scene(root, 400, 180);
            root.applyCss();
            view.resize(400, 180);
            view.layout();
            MaterialProgressBar bar = (MaterialProgressBar) view.lookup(".material-progress-bar");
            assertNotNull(bar);
            assertTrue(bar.progressProperty().isBound());
            assertTrue(bar.isIndeterminate());
            task.report(0.45);
            assertEquals(0.45, bar.getProgress());
            MaterialButton cancel = (MaterialButton) view.lookup(".cancel-task-button");
            cancel.fire();
            assertTrue(task.isCancelled());
            return null;
        });
    }

    private static Region region(Node root, String selector) {
        return (Region) root.lookup(selector);
    }

    private static void awaitFx(BooleanSupplier condition) throws Exception {
        CompletableFuture<Void> completed = new CompletableFuture<>();
        onFx(() -> {
            new AnimationTimer() {
                private long start;

                @Override
                public void handle(long now) {
                    if (start == 0) start = now;
                    try {
                        if (condition.getAsBoolean()) {
                            stop();
                            completed.complete(null);
                        } else if (now - start > TimeUnit.SECONDS.toNanos(7)) {
                            throw new AssertionError("Animation did not converge within 7 seconds");
                        }
                    } catch (Throwable failure) {
                        stop();
                        completed.completeExceptionally(failure);
                    }
                }
            }.start();
            return null;
        });
        completed.get(10, TimeUnit.SECONDS);
    }

    private static <T> T onFx(Callable<T> callable) throws Exception {
        if (Platform.isFxApplicationThread()) return callable.call();
        FutureTask<T> task = new FutureTask<>(callable);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
