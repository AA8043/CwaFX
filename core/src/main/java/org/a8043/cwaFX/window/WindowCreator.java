package org.a8043.cwaFX.window;

import cn.hutool.core.io.resource.ResourceUtil;
import cn.hutool.json.JSONObject;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.Screen;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.BeanKey;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.I18n;
import org.a8043.cwaFX.JsonFileStore;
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

    public Window create(String name, String titleKey, int defaultWidth, int defaultHeight) {
        Window.requireFxThread();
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

        Window window = new Window(this, name, stage, defaultWidth, defaultHeight);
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
