package org.a8043.cwaFX.components;

import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.css.PseudoClass;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class BusyPaneTest {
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
    void supportsDefaultsBindingsContentReplacementAndFxml() throws Exception {
        onFx(() -> {
            BusyPane pane = new BusyPane();
            assertFalse(pane.isBusy());
            assertNull(pane.getContent());
            assertSame(pane, pane.busyProperty().getBean());
            assertSame(pane, pane.contentProperty().getBean());
            assertTrue(pane.getStyleClass().contains("busy-pane"));
            assertFalse(overlay(pane).isVisible());
            assertFalse(bar(pane).isVisible());
            assertTrue(bar(pane).isIndeterminate());
            assertFalse(overlay(pane).isManaged());
            assertFalse(bar(pane).isManaged());
            assertFalse(overlay(pane).isMouseTransparent());
            assertTrue(bar(pane).isMouseTransparent());

            SimpleBooleanProperty busy = new SimpleBooleanProperty(false);
            pane.busyProperty().bind(busy);
            SimpleObjectProperty<Node> content = new SimpleObjectProperty<>();
            pane.contentProperty().bind(content);
            Region first = new Region();
            content.set(first);
            assertSame(first, pane.getContent());
            assertNotNull(first.getParent());
            busy.set(true);
            assertTrue(pane.isBusy());
            assertTrue(overlay(pane).isVisible());
            assertTrue(bar(pane).isVisible());
            assertTrue(pane.getPseudoClassStates().contains(PseudoClass.getPseudoClass("busy")));
            assertTrue(first.isDisabled());
            assertFalse(first.isDisable());

            Region replacement = new Region();
            content.set(replacement);
            assertNull(first.getParent());
            assertFalse(first.isDisabled());
            assertSame(replacement, pane.getContent());
            assertTrue(replacement.isDisabled());
            busy.set(false);
            assertFalse(replacement.isDisabled());
            assertFalse(pane.getPseudoClassStates().contains(PseudoClass.getPseudoClass("busy")));
            content.set(null);
            assertNull(replacement.getParent());
            assertNull(pane.getContent());

            BusyPane loaded = new FXMLLoader().load(new ByteArrayInputStream("""
                <?import org.a8043.cwaFX.components.BusyPane?>
                <?import javafx.scene.layout.VBox?>
                <?import javafx.scene.control.Button?>
                <BusyPane xmlns:fx="http://javafx.com/fxml/1" busy="true">
                    <VBox><Button text="Content"/></VBox>
                </BusyPane>
                """.getBytes(StandardCharsets.UTF_8)));
            assertTrue(loaded.isBusy());
            assertInstanceOf(VBox.class, loaded.getContent());
            assertTrue(loaded.getContent().isDisabled());
            loaded.setContent(null);
            assertNull(loaded.getContent());
            return null;
        });
    }

    @Test
    void keepsContentLayoutAndSizeStableAndCoversTheWholePane() throws Exception {
        onFx(() -> {
            Region content = new Region();
            content.setMinSize(20, 10);
            content.setPrefSize(120, 80);
            content.setBackground(Background.fill(Color.BLACK));
            BusyPane pane = new BusyPane(content);
            pane.setPadding(new Insets(10, 20, 30, 40));
            pane.setManaged(false);
            new Scene(new Pane(pane));
            pane.applyCss();
            assertEquals(80, pane.minWidth(-1));
            assertEquals(50, pane.minHeight(-1));
            assertEquals(180, pane.prefWidth(-1));
            assertEquals(120, pane.prefHeight(-1));
            pane.resize(300, 200);
            pane.layout();
            Bounds originalBounds = content.localToScene(content.getLayoutBounds());
            assertEquals(40, originalBounds.getMinX());
            assertEquals(10, originalBounds.getMinY());
            assertEquals(240, originalBounds.getWidth());
            assertEquals(160, originalBounds.getHeight());
            pane.setBusy(true);
            pane.layout();
            assertEquals(originalBounds, content.localToScene(content.getLayoutBounds()));
            assertEquals(180, pane.prefWidth(-1));
            assertEquals(120, pane.prefHeight(-1));
            assertEquals(0, overlay(pane).getLayoutX());
            assertEquals(0, overlay(pane).getLayoutY());
            assertEquals(300, overlay(pane).getWidth());
            assertEquals(200, overlay(pane).getHeight());
            assertEquals(0, bar(pane).getLayoutX());
            assertEquals(0, bar(pane).getLayoutY());
            assertEquals(300, bar(pane).getWidth());
            assertEquals(4, bar(pane).getHeight());
            assertEquals(Color.color(1, 1, 1, 0.6), overlay(pane).getBackground().getFills().getFirst().getFill());
            Color pixel = pane.snapshot(null, null).getPixelReader().getColor(150, 100);
            assertEquals(0.6, pixel.getRed(), 0.01);
            assertEquals(0.6, pixel.getGreen(), 0.01);
            assertEquals(0.6, pixel.getBlue(), 0.01);

            pane.resize(150, 100);
            pane.layout();
            assertEquals(150, overlay(pane).getWidth());
            assertEquals(100, overlay(pane).getHeight());
            assertEquals(150, bar(pane).getWidth());
            pane.setBusy(false);
            pane.layout();
            assertFalse(overlay(pane).isVisible());
            assertFalse(bar(pane).isVisible());
            pane.resize(0, 0);
            pane.layout();
            assertEquals(0, overlay(pane).getWidth());
            assertEquals(0, bar(pane).getHeight());

            pane.setPadding(Insets.EMPTY);
            pane.setContent(null);
            assertEquals(0, pane.prefWidth(-1));
            assertEquals(0, pane.prefHeight(-1));
            return null;
        });
    }

    @Test
    void respectsContentConstraintsAndBiasAndSupportsCssOverrides() throws Exception {
        onFx(() -> {
            Region content = new Region();
            content.setMaxSize(80, 40);
            BusyPane pane = new BusyPane(content);
            pane.setManaged(false);
            Scene scene = new Scene(new Pane(pane));
            pane.applyCss();
            pane.resize(200, 100);
            pane.layout();
            Bounds bounds = content.localToScene(content.getLayoutBounds());
            assertEquals(60, bounds.getMinX());
            assertEquals(30, bounds.getMinY());
            assertEquals(80, bounds.getWidth());
            assertEquals(40, bounds.getHeight());
            Rectangle shape = new Rectangle(30, 20);
            pane.setContent(shape);
            pane.layout();
            assertEquals(85, shape.localToScene(shape.getLayoutBounds()).getMinX());
            assertEquals(40, shape.localToScene(shape.getLayoutBounds()).getMinY());

            Region biased = new Region() {
                @Override
                public Orientation getContentBias() {
                    return Orientation.HORIZONTAL;
                }

                @Override
                protected double computePrefHeight(double width) {
                    return width < 0 ? 10 : width / 2;
                }
            };
            pane.setContent(biased);
            pane.setPadding(new Insets(10));
            assertEquals(Orientation.HORIZONTAL, pane.getContentBias());
            assertEquals(110, pane.prefHeight(200));
            scene.getStylesheets().add("data:text/css,.busy-pane:busy%20%3E%20.busy-pane-overlay%20%7B"
                                       + "%20-fx-background-color:%20rgba(255,255,255,0.8);%20%7D");
            pane.setBusy(true);
            pane.applyCss();
            assertEquals(Color.color(1, 1, 1, 0.8), overlay(pane).getBackground().getFills().getFirst().getFill());
            return null;
        });
    }

    @Test
    void blocksInputAndFocusWhilePreservingDisableBindingsAndOutsideInteraction() throws Exception {
        onFx(() -> {
            Button content = new Button("Inside");
            SimpleBooleanProperty disabled = new SimpleBooleanProperty(false);
            content.disableProperty().bind(disabled);
            BusyPane pane = new BusyPane(content);
            Button outside = new Button("Outside");
            VBox root = new VBox(pane, outside);
            Scene scene = new Scene(root, 300, 200);
            root.applyCss();
            root.layout();
            AtomicInteger input = new AtomicInteger();
            content.addEventHandler(InputEvent.ANY, _ -> input.incrementAndGet());
            outside.addEventHandler(InputEvent.ANY, _ -> input.incrementAndGet());
            content.requestFocus();
            assertSame(content, scene.getFocusOwner());
            content.fireEvent(key(KeyCode.A));
            assertEquals(1, input.get());
            pane.setBusy(true);
            assertTrue(content.isDisabled());
            assertTrue(content.disableProperty().isBound());
            assertFalse(content.isDisable());
            content.fireEvent(key(KeyCode.A));
            content.fireEvent(mouse());
            assertEquals(1, input.get());
            outside.requestFocus();
            assertSame(outside, scene.getFocusOwner());
            content.requestFocus();
            assertSame(outside, scene.getFocusOwner());
            outside.fireEvent(key(KeyCode.A));
            assertEquals(2, input.get());
            disabled.set(true);
            pane.setBusy(false);
            assertTrue(content.isDisable());
            assertTrue(content.isDisabled());
            assertTrue(content.disableProperty().isBound());
            disabled.set(false);
            content.requestFocus();
            assertSame(content, scene.getFocusOwner());
            content.fireEvent(key(KeyCode.A));
            content.fireEvent(mouse());
            assertEquals(4, input.get());
            return null;
        });
    }

    @Test
    void stopsProgressAnimationWhenIdleHiddenDetachedOrClosed() throws Exception {
        onFx(() -> {
            BusyPane pane = new BusyPane(new Region());
            StackPane root = new StackPane(pane);
            Stage stage = new Stage();
            stage.setX(-10000);
            stage.setScene(new Scene(root, 300, 200));
            try {
                stage.show();
                MaterialProgressBarSkin skin = (MaterialProgressBarSkin) bar(pane).getSkin();
                assertNotNull(skin);
                assertFalse(skin.isAnimationRunning());
                pane.setBusy(true);
                assertTrue(skin.isAnimationRunning());
                pane.setBusy(false);
                assertFalse(skin.isAnimationRunning());
                pane.setBusy(true);
                root.setVisible(false);
                assertFalse(skin.isAnimationRunning());
                root.setVisible(true);
                assertTrue(skin.isAnimationRunning());
                root.getChildren().clear();
                assertFalse(skin.isAnimationRunning());
                root.getChildren().add(pane);
                assertTrue(skin.isAnimationRunning());
                stage.hide();
                assertFalse(skin.isAnimationRunning());
                stage.show();
                assertTrue(skin.isAnimationRunning());
                stage.close();
                assertFalse(skin.isAnimationRunning());
            } finally {
                stage.close();
            }
            return null;
        });
    }

    private static Region overlay(BusyPane pane) {
        return (Region) pane.lookup(".busy-pane-overlay");
    }

    private static MaterialProgressBar bar(BusyPane pane) {
        return (MaterialProgressBar) pane.lookup(".busy-pane-progress-bar");
    }

    private static KeyEvent key(KeyCode code) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
    }

    private static MouseEvent mouse() {
        return new MouseEvent(MouseEvent.MOUSE_PRESSED, 5, 5, 5, 5, MouseButton.PRIMARY, 1,
            false, false, false, false, true, false, false, false, false, true, null);
    }

    private static <T> T onFx(Callable<T> callable) throws Exception {
        if (Platform.isFxApplicationThread()) return callable.call();
        FutureTask<T> task = new FutureTask<>(callable);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
