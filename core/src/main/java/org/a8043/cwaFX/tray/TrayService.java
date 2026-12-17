package org.a8043.cwaFX.tray;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.AppConfig.SystemTrayConfig;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.events.DestroyEvent;

import java.awt.AWTError;
import java.awt.AWTException;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import javax.imageio.ImageIO;

/**
 * Manages the application's system tray icon. Call its methods on the JavaFX application thread.
 * The framework registers one instance under the bean name {@code TrayService}.
 */
@Slf4j
public final class TrayService {
    private final AppContext context;
    private final Class<?> entryClass;
    private final SystemTrayConfig defaults;
    private final TrayBackend backend;
    private final ReadOnlyBooleanWrapper active = new ReadOnlyBooleanWrapper(this, "active");

    private BufferedImage defaultIcon;
    private BufferedImage icon;
    private String tooltip;
    private List<TrayMenuItem> items = List.of();
    private Runnable onClick;
    private Session session;
    private boolean closed;

    /**
     * Creates the tray service for an application. Use the registered bean in application code.
     *
     * @param app the application that owns this service
     */
    public TrayService(CwaFX app) {
        this(app, new AwtTrayBackend());
    }

    TrayService(CwaFX app, TrayBackend backend) {
        context = app.getContext();
        entryClass = app.getClazz();
        defaults = app.getConfig().getSystemTray();
        this.backend = backend;
        app.addOnEvent(event -> {
            if (event instanceof DestroyEvent) {
                closed = true;
                onClick = null;
                items = List.of();
                stopSession();
            }
        });
    }

    /**
     * Registers the icon asynchronously. Repeated calls share the current registration.
     * Never block the JavaFX thread waiting for this result.
     *
     * @return {@code true} once the icon is registered, or {@code false} if the tray is unavailable,
     *         registration fails or is cancelled
     */
    public CompletionStage<Boolean> enable() {
        requireRunning();
        if (session != null) return session.result;
        TrayBackend.Settings settings = settings();
        Session next = new Session();
        session = next;
        try {
            EventQueue.invokeLater(() -> next.open(settings));
        } catch (RuntimeException | AWTError failure) {
            log.warn("Unable to start the system tray", failure);
            session = null;
            next.ready.complete(false);
        }
        return next.result;
    }

    /** Cancels pending registration or schedules removal of the current icon. */
    public void disable() {
        requireFxThread();
        stopSession();
    }

    /** {@return whether the icon is currently registered} */
    public boolean isActive() {
        requireFxThread();
        return active.get();
    }

    /** {@return the registration state, including loss of the desktop tray} */
    public ReadOnlyBooleanProperty activeProperty() {
        requireFxThread();
        return active.getReadOnlyProperty();
    }

    /**
     * Sets the callback for a primary mouse click reported by the desktop.
     *
     * @param action the callback, or {@code null} to clear it
     */
    public void setOnClick(Runnable action) {
        requireRunning();
        onClick = action;
    }

    /**
     * Sets the tray icon image.
     *
     * @param image a loaded JavaFX image, or {@code null} to restore the configured default
     * @throws IllegalArgumentException if the supplied image has no readable pixels
     */
    public void setIcon(Image image) {
        requireRunning();
        icon = image == null ? null : copyImage(image);
        update();
    }

    /**
     * Sets the tooltip.
     *
     * @param tooltip the new text, an empty string to clear it, or {@code null} to restore the default
     */
    public void setTooltip(String tooltip) {
        requireRunning();
        this.tooltip = tooltip;
        update();
    }

    /**
     * Replaces the entire menu.
     *
     * @param items the entries in display order, or an empty list to remove the menu
     */
    public void setMenuItems(List<TrayMenuItem> items) {
        requireRunning();
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        update();
    }

    private void update() {
        Session current = session;
        if (current != null) {
            TrayBackend.Settings settings = settings();
            EventQueue.invokeLater(() -> current.update(settings));
        }
    }

    private void stopSession() {
        Session current = session;
        if (current == null) return;
        session = null;
        current.cancelled = true;
        EventQueue.invokeLater(current::close);
        active.set(false);
        current.ready.complete(false);
    }

    private void fireAction(Session source, Runnable action) {
        context.dispatchOnFxThread(() -> {
            if (session == source && active.get()) {
                try {
                    action.run();
                } catch (RuntimeException | Error failure) {
                    log.error("System tray action failed", failure);
                }
            }
        });
    }

    private TrayBackend.Settings settings() {
        if (icon == null && defaultIcon == null) defaultIcon = loadDefaultIcon();
        String text = tooltip == null ? defaults.tooltip() : tooltip;
        return new TrayBackend.Settings(icon == null ? defaultIcon : icon,
            text == null || text.isEmpty() ? null : text, items);
    }

    private BufferedImage loadDefaultIcon() {
        String path = defaults.icon();
        if (path != null) {
            try (var resource = entryClass.getResourceAsStream(path.startsWith("/") ? path : "/" + path)) {
                if (resource != null) {
                    BufferedImage image = ImageIO.read(resource);
                    if (image != null) return image;
                }
                log.warn("Unable to load system tray icon: {}", path);
            } catch (IOException | RuntimeException failure) {
                log.warn("Unable to load system tray icon: {}", path, failure);
            }
        }
        BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(0x2962A3));
            graphics.fillRoundRect(1, 3, 30, 26, 5, 5);
            graphics.setColor(Color.WHITE);
            graphics.fillRect(5, 12, 22, 13);
            graphics.fillRect(5, 7, 3, 3);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static BufferedImage copyImage(Image image) {
        var reader = image.getPixelReader();
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        if (reader == null || width < 1 || height < 1) {
            throw new IllegalArgumentException("System tray icon must be a loaded, readable image.");
        }
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] pixels = ((DataBufferInt) copy.getRaster().getDataBuffer()).getData();
        reader.getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        return copy;
    }

    private static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("System tray operations require the JavaFX application thread.");
        }
    }

    private void requireRunning() {
        requireFxThread();
        if (closed || context.isFxStopping()) throw new IllegalStateException("System tray service is closed.");
    }

    private final class Session {
        private final CompletableFuture<Boolean> ready = new CompletableFuture<>();
        private final CompletionStage<Boolean> result = ready.minimalCompletionStage();
        private volatile boolean cancelled;
        private TrayBackend.Registration registration;

        private void open(TrayBackend.Settings settings) {
            if (cancelled) return;
            try {
                registration = backend.open(settings, () -> fireAction(this, () -> {
                    if (onClick != null) onClick.run();
                }), action -> fireAction(this, action), this::lost);
            } catch (AWTException | RuntimeException | AWTError failure) {
                log.warn("Unable to register the system tray icon", failure);
            }
            boolean registered = registration != null;
            context.dispatchOnFxThread(() -> {
                if (session != this) return;
                if (registered) {
                    active.set(true);
                    ready.complete(true);
                } else {
                    stopSession();
                }
            });
        }

        private void lost() {
            context.dispatchOnFxThread(() -> {
                if (session == this) stopSession();
            });
        }

        private void update(TrayBackend.Settings settings) {
            if (cancelled || registration == null) return;
            try {
                registration.update(settings);
            } catch (RuntimeException | AWTError failure) {
                log.warn("Unable to update the system tray icon", failure);
            }
        }

        private void close() {
            if (registration == null) return;
            try {
                registration.close();
            } catch (RuntimeException | AWTError failure) {
                log.warn("Unable to remove the system tray icon", failure);
            } finally {
                registration = null;
            }
        }
    }
}
