package org.a8043.cwaFX.window;

import cn.hutool.core.io.resource.ResourceUtil;
import cn.hutool.json.JSONObject;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.stage.Screen;
import javafx.stage.Stage;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.a8043.cwaFX.*;
import org.a8043.cwaFX.events.DestroyEvent;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class WindowCreator {
    public static final String LIGHT_STYLE = ResourceUtil.getResource("defaultStyles/light.css").toExternalForm();
    public static final String DARK_STYLE = ResourceUtil.getResource("defaultStyles/dark.css").toExternalForm();

    @Getter(AccessLevel.PACKAGE)
    private final AppContext context;
    private final ObservableList<String> styles = FXCollections.observableArrayList(LIGHT_STYLE);
    private NotificationLocation notificationLocation = NotificationLocation.BOTTOM_RIGHT;
    private int notificationTime = 3000;
    @Getter(AccessLevel.NONE)
    private final List<Window> windows = new ArrayList<>();
    private JSONObject statusJson;
    @Setter(AccessLevel.NONE)
    private boolean disposed;

    public WindowCreator(AppContext context) {
        this.context = context;

        File statusFile = new File(context.getCwaFX().getConfig().getSettingsBaseDir(), "windowStatus.json");
        JSONObject loaded = JsonFileStore.read(statusFile, context.getCwaFX(), WindowStatus.class);
        try {
            for (String name : loaded.keySet()) {
                if (loaded.getJSONObject(name) == null) throw new IllegalArgumentException("Invalid window status: " + name);
                loaded.getJSONObject(name).toBean(WindowStatus.class);
            }
        } catch (RuntimeException failure) {
            JsonFileStore.reportCorruption(statusFile, context.getCwaFX(), WindowStatus.class, failure);
            loaded = new JSONObject();
        }
        statusJson = loaded;
        context.getCwaFX().addOnEvent(e -> {
            if (e instanceof DestroyEvent) {
                disposed = true;
                Throwable failure = null;
                for (Window window : List.copyOf(windows)) {
                    try {
                        window.dispose();
                    } catch (RuntimeException | Error closeFailure) {
                        failure = appendFailure(failure, closeFailure);
                    }
                }
                try {
                    JsonFileStore.write(statusFile, statusJson.toString());
                } catch (RuntimeException | Error writeFailure) {
                    failure = appendFailure(failure, writeFailure);
                }
                if (failure instanceof Error error) throw error;
                if (failure != null) throw new IllegalStateException("One or more window cleanup operations failed", failure);
            }
        });
    }

    private static Throwable appendFailure(Throwable first, Throwable next) {
        if (first == null) return next;
        if (first != next) first.addSuppressed(next);
        return first;
    }

    void updateStatusJson(Window window) {
        statusJson.set(window.getName(), window.getStatus());
    }

    /**
     * Creates an initially hidden window with the platform-default title bar on the FX thread.
     * Equivalent to the options overload with {@link WindowOptions#system()}.
     *
     * @param name          the window's bean name and saved-placement key
     * @param titleKey      the localization key for the initial Stage title
     * @param defaultWidth  default outer width when no usable saved placement exists
     * @param defaultHeight default outer height when no usable saved placement exists
     * @return the newly created, registered window
     * @throws IllegalStateException if called outside the FX thread or this creator is disposed
     * @see #create(String, String, int, int, WindowOptions)
     */
    public Window create(String name, String titleKey, int defaultWidth, int defaultHeight) {
        return create(name, titleKey, defaultWidth, defaultHeight, WindowOptions.system());
    }

    /**
     * Creates an initially hidden window with a fixed title bar mode on the FX thread.
     * Saved placement for {@code name} is restored when usable, with off-screen geometry corrected
     * for the current displays. The result is retained by this creator and registered in the context.
     *
     * <p>NATIVE/CUSTOM require Windows 10/11 and JavaFX 21 internal access. When JavaFX is on
     * the module path and CwaFX on the classpath, export
     * {@code javafx.graphics/com.sun.javafx.stage} and {@code javafx.graphics/com.sun.javafx.tk}
     * to {@code ALL-UNNAMED}; CUSTOM also requires opening
     * {@code javafx.graphics/com.sun.javafx.tk.quantum}. For a named CwaFX module, target its
     * actual module name instead. Failures report the required JVM arguments; unsupported
     * modes or explicit appearance features never silently fall back.
     *
     * <p>Use {@link Window#show()} to display the result and initialize native bindings.
     * A supplied title bar node must not belong to any parent or Scene, and cannot be shared
     * between windows. Do not replace an enhanced window's Scene/root, change its StageStyle
     * or replace its native window procedure.
     *
     * @param name          the window's bean name and saved-placement key
     * @param titleKey      the localization key for the initial Stage title
     * @param defaultWidth  default outer width when no usable saved placement exists
     * @param defaultHeight default outer height when no usable saved placement exists
     * @param options       the non-null title bar configuration
     * @return the newly created, registered window; it is not yet shown
     * @throws NullPointerException          if {@code options} is {@code null}
     * @throws IllegalArgumentException      if custom content is already attached, or CUSTOM mode
     *                                       requests native caption or text colors
     * @throws UnsupportedOperationException if the mode or an explicit appearance feature is unsupported
     * @throws IllegalStateException         if called outside the FX thread, this creator is disposed,
     *                                       or required JavaFX internal access or native capability detection fails
     */
    public Window create(String name, String titleKey, int defaultWidth, int defaultHeight, WindowOptions options) {
        Window.requireFxThread();
        java.util.Objects.requireNonNull(options, "options");
        if (options.getTitleBarMode() != TitleBarMode.SYSTEM) {
            getTitleBarCapabilities().validate(options.getTitleBarMode(), options.getAppearance());
            new JavaFxWindowPeer(options.getTitleBarMode() == TitleBarMode.CUSTOM);
        }
        if (options.getTitleBarContent() != null
            && (options.getTitleBarContent().getParent() != null || options.getTitleBarContent().getScene() != null)) {
            throw new IllegalArgumentException("Title bar content must not already belong to a parent or scene.");
        }
        if (disposed) throw new IllegalStateException("Window creator has been disposed.");
        WindowStatus saved = statusJson.containsKey(name)
            ? statusJson.getJSONObject(name).toBean(WindowStatus.class) : null;
        WindowStatus placement = correctPlacement(saved, defaultWidth, defaultHeight);
        Stage stage = new Stage();
        stage.setTitle(I18n.get(titleKey));
        stage.setX(placement.getX());
        stage.setY(placement.getY());
        stage.setWidth(placement.getWidth());
        stage.setHeight(placement.getHeight());
        stage.setMaximized(placement.isMaximized());

        Window window = new Window(this, name, stage, defaultWidth, defaultHeight, options);
        windows.add(window);
        try {
            context.addBean(new BeanKey(Window.class, name), window);
        } catch (RuntimeException | Error failure) {
            try { window.dispose(); }
            catch (RuntimeException | Error cleanupFailure) {
                if (failure != cleanupFailure) failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
        updateStatusJson(window);
        return window;
    }

    /**
     * Queries documented OS support without creating a window or accessing JavaFX internals.
     * This query does not require the FX thread. A supported mode can still fail at creation
     * or display because of missing module access or a native call failure.
     *
     * @return an immutable snapshot of supported modes and features
     * @throws IllegalStateException if native OS version detection fails
     */
    public TitleBarCapabilities getTitleBarCapabilities() {
        return TitleBarBackend.current().capabilities();
    }

    static WindowStatus correctPlacement(WindowStatus saved, int defaultWidth, int defaultHeight) {
        return WindowPlacement.correct(saved, defaultWidth, defaultHeight,
            Screen.getScreens().stream().map(Screen::getVisualBounds).toList(),
            Screen.getPrimary().getVisualBounds());
    }

    /**
     * Resets matching live windows to their default sizes, centered on the primary screen.
     * Otherwise forgets the saved placement. Must run on the FX thread; changes are saved on exit.
     */
    public void resetWindowPlacement(String name) {
        Window.requireFxThread();
        if (disposed) throw new IllegalStateException("Window creator has been disposed.");
        statusJson.remove(name);
        for (Window window : List.copyOf(windows)) {
            if (java.util.Objects.equals(window.getName(), name)) window.resetPlacement();
        }
    }

    /** Returns a read-only snapshot of windows retained for reuse. */
    public List<Window> getWindows() {
        return List.copyOf(windows);
    }

    void removeWindow(Window window) {
        windows.remove(window);
        context.getWindows().entrySet().removeIf(entry -> entry.getValue() == window);
        context.removeBean(new BeanKey(Window.class, window.getName()), window);
    }

    public void setStyles(String... styles) {
        this.styles.setAll(styles);
        windows.forEach(Window::updateStyle);
    }

    public void addStyle(String style) {
        styles.add(style);
        windows.forEach(Window::updateStyle);
    }

    public void removeStyle(String style) {
        styles.remove(style);
        windows.forEach(Window::updateStyle);
    }

    public static Window findByScene(Scene scene) {
        return CwaFX.getInstance().getContext().getBean(WindowCreator.class, "WindowCreator").getWindows()
            .stream().filter(window -> window.getStage().getScene() == scene).findFirst().orElse(null);
    }
}
