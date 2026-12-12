package org.a8043.cwaFX.components;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.event.EventType;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.*;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.*;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class MaterialButtonTest {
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
    void exposesButtonCompatibleDefaultsBindingsAndActions() throws Exception {
        onFx(() -> {
            MaterialButton button = new MaterialButton();
            assertEquals("", button.getText());
            assertNull(button.getGraphic());
            assertEquals(Pos.CENTER, button.getAlignment());
            assertEquals(AccessibleRole.BUTTON, button.getAccessibleRole());
            assertTrue(button.isFocusTraversable());
            assertTrue(button.isMnemonicParsing());
            assertTrue(button.getStyleClass().containsAll(List.of("button", "material-button")));
            assertFalse(button.isArmed());
            assertFalse(button.isLoading());
            assertFalse(button.isDefaultButton());
            assertFalse(button.isCancelButton());
            assertTrue(button.isRippleEnabled());
            assertEquals(Color.WHITE, button.getRippleColor());
            assertEquals(Duration.millis(300), button.getRippleDuration());
            AtomicInteger calls = new AtomicInteger();
            button.onActionProperty().bind(new SimpleObjectProperty<>(event -> {
                assertSame(button, event.getSource());
                calls.incrementAndGet();
            }));
            button.fire();
            button.executeAccessibleAction(AccessibleAction.FIRE);
            assertEquals(2, calls.get());
            button.arm();
            assertTrue(button.armedProperty().get());
            assertTrue(button.getPseudoClassStates().contains(PseudoClass.getPseudoClass("armed")));
            button.disarm();
            assertFalse(button.isArmed());
            SimpleBooleanProperty disabled = new SimpleBooleanProperty(false);
            button.disableProperty().bind(disabled);
            SimpleBooleanProperty loading = new SimpleBooleanProperty(true);
            button.loadingProperty().bind(loading);
            assertFalse(button.isDisabled());
            button.fire();
            button.executeAccessibleAction(AccessibleAction.FIRE);
            button.fireEvent(new ActionEvent());
            button.arm();
            assertFalse(button.isArmed());
            assertEquals(2, calls.get());
            loading.set(false);
            disabled.set(true);
            button.fire();
            assertEquals(2, calls.get());
            disabled.set(false);
            button.fire();
            assertEquals(3, calls.get());
            Tooltip tooltip = new Tooltip("Save");
            button.setTooltip(tooltip);
            assertSame(tooltip, button.getTooltip());
            button.setText("Save");
            assertEquals("Save", button.queryAccessibleAttribute(AccessibleAttribute.TEXT));
            button.setAccessibleText("Save document");
            assertEquals("Save document", button.queryAccessibleAttribute(AccessibleAttribute.TEXT));
            return null;
        });
    }

    @Test
    void matchesNativeButtonMeasurementsAndThemeStates() throws Exception {
        onFx(() -> {
            // Native buttons serve as visual and measurement references in this regression test.
            javafx.scene.control.Button reference = new javafx.scene.control.Button("Save document");
            MaterialButton button = new MaterialButton("Save document");
            VBox root = new VBox(reference, button);
            Scene scene = new Scene(root);
            for (String theme : List.of("light", "dark")) {
                scene.getStylesheets().setAll(getClass().getResource("/defaultStyles/" + theme + ".css").toExternalForm());
                for (String state : List.of("normal", "hover", "pressed", "focused", "disabled")) {
                    for (Node control : List.of(reference, button)) {
                        for (String pseudo : List.of("hover", "pressed", "focused")) {
                            control.pseudoClassStateChanged(PseudoClass.getPseudoClass(pseudo), state.equals(pseudo));
                        }
                        control.setDisable(state.equals("disabled"));
                    }
                    root.applyCss();
                    root.layout();
                    assertInstanceOf(MaterialButtonSkin.class, button.getSkin());
                    assertEquals(reference.getBackground(), button.getBackground(), theme + " " + state);
                    assertEquals(reference.getBorder(), button.getBorder());
                    assertEquals(reference.getPadding(), button.getPadding());
                    assertEquals(reference.getFont(), button.getFont());
                    assertEquals(reference.getTextFill(), button.getTextFill());
                    assertEquals(reference.getOpacity(), button.getOpacity());
                    assertEquals(reference.prefWidth(-1), button.prefWidth(-1), 0.01);
                    assertEquals(reference.prefHeight(-1), button.prefHeight(-1), 0.01);
                    assertEquals(reference.minWidth(-1), button.minWidth(-1), 0.01);
                    assertEquals(reference.maxWidth(-1), button.maxWidth(-1), 0.01);
                }
            }
            button.setDisable(false);
            for (ContentDisplay display : ContentDisplay.values()) {
                reference.setGraphic(new Label("Icon"));
                button.setGraphic(new Label("Icon"));
                reference.setContentDisplay(display);
                button.setContentDisplay(display);
                root.applyCss();
                root.layout();
                assertEquals(reference.prefWidth(-1), button.prefWidth(-1), 0.01, display.toString());
                assertEquals(reference.prefHeight(-1), button.prefHeight(-1), 0.01, display.toString());
            }
            return null;
        });
    }

    @Test
    void loadsFxmlAndAppliesBindableRippleCss() throws Exception {
        onFx(() -> {
            FXMLLoader loader = new FXMLLoader();
            FxmlController controller = new FxmlController();
            loader.setController(controller);
            MaterialButton button = loader.load(new ByteArrayInputStream("""
                <?import org.a8043.cwaFX.components.MaterialButton?>
                <?import javafx.scene.control.Label?>
                <MaterialButton text="Save" defaultButton="true" cancelButton="true" onAction="#save"
                    style="-fx-ripple-enabled: false; -fx-ripple-color: red; -fx-ripple-duration: 120ms;">
                    <graphic><Label text="Icon"/></graphic>
                </MaterialButton>
                """.getBytes(StandardCharsets.UTF_8)));
            Pane root = new Pane(button);
            new Scene(root);
            root.applyCss();
            assertTrue(button.isDefaultButton());
            assertTrue(button.isCancelButton());
            assertEquals("Icon", ((Label) button.getGraphic()).getText());
            assertFalse(button.isRippleEnabled());
            assertEquals(Color.RED, button.getRippleColor());
            assertEquals(Duration.millis(120), button.getRippleDuration());
            button.fire();
            assertEquals(1, controller.calls);
            SimpleObjectProperty<javafx.scene.paint.Paint> color = new SimpleObjectProperty<>(Color.BLUE);
            button.rippleColorProperty().bind(color);
            root.applyCss();
            assertEquals(Color.BLUE, button.getRippleColor());
            color.set(Color.GREEN);
            assertEquals(Color.GREEN, button.getRippleColor());
            return null;
        });
    }

    public static class FxmlController {
        int calls;

        public void save() {
            calls++;
        }
    }

    @Test
    void centersLoadingIndicatorAndKeepsBoundContentAndMeasurements() throws Exception {
        onFx(() -> {
            SimpleStringProperty text = new SimpleStringProperty("Save document");
            Label original = new Label("Icon");
            SimpleObjectProperty<Node> graphic = new SimpleObjectProperty<>(original);
            MaterialButton button = new MaterialButton();
            button.textProperty().bind(text);
            button.graphicProperty().bind(graphic);
            Pane root = new Pane(button);
            new Scene(root);
            root.applyCss();
            button.resize(button.prefWidth(-1), button.prefHeight(-1));
            button.layout();
            double width = button.prefWidth(-1);
            double height = button.prefHeight(-1);
            Group content = (Group) button.lookup(".button-content");
            MaterialSpinner spinner = (MaterialSpinner) button.lookup(".button-loading-indicator");
            assertFalse(spinner.isVisible());
            button.setLoading(true);
            button.layout();
            assertFalse(content.isVisible());
            assertTrue(original.isVisible());
            assertTrue(spinner.isVisible());
            assertEquals(width, button.prefWidth(-1), 0.01);
            assertEquals(height, button.prefHeight(-1), 0.01);
            assertEquals(button.getWidth() / 2, spinner.getLayoutX() + spinner.getWidth() / 2, 0.01);
            assertEquals(button.getHeight() / 2, spinner.getLayoutY() + spinner.getHeight() / 2, 0.01);
            assertEquals(button.getTextFill(), spinner.getColor());
            Label replacement = new Label("New icon");
            graphic.set(replacement);
            text.set("Saved");
            root.applyCss();
            button.layout();
            assertFalse(content.isVisible());
            assertSame(replacement, button.getGraphic());
            button.setLoading(false);
            button.layout();
            assertTrue(content.isVisible());
            assertFalse(spinner.isVisible());
            assertEquals("Saved", button.getText());
            assertSame(content, replacement.getParent());
            text.set(null);
            graphic.set(null);
            button.layout();
            assertTrue(Double.isFinite(button.prefWidth(-1)));
            return null;
        });
    }

    @Test
    void handlesMouseArmingWithoutReplacingUserHandlers() throws Exception {
        onFx(() -> {
            MaterialButton button = laidOutButton();
            AtomicInteger actions = new AtomicInteger();
            AtomicInteger presses = new AtomicInteger();
            button.setOnAction(event -> actions.incrementAndGet());
            button.setOnMousePressed(event -> presses.incrementAndGet());
            mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
            assertTrue(button.isArmed());
            mouse(button, MouseEvent.MOUSE_EXITED, MouseButton.PRIMARY, -1, 10);
            assertFalse(button.isArmed());
            mouse(button, MouseEvent.MOUSE_ENTERED, MouseButton.PRIMARY, 10, 10);
            assertTrue(button.isArmed());
            mouse(button, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 10, 10);
            assertFalse(button.isArmed());
            assertEquals(1, actions.get());
            assertEquals(1, presses.get());
            mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
            mouse(button, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, -10, 10);
            mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.SECONDARY, 10, 10);
            mouse(button, MouseEvent.MOUSE_RELEASED, MouseButton.SECONDARY, 10, 10);
            assertEquals(1, actions.get());
            mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
            button.setLoading(true);
            button.setLoading(false);
            mouse(button, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 10, 10);
            assertEquals(1, actions.get());
            button.getParent().setDisable(true);
            button.fire();
            assertEquals(1, actions.get());
            return null;
        });
    }

    @Test
    void firesOnceForKeyboardReleaseAndCancelsInterruptedPresses() throws Exception {
        onFx(() -> {
            MaterialButton button = laidOutButton();
            AtomicInteger actions = new AtomicInteger();
            button.setOnAction(event -> actions.incrementAndGet());
            key(button, KeyEvent.KEY_PRESSED, KeyCode.SPACE);
            key(button, KeyEvent.KEY_PRESSED, KeyCode.SPACE);
            assertTrue(button.isArmed());
            assertEquals(0, actions.get());
            key(button, KeyEvent.KEY_RELEASED, KeyCode.SPACE);
            key(button, KeyEvent.KEY_RELEASED, KeyCode.SPACE);
            assertEquals(1, actions.get());
            key(button, KeyEvent.KEY_PRESSED, KeyCode.SPACE);
            button.setDisable(true);
            button.setDisable(false);
            key(button, KeyEvent.KEY_RELEASED, KeyCode.SPACE);
            assertEquals(1, actions.get());
            key(button, KeyEvent.KEY_PRESSED, KeyCode.ENTER);
            key(button, KeyEvent.KEY_RELEASED, KeyCode.ENTER);
            boolean mac = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("mac");
            assertEquals(mac ? 1 : 2, actions.get());
            return null;
        });
    }

    @Test
    void honorsSceneAcceleratorsMnemonicsAndTheirCleanup() throws Exception {
        onFx(() -> {
            MaterialButton button = new MaterialButton("_Save");
            TextField field = new TextField();
            VBox root = new VBox(field, button);
            Scene scene = new Scene(root);
            Stage stage = new Stage();
            stage.setScene(scene);
            try {
                stage.show();
                root.applyCss();
                root.layout();
                AtomicInteger actions = new AtomicInteger();
                button.setOnAction(event -> actions.incrementAndGet());
                button.setDefaultButton(true);
                button.setCancelButton(true);
                KeyCombination enter = new KeyCodeCombination(KeyCode.ENTER);
                KeyCombination escape = new KeyCodeCombination(KeyCode.ESCAPE);
                key(field, KeyEvent.KEY_PRESSED, KeyCode.ENTER);
                assertEquals(1, actions.get());
                key(field, KeyEvent.KEY_PRESSED, KeyCode.ESCAPE);
                assertEquals(2, actions.get());
                field.addEventFilter(KeyEvent.KEY_PRESSED, event -> event.consume());
                key(field, KeyEvent.KEY_PRESSED, KeyCode.ENTER);
                assertEquals(2, actions.get());
                boolean mac = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("mac");
                if (!mac) {
                    Mnemonic mnemonic = scene.getMnemonics().values().stream().flatMap(List::stream)
                        .filter(value -> value.getNode() == button).findFirst().orElseThrow();
                    mnemonic.fire();
                    assertEquals(3, actions.get());
                    button.setLoading(true);
                    mnemonic.fire();
                    scene.getAccelerators().get(enter).run();
                    assertEquals(3, actions.get());
                    button.setLoading(false);
                }
                int before = actions.get();
                root.setVisible(false);
                scene.getAccelerators().get(enter).run();
                assertEquals(before, actions.get());
                root.setVisible(true);
                root.getChildren().remove(button);
                assertNull(scene.getAccelerators().get(enter));
                assertNull(scene.getAccelerators().get(escape));
                assertTrue(scene.getMnemonics().values().stream().flatMap(List::stream)
                    .noneMatch(mnemonic -> mnemonic.getNode() == button));
                Pane other = new Pane(button);
                Scene second = new Scene(other);
                other.applyCss();
                assertNotNull(second.getAccelerators().get(enter));
                Runnable replacement = () -> {
                };
                second.getAccelerators().put(enter, replacement);
                button.setSkin(null);
                assertSame(replacement, second.getAccelerators().get(enter));
                assertNull(second.getAccelerators().get(escape));
                assertTrue(second.getMnemonics().values().stream().flatMap(List::stream)
                    .noneMatch(mnemonic -> mnemonic.getNode() == button));
                return null;
            } finally {
                stage.close();
            }
        });
    }

    @Test
    void cleansRipplesOnLifecycleChangesAndKeepsCallerClip() throws Exception {
        onFx(() -> {
            MaterialButton button = new MaterialButton("Save");
            Pane root = new Pane(button);
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 300, 120));
            try {
                stage.show();
                root.applyCss();
                button.resize(160, 40);
                button.layout();
                Rectangle callerClip = new Rectangle(160, 40);
                button.setClip(callerClip);
                Pane layer = (Pane) button.lookup(".button-ripple-layer");
                button.setRippleDuration(Duration.seconds(10));
                button.setRippleColor(Color.RED);
                mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 12, 15);
                mouse(button, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 12, 15);
                mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 20, 10);
                assertEquals(2, layer.getChildren().size());
                Circle ripple = (Circle) layer.getChildren().getFirst();
                assertEquals(Color.RED, ripple.getFill());
                assertEquals(12, ripple.getCenterX(), 0.01);
                assertEquals(0.6, ripple.getOpacity(), 0.01);
                assertSame(callerClip, button.getClip());
                button.resize(180, 50);
                button.layout();
                Rectangle clip = (Rectangle) layer.getClip();
                assertEquals(180, clip.getWidth(), 0.01);
                assertEquals(50, clip.getHeight(), 0.01);
                assertEquals(10, clip.getArcWidth(), 0.01);
                root.setVisible(false);
                assertTrue(layer.getChildren().isEmpty());
                assertFalse(button.isArmed());
                root.setVisible(true);
                mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
                button.setLoading(true);
                assertTrue(layer.getChildren().isEmpty());
                MaterialSpinner spinner = (MaterialSpinner) button.lookup(".button-loading-indicator");
                assertTrue(spinnerRunning(spinner));
                root.setVisible(false);
                assertFalse(spinnerRunning(spinner));
                root.setVisible(true);
                assertTrue(spinnerRunning(spinner));
                button.setLoading(false);
                button.setRippleEnabled(false);
                mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
                assertTrue(layer.getChildren().isEmpty());
                button.setRippleEnabled(true);
                button.setRippleDuration(Duration.UNKNOWN);
                mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
                assertTrue(layer.getChildren().isEmpty());
                button.setRippleDuration(Duration.seconds(10));
                mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
                stage.hide();
                assertTrue(layer.getChildren().isEmpty());
                stage.show();
                mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
                button.setSkin(new MaterialButtonSkin(button));
                assertTrue(layer.getChildren().isEmpty());
                mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
                Pane replacement = (Pane) button.lookup(".button-ripple-layer");
                assertEquals(1, replacement.getChildren().size());
                button.setDisable(true);
                assertTrue(replacement.getChildren().isEmpty());
                return null;
            } finally {
                stage.close();
            }
        });
    }

    @Test
    void finishesRippleAndRemovesItsDrawingNode() throws Exception {
        CompletableFuture<Void> finished = new CompletableFuture<>();
        Stage stage = onFx(() -> {
            MaterialButton button = new MaterialButton("Save");
            Pane root = new Pane(button);
            Stage result = new Stage();
            result.setScene(new Scene(root, 250, 100));
            result.show();
            root.applyCss();
            button.resize(150, 40);
            button.layout();
            Pane layer = (Pane) button.lookup(".button-ripple-layer");
            mouse(button, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 10, 10);
            assertEquals(1, layer.getChildren().size());
            Circle ripple = (Circle) layer.getChildren().getFirst();
            PauseTransition check = new PauseTransition(Duration.millis(450));
            check.setOnFinished(event -> {
                try {
                    assertTrue(layer.getChildren().isEmpty());
                    assertEquals(Math.hypot(150, 40), ripple.getRadius(), 0.01);
                    assertEquals(0, ripple.getOpacity(), 0.01);
                    finished.complete(null);
                } catch (Throwable failure) {
                    finished.completeExceptionally(failure);
                }
            });
            check.play();
            return result;
        });
        try {
            finished.get(10, TimeUnit.SECONDS);
        } finally {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }

    private static boolean spinnerRunning(MaterialSpinner spinner) throws ReflectiveOperationException {
        var field = MaterialSpinner.class.getDeclaredField("running");
        field.setAccessible(true);
        return ((javafx.beans.property.BooleanProperty) field.get(spinner)).get();
    }

    private static MaterialButton laidOutButton() {
        MaterialButton button = new MaterialButton("Save");
        Pane root = new Pane(button);
        new Scene(root);
        root.applyCss();
        button.resize(150, 40);
        button.layout();
        return button;
    }

    private static void mouse(MaterialButton button, EventType<MouseEvent> type, MouseButton mouseButton,
                              double x, double y) {
        button.fireEvent(new MouseEvent(type, x, y, x, y, mouseButton, 1,
            false, false, false, false, type == MouseEvent.MOUSE_PRESSED && mouseButton == MouseButton.PRIMARY,
            false, false, false, false, true, new PickResult(button, x, y)));
    }

    private static void key(Node node, EventType<KeyEvent> type, KeyCode code) {
        node.fireEvent(new KeyEvent(type, "", "", code, false, false, false, false));
    }

    private static <T> T onFx(Callable<T> callable) throws Exception {
        if (Platform.isFxApplicationThread()) return callable.call();
        FutureTask<T> task = new FutureTask<>(callable);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }
}
