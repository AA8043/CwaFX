package org.a8043.cwaFX;

import cn.hutool.json.JSONObject;
import javafx.application.Platform;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.configurationfixture.duplicate.DuplicateSettings;
import org.a8043.cwaFX.configurationfixture.separate.SeparateSettings;
import org.a8043.cwaFX.configurationfixture.shortcuts.ShortcutSettings;
import org.a8043.cwaFX.configurationfixture.window.PlacementSettings;
import org.a8043.cwaFX.keymapping.KeyMappings;
import org.a8043.cwaFX.window.WindowCreator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ConfigurationOwnershipTest {
    @TempDir
    Path directory;

    static Stream<Arguments> conflicts() {
        return Stream.of(
            Arguments.of(DuplicateSettings.class, DuplicateSettings.OtherSettings.class, "nested/options.json", true),
            Arguments.of(DuplicateSettings.class, DuplicateSettings.OtherSettings.class, "nested/options.json", false),
            Arguments.of(ShortcutSettings.class, KeyMappings.class, "keyMappings.json", true),
            Arguments.of(PlacementSettings.class, WindowCreator.class, "windowStatus.json", true)
        );
    }

    @ParameterizedTest
    @MethodSource("conflicts")
    void rejectsStartupConflictsBeforeConfigurationIo(Class<?> entry, Class<?> other, String name, boolean exists)
        throws Exception {
        Path base = settingsDirectory(entry);
        Path target = base.resolve(name);
        if (exists) {
            Files.createDirectories(target.getParent());
            Files.writeString(target, "invalid JSON");
        }

        String diagnostics = start(entry, 1);

        assertTrue(diagnostics.contains("Configuration target conflict"), diagnostics);
        assertTrue(diagnostics.contains(entry.getName()), diagnostics);
        assertTrue(diagnostics.contains(other.getName()), diagnostics);
        assertTrue(diagnostics.contains(target.toString()), diagnostics);
        if (exists) {
            assertEquals("invalid JSON", Files.readString(target));
            try (var paths = Files.walk(base)) {
                assertEquals(Set.of(target), paths.filter(Files::isRegularFile).collect(Collectors.toSet()));
            }
        } else {
            assertFalse(Files.exists(base));
        }
    }

    @Test
    void savesDistinctSettingsAlongsideTheFrameworkFiles() throws Exception {
        Files.writeString(directory.resolve("app.json"), """
            {"defaultLanguage": "en", "settingsBaseDir": "~/custom~settings"}
            """);
        Path base = Files.createDirectories(directory.resolve("custom~settings"));
        Files.writeString(base.resolve("first.json"), "{\"value\":\"one\",\"unused\":true}");
        Files.writeString(base.resolve("second.json"), "{\"value\":\"two\",\"unused\":true}");

        start(SeparateSettings.class, 0);

        JSONObject first = new JSONObject(Files.readString(base.resolve("first.json")));
        JSONObject second = new JSONObject(Files.readString(base.resolve("second.json")));
        assertEquals(Set.of("value"), first.keySet());
        assertEquals(Set.of("value"), second.keySet());
        assertEquals("one", first.getStr("value"));
        assertEquals("two", second.getStr("value"));
        assertTrue(Files.isRegularFile(base.resolve("keyMappings.json")));
        assertTrue(Files.isRegularFile(base.resolve("windowStatus.json")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "\"\"", "\"   \"", "{}"})
    void keepsTheDefaultSettingsDirectoryWhenNoPathIsProvided(String value) {
        AppConfig config = new AppConfig(SeparateSettings.class);
        var defaultDirectory = config.getSettingsBaseDir();

        config.load(new JSONObject("{\"settingsBaseDir\": " + value + "}"));

        assertEquals(defaultDirectory, config.getSettingsBaseDir());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void followsTheActualFileSystemForCaseVariants(boolean existing) throws IOException {
        Path upper = directory.resolve("OPTIONS.json");
        Path lower = directory.resolve("options.json");
        Files.writeString(upper, "{}");
        boolean aliases = Files.exists(lower);
        if (!existing) {
            Files.delete(upper);
        } else if (!aliases) {
            Files.writeString(lower, "{}");
        }
        assertAliasBehavior(UpperCase.class, LowerCase.class, aliases);
        try (var paths = Files.list(directory)) {
            assertEquals(existing ? (aliases ? 1 : 2) : 0, paths.count());
        }
    }

    @Test
    void followsTheActualFileSystemForUnicodeVariantsInMissingDirectories() throws IOException {
        Path composed = Files.createDirectory(directory.resolve("café"));
        boolean aliases = Files.exists(directory.resolve("cafe\u0301"));
        Files.delete(composed);

        assertAliasBehavior(Composed.class, Decomposed.class, aliases);
        try (var paths = Files.list(directory)) {
            assertEquals(0, paths.count());
        }
    }

    @Test
    void rejectsExistingTargetsWithTheSameFileIdentity() throws IOException {
        Path original = Files.writeString(directory.resolve("OPTIONS.json"), "{}");
        assumeTrue(Files.readAttributes(original, BasicFileAttributes.class).fileKey() != null);
        Path link = directory.resolve("alternate.json");
        try {
            Files.createLink(link, original);
        } catch (UnsupportedOperationException | IOException unavailable) {
            assumeTrue(false, "Hard links are unavailable: " + unavailable.getMessage());
        }

        assertAliasBehavior(UpperCase.class, Alternate.class, true);
    }

    private void assertAliasBehavior(Class<?> first, Class<?> second, boolean aliases) {
        CwaFX app = new CwaFX(ConfigurationOwnershipTest.class, new String[0]);
        AppConfig config = app.getConfig();
        config.load(new JSONObject().set("settingsBaseDir", directory.toString()));
        if (aliases) {
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> app.validateConfigurationOwners(Set.of(first, second)));
            assertTrue(failure.getMessage().contains(first.getName()), failure::getMessage);
            assertTrue(failure.getMessage().contains(second.getName()), failure::getMessage);
        } else {
            assertDoesNotThrow(() -> app.validateConfigurationOwners(Set.of(first, second)));
        }
    }

    private Path settingsDirectory(Class<?> entry) {
        return directory.resolve(".cwafx/app-" + entry.getName());
    }

    private String start(Class<?> entry, int exitCode) throws Exception {
        Path log = directory.resolve("application.log");
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        String classpath = directory + File.pathSeparator + System.getProperty("cwafx.test.classpath");
        Process application = new ProcessBuilder(java.toString(), "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
            "-Duser.home=" + directory, "-cp", classpath,
            Launcher.class.getName(), entry.getName())
            .directory(directory.toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
        try {
            assertTrue(application.waitFor(30, TimeUnit.SECONDS), () -> diagnostics(log));
            String output = diagnostics(log);
            assertEquals(exitCode, application.exitValue(), output);
            return output;
        } finally {
            if (application.isAlive()) {
                application.destroyForcibly();
                application.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private static String diagnostics(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException failure) {
            return failure.toString();
        }
    }

    public static class Launcher {
        public static void main(String[] args) throws ClassNotFoundException {
            CwaFX.start(Class.forName(args[0]), args);
            Platform.exit();
        }
    }

    @Settings("OPTIONS.json")
    private static class UpperCase {}

    @Settings("options.json")
    private static class LowerCase {}

    @Settings("alternate.json")
    private static class Alternate {}

    @Settings("café/options.json")
    private static class Composed {}

    @Settings("cafe\u0301/options.json")
    private static class Decomposed {}
}
