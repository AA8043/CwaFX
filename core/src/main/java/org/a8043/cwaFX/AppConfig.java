package org.a8043.cwaFX;

import cn.hutool.json.JSONObject;
import lombok.Getter;
import org.a8043.cwaFX.config.ConfigurationFieldInjector;
import org.a8043.cwaFX.config.ConfigurationFile;

import java.io.File;
import java.util.Locale;
import java.util.Map;

/**
 * Startup configuration loaded from the classpath resource {@code /app.json}.
 * Missing fields retain their defaults; values are read before application services are created.
 */
@Getter
public class AppConfig {
    /**
     * BCP 47 language tag used at startup; defaults to the JVM locale.
     */
    private String defaultLanguage = Locale.getDefault().toLanguageTag();
    /**
     * Number of background task workers; defaults to 2 and must be positive.
     */
    private int taskThreadPoolSize = 2;
    /**
     * Number of background tasks that can wait for a worker. Defaults to 256 and must be positive.
     */
    private int taskQueueCapacity = 256;
    /**
     * Base directory for settings, key mappings and window placement.
     */
    private File settingsBaseDir;
    /** Requires secure directory handles for I/O in a shared, pre-existing directory. */
    private boolean sharedSettingsDirectory;
    /**
     * Whether shutdown interrupts workers and cancels tracked tasks; defaults to {@code true}.
     */
    private boolean cancelTasksOnShutdown = true;
    /**
     * Whether unreadable or invalid configuration files are copied to timestamped backups; defaults to {@code true}.
     */
    private boolean backupCorruptSettings = true;
    /** {@return the system tray defaults for this application} */
    private SystemTrayConfig systemTray = new SystemTrayConfig(false, null, null);
    /** {@return the startup options for application plugins} */
    private AppPlugin appPlugin = new AppPlugin(false, null);

    /**
     * Startup tray configuration.
     *
     * @param enabled whether to try registering the icon at startup
     * @param icon the optional icon path relative to the classpath root
     * @param tooltip the optional tooltip text
     */
    public record SystemTrayConfig(boolean enabled, String icon, String tooltip) { }

    /**
     * Startup options for application plugins.
     *
     * @param enabled whether to load plugin JARs at startup
     * @param dir the directory containing plugin JARs, relative to the working directory if needed
     */
    public record AppPlugin(boolean enabled, File dir) {
        public AppPlugin {
            if (dir == null) dir = new File("./plugins");
        }
    }

    public AppConfig() {
        this(AppConfig.class);
    }

    AppConfig(Class<?> entryClass) {
        settingsBaseDir = new File(System.getProperty("user.home"), ".cwafx/app-" + entryClass.getName());
    }

    void load(JSONObject json) {
        ConfigurationFieldInjector.injectAppConfig(json, this, Map.of(SystemTrayConfig.class, AppConfig::toSystemTray));
    }

    private static SystemTrayConfig toSystemTray(Object value) {
        if (!(value instanceof JSONObject tray)) return null;
        return new SystemTrayConfig(Boolean.TRUE.equals(tray.get("enabled")),
            tray.get("icon") instanceof String icon ? icon : null,
            tray.get("tooltip") instanceof String tooltip ? tooltip : null);
    }

    /** Selects a file within this application's configuration boundary. */
    public ConfigurationFile configurationFile(String name) {
        return new ConfigurationFile(settingsBaseDir, name, sharedSettingsDirectory);
    }

    /** Selects the framework's shortcut configuration file. */
    public ConfigurationFile keyMappingsFile() {
        return configurationFile("keyMappings.json");
    }

    /** Selects the framework's window placement configuration file. */
    public ConfigurationFile windowStatusFile() {
        return configurationFile("windowStatus.json");
    }
}
