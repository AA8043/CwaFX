package org.a8043.cwaFX.config;

import org.a8043.cwaFX.CwaFX;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ConfigurationFileTest {
    @Test
    void preservesFilesAndCreatesMissingSubdirectoriesWithinTheBase(@TempDir Path directory) throws IOException {
        ConfigurationFile configuration = new ConfigurationFile(directory.toFile(), "nested/options.json");
        assertEquals(directory.resolve("nested/options.json"), configuration.checkedFile().toPath());
        JsonFileStore.write(configuration.checkedFile(), "{\"value\":42}");
        assertEquals("{\"value\":42}", Files.readString(configuration.checkedFile().toPath()));
    }

    @Test
    void createsPrivateDirectoriesAndReadsAndReplacesNestedSettings(@TempDir Path directory) throws IOException {
        CwaFX app = new CwaFX(ConfigurationFileTest.class, new String[0]);
        Path base = directory.resolve("private");
        ConfigurationFile file = new ConfigurationFile(base.toFile(), "nested/options.json");
        assertNull(JsonFileStore.readConfigurationIfValid(file, app, getClass()));
        assertFalse(Files.exists(base));
        JsonFileStore.writeConfiguration(file, "{\"value\":42}");
        JsonFileStore.writeConfiguration(file, "{\"value\":27}");
        assertEquals(27, JsonFileStore.readConfiguration(file, app, getClass()).getInt("value"));
        if (base.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(base));
            assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(base.resolve("nested")));
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file.file().toPath()));
        }
    }

    @Test
    void sharedConfigurationRequiresSecureHandlesAndExistingParents(@TempDir Path directory) throws IOException {
        CwaFX app = new CwaFX(ConfigurationFileTest.class, new String[0]);
        ConfigurationFile missingParent = new ConfigurationFile(directory.toFile(), "nested/options.json", true);
        assertThrows(IllegalStateException.class, () -> JsonFileStore.readConfiguration(missingParent, app, getClass()));
        assertThrows(IllegalStateException.class, () -> JsonFileStore.writeConfiguration(missingParent, "{}"));
        assertFalse(Files.exists(directory.resolve("nested")));

        ConfigurationFile file = new ConfigurationFile(directory.toFile(), "options.json", true);
        boolean secure;
        try (var stream = Files.newDirectoryStream(directory.getRoot())) {
            secure = stream instanceof SecureDirectoryStream<?>;
        }
        if (!secure) {
            assertThrows(IllegalStateException.class, () -> JsonFileStore.readConfiguration(file, app, getClass()));
            assertThrows(IllegalStateException.class, () -> JsonFileStore.writeConfiguration(file, "{}"));
            return;
        }
        JsonFileStore.writeConfiguration(file, "{\"enabled\":false}");
        JsonFileStore.writeConfiguration(file, "{\"enabled\":true}");
        assertTrue(JsonFileStore.readConfiguration(file, app, getClass()).getBool("enabled"));
        Files.writeString(file.file().toPath(), "invalid settings");
        assertNull(JsonFileStore.readConfigurationIfValid(file, app, getClass()));
        try (var backups = Files.list(directory)) {
            var backup = backups.filter(path -> path.getFileName().toString().startsWith("options.json.corrupt-")).findFirst();
            assertEquals("invalid settings", Files.readString(backup.orElseThrow()));
        }
    }

    @Test
    void rejectsLinkedParentsAndTargets(@TempDir Path directory) throws IOException {
        Path base = Files.createDirectory(directory.resolve("settings"));
        Path outside = Files.createDirectory(directory.resolve("outside"));
        Path target = Files.writeString(outside.resolve("options.json"), "{}");
        try {
            Files.createSymbolicLink(base.resolve("linked"), outside);
            Files.createSymbolicLink(base.resolve("options.json"), target);
        } catch (UnsupportedOperationException | IOException unavailable) {
            assumeTrue(false, "Symbolic links are unavailable: " + unavailable.getMessage());
        }

        assertThrows(IllegalStateException.class,
            () -> new ConfigurationFile(base.toFile(), "linked/options.json").checkedFile());
        assertThrows(IllegalStateException.class,
            () -> new ConfigurationFile(base.toFile(), "options.json").checkedFile());
        CwaFX app = new CwaFX(ConfigurationFileTest.class, new String[0]);
        for (boolean shared : new boolean[]{false, true}) {
            for (String name : new String[]{"linked/options.json", "options.json"}) {
                ConfigurationFile file = new ConfigurationFile(base.toFile(), name, shared);
                assertThrows(IllegalStateException.class, () -> JsonFileStore.readConfiguration(file, app, getClass()));
                assertThrows(IllegalStateException.class, () -> JsonFileStore.writeConfiguration(file, "{\"modified\":true}"));
            }
        }
        assertEquals("{}", Files.readString(target));
    }
}
