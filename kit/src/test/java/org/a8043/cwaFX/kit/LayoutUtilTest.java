package org.a8043.cwaFX.kit;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Border;
import javafx.scene.layout.BorderStroke;
import javafx.scene.layout.BorderStrokeStyle;
import javafx.scene.layout.BorderWidths;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LayoutUtilTest {
    @BeforeAll
    static void startToolkit() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(started::countDown);
        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    @Test
    void loadsFxmlAndKeepsButtonSizedToTheChangingContentArea() throws Exception {
        onFx(() -> {
            StackPane parent = new FXMLLoader().load(new ByteArrayInputStream("""
                <?import javafx.scene.control.Button?>
                <?import javafx.scene.layout.StackPane?>
                <?import org.a8043.cwaFX.kit.LayoutUtil?>
                <StackPane xmlns:fx="http://javafx.com/fxml/1">
                    <Button text="OK" LayoutUtil.percentSize="50%, 25%" />
                </StackPane>
                """.getBytes(StandardCharsets.UTF_8)));
            Button child = (Button) parent.getChildren().getFirst();

            parent.resize(400, 240);
            assertLayoutSize(parent, child, 200, 60);
            parent.resize(640, 320);
            assertLayoutSize(parent, child, 320, 80);
            parent.setPadding(new Insets(12, 20, 28, 40));
            assertLayoutSize(parent, child, 290, 70);
            parent.setBorder(new Border(new BorderStroke(Color.BLACK, BorderStrokeStyle.SOLID,
                CornerRadii.EMPTY, new BorderWidths(4))));
            assertLayoutSize(parent, child, 286, 68);

            LayoutUtil.setPercentSize(child, "100%, 100%");
            assertLayoutSize(parent, child, 572, 272);
            assertEquals(44, child.getLayoutX());
            assertEquals(16, child.getLayoutY());

            parent.resize(40, 40);
            assertLayoutSize(parent, child, 0, 0);
            return null;
        });
    }

    @Test
    void usesComputedRegionSizesUntilAParentIsAvailable() {
        Region child = new Region();
        LayoutUtil.setPercentSize(child, " 12.5% , 50% ");
        assertEquals(Region.USE_COMPUTED_SIZE, child.getPrefWidth());
        assertEquals(Region.USE_COMPUTED_SIZE, child.getPrefHeight());

        StackPane first = new StackPane(child);
        first.resize(320, 200);
        assertLayoutSize(first, child, 40, 100);
        first.getChildren().remove(child);
        assertEquals(Region.USE_COMPUTED_SIZE, child.getPrefWidth());
        assertEquals(Region.USE_COMPUTED_SIZE, child.getPrefHeight());

        StackPane second = new StackPane(child);
        second.resize(480, 80);
        first.resize(500, 500);
        assertLayoutSize(second, child, 60, 40);
    }

    @Test
    void scalesARectangleWhileTrackingItsBoundsAndParent() {
        Rectangle child = new Rectangle(40, 20);
        LayoutUtil.setPercentSize(child, "50%, 25%");
        assertVisualSize(child, 40, 20);

        StackPane first = new StackPane(child);
        first.resize(400, 200);
        assertVisualSize(child, 200, 50);
        first.resize(300, 160);
        first.setPadding(new Insets(10));
        assertVisualSize(child, 140, 35);

        child.setWidth(70);
        assertEquals(70, child.getLayoutBounds().getWidth());
        assertEquals(20, child.getLayoutBounds().getHeight());
        assertVisualSize(child, 140, 35);

        Group group = new Group(child);
        assertEquals(1, child.getScaleX());
        assertEquals(1, child.getScaleY());
        assertVisualSize(child, 70, 20);

        StackPane second = new StackPane(child);
        second.resize(560, 320);
        first.resize(500, 500);
        assertTrue(group.getChildren().isEmpty());
        assertVisualSize(child, 280, 80);
        LayoutUtil.setPercentSize(child, "25%, 0%");
        assertVisualSize(child, 140, 0);
    }

    @Test
    void updatesImageScaleWhenAnImageSuppliesNonzeroBounds() throws Exception {
        onFx(() -> {
            ImageView child = new ImageView();
            StackPane parent = new StackPane(child);
            parent.resize(400, 200);
            LayoutUtil.setPercentSize(child, "25%, 50%");
            assertEquals(1, child.getScaleX());
            assertEquals(1, child.getScaleY());

            child.setImage(new WritableImage(20, 50));
            assertVisualSize(child, 100, 100);
            parent.resize(800, 100);
            assertVisualSize(child, 200, 50);
            return null;
        });
    }

    @Test
    void rejectsInvalidPercentagesBeforeReplacingBindings() {
        Region child = new Region();
        StackPane parent = new StackPane(child);
        parent.resize(400, 200);
        LayoutUtil.setPercentSize(child, "50%, 25%");

        String[] invalidSizes = {null, "", "50%", "50, 25%", "50%, 25%, 10%", "-1%, 10%",
            "25%, 100.000000000000000001%", "101%, 25%", "NaN%, 50%"};
        for (String invalidSize : invalidSizes) {
            assertThrows(IllegalArgumentException.class, () -> LayoutUtil.setPercentSize(child, invalidSize));
        }

        parent.resize(240, 160);
        assertLayoutSize(parent, child, 120, 40);
    }

    private static void assertLayoutSize(StackPane parent, Region node, double width, double height) {
        parent.layout();
        assertEquals(width, node.getWidth(), 0.0);
        assertEquals(height, node.getHeight(), 0.0);
    }

    private static void assertVisualSize(Node node, double width, double height) {
        Bounds bounds = node.getBoundsInParent();
        assertEquals(width, bounds.getWidth(), 0.001);
        assertEquals(height, bounds.getHeight(), 0.001);
    }

    private static void onFx(Callable<Void> action) throws Exception {
        FutureTask<Void> task = new FutureTask<>(action);
        Platform.runLater(task);
        task.get(10, TimeUnit.SECONDS);
    }
}
