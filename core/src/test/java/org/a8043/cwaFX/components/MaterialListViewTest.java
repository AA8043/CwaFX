package org.a8043.cwaFX.components;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.TransitionEvent;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.skin.ListViewSkin;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.RadialGradient;
import javafx.scene.transform.Translate;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class MaterialListViewTest {
    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
            assertTrue(started.await(5, TimeUnit.SECONDS));
        } catch (IllegalStateException ignored) {
        }
        onFx(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
    }

    @Test
    void exposesTheListViewApiAndLoadsFromFxml() throws Exception {
        onFx(() -> {
            var items = FXCollections.observableArrayList("one", "two");
            var list = new MaterialListView<>(items);
            assertInstanceOf(ListView.class, list);
            assertSame(items, list.getItems());
            assertTrue(list.isSmoothScrollEnabled());
            assertEquals(0, list.getEstimatedViewportItemCount());
            assertFalse(list.isLoading());
            list.getSelectionModel().select(1);
            assertEquals("two", list.getSelectionModel().getSelectedItem());

            MaterialListView<String> fromFxml = new FXMLLoader().load(new ByteArrayInputStream("""
                <?import org.a8043.cwaFX.components.MaterialListView?>
                <MaterialListView xmlns:fx="http://javafx.com/fxml/1" smoothScrollEnabled="false"/>
                """.getBytes(StandardCharsets.UTF_8)));
            assertFalse(fromFxml.isSmoothScrollEnabled());
            fromFxml.getItems().add("FXML");
            assertEquals(List.of("FXML"), fromFxml.getItems());
            return null;
        });
    }

    @Test
    void usesRoundedCellBackgroundsAcrossThemes() throws Exception {
        try (Fixture fixture = onFx(() -> new Fixture(items(2)))) {
            for (String theme : List.of("standalone", "light", "dark")) {
                onFx(() -> {
                    var stylesheets = fixture.stage.getScene().getStylesheets();
                    stylesheets.clear();
                    if (!theme.equals("standalone")) {
                        stylesheets.add(getClass().getResource("/defaultStyles/" + theme + ".css").toExternalForm());
                    }
                    fixture.list.getSelectionModel().clearSelection();
                    fixture.root.applyCss();
                    fixture.root.layout();
                    var cell = fixture.flow().getVisibleCell(0);
                    assertRounded(cell.getBackground());
                    fixture.list.getSelectionModel().select(0);
                    fixture.root.applyCss();
                    assertRounded(cell.getBackground());
                    return null;
                });
            }
        }
    }

    @Test
    void animatesHoverAndRevealsTheSelectionColorFromTheClick() throws Exception {
        try (Fixture fixture = onFx(() -> new Fixture(items(80)))) {
            Color normal = Color.WHITE;
            Color hover = Color.web("#eaf3fb");
            Color selected = Color.web("#c4d9f2");
            var hoverTransition = new CompletableFuture<Duration>();
            var expansion = new CompletableFuture<Background>();
            HoverCell cell = onFx(() -> {
                fixture.stage.getScene().getStylesheets().add(
                    getClass().getResource("/defaultStyles/light.css").toExternalForm());
                fixture.list.setCellFactory(_ -> new HoverCell());
                fixture.root.applyCss();
                fixture.root.layout();
                HoverCell row = (HoverCell) fixture.flow().getVisibleCell(0);
                assertEquals(normal, row.getBackground().getFills().getLast().getFill());
                row.backgroundProperty().addListener((_, _, background) -> {
                    var fill = background.getFills().getLast().getFill();
                    if (fill instanceof RadialGradient) expansion.complete(background);
                });
                row.addEventHandler(TransitionEvent.END, event -> {
                    if (event.getPropertyName().equals("-fx-background-color")) {
                        hoverTransition.complete(event.getElapsedTime());
                    }
                });
                return row;
            });
            // JavaFX applies the initial style of a newly realized cell immediately.
            awaitFx(cell::isVisible);
            onFx(() -> {
                cell.hover(true);
                return null;
            });
            assertEquals(Duration.millis(120), hoverTransition.get(5, TimeUnit.SECONDS));
            onFx(() -> {
                assertEquals(hover, cell.getBackground().getFills().getLast().getFill());
                assertRounded(cell.getBackground());
                mouse(cell, MouseEvent.MOUSE_PRESSED, cell.localToScene(8, 12));
                mouse(cell, MouseEvent.MOUSE_RELEASED, cell.localToScene(8, 12));
                assertEquals(0, fixture.list.getSelectionModel().getSelectedIndex());
                assertEquals(hover, cell.getBackground().getFills().getLast().getFill());
                return null;
            });
            Background expanding = expansion.get(5, TimeUnit.SECONDS);
            assertRounded(expanding);
            RadialGradient gradient = assertInstanceOf(RadialGradient.class, expanding.getFills().getLast().getFill());
            assertEquals(8, gradient.getCenterX(), .01);
            assertEquals(12, gradient.getCenterY(), .01);
            assertEquals(selected, gradient.getStops().getFirst().getColor());
            assertTrue(gradient.getStops().get(1).getOffset() < 1);
            awaitFx(() -> selected.equals(cell.getBackground().getFills().getLast().getFill()));
            onFx(() -> {
                assertRounded(cell.getBackground());
                fixture.list.getSelectionModel().clearSelection();
                fixture.root.applyCss();
                assertEquals(hover, cell.getBackground().getFills().getLast().getFill());
                return null;
            });
        }
    }

    private static void assertRounded(Background background) {
        assertFalse(background.getFills().isEmpty());
        var radii = new CornerRadii(8);
        background.getFills().forEach(fill -> assertEquals(radii, fill.getRadii()));
    }

    private static final class HoverCell extends ListCell<Integer> {
        void hover(boolean value) {
            setHover(value);
        }
    }

    @Test
    void estimatesCapacityWithFixedAndVariableCellsAfterResize() throws Exception {
        try (Fixture fixture = onFx(() -> new Fixture(items(40)))) {
            awaitFx(() -> fixture.list.getEstimatedViewportItemCount() > 0);
            int originalCapacity = onFx(() -> {
                assertEquals((int) (fixture.flow().getViewportLength() / 24),
                    fixture.list.getEstimatedViewportItemCount());
                fixture.stage.setHeight(fixture.stage.getHeight() + 100);
                return fixture.list.getEstimatedViewportItemCount();
            });
            awaitFx(() -> fixture.list.getEstimatedViewportItemCount() > originalCapacity);
            int resizedCapacity = onFx(() -> {
                int capacity = fixture.list.getEstimatedViewportItemCount();
                fixture.list.setFixedCellSize(-1);
                fixture.list.setCellFactory(_ -> new ListCell<>() {
                    @Override
                    protected void updateItem(Integer item, boolean empty) {
                        super.updateItem(item, empty);
                        if (!empty) setPrefHeight(item % 2 == 0 ? 32 : 48);
                    }
                });
                return capacity;
            });
            awaitFx(() -> fixture.list.getEstimatedViewportItemCount() < resizedCapacity);
            onFx(() -> {
                double length = fixture.flow().getViewportLength();
                double sum = 0;
                int count = 0;
                for (int index = 0; index < fixture.list.getItems().size(); index++) {
                    var cell = fixture.flow().getVisibleCell(index);
                    if (cell == null || cell.getLayoutY() >= length) break;
                    sum += cell.getHeight();
                    count++;
                }
                assertEquals((int) (length / (sum / count)), fixture.list.getEstimatedViewportItemCount());
                return null;
            });
        }
    }

    @Test
    void slidesVisibleInsertionsFromTheLeftWithAStaggerAndPreservesCellBindings() throws Exception {
        try (Fixture fixture = onFx(() -> new Fixture(items(1)))) {
            onFx(() -> {
                var customOffset = new SimpleDoubleProperty(3);
                fixture.list.setCellFactory(_ -> new ListCell<>() {
                    {
                        translateXProperty().bind(customOffset);
                    }
                });
                fixture.list.getItems().addAll(1, 2, 3);
                return null;
            });
            awaitFx(() -> {
                double first = entryOffset(fixture.flow().getVisibleCell(1));
                double third = entryOffset(fixture.flow().getVisibleCell(3));
                return first > -12 && first < 0 && third == -12;
            });
            awaitFx(() -> entryOffset(fixture.flow().getVisibleCell(3)) == 0);
            onFx(() -> {
                var cell = fixture.flow().getVisibleCell(1);
                assertTrue(cell.translateXProperty().isBound());
                assertEquals(3, cell.getTranslateX());
                return null;
            });
        }
    }

    @Test
    void smoothsWheelScrollAndBouncesAtTheEndInBothModes() throws Exception {
        try (Fixture fixture = onFx(() -> new Fixture(items(100)))) {
            onFx(() -> {
                scroll(fixture.flow(), -96);
                assertEquals(0, fixture.flow().getPosition());
                return null;
            });
            awaitFx(() -> fixture.flow().getPosition() > 0);
            onFx(() -> {
                fixture.list.setSmoothScrollEnabled(false);
                double before = fixture.flow().getPosition();
                scroll(fixture.flow(), -96);
                assertTrue(fixture.flow().getPosition() > before);
                fixture.flow().setPosition(1);
                fixture.root.layout();
                scroll(fixture.flow(), -96);
                return null;
            });
            awaitFx(() -> bounceOffset(fixture.flow()) < 0);
            awaitFx(() -> bounceOffset(fixture.flow()) == 0);
            onFx(() -> {
                fixture.list.setSmoothScrollEnabled(true);
                fixture.flow().setPosition(.98);
                fixture.root.layout();
                scroll(fixture.flow(), -96);
                return null;
            });
            awaitFx(() -> fixture.flow().getPosition() == 1 && bounceOffset(fixture.flow()) < 0);
            awaitFx(() -> bounceOffset(fixture.flow()) == 0);
        }
    }

    @Test
    void draggingTheVerticalScrollBarToItsEndLoadsMoreItems() throws Exception {
        var batch = new CompletableFuture<List<Integer>>();
        try (Fixture fixture = onFx(() -> new Fixture(items(100)))) {
            double fullBarHeight = onFx(() -> {
                fixture.list.setLoadMoreHandler(_ -> batch);
                ScrollBar bar = fixture.verticalBar();
                Node thumb = bar.lookup(".thumb");
                Point2D start = thumb.localToScene(thumb.getLayoutBounds().getCenterX(),
                    thumb.getLayoutBounds().getCenterY());
                Point2D finish = start.add(0, bar.getHeight());
                mouse(thumb, MouseEvent.MOUSE_PRESSED, start);
                mouse(thumb, MouseEvent.MOUSE_DRAGGED, finish);
                mouse(thumb, MouseEvent.MOUSE_RELEASED, finish);
                assertEquals(1, fixture.flow().getPosition(), .001);
                return bar.getHeight();
            });
            awaitFx(fixture.list::isLoading);
            onFx(() -> {
                fixture.root.layout();
                assertTrue(fixture.spinner().isVisible());
                assertEquals(fullBarHeight, fixture.verticalBar().getHeight(), .01);
                assertTrue(fixture.flow().scrollPixels(-48) < 0);
                assertEquals(fullBarHeight, fixture.verticalBar().getHeight(), .01);
                fixture.root.layout();
                assertEquals(fullBarHeight, fixture.verticalBar().getHeight(), .01);
                return null;
            });

            batch.complete(List.of());
            awaitFx(() -> !fixture.list.isLoading());
            onFx(() -> {
                fixture.root.layout();
                assertFalse(fixture.spinner().isVisible());
                assertEquals(fullBarHeight, fixture.verticalBar().getHeight(), .01);
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {7, 20})
    void placesTheLoadingSpinnerBelowTheLastItem(int itemCount) throws Exception {
        var batch = new CompletableFuture<List<Integer>>();
        try (Fixture fixture = onFx(() -> new Fixture(items(itemCount)))) {
            double fullViewportLength = onFx(() -> {
                var flow = fixture.flow();
                double length = flow.getViewportLength();
                fixture.list.setLoadMoreHandler(_ -> batch);
                if (itemCount * fixture.list.getFixedCellSize() > length) {
                    flow.setPosition(1);
                    fixture.root.layout();
                }
                scroll(flow, -40);
                return length;
            });
            awaitFx(fixture.list::isLoading);
            onFx(() -> {
                fixture.root.layout();
                var flow = fixture.flow();
                var last = flow.getLastVisibleCell();
                assertNotNull(last);
                assertEquals(itemCount - 1, last.getIndex());
                double viewportLength = flow.getViewportLength();
                double lastBottom = last.getLayoutY() + last.getHeight();
                assertTrue(last.getLayoutY() >= -1);
                assertTrue(lastBottom <= viewportLength + 1,
                    () -> "Last item ends at " + lastBottom + ", viewport ends at " + viewportLength);
                var spinner = fixture.spinner();
                assertTrue(spinner.isVisible());
                double viewportBottom = flow.localToScene(0, viewportLength).getY();
                double spinnerTop = spinner.localToScene(0, 0).getY();
                assertEquals(6, spinnerTop - viewportBottom, 1);
                return null;
            });

            batch.complete(List.of());
            awaitFx(() -> !fixture.list.isLoading());
            onFx(() -> {
                fixture.root.layout();
                assertFalse(fixture.spinner().isVisible());
                assertEquals(fullViewportLength, fixture.flow().getViewportLength(), .01);
                return null;
            });
        }
    }

    @Test
    void loadsOnFirstDisplayAndFillsTheViewportThenStopsOnAnEmptyBatch() throws Exception {
        var requests = new AtomicInteger();
        var initialEstimate = new AtomicInteger();
        List<CompletableFuture<List<Integer>>> batches = List.of(new CompletableFuture<>(), new CompletableFuture<>(),
            new CompletableFuture<>());
        try (Fixture fixture = onFx(() -> {
            var list = new MaterialListView<Integer>();
            list.setFixedCellSize(24);
            list.setLoadMoreHandler(view -> {
                assertTrue(Platform.isFxApplicationThread());
                initialEstimate.compareAndSet(0, view.getEstimatedViewportItemCount());
                return batches.get(requests.getAndIncrement());
            });
            assertEquals(0, requests.get());
            return new Fixture(list);
        })) {
            awaitFx(() -> fixture.list.isLoading() && fixture.spinner().isVisible());
            assertTrue(initialEstimate.get() > 0);
            onFx(() -> {
                fixture.root.layout();
                double bottom = fixture.list.getHeight() - fixture.list.getInsets().getBottom();
                assertEquals(6, bottom - fixture.spinner().getLayoutY() - fixture.spinner().getHeight(), 1);
                scroll(fixture.list, -40);
                scroll(fixture.list, -40);
                return null;
            });
            assertEquals(1, requests.get());

            batches.get(0).complete(List.of(0, 1));
            awaitFx(() -> requests.get() == 2 && fixture.list.isLoading());
            batches.get(1).complete(List.copyOf(items(20)).subList(2, 20));
            awaitFx(() -> fixture.list.getItems().size() == 20 && !fixture.list.isLoading());
            onFx(() -> {
                assertFalse(fixture.spinner().isVisible());
                assertEquals(2, requests.get());
                fixture.flow().setPosition(1);
                fixture.root.layout();
                scroll(fixture.flow(), -40);
                scroll(fixture.flow(), -40);
                return null;
            });
            awaitFx(() -> requests.get() == 3 && fixture.list.isLoading());
            batches.get(2).complete(List.of());
            awaitFx(() -> !fixture.list.isLoading());
            onFx(() -> {
                scroll(fixture.flow(), -40);
                return null;
            });
            onFx(() -> {
                assertEquals(3, requests.get());
                assertEquals(items(20), fixture.list.getItems());
                return null;
            });
        }
    }

    @Test
    void retriesFailuresAndIgnoresCompletionsFromReplacedSources() throws Exception {
        var first = new CompletableFuture<List<Integer>>();
        var stale = new CompletableFuture<List<Integer>>();
        var attempts = new AtomicInteger();
        var received = new CompletableFuture<Throwable>();
        try (Fixture fixture = onFx(() -> new Fixture(items(20)))) {
            double fullViewportLength = onFx(() -> {
                fixture.list.setOnLoadFailed(received::complete);
                fixture.list.setLoadMoreHandler(_ -> attempts.getAndIncrement() == 0 ? first : stale);
                fixture.flow().setPosition(1);
                fixture.root.layout();
                scroll(fixture.flow(), -40);
                return fixture.flow().getViewportLength();
            });
            awaitFx(fixture.list::isLoading);
            var failure = new IllegalStateException("offline");
            first.completeExceptionally(failure);
            assertSame(failure, received.get(5, TimeUnit.SECONDS));
            onFx(() -> {
                fixture.root.layout();
                assertFalse(fixture.list.isLoading());
                assertFalse(fixture.spinner().isVisible());
                assertEquals(fullViewportLength, fixture.flow().getViewportLength(), .01);
                assertEquals(items(20), fixture.list.getItems());
                scroll(fixture.flow(), -40);
                return null;
            });
            awaitFx(() -> attempts.get() == 2 && fixture.list.isLoading());
            onFx(() -> {
                fixture.list.setItems(items(20));
                assertFalse(fixture.list.isLoading());
                return null;
            });
            stale.complete(List.of(500));
            onFx(() -> {
                assertEquals(items(20), fixture.list.getItems());
                assertFalse(fixture.list.isLoading());
                return null;
            });
        }
    }

    private static ObservableList<Integer> items(int count) {
        return FXCollections.observableArrayList(IntStream.range(0, count).boxed().toList());
    }

    private static double entryOffset(ListCell<?> cell) {
        if (cell == null) return 0;
        return cell.getTransforms().stream()
            .filter(Translate.class::isInstance).map(Translate.class::cast)
            .mapToDouble(Translate::getX).sum();
    }

    private static double bounceOffset(VirtualFlow<ListCell<Integer>> flow) {
        var first = flow.getFirstVisibleCell();
        if (first == null) return 0;
        return first.getParent().getTransforms().stream()
            .filter(Translate.class::isInstance).map(Translate.class::cast)
            .mapToDouble(Translate::getY).sum();
    }

    private static void scroll(Node target, double delta) {
        Event.fireEvent(target, new ScrollEvent(ScrollEvent.SCROLL, 20, 20, 20, 20,
            false, false, false, false, false, false,
            0, delta, 0, delta, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
            ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, new PickResult(target, 20, 20)));
    }

    private static void mouse(Node target, EventType<MouseEvent> type, Point2D scene) {
        boolean pressed = type != MouseEvent.MOUSE_RELEASED;
        Event.fireEvent(target, new MouseEvent(type, scene.getX(), scene.getY(), 0, 0,
            MouseButton.PRIMARY, 1, false, false, false, false, pressed, false, false,
            false, false, false, new PickResult(target, scene.getX(), scene.getY())));
    }

    private static void awaitFx(BooleanSupplier condition) throws Exception {
        var done = new CompletableFuture<Void>();
        AnimationTimer timer = onFx(() -> {
            AnimationTimer pulse = new AnimationTimer() {
                @Override
                public void handle(long now) {
                    try {
                        if (condition.getAsBoolean()) {
                            stop();
                            done.complete(null);
                        }
                    } catch (Throwable failure) {
                        stop();
                        done.completeExceptionally(failure);
                    }
                }
            };
            pulse.start();
            return pulse;
        });
        try {
            done.get(5, TimeUnit.SECONDS);
        } finally {
            onFx(() -> {
                timer.stop();
                return null;
            });
        }
    }

    private static <T> T onFx(Callable<T> callable) throws Exception {
        var task = new FutureTask<>(callable);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    private static final class Fixture implements AutoCloseable {
        private final MaterialListView<Integer> list;
        private final Stage stage = new Stage();
        private final StackPane root;

        Fixture(ObservableList<Integer> items) {
            this(new MaterialListView<>(items));
        }

        Fixture(MaterialListView<Integer> list) {
            this.list = list;
            list.setFixedCellSize(24);
            root = new StackPane(list);
            stage.setScene(new Scene(root, 240, 190));
            stage.show();
            root.applyCss();
            root.layout();
        }

        @SuppressWarnings("unchecked")
        VirtualFlow<ListCell<Integer>> flow() {
            return (VirtualFlow<ListCell<Integer>>) list.lookup(".virtual-flow");
        }

        ScrollBar verticalBar() {
            return flow().lookupAll(".scroll-bar").stream()
                .map(ScrollBar.class::cast).filter(bar -> bar.getOrientation() == Orientation.VERTICAL)
                .findFirst().orElseThrow();
        }

        MaterialSpinner spinner() {
            return (MaterialSpinner) list.lookup(".material-list-view-spinner");
        }

        @Override
        public void close() throws Exception {
            onFx(() -> {
                list.setSkin(new ListViewSkin<>(list));
                stage.close();
                return null;
            });
        }
    }
}
