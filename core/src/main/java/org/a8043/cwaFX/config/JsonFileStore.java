package org.a8043.cwaFX.config;

import cn.hutool.json.JSONObject;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.a8043.cwaFX.CwaFX;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;

/**
 * Reads UTF-8 JSON configuration, reports corruption and replaces configuration files safely.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JsonFileStore {
    /**
     * Reads configuration relative to the application's directory. Missing files are empty.
     */
    public static JSONObject readConfiguration(ConfigurationFile file, CwaFX cwaFX, Class<?> configurationType) {
        JSONObject value = readConfigurationIfValid(file, cwaFX, configurationType);
        return value == null ? new JSONObject() : value;
    }

    /**
     * Returns {@code null} for a missing file or a read or JSON parse failure.
     */
    public static JSONObject readConfigurationIfValid(ConfigurationFile file, CwaFX cwaFX, Class<?> configurationType) {
        byte[] bytes = null;
        try {
            bytes = file.io().read();
            return new JSONObject(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        } catch (NoSuchFileException missing) {
            return null;
        } catch (ConfigurationIo.RejectedPath rejected) {
            throw new IllegalStateException("Cannot use configuration path " + file.file() + ": " + rejected.getMessage(), rejected);
        } catch (RuntimeException | IOException failure) {
            reportConfigurationCorruption(file, cwaFX, configurationType, failure, bytes);
            return null;
        }
    }

    /**
     * Reports invalid settings data and optionally backs up the file through the same directory boundary.
     */
    public static void reportConfigurationCorruption(ConfigurationFile file, CwaFX cwaFX, Class<?> configurationType,
                                                     Throwable failure) {
        reportConfigurationCorruption(file, cwaFX, configurationType, failure, null);
    }

    private static void reportConfigurationCorruption(ConfigurationFile file, CwaFX cwaFX, Class<?> configurationType,
                                                      Throwable failure, byte[] bytes) {
        boolean backupCreated = false;
        if (cwaFX.getConfig().isBackupCorruptSettings()) {
            try {
                ConfigurationIo io = file.io();
                io.backup(bytes == null ? io.read() : bytes, ".corrupt-" + Instant.now().toEpochMilli());
                backupCreated = true;
            } catch (IOException backupFailure) {
                failure.addSuppressed(backupFailure);
            }
        }
        cwaFX.publishUserEvent(new ConfigurationCorruptedEvent(file.file(), configurationType, failure, backupCreated));
    }

    /**
     * Replaces a configuration document within its configured directory boundary.
     */
    public static void writeConfiguration(ConfigurationFile file, String contents) {
        try {
            file.io().replace(contents.getBytes(StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to write configuration " + file.file() + ": " + failure.getMessage(), failure);
        }
    }

    /**
     * Reads a JSON object. Missing files return an empty object. Read or parse failures
     * are reported through the application, then also return an empty object.
     *
     * @param file              the configuration file
     * @param cwaFX             the application receiving corruption reports
     * @param configurationType the type identified in a corruption report
     * @return the loaded object or an empty object
     */
    public static JSONObject read(File file, CwaFX cwaFX, Class<?> configurationType) {
        JSONObject value = readIfValid(file, cwaFX, configurationType);
        return value == null ? new JSONObject() : value;
    }

    /**
     * Reads a JSON object and reports corruption on failure.
     * Returns {@code null} for missing or unreadable files and invalid JSON.
     */
    public static JSONObject readIfValid(File file, CwaFX cwaFX, Class<?> configurationType) {
        if (!file.exists()) return null;
        try {
            return new JSONObject(Files.readString(file.toPath(), StandardCharsets.UTF_8));
        } catch (RuntimeException | IOException failure) {
            reportCorruption(file, cwaFX, configurationType, failure);
            return null;
        }
    }

    /**
     * Reports a configuration failure and, if enabled, attempts a timestamped sibling backup.
     * Backup I/O failures are attached to the original failure as suppressed exceptions.
     *
     * @param file              the affected file
     * @param cwaFX             the application receiving the report
     * @param configurationType the configured type
     * @param failure           the underlying failure
     */
    public static void reportCorruption(File file, CwaFX cwaFX, Class<?> configurationType, Throwable failure) {
        boolean backupCreated = false;
        if (cwaFX.getConfig().isBackupCorruptSettings()) {
            try {
                Path backup = file.toPath().resolveSibling(file.getName()
                                                           + ".corrupt-" + Instant.now().toEpochMilli());
                Files.copy(file.toPath(), backup, StandardCopyOption.COPY_ATTRIBUTES);
                backupCreated = true;
            } catch (IOException backupFailure) {
                failure.addSuppressed(backupFailure);
            }
        }
        cwaFX.publishUserEvent(new ConfigurationCorruptedEvent(file, configurationType, failure, backupCreated));
    }

    /**
     * Writes UTF-8 contents to a temporary sibling, then replaces the target.
     * Creates parent directories and uses an atomic move where supported, falling back to a regular replacement.
     *
     * @param file     the target file
     * @param contents the serialized JSON text
     * @throws IllegalStateException if creating, writing, replacing or cleaning up the temporary file fails
     */
    public static void write(File file, String contents) {
        Path target = file.toPath();
        Path parent = target.toAbsolutePath().getParent();
        try {
            Files.createDirectories(parent);
            Path temporary = Files.createTempFile(parent, file.getName() + ".", ".tmp");
            try {
                Files.writeString(temporary, contents, StandardCharsets.UTF_8,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                try {
                    Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to atomically write " + file, failure);
        }
    }
}
