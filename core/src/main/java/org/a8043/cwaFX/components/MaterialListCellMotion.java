package org.a8043.cwaFX.components;

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.css.StyleOrigin;
import javafx.css.StyleableProperty;
import javafx.event.EventHandler;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.BackgroundImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.util.Callback;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

final class MaterialListCellMotion<T> {
    private static final PseudoClass HOVER_MOTION = PseudoClass.getPseudoClass("cwa-hover-motion");

    private final VirtualFlow<ListCell<T>> flow;
    private final ListView<T> list;
    private final Duration duration;
    private final BooleanSupplier showing;
    private final Callback<VirtualFlow<ListCell<T>>, ListCell<T>> cellFactory;
    private final Set<ListCell<T>> cells = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<ListCell<?>, SelectionReveal> reveals = new IdentityHashMap<>();
    private Click pendingClick;
    private final EventHandler<MouseEvent> capture = this::capture;
    private final EventHandler<MouseEvent> clearClick = _ -> pendingClick = null;
    private final ChangeListener<Boolean> hoverChanged = (property, _, _) -> {
        ListCell<?> cell = (ListCell<?>) ((ReadOnlyProperty<?>) property).getBean();
        cell.pseudoClassStateChanged(HOVER_MOTION, !cell.isEmpty() && !cell.isDisabled() && !reveals.containsKey(cell));
    };
    private final ChangeListener<Boolean> selectionChanged = (property, _, selected) -> {
        ListCell<?> cell = (ListCell<?>) ((ReadOnlyProperty<?>) property).getBean();
        reset(cell);
        if (selected && pendingClick != null && pendingClick.cell() == cell) {
            Click click = pendingClick;
            pendingClick = null;
            reveal(click);
        }
    };
    private final ChangeListener<Object> cellChanged = (property, _, _) -> {
        ListCell<?> cell = (ListCell<?>) ((ReadOnlyProperty<?>) property).getBean();
        if (pendingClick != null && pendingClick.cell() == cell) pendingClick = null;
        reset(cell);
    };

    MaterialListCellMotion(VirtualFlow<ListCell<T>> flow, ListView<T> list, Duration duration,
                           BooleanSupplier showing) {
        this.flow = flow;
        this.list = list;
        this.duration = duration;
        this.showing = showing;
        cellFactory = flow.getCellFactory();
        flow.setCellFactory(owner -> {
            ListCell<T> cell = cellFactory.call(owner);
            if (cells.add(cell)) observe(cell, true);
            return cell;
        });
        flow.addEventFilter(MouseEvent.MOUSE_PRESSED, capture);
        flow.addEventFilter(MouseEvent.MOUSE_RELEASED, capture);
        flow.addEventHandler(MouseEvent.MOUSE_PRESSED, clearClick);
        flow.addEventHandler(MouseEvent.MOUSE_RELEASED, clearClick);
    }

    private void observe(ListCell<?> cell, boolean adding) {
        List<ObservableValue<?>> identity = List.of(cell.indexProperty(), cell.itemProperty(),
            cell.emptyProperty(), cell.visibleProperty(), cell.sceneProperty(), cell.disabledProperty());
        if (adding) {
            cell.hoverProperty().addListener(hoverChanged);
            cell.selectedProperty().addListener(selectionChanged);
            identity.forEach(property -> property.addListener(cellChanged));
        } else {
            cell.hoverProperty().removeListener(hoverChanged);
            cell.selectedProperty().removeListener(selectionChanged);
            identity.forEach(property -> property.removeListener(cellChanged));
            cell.pseudoClassStateChanged(HOVER_MOTION, false);
        }
    }

    private void capture(MouseEvent event) {
        pendingClick = null;
        if (event.getButton() != MouseButton.PRIMARY || !showing.getAsBoolean()) return;
        for (Node node = event.getTarget() instanceof Node target ? target : null;
             node != null && node != flow; node = node.getParent()) {
            if (node instanceof ListCell<?> cell) {
                if (cell.getListView() != list || cell.isEmpty() || cell.isSelected() || cell.isDisabled()
                    || cell.backgroundProperty().isBound()) return;
                Point2D center = cell.sceneToLocal(event.getSceneX(), event.getSceneY());
                if (center == null || !cell.contains(center)) return;
                Click click = new Click(cell, center, cell.getBackground());
                pendingClick = click;
                // A child may consume the event before it reaches the flow's handler.
                Platform.runLater(() -> {
                    if (pendingClick == click) pendingClick = null;
                });
                return;
            }
        }
    }

    private void reveal(Click click) {
        ListCell<?> cell = click.cell();
        if (!showing.getAsBoolean() || cell.backgroundProperty().isBound()) return;
        cell.applyCss();
        Background selected = cell.getBackground();
        if (Objects.equals(click.background(), selected) || !hasColorFills(click.background())
            || !hasColorFills(selected) || !images(click.background()).equals(images(selected))) return;
        SelectionReveal reveal = new SelectionReveal(click, selected);
        reveals.put(cell, reveal);
        reveal.paint(0);
        reveal.animation.play();
    }

    private void reset(ListCell<?> cell) {
        cell.pseudoClassStateChanged(HOVER_MOTION, false);
        SelectionReveal reveal = reveals.get(cell);
        if (reveal != null) reveal.stop();
    }

    void stop() {
        pendingClick = null;
        List.copyOf(reveals.values()).forEach(SelectionReveal::stop);
    }

    void dispose() {
        stop();
        flow.removeEventFilter(MouseEvent.MOUSE_PRESSED, capture);
        flow.removeEventFilter(MouseEvent.MOUSE_RELEASED, capture);
        flow.removeEventHandler(MouseEvent.MOUSE_PRESSED, clearClick);
        flow.removeEventHandler(MouseEvent.MOUSE_RELEASED, clearClick);
        cells.forEach(cell -> observe(cell, false));
        cells.clear();
        flow.setCellFactory(cellFactory);
    }

    private record Click(ListCell<?> cell, Point2D center, Background background) {}

    private static boolean hasColorFills(Background background) {
        return background == null || background.getFills().stream().allMatch(fill -> fill.getFill() instanceof Color);
    }

    private static List<BackgroundImage> images(Background background) {
        return background == null ? List.of() : background.getImages();
    }

    private final class SelectionReveal {
        private final Click click;
        private final StyleableProperty<Background> backgroundProperty;
        private final Timeline animation;
        private Background selected;
        private Background painted;
        private StyleOrigin styleOrigin;

        @SuppressWarnings("unchecked")
        SelectionReveal(Click click, Background selected) {
            this.click = click;
            this.selected = selected;
            backgroundProperty = (StyleableProperty<Background>) click.cell().backgroundProperty();
            styleOrigin = backgroundProperty.getStyleOrigin();
            var progress = new SimpleDoubleProperty();
            progress.addListener((_, _, value) -> paint(value.doubleValue()));
            animation = new Timeline(new KeyFrame(duration, new KeyValue(progress, 1, MaterialEasing.STANDARD)));
            animation.setOnFinished(_ -> stop());
        }

        private void paint(double progress) {
            ListCell<?> cell = click.cell();
            if (reveals.get(cell) != this) return;
            Background current = cell.getBackground();
            if (cell.backgroundProperty().isBound()) {
                stop();
                return;
            }
            if (current != painted) {
                // CSS can resolve a new selected color when hover or focus changes mid-animation.
                selected = current;
                styleOrigin = backgroundProperty.getStyleOrigin();
            }
            if (progress >= 1 || !hasColorFills(selected) || !images(click.background()).equals(images(selected))) {
                stop();
                return;
            }
            if (progress <= 0) {
                painted = click.background();
            } else {
                double x = click.center().getX();
                double y = click.center().getY();
                double radius = Math.max(1, Math.hypot(Math.max(x, cell.getWidth() - x),
                    Math.max(y, cell.getHeight() - y)));
                List<BackgroundFill> fills = new ArrayList<>();
                mask(fills, click.background(), radius, progress, false);
                mask(fills, selected, radius, progress, true);
                painted = new Background(fills, images(selected));
            }
            backgroundProperty.applyStyle(styleOrigin, painted);
        }

        private void mask(List<BackgroundFill> fills, Background source, double radius, double progress,
                          boolean inside) {
            if (source == null) return;
            for (BackgroundFill layer : source.getFills()) {
                Color color = (Color) layer.getFill();
                Color inner = inside ? color : Color.TRANSPARENT;
                Color outer = inside ? Color.TRANSPARENT : color;
                var paint = new RadialGradient(0, 0, click.center().getX(), click.center().getY(), radius,
                    false, CycleMethod.NO_CYCLE, new Stop(0, inner), new Stop(progress, inner),
                    new Stop(progress, outer), new Stop(1, outer));
                fills.add(new BackgroundFill(paint, layer.getRadii(), layer.getInsets()));
            }
        }

        private void stop() {
            reveals.remove(click.cell());
            animation.stop();
            if (!click.cell().backgroundProperty().isBound() && click.cell().getBackground() == painted) {
                backgroundProperty.applyStyle(styleOrigin, selected);
            }
        }
    }
}
