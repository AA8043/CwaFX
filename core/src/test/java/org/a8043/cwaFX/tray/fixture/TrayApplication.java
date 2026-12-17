package org.a8043.cwaFX.tray.fixture;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.stage.WindowEvent;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.CwaPlatform;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.tray.TrayMenuItem;
import org.a8043.cwaFX.tray.TrayService;
import org.a8043.cwaFX.window.Window;
import org.a8043.cwaFX.window.WindowCreator;

import java.awt.Canvas;
import java.awt.EventQueue;
import java.awt.SystemTray;
import java.awt.Toolkit;
import java.awt.TrayIcon;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Runs against the application launcher and the desktop tray in a fresh JVM. */
public final class TrayApplication {
    public static void main(String[] args) throws Exception {
        CwaFX.start(TrayApplication.class, args);
        try {
            verifyTray(args[0]);
        } catch (Exception | Error failure) {
            Platform.exit();
            throw failure;
        }
    }

    private static void verifyTray(String mode) throws Exception {
        CwaFX app = CwaFX.getInstance();
        TrayService tray = app.getContext().getBean(TrayService.class, "TrayService");
        WindowCreator windows = app.getContext().getBean(WindowCreator.class, "WindowCreator");
        assertEquals(!mode.equals("disabled"), app.getConfig().getSystemTray().enabled());
        Window window = CwaPlatform.runOnFxThread(() -> {
            Window created = windows.create("main", "main", 400, 300);
            created.show();
            return created;
        });

        CountDownLatch destroyed = new CountDownLatch(1);
        app.addOnEvent(event -> {
            if (event instanceof DestroyEvent) destroyed.countDown();
        });

        boolean supported = onAwt(SystemTray::isSupported);
        boolean nativeRegistration = supported && !mode.equals("disabled");
        if (nativeRegistration) {
            var active = new CountDownLatch(1);
            CwaPlatform.runOnFxThread(() -> {
                if (tray.isActive()) active.countDown();
                tray.activeProperty().addListener((_, _, value) -> {
                    if (value) active.countDown();
                });
            });
            assertTrue(active.await(5, TimeUnit.SECONDS), "app.json must register the tray automatically");
            verifyNativeIcon();
        } else {
            assertFalse(CwaPlatform.runOnFxThread(tray::isActive));
            if (mode.equals("headless")) {
                var result = app.getContext().runOnFxThread(tray::enable);
                assertFalse(result.toCompletableFuture().get(5, TimeUnit.SECONDS));
            }
        }

        if (mode.equals("click") && nativeRegistration) {
            verifyNativeActions(tray, window);
            System.out.println("native tray actions verified");
        } else {
            if (mode.equals("click")) System.out.println("desktop tray unavailable");
            CwaPlatform.runOnFxThread(() -> {
                assertTrue(Platform.isImplicitExit());
                Event.fireEvent(window.getStage(), new WindowEvent(window.getStage(), WindowEvent.WINDOW_CLOSE_REQUEST));
            });
        }
        assertTrue(destroyed.await(8, TimeUnit.SECONDS));
        if (supported) assertEquals(0, onAwt(() -> SystemTray.getSystemTray().getTrayIcons().length));
    }

    private static void verifyNativeIcon() throws Exception {
        onAwt(() -> {
            TrayIcon icon = systemTrayIcon();
            assertEquals("Configured tooltip", icon.getToolTip());
            assertEquals(0xFF00FF00, ((BufferedImage) icon.getImage()).getRGB(0, 0));
            return null;
        });
    }

    private static void verifyNativeActions(TrayService tray, Window window) throws Exception {
        CountDownLatch clicked = new CountDownLatch(1);
        CwaPlatform.runOnFxThread(() -> {
            tray.setOnClick(() -> {
                window.show();
                clicked.countDown();
            });
            tray.setMenuItems(List.of(new TrayMenuItem("Exit", CwaPlatform::exit)));
            WritableImage image = new WritableImage(3, 4);
            image.getPixelWriter().setColor(0, 0, Color.RED);
            tray.setIcon(image);
            tray.setTooltip("Updated tooltip");
            Platform.setImplicitExit(false);
            window.getStage().hide();
            return null;
        });
        assertFalse(CwaPlatform.runOnFxThread(window.getStage()::isShowing));
        onAwt(() -> {
            TrayIcon icon = systemTrayIcon();
            assertEquals("Updated tooltip", icon.getToolTip());
            assertEquals(0xFFFF0000, ((BufferedImage) icon.getImage()).getRGB(0, 0));
            MouseEvent event = new MouseEvent(new Canvas(), MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, 0, 0, 1, false, MouseEvent.BUTTON1);
            event.setSource(icon);
            Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(event);
            return null;
        });
        assertTrue(clicked.await(5, TimeUnit.SECONDS));
        assertTrue(CwaPlatform.runOnFxThread(window.getStage()::isShowing));
        onAwt(() -> {
            var item = systemTrayIcon().getPopupMenu().getItem(0);
            assertEquals("Exit", item.getLabel());
            Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(
                new ActionEvent(item, ActionEvent.ACTION_PERFORMED, "Exit"));
            return null;
        });
    }

    private static TrayIcon systemTrayIcon() {
        TrayIcon[] icons = SystemTray.getSystemTray().getTrayIcons();
        assertEquals(1, icons.length);
        return icons[0];
    }

    private static <T> T onAwt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        EventQueue.invokeLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
