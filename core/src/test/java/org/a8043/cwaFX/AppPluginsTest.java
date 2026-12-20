package org.a8043.cwaFX;

import cn.hutool.json.JSONObject;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.layout.VBox;
import org.a8043.cwaFX.annotations.AppPluginConfig;
import org.a8043.cwaFX.annotations.AppPluginConfigChecker;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.settings.Deserializer;
import org.a8043.cwaFX.config.SettingsUpdate;
import org.a8043.cwaFX.internal.plugin.AppPlugins;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class AppPluginsTest {
    private static final String HOST = "example.host.Host";
    private static final String HOST_SOURCE = """
        package example.host;

        import org.a8043.cwaFX.annotations.*;
        import org.a8043.cwaFX.annotations.bean.*;
        import org.a8043.cwaFX.annotations.settings.Ignore;

        public class Host {
            @Bean
            public static class Dependency {}

            @AppPluginConfig
            @Bean(single = false)
            public static class Config {
                public String label;
                public int port = 42;
                @Ignore public String ignored = "initial";
                @Autowired private Dependency dependency;
                private boolean checked;

                @AppPluginConfigChecker
                private void checkLabel() throws Exception {
                    if (label == null || dependency == null) throw new Exception("label and dependency required");
                }

                @AppPluginConfigChecker
                private void validatePort() {
                    if (port < 1) throw new IllegalArgumentException("port must be positive");
                    checked = true;
                }

                @Initialize
                private void initialize() {
                    if (!checked) throw new AssertionError("initialized before checking plugin.json");
                }
            }
        }
        """;

    @TempDir Path directory;

    @Test
    void runsBothJarsThroughTheAppLifecycleAndReleasesThemOnExit() throws Exception {
        Path host = compile(HOST, HOST_SOURCE, "");
        Path first = plugin(host, "one", true, "{\"label\":\"导出\",\"ignored\":\"changed\"}");
        Path second = plugin(host, "two", false, "{\"label\":\"Import\",\"port\":5}");
        Files.writeString(directory.resolve("app.json"), "{\"appPlugin\":{\"enabled\":true}}");

        String output = start(host, 0, "success");

        assertTrue(output.contains("plugin lifecycle verified"), output);
        assertEquals("导出:42:initial", Files.readString(directory.resolve("initialized-one")));
        assertEquals("Import:5:initial", Files.readString(directory.resolve("initialized-two")));
        assertTrue(Files.exists(directory.resolve("destroyed-one")));
        assertTrue(Files.exists(directory.resolve("destroyed-two")));
        assertFalse(Files.exists(first));
        assertFalse(Files.exists(second));
    }

    @Test
    void usesDefaultOptOutAndRequiresAHostConfigEvenWithoutJarsWhenEnabled() throws Exception {
        Path host = compile(HOST, "package example.host; public class Host {}", "");
        Path badJar = Files.createDirectories(directory.resolve("plugins")).resolve("broken.jar");
        Files.writeString(badJar, "not an archive");
        AppConfig config = new AppConfig();
        assertFalse(config.getAppPlugin().enabled());
        assertEquals(new File("./plugins"), config.getAppPlugin().dir());
        config.load(new JSONObject("{\"appPlugin\":{\"enabled\":true,\"dir\":\"other\"}}"));
        assertTrue(config.getAppPlugin().enabled());
        assertEquals(new File("other"), config.getAppPlugin().dir());

        Files.writeString(directory.resolve("app.json"), "{}");
        start(host, 0, "disabled");

        Files.writeString(directory.resolve("app.json"), "{\"appPlugin\":{\"enabled\":true,\"dir\":\"empty\"}}");
        assertTrue(start(host, 1, "disabled").contains("exactly one host @AppPluginConfig"));
    }

    @Test
    void reportsTheJarAndFailingCheckerBeforeInitializingBeans() throws Exception {
        Path host = compile(HOST, HOST_SOURCE, "");
        plugin(host, "invalid", false, "{\"port\":7}");
        Files.writeString(directory.resolve("app.json"), "{\"appPlugin\":{\"enabled\":true}}");

        String output = start(host, 1, "failure");

        assertTrue(output.contains("invalid.jar") && output.contains("checkLabel")
            && output.contains("label and dependency required"), output);
        assertFalse(Files.exists(directory.resolve("initialized-invalid")));
    }

    @Test
    void bindsTheWholeRootObjectUsingTheCustomDeserializer() throws Exception {
        Path jar = writeJar("example.jar", "{\"custom\":{\"value\":\"loaded\"}}", Map.of());
        var app = new CwaFX(AppPluginsTest.class, new String[0]);
        try (var plugins = discover(Set.of(CustomConfig.class))) {
            plugins.createConfigurations(app.getContext());
            plugins.configure(app.getContext());
            CustomConfig configuration = app.getContext().findBeanExact(CustomConfig.class, jar.getFileName().toString());
            assertNotNull(configuration);
            assertEquals("loaded", configuration.value);
        }
    }

    @Test
    void rejectsDuplicateHostConfigurationsAndInvalidCheckerSignatures() {
        assertTrue(assertThrows(IllegalStateException.class,
            () -> discover(Set.of(CustomConfig.class, InvalidChecker.class))).getMessage().contains("exactly one"));
        assertTrue(assertThrows(IllegalStateException.class,
            () -> discover(Set.of(InvalidChecker.class))).getMessage().contains("checkInvalid"));
    }

    @Test
    void rejectsJarNameCollisionsAfterBeanNameNormalization() throws Exception {
        writeJar("my_plugin.jar", "{}", Map.of());
        writeJar("myPlugin.jar", "{}", Map.of());
        String message = assertThrows(IllegalStateException.class, () -> discover(Set.of(CustomConfig.class))).getMessage();
        assertTrue(message.contains("myPlugin.jar") && message.contains("my_plugin.jar"), message);
    }

    @Test
    void rejectsAConfigurationClassDeclaredInTheJar() throws Exception {
        Path type = compile("external.PluginConfig", """
            package external;
            @org.a8043.cwaFX.annotations.AppPluginConfig
            public class PluginConfig {}
            """, "");
        Path jar = writeJar("duplicate.jar", "{}", Map.of("external/PluginConfig.class",
            Files.readAllBytes(type.resolve("external/PluginConfig.class"))));
        String message = assertThrows(IllegalStateException.class, () -> discover(Set.of(CustomConfig.class))).getMessage();
        assertTrue(message.contains("duplicate.jar") && message.contains("external.PluginConfig"), message);
        Files.delete(jar);
    }

    @Test
    void identifiesMissingPluginDependenciesAndClosesTheJarsOnDiscoveryFailure() throws Exception {
        Path compiled = compile("external.Extension", """
            package external;
            class Dependency {}
            public class Extension extends Dependency {}
            """, "");
        Path first = writeJar("a.jar", "{}", Map.of("external/Dependency.class",
            Files.readAllBytes(compiled.resolve("external/Dependency.class"))));
        Path second = writeJar("b.jar", "{}", Map.of("external/Extension.class",
            Files.readAllBytes(compiled.resolve("external/Extension.class"))));

        var failure = assertThrows(IllegalStateException.class, () -> discover(Set.of(CustomConfig.class)));
        assertTrue(failure.getMessage().contains("b.jar"), failure.getMessage());
        assertInstanceOf(NoClassDefFoundError.class, failure.getCause());
        Files.delete(first);
        Files.delete(second);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "{", "[]", "{unquoted: true}", "{} extra"})
    void rejectsMissingOrInvalidPluginJson(String json) throws Exception {
        Path jar = writeJar("invalid.jar", json, Map.of());
        var failure = assertThrows(IllegalStateException.class, () -> discover(Set.of(CustomConfig.class)));
        assertTrue(failure.getMessage().contains("invalid.jar"), failure.getMessage());
        assertNotNull(failure.getCause());
        Files.delete(jar);
    }

    private AppPlugins discover(Set<Class<?>> hostClasses) {
        return AppPlugins.discover(directory.resolve("plugins"), hostClasses, getClass().getClassLoader());
    }

    private Path plugin(Path host, String name, boolean fxml, String json) throws IOException {
        String source = """
            package extension;

            import example.host.Host;
            import java.nio.file.*;
            import org.a8043.cwaFX.annotations.bean.*;
            import org.a8043.cwaFX.annotations.view.FxmlView;

            @Bean
            %s
            public class Component {
                @Autowired(name = "%s.jar")
                private Host.Config configuration;

                @Initialize
                private void initialize() throws Exception {
                    Files.writeString(Path.of("initialized-%s"),
                        configuration.label + ":" + configuration.port + ":" + configuration.ignored);
                }

                @PreDestroy
                private void destroy() throws Exception {
                    Files.createFile(Path.of("destroyed-%s"));
                }
            }
            """.formatted(fxml ? "@FxmlView(value = \"pluginView\", fxml = \"views/example.fxml\")" : "", name, name, name);
        Path classes = compile("extension.Component", source, host + File.pathSeparator);
        var entries = new LinkedHashMap<String, byte[]>();
        entries.put("extension/Component.class", Files.readAllBytes(classes.resolve("extension/Component.class")));
        if (fxml) {
            Path unannotated = compile("extension.ViewLabel", """
                package extension;
                public class ViewLabel extends javafx.scene.control.Label {}
                """, "");
            entries.put("extension/ViewLabel.class", Files.readAllBytes(unannotated.resolve("extension/ViewLabel.class")));
            entries.put("views/example.fxml", """
                <?xml version="1.0" encoding="UTF-8"?>
                <?import javafx.scene.layout.VBox?>
                <VBox xmlns:fx="http://javafx.com/fxml/1" fx:controller="extension.Component">
                    <fx:include source="label.fxml"/>
                </VBox>
                """.getBytes(StandardCharsets.UTF_8));
            entries.put("views/label.fxml", """
                <?xml version="1.0" encoding="UTF-8"?>
                <?import extension.ViewLabel?>
                <ViewLabel text="From JAR"/>
                """.getBytes(StandardCharsets.UTF_8));
        }
        return writeJar(name + ".jar", json, entries);
    }

    private Path compile(String type, String source, String classpathPrefix) throws IOException {
        Path output = Files.createTempDirectory(directory, "classes");
        Path input = output.resolve(type.replace('.', '/') + ".java");
        Files.createDirectories(input.getParent());
        Files.writeString(input, source);
        int result = ToolProvider.getSystemJavaCompiler().run(null, null, null, "-encoding", "UTF-8", "-proc:none",
            "-classpath", classpathPrefix + System.getProperty("cwafx.test.classpath"), "-d", output.toString(), input.toString());
        assertEquals(0, result, type);
        return output;
    }

    private Path writeJar(String name, String json, Map<String, byte[]> entries) throws IOException {
        Path jar = Files.createDirectories(directory.resolve("plugins")).resolve(name);
        try (var output = new JarOutputStream(Files.newOutputStream(jar))) {
            if (json != null) writeEntry(output, "plugin.json", json.getBytes(StandardCharsets.UTF_8));
            for (var entry : entries.entrySet()) writeEntry(output, entry.getKey(), entry.getValue());
        }
        return jar;
    }

    private static void writeEntry(JarOutputStream output, String entry, byte[] contents) throws IOException {
        output.putNextEntry(new JarEntry(entry));
        output.write(contents);
        output.closeEntry();
    }

    private String start(Path host, int exitCode, String mode) throws Exception {
        Path log = directory.resolve("application.log");
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        String classpath = directory + File.pathSeparator + host + File.pathSeparator + System.getProperty("cwafx.test.classpath");
        Process process = new ProcessBuilder(java.toString(), "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
            "-Duser.home=" + directory, "-cp", classpath, Probe.class.getName(), mode)
            .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(90, TimeUnit.SECONDS), () -> readLog(log));
            assertEquals(exitCode, process.exitValue(), () -> readLog(log));
            return readLog(log);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private static String readLog(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
    }

    @AppPluginConfig
    @Bean(single = false)
    public static class CustomConfig {
        private String value;

        @Deserializer
        private static SettingsUpdate<CustomConfig> read(JSONObject json) {
            String value = json.getJSONObject("custom").getStr("value");
            return bean -> bean.value = value;
        }
    }

    @AppPluginConfig
    @Bean(single = false)
    public static class InvalidChecker {
        @AppPluginConfigChecker
        private static void checkInvalid() {}
    }

    public static final class Probe {
        public static void main(String[] args) throws Exception {
            boolean success = args[0].equals("success");
            List<Path> jars = success ? List.of(Path.of("plugins/one.jar"), Path.of("plugins/two.jar")) : List.of();
            byte[][] original = new byte[jars.size()][];
            for (int index = 0; index < jars.size(); index++) original[index] = Files.readAllBytes(jars.get(index));

            CwaFX.start(Class.forName(HOST), args);
            try {
                if (success) {
                    var context = CwaFX.getInstance().getContext();
                    var scanned = context.getClasses().scannedClasses().keySet();
                    var components = scanned.stream().filter(type -> type.getName().equals("extension.Component")).toList();
                    assertEquals(2, components.size());
                    assertNotSame(components.getFirst().getClassLoader(), components.getLast().getClassLoader());
                    assertTrue(scanned.stream().anyMatch(type -> type.getName().equals("extension.ViewLabel")));
                    VBox page = assertInstanceOf(VBox.class, context.findBeanExact(Node.class, "pluginView"));
                    assertEquals("extension.ViewLabel", page.getChildren().getFirst().getClass().getName());
                    Class<?> configuration = Class.forName(HOST + "$Config");
                    assertNotSame(context.findBeanExact(configuration, "one.jar"), context.findBeanExact(configuration, "two.jar"));
                }
            } finally {
                Platform.exit();
            }
            var launcher = Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().equals("cwafx-javafx-launcher"))
                .findFirst();
            if (launcher.isPresent()) assertTrue(launcher.get().join(java.time.Duration.ofSeconds(10)));
            for (int index = 0; index < jars.size(); index++) {
                assertArrayEquals(original[index], Files.readAllBytes(jars.get(index)));
                Files.delete(jars.get(index));
            }
            if (success) System.out.println("plugin lifecycle verified");
        }
    }
}
