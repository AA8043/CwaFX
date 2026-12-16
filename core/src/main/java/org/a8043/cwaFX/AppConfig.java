package org.a8043.cwaFX;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.io.File;
import java.util.Locale;

/**
 * Startup configuration loaded from the classpath resource {@code /app.json}.
 * Missing fields retain their defaults; values are read before application services are created.
 */
@Getter
@Setter(AccessLevel.PRIVATE)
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

    public AppConfig() {
        this(AppConfig.class);
    }

    AppConfig(Class<?> entryClass) {
        settingsBaseDir = new File(System.getProperty("user.home"), ".cwafx/app-" + entryClass.getName());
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
