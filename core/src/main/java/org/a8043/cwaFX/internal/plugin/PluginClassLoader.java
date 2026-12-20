package org.a8043.cwaFX.internal.plugin;

import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

/**
 * Identifies the JAR that owns a plugin class and holds its resources until shutdown.
 */
public final class PluginClassLoader extends URLClassLoader {
    private final Path jar;

    public PluginClassLoader(Path jar, ClassLoader parent) throws MalformedURLException {
        super(jar.getFileName().toString(), new URL[]{jar.toUri().toURL()}, parent);
        this.jar = jar;
    }

    public Path jar() {
        return jar;
    }
}
