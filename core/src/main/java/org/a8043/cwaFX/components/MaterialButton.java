package org.a8043.cwaFX.components;

import javafx.beans.property.*;
import javafx.css.*;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.control.Skin;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.util.Duration;

import java.util.List;

/**
 * An independent, Button-compatible labeled control with a loading state and configurable ripples.
 * Construct and use on the JavaFX application thread.
 */
public class MaterialButton extends Labeled {
    private static final PseudoClass ARMED = PseudoClass.getPseudoClass("armed");
    private static final PseudoClass LOADING = PseudoClass.getPseudoClass("loading");
    private static final PseudoClass DEFAULT = PseudoClass.getPseudoClass("default");
    private static final PseudoClass CANCEL = PseudoClass.getPseudoClass("cancel");
    private static final Duration DEFAULT_RIPPLE_DURATION = Duration.millis(300);
    private static final StyleablePropertyFactory<MaterialButton> CSS_FACTORY =
        new StyleablePropertyFactory<>(Labeled.getClassCssMetaData());
    private static final CssMetaData<MaterialButton, Boolean> RIPPLE_ENABLED_META =
        CSS_FACTORY.createBooleanCssMetaData("-fx-ripple-enabled", button -> button.rippleEnabled, true, false);
    private static final CssMetaData<MaterialButton, Paint> RIPPLE_COLOR_META =
        CSS_FACTORY.createPaintCssMetaData("-fx-ripple-color", button -> button.rippleColor, Color.WHITE, false);
    private static final CssMetaData<MaterialButton, Duration> RIPPLE_DURATION_META =
        CSS_FACTORY.createDurationCssMetaData("-fx-ripple-duration", button -> button.rippleDuration,
            DEFAULT_RIPPLE_DURATION, false);

    private final ReadOnlyBooleanWrapper armed = new ReadOnlyBooleanWrapper(this, "armed", false) {
        @Override
        protected void invalidated() {
            pseudoClassStateChanged(ARMED, get());
        }
    };
    private final BooleanProperty loading = new SimpleBooleanProperty(this, "loading", false) {
        @Override
        protected void invalidated() {
            pseudoClassStateChanged(LOADING, get());
            if (get()) disarm();
        }
    };
    private final BooleanProperty defaultButton = new SimpleBooleanProperty(this, "defaultButton", false) {
        @Override
        protected void invalidated() {
            pseudoClassStateChanged(DEFAULT, get());
        }
    };
    private final BooleanProperty cancelButton = new SimpleBooleanProperty(this, "cancelButton", false) {
        @Override
        protected void invalidated() {
            pseudoClassStateChanged(CANCEL, get());
        }
    };
    private final StyleableBooleanProperty rippleEnabled = new SimpleStyleableBooleanProperty(
        RIPPLE_ENABLED_META, this, "rippleEnabled", true);
    private final StyleableObjectProperty<Paint> rippleColor = new SimpleStyleableObjectProperty<>(
        RIPPLE_COLOR_META, this, "rippleColor", Color.WHITE);
    private final StyleableObjectProperty<Duration> rippleDuration = new SimpleStyleableObjectProperty<>(
        RIPPLE_DURATION_META, this, "rippleDuration", DEFAULT_RIPPLE_DURATION);
    private final ObjectProperty<EventHandler<ActionEvent>> onAction = new ObjectPropertyBase<>() {
        @Override
        protected void invalidated() {
            setEventHandler(ActionEvent.ACTION, get());
        }

        @Override
        public Object getBean() {
            return MaterialButton.this;
        }

        @Override
        public String getName() {
            return "onAction";
        }
    };

    public MaterialButton() {
        this("");
    }

    public MaterialButton(String text) {
        this(text, null);
    }

    public MaterialButton(String text, Node graphic) {
        super(text, graphic);
        getStyleClass().setAll("button", "material-button");
        setAccessibleRole(AccessibleRole.BUTTON);
        setMnemonicParsing(true);
        ((StyleableProperty<Pos>) alignmentProperty()).applyStyle(null, Pos.CENTER);
        // Mnemonics dispatch ActionEvent directly, so guard that entry point as well as fire().
        addEventFilter(ActionEvent.ACTION, event -> {
            if (isDisabled() || isLoading()) event.consume();
        });
        disabledProperty().addListener(observable -> {
            if (isDisabled()) disarm();
        });
    }

    public final ReadOnlyBooleanProperty armedProperty() {
        return armed.getReadOnlyProperty();
    }

    public final boolean isArmed() {
        return armed.get();
    }

    public void arm() {
        if (!isDisabled() && !isLoading()) armed.set(true);
    }

    public void disarm() {
        armed.set(false);
    }

    /**
     * Fires an action unless disabled or loading.
     */
    public void fire() {
        if (!isDisabled() && !isLoading()) fireEvent(new ActionEvent());
    }

    public final ObjectProperty<EventHandler<ActionEvent>> onActionProperty() {
        return onAction;
    }

    public final EventHandler<ActionEvent> getOnAction() {
        return onAction.get();
    }

    public final void setOnAction(EventHandler<ActionEvent> value) {
        onAction.set(value);
    }

    public final BooleanProperty loadingProperty() {
        return loading;
    }

    public final boolean isLoading() {
        return loading.get();
    }

    public final void setLoading(boolean value) {
        loading.set(value);
    }

    public final BooleanProperty defaultButtonProperty() {
        return defaultButton;
    }

    public final boolean isDefaultButton() {
        return defaultButton.get();
    }

    public final void setDefaultButton(boolean value) {
        defaultButton.set(value);
    }

    public final BooleanProperty cancelButtonProperty() {
        return cancelButton;
    }

    public final boolean isCancelButton() {
        return cancelButton.get();
    }

    public final void setCancelButton(boolean value) {
        cancelButton.set(value);
    }

    public final BooleanProperty rippleEnabledProperty() {
        return rippleEnabled;
    }

    public final boolean isRippleEnabled() {
        return rippleEnabled.get();
    }

    public final void setRippleEnabled(boolean value) {
        rippleEnabled.set(value);
    }

    public final ObjectProperty<Paint> rippleColorProperty() {
        return rippleColor;
    }

    public final Paint getRippleColor() {
        return rippleColor.get();
    }

    public final void setRippleColor(Paint value) {
        rippleColor.set(value);
    }

    public final ObjectProperty<Duration> rippleDurationProperty() {
        return rippleDuration;
    }

    public final Duration getRippleDuration() {
        return rippleDuration.get();
    }

    public final void setRippleDuration(Duration value) {
        rippleDuration.set(value);
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new MaterialButtonSkin(this);
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
        if (action == AccessibleAction.FIRE) fire();
        else super.executeAccessibleAction(action, parameters);
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        Object value = super.queryAccessibleAttribute(attribute, parameters);
        if (attribute == AccessibleAttribute.TEXT && value == null) return getText();
        return value;
    }

    public static List<CssMetaData<? extends Styleable, ?>> getClassCssMetaData() {
        return CSS_FACTORY.getCssMetaData();
    }

    @Override
    public List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
        return getClassCssMetaData();
    }
}
