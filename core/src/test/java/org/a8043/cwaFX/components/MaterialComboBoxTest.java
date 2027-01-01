package org.a8043.cwaFX.components;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.RadialGradient;
import javafx.scene.shape.Rectangle;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.converter.IntegerStringConverter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class MaterialComboBoxTest {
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
    void exposesTheComboBoxApiAndLoadsFromFxml() throws Exception {
        onFx(() -> {
            var items = FXCollections.observableArrayList("Beijing", "Shanghai");
            var comboBox = new MaterialComboBox<>(items);
            assertInstanceOf(ComboBox.class, comboBox);
            assertEquals(AccessibleRole.COMBO_BOX, comboBox.getAccessibleRole());
            assertTrue(comboBox.getStyleClass().containsAll(List.of("combo-box", "material-combo-box")));
            assertFalse(comboBox.isEditable());
            assertSame(items, comboBox.getItems());
            comboBox.getSelectionModel().select(1);
            assertEquals("Shanghai", comboBox.getValue());

            MaterialComboBox<String> loaded = new FXMLLoader().load(new ByteArrayInputStream("""
                <?import java.lang.String?>
                <?import javafx.collections.FXCollections?>
                <?import org.a8043.cwaFX.components.MaterialComboBox?>
                <MaterialComboBox xmlns:fx="http://javafx.com/fxml/1" editable="true" promptText="City">
                    <items>
                        <FXCollections fx:factory="observableArrayList"><String fx:value="Beijing"/></FXCollections>
                    </items>
                </MaterialComboBox>
                """.getBytes(StandardCharsets.UTF_8)));
            assertTrue(loaded.isEditable());
            assertEquals("City", loaded.getPromptText());
            assertEquals(List.of("Beijing"), loaded.getItems());

            var numbers = new MaterialComboBox<>(FXCollections.observableArrayList(1, 2));
            numbers.setEditable(true);
            numbers.setConverter(new IntegerStringConverter());
            numbers.getEditor().setText("42");
            numbers.commitValue();
            assertEquals(42, numbers.getValue());
            assertEquals(List.of(1, 2), numbers.getItems());
            return null;
        });
    }

    @Test
    void editableModeCommitsTextOnEnterAndFocusLossAndStillAllowsSelection() throws Exception {
        try (Fixture fixture = onFx(Fixture::new)) {
            awaitFx(fixture.stage::isFocused);
            onFx(() -> {
                MaterialComboBox<String> comboBox = fixture.comboBox;
                comboBox.setEditable(true);
                fixture.root.applyCss();
                comboBox.requestFocus();
                comboBox.getEditor().setText("Chengdu");
                key(comboBox, KeyEvent.KEY_PRESSED, KeyCode.ENTER);
                key(comboBox, KeyEvent.KEY_RELEASED, KeyCode.ENTER);
                assertEquals("Chengdu", comboBox.getValue());
                assertEquals(List.of("Beijing", "Shanghai"), comboBox.getItems());

                comboBox.getEditor().setText("Hangzhou");
                fixture.outside.requestFocus();
                assertEquals("Hangzhou", comboBox.getValue());
                comboBox.show();
                assertEquals(fixture.controlBounds().getMaxY(), fixture.menuTop(), 1);
                Node cell = fixture.cell("Beijing");
                mouse(cell, MouseEvent.MOUSE_PRESSED);
                mouse(cell, MouseEvent.MOUSE_RELEASED);
                assertEquals("Beijing", comboBox.getValue());
                assertEquals("Beijing", comboBox.getEditor().getText());
                assertFalse(comboBox.isShowing());
                return null;
            });
        }
    }

    @Test
    void opensFromTheKeyboardAndClosesAfterKeyboardAndMouseSelection() throws Exception {
        try (Fixture fixture = onFx(Fixture::new)) {
            Window popup = onFx(() -> {
                fixture.comboBox.getSelectionModel().selectFirst();
                fixture.comboBox.requestFocus();
                key(fixture.comboBox, KeyEvent.KEY_RELEASED, KeyCode.F4);
                assertTrue(fixture.comboBox.isShowing());
                assertTrue(fixture.revealClip().getHeight() < fixture.menu().getHeight());
                return fixture.popup();
            });
            awaitFx(fixture::isFullyOpen);
            onFx(() -> {
                key(fixture.comboBox, KeyEvent.KEY_PRESSED, KeyCode.DOWN);
                key(fixture.comboBox, KeyEvent.KEY_PRESSED, KeyCode.ENTER);
                assertEquals("Shanghai", fixture.comboBox.getValue());
                fixture.assertClosing(popup);
                return null;
            });
            awaitFx(() -> !popup.isShowing());

            onFx(() -> {
                Node arrowButton = fixture.comboBox.lookup(".arrow-button");
                mouse(arrowButton, MouseEvent.MOUSE_PRESSED);
                mouse(arrowButton, MouseEvent.MOUSE_RELEASED);
                assertTrue(fixture.comboBox.isShowing());
                return null;
            });
            awaitFx(fixture::isFullyOpen);
            var expanding = new CompletableFuture<Boolean>();
            onFx(() -> {
                assertInstanceOf(MaterialListView.class, fixture.menu());
                ListCell<?> cell = fixture.cell("Beijing");
                cell.backgroundProperty().addListener((_, _, background) -> {
                    if (background != null && background.getFills().stream()
                        .anyMatch(fill -> fill.getFill() instanceof RadialGradient)) {
                        expanding.complete(popup.isShowing() && fixture.menu().isMouseTransparent());
                    }
                });
                mouse(cell, MouseEvent.MOUSE_PRESSED);
                mouse(cell, MouseEvent.MOUSE_RELEASED);
                assertEquals("Beijing", fixture.comboBox.getValue());
                fixture.assertClosing(popup);
                return null;
            });
            assertTrue(expanding.get(5, TimeUnit.SECONDS));
            awaitFx(() -> !popup.isShowing());
        }
    }

    @Test
    void contractsOnEscapeOutsideClickAndHideAndReversesAnInterruptedClose() throws Exception {
        try (Fixture fixture = onFx(Fixture::new)) {
            Window popup = onFx(() -> {
                fixture.comboBox.show();
                assertEquals(0, fixture.revealClip().getHeight(), 0.01);
                return fixture.popup();
            });
            awaitFx(fixture::isFullyOpen);

            onFx(() -> {
                key(fixture.comboBox, KeyEvent.KEY_PRESSED, KeyCode.ESCAPE);
                fixture.assertClosing(popup);
                return null;
            });
            awaitFx(() -> !popup.isShowing());

            AtomicInteger outsidePresses = new AtomicInteger();
            onFx(() -> {
                fixture.outside.setOnMousePressed(_ -> outsidePresses.incrementAndGet());
                fixture.comboBox.show();
                return null;
            });
            awaitFx(fixture::isFullyOpen);
            onFx(() -> {
                mouse(fixture.outside, MouseEvent.MOUSE_PRESSED);
                assertEquals(1, outsidePresses.get());
                fixture.assertClosing(popup);
                Rectangle clip = fixture.revealClip();
                double height = clip.getHeight();
                double y = clip.getY();
                double rotation = fixture.arrow().getRotate();
                fixture.comboBox.show();
                assertSame(popup, fixture.popup());
                assertEquals(y, fixture.revealClip().getY(), 1e-6);
                assertEquals(height, fixture.revealClip().getHeight(), 1e-6);
                assertEquals(rotation, fixture.arrow().getRotate(), 1e-6);
                assertFalse(fixture.menu().isMouseTransparent());
                return null;
            });
            awaitFx(fixture::isFullyOpen);
            onFx(() -> {
                fixture.comboBox.hide();
                fixture.assertClosing(popup);
                return null;
            });
            awaitFx(() -> !popup.isShowing() && fixture.arrow().getRotate() == 0);
        }
    }

    @Test
    void opensWithTheSelectedRowOverTheControlInBothModes() throws Exception {
        try (Fixture fixture = onFx(Fixture::new)) {
            for (boolean editable : List.of(false, true)) {
                for (int index : List.of(0, 1, 2)) {
                    onFx(() -> {
                        var comboBox = fixture.comboBox;
                        comboBox.getItems().setAll("Beijing", "Shanghai", "Shenzhen");
                        comboBox.setEditable(editable);
                        comboBox.getSelectionModel().select(index);
                        comboBox.show();
                        return null;
                    });
                    awaitFx(fixture::isFullyOpen);
                    onFx(() -> {
                        fixture.assertAligned(fixture.comboBox.getItems().get(index));
                        fixture.closeMenuImmediately();
                        return null;
                    });
                }
            }
        }
    }

    @Test
    void matchesTheControlWidthWithLongItemsAndWhileResizing() throws Exception {
        try (Fixture fixture = onFx(Fixture::new)) {
            onFx(() -> {
                fixture.comboBox.getItems().setAll("A long option that is wider than the combination box", "Short");
                fixture.comboBox.setMaxWidth(130);
                fixture.root.layout();
                fixture.comboBox.show();
                fixture.assertMenuEdgesAligned();
                return null;
            });
            awaitFx(fixture::isFullyOpen);
            onFx(() -> {
                for (double width : List.of(230.0, 100.0)) {
                    fixture.comboBox.setMaxWidth(width);
                    fixture.root.layout();
                    assertEquals(width, fixture.controlBounds().getWidth(), 1);
                    fixture.assertMenuEdgesAligned();
                }
                return null;
            });
        }
    }

    @Test
    void realizesTheSelectedCellInALongListAndFitsTheMenuAtTheScreenEdges() throws Exception {
        try (Fixture fixture = onFx(Fixture::new)) {
            for (boolean topEdge : List.of(true, false)) {
                onFx(() -> {
                    fixture.setUpLongList(125);
                    var screen = Screen.getPrimary().getVisualBounds();
                    fixture.stage.setY(topEdge ? screen.getMinY() + 8 : screen.getMaxY() - 95);
                    return null;
                });
                var screen = Screen.getPrimary().getVisualBounds();
                awaitFx(() -> topEdge ? fixture.controlBounds().getCenterY() < screen.getMinY() + 100
                    : fixture.controlBounds().getCenterY() > screen.getMaxY() - 100);
                onFx(() -> {
                    fixture.comboBox.show();
                    return null;
                });
                awaitFx(fixture::isFullyOpen);
                onFx(() -> {
                    fixture.assertAligned("City 125");
                    assertTrue(fixture.menuTop() >= screen.getMinY() - 1);
                    assertTrue(fixture.menuTop() + fixture.menu().getHeight() <= screen.getMaxY() + 1);
                    fixture.closeMenuImmediately();
                    return null;
                });
            }
        }
    }

    @Test
    void revealsBothSidesFromTheControlWithoutResizingTheRows() throws Exception {
        try (Fixture fixture = onFx(Fixture::new)) {
            List<Number> popupHeights = new ArrayList<>();
            double cellHeight = onFx(() -> {
                fixture.comboBox.getItems().setAll("Beijing", "Shanghai", "Shenzhen");
                fixture.comboBox.getSelectionModel().select(1);
                fixture.comboBox.show();
                Rectangle clip = fixture.revealClip();
                Bounds control = fixture.controlBounds();
                assertEquals(control.getMinY(), fixture.menuTop() + clip.getY(), 1);
                assertEquals(control.getHeight(), clip.getHeight(), 1);
                fixture.popup().heightProperty().addListener((_, _, height) -> popupHeights.add(height));
                return fixture.cell("Shanghai").getHeight();
            });
            awaitFx(fixture::isFullyOpen);
            Window popup = onFx(() -> {
                assertTrue(popupHeights.isEmpty(), () -> "Popup resized during reveal: " + popupHeights);
                assertEquals(cellHeight, fixture.cell("Shanghai").getHeight());
                assertEquals(1, fixture.menu().getOpacity());
                fixture.assertAligned("Shanghai");
                Window window = fixture.popup();
                fixture.comboBox.hide();
                return window;
            });
            awaitFx(() -> !popup.isShowing());
        }
    }

    @Test
    void cleansUpWhenHiddenDisabledDetachedOrDisposed() throws Exception {
        try (Fixture fixture = onFx(Fixture::new)) {
            onFx(() -> {
                MaterialComboBox<String> comboBox = fixture.comboBox;
                comboBox.show();
                Window popup = fixture.popup();
                fixture.root.setVisible(false);
                fixture.assertClosed(popup);
                fixture.root.setVisible(true);

                comboBox.show();
                comboBox.setDisable(true);
                fixture.assertClosed(popup);
                comboBox.setDisable(false);

                comboBox.show();
                fixture.root.getChildren().remove(comboBox);
                fixture.assertClosed(popup);
                fixture.root.getChildren().addFirst(comboBox);
                fixture.root.applyCss();
                fixture.root.layout();

                comboBox.show();
                comboBox.setSkin(new ComboBoxListViewSkin<>(comboBox));
                fixture.assertClosed(popup);

                var replacement = new MaterialComboBox<>(FXCollections.observableArrayList("Beijing"));
                fixture.root.getChildren().set(0, replacement);
                fixture.root.applyCss();
                fixture.root.layout();
                replacement.show();
                Window replacementPopup = ((ComboBoxListViewSkin<?>) replacement.getSkin())
                    .getPopupContent().getScene().getWindow();
                fixture.stage.close();
                assertFalse(replacement.isShowing());
                assertFalse(replacementPopup.isShowing());
                return null;
            });
        }
    }

    @Test
    void stylesTheControlAndPopupWithAndWithoutTheApplicationTheme() throws Exception {
        try (Fixture fixture = onFx(Fixture::new)) {
            for (String theme : List.of("standalone", "light", "dark")) {
                onFx(() -> {
                    Scene scene = fixture.stage.getScene();
                    scene.getStylesheets().clear();
                    if (!theme.equals("standalone")) {
                        scene.getStylesheets().add(getClass().getResource("/defaultStyles/" + theme + ".css").toExternalForm());
                    }
                    fixture.comboBox.getSelectionModel().selectFirst();
                    fixture.root.applyCss();
                    fixture.root.layout();
                    boolean dark = theme.equals("dark");
                    assertEquals(Color.web(dark ? "#2a2e38" : "#ffffff"), fill(fixture.comboBox));
                    assertEquals(40, fixture.comboBox.getHeight());

                    fixture.comboBox.show();
                    Region menu = fixture.menu();
                    assertEquals(Color.web(dark ? "#262a33" : "#ffffff"), fill(menu));
                    ListCell<?> cell = fixture.cell("Beijing");
                    assertEquals(Color.web(dark ? "#e4e6eb" : "#333333"), cell.getTextFill());
                    assertEquals(Color.web(dark ? "#2f4a6b" : "#d4e4f8"), fill(cell));
                    assertEquals(new CornerRadii(8), cell.getBackground().getFills().getFirst().getRadii());
                    fixture.comboBox.setDisable(true);
                    fixture.comboBox.setDisable(false);
                    return null;
                });
            }
        }
    }

    private static Color fill(Region region) {
        return (Color) region.getBackground().getFills().getFirst().getFill();
    }

    private static void key(Node target, EventType<KeyEvent> type, KeyCode code) {
        Event.fireEvent(target, new KeyEvent(type, "", "", code, false, false, false, false));
    }

    private static void mouse(Node target, EventType<MouseEvent> type) {
        Point2D scene = target.localToScene(8, 8);
        Point2D screen = target.localToScreen(8, 8);
        Event.fireEvent(target, new MouseEvent(type, scene.getX(), scene.getY(), screen.getX(), screen.getY(),
            MouseButton.PRIMARY, 1,
            false, false, false, false, type == MouseEvent.MOUSE_PRESSED, false, false,
            false, false, true, new PickResult(target, scene.getX(), scene.getY())));
    }

    private static void awaitFx(BooleanSupplier condition) throws Exception {
        var completed = new CompletableFuture<Void>();
        AnimationTimer timer = onFx(() -> new AnimationTimer() {
            @Override
            public void handle(long now) {
                try {
                    if (condition.getAsBoolean()) {
                        stop();
                        completed.complete(null);
                    }
                } catch (Throwable failure) {
                    stop();
                    completed.completeExceptionally(failure);
                }
            }
        });
        try {
            onFx(() -> {
                timer.start();
                return null;
            });
            completed.get(5, TimeUnit.SECONDS);
        } finally {
            onFx(() -> {
                timer.stop();
                return null;
            });
        }
    }

    private static <T> T onFx(Callable<T> callable) throws Exception {
        FutureTask<T> task = new FutureTask<>(callable);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    private static final class Fixture implements AutoCloseable {
        private final MaterialComboBox<String> comboBox = new MaterialComboBox<>(
            FXCollections.observableArrayList("Beijing", "Shanghai"));
        private final Button outside = new Button("Outside");
        private final VBox root = new VBox(100, comboBox, outside);
        private final Stage stage = new Stage();

        private Fixture() {
            stage.setScene(new Scene(root, 300, 220));
            stage.show();
            root.applyCss();
            root.layout();
        }

        private Region menu() {
            return (Region) ((ComboBoxListViewSkin<?>) comboBox.getSkin()).getPopupContent();
        }

        private Node arrow() {
            return comboBox.lookup(".arrow-button > .arrow");
        }

        private Window popup() {
            return menu().getScene().getWindow();
        }

        private Bounds controlBounds() {
            return comboBox.localToScreen(comboBox.getLayoutBounds());
        }

        private double menuTop() {
            return menu().localToScreen(0, 0).getY();
        }

        private boolean isFullyOpen() {
            return menu().getClip() == null && arrow().getRotate() == 180;
        }

        private Rectangle revealClip() {
            return assertInstanceOf(Rectangle.class, menu().getClip());
        }

        private void assertAligned(String item) {
            var cell = cell(item);
            assertEquals(controlBounds().getCenterY(), cell.localToScreen(cell.getLayoutBounds()).getCenterY(), 1);
        }

        private void assertMenuEdgesAligned() {
            Bounds control = controlBounds();
            Region menu = menu();
            Bounds bounds = menu.localToScreen(menu.getLayoutBounds());
            assertEquals(control.getMinX(), bounds.getMinX(), 1);
            assertEquals(control.getMaxX(), bounds.getMaxX(), 1);
        }

        private void closeMenuImmediately() {
            comboBox.setDisable(true);
            comboBox.setDisable(false);
        }

        private void setUpLongList(int selectedIndex) {
            comboBox.setVisibleRowCount(9);
            comboBox.getItems().clear();
            for (int index = 0; index < 200; index++) comboBox.getItems().add("City " + index);
            comboBox.setCellFactory(view -> {
                assertInstanceOf(MaterialListView.class, view);
                return new ListCell<>() {
                    @Override
                    protected void updateItem(String item, boolean empty) {
                        super.updateItem(item, empty);
                        setText(empty ? null : item);
                        setPrefHeight(getIndex() % 2 == 0 ? 35 : 53);
                    }
                };
            });
            comboBox.getSelectionModel().select("City " + selectedIndex);
        }

        private ListCell<?> cell(String text) {
            Parent popupRoot = popup().getScene().getRoot();
            popupRoot.applyCss();
            popupRoot.layout();
            return menu().lookupAll(".list-cell").stream().map(node -> (ListCell<?>) node)
                .filter(cell -> text.equals(cell.getText())).findFirst().orElseThrow();
        }

        private void assertClosing(Window popup) {
            assertFalse(comboBox.isShowing());
            assertTrue(popup.isShowing());
            assertTrue(menu().isMouseTransparent());
        }

        private void assertClosed(Window popup) {
            assertFalse(comboBox.isShowing());
            assertFalse(popup.isShowing());
        }

        @Override
        public void close() throws Exception {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }
}
