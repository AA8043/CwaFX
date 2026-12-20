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
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.config.ConfigurationFile;
import org.a8043.cwaFX.config.JsonFileStore;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.i18n.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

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

        ConfigurationFile configuration = context.getCwaFX().getConfig().windowStatusFile();
        JSONObject loaded = JsonFileStore.readConfiguration(configuration, context.getCwaFX(), WindowStatus.class);
        try {
            for (String name : loaded.keySet()) {
                if (loaded.getJSONObject(name) == null) throw new IllegalArgumentException("Invalid window status: " + name);
                loaded.getJSONObject(name).toBean(WindowStatus.class);
            }
        } catch (RuntimeException failure) {
            JsonFileStore.reportConfigurationCorruption(configuration, context.getCwaFX(), WindowStatus.class, failure);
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
                    context.getCwaFX().saveConfiguration(configuration, statusJson.toString());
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
     * Creates and registers an initially hidden window on the FX thread, restoring its saved placement.
     *
     * <p>NATIVE mode requires Windows 10/11 and JavaFX internal access. When JavaFX is on
     * the module path, export {@code javafx.graphics/com.sun.javafx.stage} and
     * {@code javafx.graphics/com.sun.javafx.tk} to the CwaFX module, or to {@code ALL-UNNAMED}
     * when CwaFX runs on the classpath. Use {@link Window#show()} to display a NATIVE window.
     *
     * @param name          the window's bean name and saved-placement key
     * @param titleKey      the localization key for the initial Stage title
     * @param defaultWidth  default outer width when no usable saved placement exists
     * @param defaultHeight default outer height when no usable saved placement exists
     * @param options       the non-null title bar configuration
     * @return the newly created, registered window; it is not yet shown
     * @throws NullPointerException          if {@code options} is {@code null}
     * @throws UnsupportedOperationException if the mode or an explicit appearance feature is unsupported
     * @throws IllegalStateException         if called outside the FX thread, this creator is disposed,
     *                                       or required JavaFX internal access or native capability detection fails
     */
    public Window create(String name, String titleKey, int defaultWidth, int defaultHeight, WindowOptions options) {
        Window.requireFxThread();
        Objects.requireNonNull(options, "options");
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
            if (Objects.equals(window.getName(), name)) window.resetPlacement();
        }
    }

    /** Returns a read-only snapshot of windows retained for reuse. */
    public List<Window> getWindows() {
        return List.copyOf(windows);
    }

    void removeWindow(Window window) {
        windows.remove(window);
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
