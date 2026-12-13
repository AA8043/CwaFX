package org.a8043.cwaFX.components;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.*;
import javafx.beans.value.ChangeListener;
import javafx.css.*;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.*;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.StrokeType;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.List;

/**
 * A Material-style toggle with optional label text, a tooltip, and animated selection changes.
 */
public final class MaterialSwitch extends Region {
    private static final double DEFAULT_WIDTH = 52;
    private static final double DEFAULT_HEIGHT = 32;
    private static final double LABEL_GAP = 12;
    private static final Paint DEFAULT_COLOR = Color.web("#0071ff");
    private static final Paint DEFAULT_TRACK_COLOR = Color.web("#e0e3e7");
    private static final Paint DEFAULT_THUMB_COLOR = Color.WHITE;
    private static final Paint DEFAULT_UNSELECTED_THUMB_COLOR = Color.web("#74777f");
    private static final Duration ANIMATION_DURATION = Duration.millis(200);
    private static final Interpolator MATERIAL_EASE = Interpolator.SPLINE(0.4, 0.0, 0.2, 1.0);
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

    private static final StyleablePropertyFactory<MaterialSwitch> CSS_FACTORY =
        new StyleablePropertyFactory<>(Region.getClassCssMetaData());

    private static final CssMetaData<MaterialSwitch, Paint> COLOR_META = CSS_FACTORY.createPaintCssMetaData(
        "-fx-switch-color", control -> control.color, DEFAULT_COLOR, false);
    private static final CssMetaData<MaterialSwitch, Paint> TRACK_COLOR_META = CSS_FACTORY.createPaintCssMetaData(
        "-fx-switch-track-color", control -> control.trackColor, DEFAULT_TRACK_COLOR, false);
    private static final CssMetaData<MaterialSwitch, Paint> THUMB_COLOR_META = CSS_FACTORY.createPaintCssMetaData(
        "-fx-switch-thumb-color", control -> control.thumbColor, DEFAULT_THUMB_COLOR, false);
    private static final CssMetaData<MaterialSwitch, Paint> UNSELECTED_THUMB_COLOR_META = CSS_FACTORY.createPaintCssMetaData(
        "-fx-switch-unselected-thumb-color", control -> control.unselectedThumbColor,
        DEFAULT_UNSELECTED_THUMB_COLOR, false);

    private final StyleableObjectProperty<Paint> color = new SimpleStyleableObjectProperty<>(
        COLOR_META, this, "color", DEFAULT_COLOR);
    private final StyleableObjectProperty<Paint> trackColor = new SimpleStyleableObjectProperty<>(
        TRACK_COLOR_META, this, "trackColor", DEFAULT_TRACK_COLOR);
    private final StyleableObjectProperty<Paint> thumbColor = new SimpleStyleableObjectProperty<>(
        THUMB_COLOR_META, this, "thumbColor", DEFAULT_THUMB_COLOR);
    private final StyleableObjectProperty<Paint> unselectedThumbColor = new SimpleStyleableObjectProperty<>(
        UNSELECTED_THUMB_COLOR_META, this, "unselectedThumbColor", DEFAULT_UNSELECTED_THUMB_COLOR);

    private final Rectangle track = new Rectangle();
    private final Circle stateLayer = new Circle();
    private final Circle thumb = new Circle();
    private final Label label = new Label();
    private final Timeline animation = new Timeline();
    private final StringProperty text = new SimpleStringProperty(this, "text", "");
    private final ObjectProperty<Tooltip> tooltip = new SimpleObjectProperty<>(this, "tooltip");
    private final DoubleProperty progress = new SimpleDoubleProperty(this, "progress", 0);
    private final BooleanProperty selected = new SimpleBooleanProperty(this, "selected", false);
    private final BooleanProperty animated = new SimpleBooleanProperty(this, "animated", true);
    private final ObjectProperty<EventHandler<ActionEvent>> onAction = new ObjectPropertyBase<>() {
        @Override
        protected void invalidated() {
            setEventHandler(ActionEvent.ACTION, get());
        }

        @Override
        public Object getBean() {
            return MaterialSwitch.this;
        }

        @Override
        public String getName() {
            return "onAction";
        }
    };

    private Window observedWindow;
    private final ChangeListener<Boolean> showingListener = (_, _, _) -> finishAnimation();
    private final ChangeListener<Window> windowListener = (_, _, newValue) -> observeWindow(newValue);
    private boolean mouseArmed;
    private KeyCode armedKey;
    private double preferredSwitchHeight = DEFAULT_HEIGHT;

    /** Creates an unselected switch with no label text. */
    public MaterialSwitch() {
        this(false);
    }

    /**
     * Creates a switch with the specified initial state.
     *
     * @param selected whether the switch starts selected
     */
    public MaterialSwitch(boolean selected) {
        getStyleClass().add("material-switch");
        setMinSize(0, 0);
        setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        setFocusTraversable(true);
        setCursor(Cursor.HAND);
        setPickOnBounds(true);
        setAccessibleRole(AccessibleRole.TOGGLE_BUTTON);

        track.getStyleClass().add("switch-track");
        stateLayer.getStyleClass().add("switch-state-layer");
        thumb.getStyleClass().add("switch-thumb");
        label.getStyleClass().add("switch-label");
        label.setManaged(false);
        label.setMouseTransparent(true);
        label.setVisible(false);
        label.textProperty().bind(text);
        label.fontProperty().addListener(_ -> requestLayout());
        track.setStrokeType(StrokeType.INSIDE);
        for (var shape : List.of(track, stateLayer, thumb)) {
            shape.setManaged(false);
            shape.setMouseTransparent(true);
        }
        getChildren().addAll(track, stateLayer, thumb, label);

        text.addListener(_ -> {
            requestLayout();
            notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        });
        tooltip.addListener((_, oldValue, newValue) -> {
            if (oldValue != null) Tooltip.uninstall(this, oldValue);
            if (newValue != null) Tooltip.install(this, newValue);
        });

        progress.addListener(_ -> requestLayout());
        for (var property : List.of(color, trackColor, thumbColor, unselectedThumbColor)) {
            property.addListener(_ -> requestLayout());
        }
        this.selected.addListener((_, _, newValue) -> {
            pseudoClassStateChanged(SELECTED, newValue);
            notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
            updateSelection();
        });
        animated.addListener((_, _, newValue) -> {
            if (!newValue) finishAnimation();
        });
        visibleProperty().addListener((_, _, _) -> finishAnimation());
        disabledProperty().addListener((_, _, newValue) -> {
            mouseArmed = false;
            armedKey = null;
            finishAnimation();
            track.setOpacity(newValue ? 0.38 : 1);
            thumb.setOpacity(newValue ? 0.38 : 1);
        });
        hoverProperty().addListener(_ -> requestLayout());
        pressedProperty().addListener(_ -> requestLayout());
        focusedProperty().addListener((_, _, newValue) -> {
            if (!newValue) armedKey = null;
            requestLayout();
        });
        sceneProperty().addListener((_, oldScene, newScene) -> observeScene(oldScene, newScene));

        addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.PRIMARY && !isDisabled()) {
                mouseArmed = true;
                requestFocus();
                event.consume();
            }
        });
        addEventHandler(MouseEvent.MOUSE_RELEASED, event -> {
            if (event.getButton() == MouseButton.PRIMARY && mouseArmed) {
                mouseArmed = false;
                if (contains(event.getX(), event.getY())) fire();
                event.consume();
            }
        });
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (isActivationKey(event.getCode()) && !isDisabled()) {
                if (armedKey == null) {
                    armedKey = event.getCode();
                    requestLayout();
                }
                event.consume();
            }
        });
        addEventHandler(KeyEvent.KEY_RELEASED, event -> {
            if (isActivationKey(event.getCode()) && armedKey == event.getCode()) {
                armedKey = null;
                requestLayout();
                fire();
                event.consume();
            }
        });

        setSelected(selected);
    }

    /**
     * Creates an unselected switch with a custom preferred track height.
     *
     * @param size the preferred track height in logical pixels
     */
    public MaterialSwitch(double size) {
        this();
        preferredSwitchHeight = size;
    }

    /**
     * Creates an unselected switch with a label.
     *
     * @param text the label text, with {@code null} treated as empty
     */
    public MaterialSwitch(String text) {
        this();
        setText(text);
    }

    private static boolean isActivationKey(KeyCode code) {
        return code == KeyCode.SPACE || code == KeyCode.ENTER;
    }

    private void updateSelection() {
        double start = progress.get();
        animation.stop();
        double target = isSelected() ? 1 : 0;
        if (isAnimated() && !isDisabled() && isVisible() && observedWindow != null && observedWindow.isShowing()) {
            animation.getKeyFrames().setAll(
                new KeyFrame(Duration.ZERO, new KeyValue(progress, start)),
                new KeyFrame(ANIMATION_DURATION, new KeyValue(progress, target, MATERIAL_EASE)));
            animation.playFromStart();
        } else {
            progress.set(target);
        }
    }

    private void finishAnimation() {
        animation.stop();
        progress.set(isSelected() ? 1 : 0);
        requestLayout();
    }

    private void observeScene(Scene oldScene, Scene newScene) {
        if (oldScene != null) oldScene.windowProperty().removeListener(windowListener);
        if (newScene != null) newScene.windowProperty().addListener(windowListener);
        observeWindow(newScene == null ? null : newScene.getWindow());
    }

    private void observeWindow(Window window) {
        if (observedWindow != null) observedWindow.showingProperty().removeListener(showingListener);
        observedWindow = window;
        if (observedWindow != null) observedWindow.showingProperty().addListener(showingListener);
        finishAnimation();
    }

    @Override
    protected void layoutChildren() {
        double left = getInsets().getLeft();
        double top = getInsets().getTop();
        double width = Math.max(0, getWidth() - left - getInsets().getRight());
        double height = Math.max(0, getHeight() - top - getInsets().getBottom());
        double labelWidth = hasText() ? Math.min(label.prefWidth(-1), Math.max(0,
            width - preferredSwitchHeight * DEFAULT_WIDTH / DEFAULT_HEIGHT - LABEL_GAP)) : 0;
        double gap = labelWidth > 0 ? LABEL_GAP : 0;
        double scale = Math.min(Math.max(0, width - labelWidth - gap) / DEFAULT_WIDTH, height / DEFAULT_HEIGHT);
        double trackWidth = DEFAULT_WIDTH * scale;
        double trackHeight = DEFAULT_HEIGHT * scale;
        double x = left + (width - trackWidth - gap - labelWidth) / 2;
        double y = top + (height - trackHeight) / 2;
        double fraction = progress.get();

        double labelHeight = Math.min(height, label.prefHeight(labelWidth));
        label.setVisible(labelWidth > 0);
        label.resizeRelocate(x + trackWidth + gap, top + (height - labelHeight) / 2, labelWidth, labelHeight);

        track.setX(x);
        track.setY(y);
        track.setWidth(trackWidth);
        track.setHeight(trackHeight);
        track.setArcWidth(trackHeight);
        track.setArcHeight(trackHeight);
        track.setStrokeWidth(2 * scale);
        track.setFill(interpolate(getTrackColor(), getColor(), fraction));
        track.setStroke(interpolate(getUnselectedThumbColor(), getColor(), fraction));

        thumb.setCenterX(x + (16 + 20 * fraction) * scale);
        thumb.setCenterY(y + trackHeight / 2);
        thumb.setRadius((8 + 4 * fraction) * scale);
        thumb.setFill(interpolate(getUnselectedThumbColor(), getThumbColor(), fraction));

        stateLayer.setCenterX(thumb.getCenterX());
        stateLayer.setCenterY(thumb.getCenterY());
        stateLayer.setRadius(thumb.getRadius() + 4 * scale);
        stateLayer.setFill(thumb.getFill());
        stateLayer.setOpacity(isDisabled() ? 0 : isFocused() || isPressed() || armedKey != null ? 0.12 : isHover() ? 0.08 : 0);
    }

    private static Paint interpolate(Paint from, Paint to, double fraction) {
        if (from instanceof Color start && to instanceof Color end) {
            return start.interpolate(end, fraction);
        }
        return fraction < 0.5 ? from : to;
    }

    @Override
    protected double computePrefWidth(double height) {
        double labelWidth = hasText() ? LABEL_GAP + label.prefWidth(-1) : 0;
        return getInsets().getLeft() + preferredSwitchHeight * DEFAULT_WIDTH / DEFAULT_HEIGHT
            + labelWidth + getInsets().getRight();
    }

    @Override
    protected double computePrefHeight(double width) {
        double contentHeight = hasText() ? Math.max(preferredSwitchHeight, label.prefHeight(-1))
            : preferredSwitchHeight;
        return getInsets().getTop() + contentHeight + getInsets().getBottom();
    }

    private boolean hasText() {
        return getText() != null && !getText().isEmpty();
    }

    /**
     * Toggles selection and then fires an {@link ActionEvent} when the switch is enabled and its selected property
     * is writable.
     */
    public void fire() {
        if (!isDisabled() && !selected.isBound()) {
            setSelected(!isSelected());
            fireEvent(new ActionEvent(this, this));
        }
    }

    /**
     * Queries an accessibility attribute, including the selected state and a label fallback for accessible text.
     *
     * @param attribute the requested accessibility attribute
     * @param parameters the arguments for the query
     * @return the value of the attribute, or {@code null} if unavailable
     */
    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        if (attribute == AccessibleAttribute.TEXT && getAccessibleText() == null && hasText()) {
            return getText();
        }
        return attribute == AccessibleAttribute.SELECTED ? isSelected()
            : super.queryAccessibleAttribute(attribute, parameters);
    }

    /**
     * Performs a {@link AccessibleAction#FIRE FIRE} action through {@link #fire()} and delegates other actions to
     * the superclass.
     *
     * @param action the requested accessibility action
     * @param parameters the arguments for the action
     */
    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
        if (action == AccessibleAction.FIRE) fire();
        else super.executeAccessibleAction(action, parameters);
    }

    /** {@return the CSS metadata for MaterialSwitch, including inherited properties} */
    public static List<CssMetaData<? extends Styleable, ?>> getClassCssMetaData() {
        return CSS_FACTORY.getCssMetaData();
    }

    /** {@return the CSS metadata for this MaterialSwitch} */
    @Override
    public List<CssMetaData<? extends Styleable, ?>> getCssMetaData() {
        return getClassCssMetaData();
    }

    /** {@return the selected state property} */
    public BooleanProperty selectedProperty() {
        return selected;
    }

    /** {@return the label text property} */
    public StringProperty textProperty() {
        return text;
    }

    /** {@return the text displayed beside the switch} */
    public String getText() {
        return text.get();
    }

    /**
     * Sets the text displayed beside the switch.
     *
     * @param value the label text, with {@code null} treated as empty
     */
    public void setText(String value) {
        text.set(value == null ? "" : value);
    }

    /** {@return the tooltip property} */
    public ObjectProperty<Tooltip> tooltipProperty() {
        return tooltip;
    }

    /** {@return the installed tooltip, or {@code null} if unset} */
    public Tooltip getTooltip() {
        return tooltip.get();
    }

    /**
     * Replaces the tooltip installed on the switch.
     *
     * @param value the tooltip, or {@code null} to remove it
     */
    public void setTooltip(Tooltip value) {
        tooltip.set(value);
    }

    /** {@return whether the switch is selected} */
    public boolean isSelected() {
        return selected.get();
    }

    /**
     * Updates the selected state without firing an action event.
     *
     * @param value whether the switch should be selected
     */
    public void setSelected(boolean value) {
        selected.set(value);
    }

    /** {@return the property controlling selection animation} */
    public BooleanProperty animatedProperty() {
        return animated;
    }

    /** {@return whether selection changes can animate} */
    public boolean isAnimated() {
        return animated.get();
    }

    /**
     * Controls whether selection changes animate when the switch is visible and enabled in a showing window.
     *
     * @param value whether to enable selection animation
     */
    public void setAnimated(boolean value) {
        animated.set(value);
    }

    /** {@return the styleable property for the selected track fill and outline} */
    public ObjectProperty<Paint> colorProperty() {
        return color;
    }

    /** {@return the selected track fill and outline} */
    public Paint getColor() {
        return color.get();
    }

    /**
     * Sets the selected track fill and outline.
     *
     * @param value the paint to use
     */
    public void setColor(Paint value) {
        color.set(value);
    }

    /** {@return the styleable property for the unselected track fill} */
    public ObjectProperty<Paint> trackColorProperty() {
        return trackColor;
    }

    /** {@return the unselected track fill} */
    public Paint getTrackColor() {
        return trackColor.get();
    }

    /**
     * Sets the unselected track fill.
     *
     * @param value the paint to use
     */
    public void setTrackColor(Paint value) {
        trackColor.set(value);
    }

    /** {@return the styleable property for the selected thumb paint} */
    public ObjectProperty<Paint> thumbColorProperty() {
        return thumbColor;
    }

    /** {@return the selected thumb paint} */
    public Paint getThumbColor() {
        return thumbColor.get();
    }

    /**
     * Sets the selected thumb paint.
     *
     * @param value the paint to use
     */
    public void setThumbColor(Paint value) {
        thumbColor.set(value);
    }

    /** {@return the styleable property for the unselected thumb and track outline paint} */
    public ObjectProperty<Paint> unselectedThumbColorProperty() {
        return unselectedThumbColor;
    }

    /** {@return the unselected thumb and track outline paint} */
    public Paint getUnselectedThumbColor() {
        return unselectedThumbColor.get();
    }

    /**
     * Sets the unselected thumb and track outline paint.
     *
     * @param value the paint to use
     */
    public void setUnselectedThumbColor(Paint value) {
        unselectedThumbColor.set(value);
    }

    /** {@return the action handler property} */
    public ObjectProperty<EventHandler<ActionEvent>> onActionProperty() {
        return onAction;
    }

    /** {@return the action handler, or {@code null} if unset} */
    public EventHandler<ActionEvent> getOnAction() {
        return onAction.get();
    }

    /**
     * Sets the handler for actions generated by {@link #fire()}.
     *
     * @param value the handler, or {@code null} to clear it
     */
    public void setOnAction(EventHandler<ActionEvent> value) {
        onAction.set(value);
    }
}
