package org.a8043.cwaFX.internal.plugin;

import cn.hutool.json.JSONObject;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.Util;
import org.a8043.cwaFX.annotations.AppPluginConfig;
import org.a8043.cwaFX.annotations.AppPluginConfigChecker;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.config.ConfigurationBinding;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.container.Classes;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.lang.annotation.Annotation;
import java.lang.annotation.AnnotationFormatError;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

/**
 * Internal runtime support for application plugin discovery and lifecycle.
 */
public final class AppPlugins implements AutoCloseable {
    private final Class<?> configurationType;
    private final List<Method> checkers;
    private final List<Plugin> plugins = new ArrayList<>();
    private final Map<Class<?>, List<Annotation>> classes = new LinkedHashMap<>();

    private record Plugin(PluginClassLoader loader, JSONObject configuration) {
        Path jar() {
            return loader.jar();
        }

        String name() {
            return jar().getFileName().toString();
        }
    }

    private AppPlugins(Class<?> configurationType, List<Path> jars) {
        this.configurationType = configurationType;
        checkers = Util.getMethods(configurationType, AppPluginConfigChecker.class).stream()
            .sorted(Comparator.comparing(Method::getName).thenComparing(Method::toGenericString))
            .toList();
        for (Method checker : checkers) {
            if (Modifier.isStatic(checker.getModifiers()) || checker.getParameterCount() != 0
                || checker.getReturnType() != void.class) {
                throw new IllegalStateException("@AppPluginConfigChecker must be a no-argument void instance method: "
                                                + checker + (jars.isEmpty() ? "" : " for application plugin JARs " + jars));
            }
        }
    }

    public static AppPlugins discover(Path directory, Set<Class<?>> applicationClasses, ClassLoader parent) {
        Class<?> configurationType = findConfigurationType(applicationClasses);
        List<Path> jars = listJars(directory.toAbsolutePath().normalize());
        var result = new AppPlugins(configurationType, jars);
        try {
            var names = new TreeMap<String, Path>(String.CASE_INSENSITIVE_ORDER);
            for (Path jar : jars) {
                String key = new BeanKey(configurationType, jar.getFileName().toString()).getName();
                Path previous = names.putIfAbsent(key, jar);
                if (previous != null) {
                    throw new IllegalStateException("Application plugin JARs have the same configuration bean name: "
                                                    + previous + " and " + jar);
                }
                result.load(jar, parent);
            }
            return result;
        } catch (RuntimeException | Error failure) {
            try {
                result.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    private static Class<?> findConfigurationType(Set<Class<?>> applicationClasses) {
        List<Class<?>> types = applicationClasses.stream()
            .filter(type -> type.isAnnotationPresent(AppPluginConfig.class))
            .sorted(Comparator.comparing(Class::getName))
            .toList();
        if (types.size() != 1) {
            throw new IllegalStateException("Application plugins require exactly one host @AppPluginConfig class; found "
                                            + types.stream().map(Class::getName).toList());
        }
        Class<?> type = types.getFirst();
        Bean bean = type.getAnnotation(Bean.class);
        if (bean == null || bean.single() || Modifier.isAbstract(type.getModifiers()) || type.isInterface()
            || type.isAnnotationPresent(Settings.class)) {
            throw new IllegalStateException("@AppPluginConfig must be a concrete @Bean(single = false): " + type.getName());
        }
        try {
            type.getConstructor();
        } catch (NoSuchMethodException failure) {
            throw new IllegalStateException("@AppPluginConfig requires a public no-argument constructor: "
                                            + type.getName(), failure);
        }
        return type;
    }

    private static List<Path> listJars(Path directory) {
        try (var entries = Files.list(directory)) {
            return entries.filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                .sorted()
                .toList();
        } catch (NoSuchFileException missing) {
            return List.of();
        } catch (IOException | UncheckedIOException failure) {
            throw new IllegalStateException("Unable to list application plugins in " + directory, failure);
        }
    }

    private void load(Path jar, ClassLoader parent) {
        try (var archive = new JarFile(jar.toFile(), true, ZipFile.OPEN_READ, JarFile.runtimeVersion())) {
            JSONObject configuration = readConfiguration(archive);
            var loader = new PluginClassLoader(jar, parent);
            plugins.add(new Plugin(loader, configuration));

            List<String> entries = archive.versionedStream().map(JarEntry::getName)
                .filter(name -> name.endsWith(".class") && !name.startsWith("META-INF/")
                                && !name.equals("module-info.class"))
                .sorted()
                .toList();
            for (String entry : entries) {
                String name = entry.substring(0, entry.length() - ".class".length()).replace('/', '.');
                Class<?> type = Class.forName(name, false, loader);
                if (type.getClassLoader() != loader) continue;
                if (type.isAnnotationPresent(AppPluginConfig.class)) {
                    throw new IllegalStateException(name + " declares @AppPluginConfig, already defined by "
                                                    + configurationType.getName());
                }
                classes.put(type, List.of(type.getAnnotations()));
            }
        } catch (IOException | ClassNotFoundException | RuntimeException | LinkageError |
                 AnnotationFormatError failure) {
            throw failure(jar, "unable to load", failure);
        }
    }

    private static JSONObject readConfiguration(JarFile archive) throws IOException {
        // Use the physical root entry, including for multi-release JARs.
        JarEntry entry = archive.stream().filter(item -> item.getName().equals("plugin.json")).findFirst()
            .orElseThrow(() -> new IllegalStateException("Missing root plugin.json"));
        try (var input = archive.getInputStream(entry)) {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(input.readAllBytes())).toString();
            try (var tokens = new JsonReader(new StringReader(text))) {
                tokens.setStrictness(Strictness.STRICT);
                if (tokens.peek() == JsonToken.BEGIN_OBJECT) {
                    tokens.skipValue();
                    if (tokens.peek() == JsonToken.END_DOCUMENT) return new JSONObject(text);
                }
            }
            throw new IllegalArgumentException("plugin.json must contain one JSON object");
        }
    }

    public Set<Class<?>> classes() {
        return classes.keySet();
    }

    public void registerClasses(Classes registry) {
        classes.forEach(registry::register);
    }

    public void createConfigurations(AppContext context) {
        for (Plugin plugin : plugins) {
            try {
                context.getBean(configurationType, plugin.name());
            } catch (RuntimeException | LinkageError failure) {
                throw failure(plugin.jar(), "unable to create the configuration bean", failure);
            }
        }
    }

    public void configure(AppContext context) {
        for (Plugin plugin : plugins) {
            Object bean;
            try {
                bean = context.getBean(configurationType, plugin.name());
                context.assertBeanInjected(bean);
                var reader = ConfigurationBinding.reader(configurationType, bean.getClass());
                var update = reader.read(plugin.configuration());
                context.commitSettingsUpdate(() -> update.apply(bean));
            } catch (InvocationTargetException failure) {
                throw failure(plugin.jar(), "unable to bind plugin.json", failure.getTargetException());
            } catch (IllegalAccessException | RuntimeException | LinkageError failure) {
                throw failure(plugin.jar(), "unable to bind plugin.json", failure);
            }
            for (Method checker : checkers) {
                try {
                    Util.invokeMethod(checker, bean);
                } catch (RuntimeException | Error failure) {
                    throw failure(plugin.jar(), "configuration check " + checker.getName() + " failed", failure);
                }
            }
        }
    }

    public static IllegalStateException failure(Path jar, String action, Throwable cause) {
        return new IllegalStateException("Application plugin " + jar + ": " + action + ": " + cause.getMessage(), cause);
    }

    @Override
    public void close() throws IOException {
        IOException failure = null;
        for (Plugin plugin : plugins.reversed()) {
            try {
                plugin.loader().close();
            } catch (IOException cause) {
                var detail = new IOException("Unable to close application plugin " + plugin.jar(), cause);
                if (failure == null) failure = detail;
                else failure.addSuppressed(detail);
            }
        }
        if (failure != null) throw failure;
    }
}
