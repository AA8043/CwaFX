package org.a8043.cwaFX;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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
    }
}
