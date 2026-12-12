package org.a8043.cwaFX.examples;

import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import org.a8043.cwaFX.window.*;

/**
 * Compile-checked examples. Call on the FX thread after CwaFX initialization, on Windows.
 */
public final class TitleBarExamples {
    private TitleBarExamples() {
    }

    public static Window nativeColors(WindowCreator windows) {
        TitleBarAppearance appearance = new TitleBarAppearance(TitleBarAppearance.Theme.DARK,
            Color.web("#20242b"), Color.WHITE, null, TitleBarAppearance.Corners.ROUND);
        // Capability query is informational. Unsupported explicit requests always throw.
        Window window = windows.create("native", "window.title", 960, 640,
            WindowOptions.nativeTitleBar(appearance));
        window.show();
        return window;
    }

    public static Window defaultWithSearch(WindowCreator windows) {
        Window window = windows.create("default-custom", "window.title", 960, 640,
            WindowOptions.customTitleBar());
        WindowTitleBar titleBar = (WindowTitleBar) window.getTitleBarContent();
        TextField search = new TextField();
        search.setPromptText("Search");
        titleBar.getContent().getChildren().add(search); // Controls are interactive by default.
        window.show();
        return window;
    }

    public static Window fullyCustom(WindowCreator windows) {
        Label title = new Label();
        TextField search = new TextField();
        HBox bar = new HBox(8, title, search);
        bar.getStyleClass().add("window-title-bar");
        TitleBarRole.set(bar, TitleBarRole.CAPTION);
        TitleBarRole.set(title, TitleBarRole.CAPTION);
        Window window = windows.create("custom", "window.title", 960, 640, WindowOptions.customTitleBar(bar));
        title.textProperty().bind(window.getStage().titleProperty());
        // Windows draws and handles the three buttons; the framework reserves their space.
        window.show();
        return window;
    }
}
