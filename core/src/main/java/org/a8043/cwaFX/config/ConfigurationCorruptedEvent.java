package org.a8043.cwaFX.config;

import lombok.Getter;
import org.a8043.cwaFX.userEvent.Event;

import java.io.File;

/**
 * Reports a configuration file that could not be read or applied.
 * Startup reports are deferred until initialization completes and deduplicated per normalized absolute path.
 */
@Getter
public final class ConfigurationCorruptedEvent extends Event {
    /**
     * Configuration file that failed to load.
     */
    private final File file;
    /**
     * Type whose configuration was being loaded.
     */
    private final Class<?> configurationType;
    /**
     * Underlying read, parse or conversion failure.
     */
    private final Throwable cause;
    /**
     * Whether a timestamped sibling backup was successfully created.
     */
    private final boolean backupCreated;

    /**
     * Creates a configuration failure report.
     *
     * @param file              the affected file
     * @param configurationType the configured type
     * @param cause             the failure cause
     * @param backupCreated     whether a backup was created
     */
    public ConfigurationCorruptedEvent(File file, Class<?> configurationType,
                                       Throwable cause, boolean backupCreated) {
        this.file = file;
        this.configurationType = configurationType;
        this.cause = cause;
        this.backupCreated = backupCreated;
    }
}
