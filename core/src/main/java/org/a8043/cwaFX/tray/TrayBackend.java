package org.a8043.cwaFX.tray;

import java.awt.AWTException;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Consumer;

/** Native tray operations, confined to the AWT event thread. */
interface TrayBackend {
    record Settings(BufferedImage icon, String tooltip, List<TrayMenuItem> items) { }

    interface Registration {
        void update(Settings settings);

        void close();
    }

    Registration open(Settings settings, Runnable click, Consumer<Runnable> menuAction, Runnable lost)
        throws AWTException;
}
