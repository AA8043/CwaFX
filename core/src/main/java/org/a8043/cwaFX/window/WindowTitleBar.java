package org.a8043.cwaFX.window;

import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.Stage;
import lombok.Getter;

import java.util.Objects;

/**
 * Built-in JavaFX content for a CUSTOM title bar, bound to a Stage's title, first icon
 * and focus state. Windows draws and handles the three window buttons outside this component.
 * Add application controls to {@link #getContent()} on the FX thread.
 *
 * <p>CSS hooks are {@code window-title-bar}, {@code window-title-content},
 * {@code window-title} and the {@code inactive} pseudo-class. The icon has the
 * {@link TitleBarRole#SYSTEM_MENU} role; title text and background use
 * {@link TitleBarRole#CAPTION}. Interactive child controls retain ordinary JavaFX input.
 *
 * <p>The framework closes components it creates automatically when replacing content or
 * disposing the window. Callers who construct this component themselves own its lifecycle
 * and must call {@link #close()} when it is no longer needed.
 */
public final class WindowTitleBar extends HBox implements AutoCloseable {
    private static final PseudoClass INACTIVE = PseudoClass.getPseudoClass("inactive");
    private final Stage stage;
    /**
     * The live container for application controls such as search fields or menus. Modify its
     * children on the FX thread. The container grows into the available caption
     * space; native window buttons are outside it.
     */
    @Getter
    private final HBox content = new HBox();
    private final Label title = new Label();
    private final ImageView icon = new ImageView();
    private final ListChangeListener<Image> iconsChanged = change -> updateIcon();
    private final ChangeListener<Boolean> focusChanged = (obs, oldValue, focused) ->
        pseudoClassStateChanged(INACTIVE, !focused);
    private boolean closed;

    /**
     * Creates caption content and installs bindings/listeners for the supplied Stage.
     * This does not attach the component to a window or install a native backend.
     *
     * @param stage the non-null Stage whose title, icon and focus state are observed
     * @throws IllegalStateException if called outside the FX thread
     * @throws NullPointerException  if {@code stage} is {@code null}
     */
    public WindowTitleBar(Stage stage) {
        Window.requireFxThread();
        this.stage = Objects.requireNonNull(stage, "stage");
        getStyleClass().add("window-title-bar");
        setAlignment(Pos.CENTER_LEFT);
        setAccessibleRole(AccessibleRole.TOOL_BAR);
        TitleBarRole.set(this, TitleBarRole.CAPTION);
        icon.setFitWidth(16);
        icon.setFitHeight(16);
        icon.setPreserveRatio(true);
        TitleBarRole.set(icon, TitleBarRole.SYSTEM_MENU);
        title.getStyleClass().add("window-title");
        title.textProperty().bind(stage.titleProperty());
        TitleBarRole.set(title, TitleBarRole.CAPTION);
        content.setAlignment(Pos.CENTER_LEFT);
        content.getStyleClass().add("window-title-content");
        HBox.setHgrow(content, Priority.ALWAYS);
        title.setMinWidth(0);
        content.setMinWidth(0);
        getChildren().addAll(icon, title, content);
        stage.getIcons().addListener(iconsChanged);
        stage.focusedProperty().addListener(focusChanged);
        pseudoClassStateChanged(INACTIVE, !stage.isFocused());
        updateIcon();
    }

    private void updateIcon() {
        icon.setImage(stage.getIcons().isEmpty() ? null : stage.getIcons().getFirst());
        icon.setVisible(icon.getImage() != null);
        icon.setManaged(icon.isVisible());
    }

    /**
     * Removes Stage listeners, unbinds the title and clears application content on the FX thread.
     * Repeated calls have no effect. This does not close or hide the Stage, nor release listeners
     * installed by application controls; the caller manages those resources.
     *
     * @throws IllegalStateException if called outside the FX thread
     */
    @Override
    public void close() {
        Window.requireFxThread();
        if (closed) return;
        closed = true;
        stage.getIcons().removeListener(iconsChanged);
        stage.focusedProperty().removeListener(focusChanged);
        title.textProperty().unbind();
        content.getChildren().clear();
    }
}
