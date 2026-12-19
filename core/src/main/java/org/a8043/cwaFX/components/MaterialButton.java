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
import java.util.Objects;

/**
 * An independent, Button-compatible labeled control with a loading state and configurable ripples.
 * Construct and use on the JavaFX application thread.
 */
public class MaterialButton extends Labeled {
    /**
     * Visual styles supported by the default skin.
     */
    public enum Variant {
        /**
         * A solid primary-color button.
         */
        FILLED("filled"),
        /**
         * A button with a softer, tinted fill.
         */
        FILLED_TONAL("filled-tonal"),
        /**
         * A surface-colored button with a shadow.
         */
        ELEVATED("elevated"),
        /**
         * A transparent button with an outline.
         */
        OUTLINED("outlined"),
        /**
         * A transparent button without a resting outline.
         */
        TEXT("text");

        private final PseudoClass pseudoClass;

        Variant(String pseudoClass) {
            this.pseudoClass = PseudoClass.getPseudoClass(pseudoClass);
        }
    }

    private static final String USER_AGENT_STYLESHEET =
        MaterialButton.class.getResource("/defaultStyles/material-button-default.css").toExternalForm();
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

    private final ObjectProperty<Variant> variant = new SimpleObjectProperty<>(this, "variant", Variant.FILLED);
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

    /**
     * Creates a button with empty text and no graphic.
     */
    public MaterialButton() {
        this("");
    }

    /**
     * Creates a button with text.
     *
     * @param text the button text
     */
    public MaterialButton(String text) {
        this(text, null);
    }

    /**
     * Creates a button with text and a graphic.
     *
     * @param text the button text
     * @param graphic the optional graphic node
     */
    public MaterialButton(String text, Node graphic) {
        super(text, graphic);
        getStyleClass().setAll("button", "material-button");
        pseudoClassStateChanged(Variant.FILLED.pseudoClass, true);
        variant.addListener((_, previous, current) -> {
            pseudoClassStateChanged(Objects.requireNonNullElse(previous, Variant.FILLED).pseudoClass, false);
            pseudoClassStateChanged(Objects.requireNonNullElse(current, Variant.FILLED).pseudoClass, true);
        });
        setAccessibleRole(AccessibleRole.BUTTON);
        setMnemonicParsing(true);
        ((StyleableProperty<Pos>) alignmentProperty()).applyStyle(null, Pos.CENTER);
        // Mnemonics dispatch ActionEvent directly, so guard that entry point as well as fire().
        addEventFilter(ActionEvent.ACTION, event -> {
            if (isDisabled() || isLoading()) event.consume();
        });
        disabledProperty().addListener(_ -> {
            if (isDisabled()) disarm();
        });
    }

    /**
     * {@return the bindable property for the visual style}
     */
    public final ObjectProperty<Variant> variantProperty() {
        return variant;
    }

    /**
     * {@return the current visual style, with {@code null} resolved to {@link Variant#FILLED}}
     */
    public final Variant getVariant() {
        return Objects.requireNonNullElse(variant.get(), Variant.FILLED);
    }

    /**
     * Changes the visual style of the button.
     *
     * @param value the visual style, or {@code null} for {@link Variant#FILLED}
     */
    public final void setVariant(Variant value) {
        variant.set(Objects.requireNonNullElse(value, Variant.FILLED));
    }

    /** {@return the read-only property indicating whether the button is armed} */
    public final ReadOnlyBooleanProperty armedProperty() {
        return armed.getReadOnlyProperty();
    }

    /** {@return whether the button is armed} */
    public final boolean isArmed() {
        return armed.get();
    }

    /** Arms the button for activation when it is enabled and idle. */
    public void arm() {
        if (!isDisabled() && !isLoading()) armed.set(true);
    }

    /** Clears the armed state. */
    public void disarm() {
        armed.set(false);
    }

    /**
     * Fires an action unless disabled or loading.
     */
    public void fire() {
        if (!isDisabled() && !isLoading()) fireEvent(new ActionEvent());
    }

    /** {@return the property for the action handler} */
    public final ObjectProperty<EventHandler<ActionEvent>> onActionProperty() {
        return onAction;
    }

    /** {@return the action handler, or {@code null} if unset} */
    public final EventHandler<ActionEvent> getOnAction() {
        return onAction.get();
    }

    /**
     * Sets the handler for the button's {@link ActionEvent}.
     *
     * @param value the handler, or {@code null} to clear it
     */
    public final void setOnAction(EventHandler<ActionEvent> value) {
        onAction.set(value);
    }

    /** {@return the property for the loading state} */
    public final BooleanProperty loadingProperty() {
        return loading;
    }

    /** {@return whether the button is loading} */
    public final boolean isLoading() {
        return loading.get();
    }

    /**
     * Sets the loading state. While loading, the default skin shows a spinner and the button suppresses actions.
     *
     * @param value whether to enter the loading state
     */
    public final void setLoading(boolean value) {
        loading.set(value);
    }

    /** {@return the property for the default-button state} */
    public final BooleanProperty defaultButtonProperty() {
        return defaultButton;
    }

    /** {@return whether this button is the default button} */
    public final boolean isDefaultButton() {
        return defaultButton.get();
    }

    /**
     * Sets whether the default skin registers this button for the scene's Enter accelerator.
     *
     * @param value whether this button handles the scene's Enter accelerator
     */
    public final void setDefaultButton(boolean value) {
        defaultButton.set(value);
    }

    /** {@return the property for the cancel-button state} */
    public final BooleanProperty cancelButtonProperty() {
        return cancelButton;
    }

    /** {@return whether this button is the cancel button} */
    public final boolean isCancelButton() {
        return cancelButton.get();
    }

    /**
     * Sets whether the default skin registers this button for the scene's Escape accelerator.
     *
     * @param value whether this button handles the scene's Escape accelerator
     */
    public final void setCancelButton(boolean value) {
        cancelButton.set(value);
    }

    /** {@return the property for the ripple enablement} */
    public final BooleanProperty rippleEnabledProperty() {
        return rippleEnabled;
    }

    /** {@return whether press ripples are enabled} */
    public final boolean isRippleEnabled() {
        return rippleEnabled.get();
    }

    /**
     * Sets whether the default skin shows a ripple on mouse press.
     *
     * @param value whether to show press ripples
     */
    public final void setRippleEnabled(boolean value) {
        rippleEnabled.set(value);
    }

    /** {@return the property for the ripple paint} */
    public final ObjectProperty<Paint> rippleColorProperty() {
        return rippleColor;
    }

    /** {@return the paint used for press ripples} */
    public final Paint getRippleColor() {
        return rippleColor.get();
    }

    /**
     * Sets the paint used for press ripples.
     *
     * @param value the paint to use
     */
    public final void setRippleColor(Paint value) {
        rippleColor.set(value);
    }

    /** {@return the property for the ripple duration} */
    public final ObjectProperty<Duration> rippleDurationProperty() {
        return rippleDuration;
    }

    /** {@return the configured duration of a press ripple} */
    public final Duration getRippleDuration() {
        return rippleDuration.get();
    }

    /**
     * Sets the length of a press ripple. Ripples require a finite, positive duration.
     *
     * @param value the desired duration, or {@code null} to suppress ripples
     */
    public final void setRippleDuration(Duration value) {
        rippleDuration.set(value);
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new MaterialButtonSkin(this);
    }

    @Override
    public String getUserAgentStylesheet() {
        return USER_AGENT_STYLESHEET;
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

    /**
     * Queries an accessibility attribute, with the button label as a fallback for accessible text.
     *
     * @param attribute the requested accessibility attribute
     * @param parameters the arguments for the query
     * @return the value of the attribute, or {@code null} if unavailable
     */
    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        Object value = super.queryAccessibleAttribute(attribute, parameters);
        if (attribute == AccessibleAttribute.TEXT && value == null) return getText();
        return value;
    }

    /** {@return the CSS metadata for MaterialButton, including inherited properties} */
    public static List<CssMetaData<? extends Styleable, ?>> getClassCssMetaData() {
        return CSS_FACTORY.getCssMetaData();
    }

    /** {@return the CSS metadata for this MaterialButton} */
    @Override
    public List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
        return getClassCssMetaData();
    }
}
