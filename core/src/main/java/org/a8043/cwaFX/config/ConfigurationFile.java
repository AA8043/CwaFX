package org.a8043.cwaFX.config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/**
 * A relative configuration file within the application's configured directory.
 */
public final class ConfigurationFile {
    private final Path base;
    private final Path relative;
    private final boolean shared;

    public ConfigurationFile(File baseDirectory, String name) {
        this(baseDirectory, name, false);
    }

    /**
     * Selects whether I/O requires secure handles for a shared configuration directory.
     */
    public ConfigurationFile(File baseDirectory, String name, boolean shared) {
        base = Objects.requireNonNull(baseDirectory).toPath().toAbsolutePath().normalize();
        relative = relativePath(name);
        this.shared = shared;
    }

    /**
     * Validates the portable path syntax used by settings annotations.
     */
    public static Path relativePath(String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Configuration path must not be blank.");
        String portable = name.replace('\\', '/');
        if (portable.startsWith("/") || portable.chars().anyMatch(c -> c < 32 || ":<>\"|?*".indexOf(c) >= 0)) {
            throw invalidPath(name);
        }
        for (String part : portable.split("/")) {
            if (!part.isEmpty() && !part.equals(".") && (part.endsWith(".") || part.endsWith(" "))) {
                throw invalidPath(name);
            }
        }
        Path relative = Path.of(portable).normalize();
        if (relative.toString().isEmpty() || portable.endsWith("/.") || portable.endsWith("/")) {
            throw invalidPath(name);
        }
        return relative;
    }

    private static IllegalArgumentException invalidPath(String name) {
        return new IllegalArgumentException("Configuration path must name a file relative to settingsBaseDir: " + name);
    }

    File file() {
        return base.resolve(relative).toFile();
    }

    ConfigurationIo io() {
        return new ConfigurationIo(base, relative, shared);
    }

    /**
     * Checks existing path components and returns the display path. The result does not retain
     * the configuration directory handles used by the framework's I/O methods.
     */
    public File checkedFile() {
        Path target = base.resolve(relative);
        try {
            if (Files.notExists(base, LinkOption.NOFOLLOW_LINKS)) return target.toFile();
            Path realBase = base.toRealPath();
            if (!Files.isDirectory(realBase)) throw new IOException("Configuration base is not a directory: " + base);
            Path realTarget = realBase.resolve(relative);
            Path current = realBase;
            for (Path part : relative) {
                current = current.resolve(part);
                BasicFileAttributes attributes;
                try {
                    attributes = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (NoSuchFileException missing) {
                    return target.toFile();
                }
                boolean expectedType = current.equals(realTarget)
                    ? attributes.isRegularFile() : attributes.isDirectory();
                if (attributes.isSymbolicLink() || !expectedType || !current.toRealPath().equals(current)) {
                    throw new IOException("Expected an ordinary configuration path component: " + current);
                }
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot use configuration path " + target, failure);
        }
        return target.toFile();
    }
}
