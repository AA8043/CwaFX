package org.a8043.cwaFX.tray;

import java.awt.AWTException;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeListener;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

final class AwtTrayBackend implements TrayBackend {
    @Override
    public Registration open(Settings settings, Runnable click, Consumer<Runnable> menuAction, Runnable lost)
        throws AWTException {
        if (!SystemTray.isSupported()) return null;
        SystemTray tray = SystemTray.getSystemTray();
        TrayIcon icon = new TrayIcon(settings.icon(), settings.tooltip(), menu(settings.items(), menuAction));
        icon.setImageAutoSize(true);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1 && !event.isPopupTrigger()) click.run();
            }
        };
        icon.addMouseListener(mouse);
        tray.add(icon);

        PropertyChangeListener availability = event -> {
            if (event.getNewValue() == null) lost.run();
        };
        PropertyChangeListener icons = event -> {
            if (!Arrays.asList(tray.getTrayIcons()).contains(icon)) lost.run();
        };
        tray.addPropertyChangeListener("systemTray", availability);
        tray.addPropertyChangeListener("trayIcons", icons);
        return new Registration() {
            private Settings previous = settings;

            @Override
            public void update(Settings next) {
                if (previous.icon() != next.icon()) icon.setImage(next.icon());
                if (!Objects.equals(previous.tooltip(), next.tooltip())) icon.setToolTip(next.tooltip());
                if (!previous.items().equals(next.items())) icon.setPopupMenu(menu(next.items(), menuAction));
                previous = next;
            }

            @Override
            public void close() {
                tray.removePropertyChangeListener("systemTray", availability);
                tray.removePropertyChangeListener("trayIcons", icons);
                icon.removeMouseListener(mouse);
                tray.remove(icon);
                icon.setPopupMenu(null);
            }
        };
    }

    private static PopupMenu menu(List<TrayMenuItem> entries, Consumer<Runnable> menuAction) {
        if (entries.isEmpty()) return null;
        PopupMenu menu = new PopupMenu();
        for (TrayMenuItem entry : entries) {
            MenuItem item = new MenuItem(entry.label());
            item.addActionListener(event -> menuAction.accept(entry.action()));
            menu.add(item);
        }
        return menu;
    }
}
