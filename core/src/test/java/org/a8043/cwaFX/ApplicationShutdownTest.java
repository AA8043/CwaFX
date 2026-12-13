package org.a8043.cwaFX;

import org.a8043.cwaFX.shutdownfixture.ShutdownApplication;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationShutdownTest {
    @ParameterizedTest
    @ValueSource(strings = {"explicit", "last-window"})
    void finishesShutdownWhileBackgroundLifecycleIsStillActive(String exitMode, @TempDir Path directory)
        throws Exception {
        Path log = directory.resolve("application.log");
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Process application = new ProcessBuilder(java.toString(), "-cp", System.getProperty("cwafx.test.classpath"),
            ShutdownApplication.class.getName(), exitMode)
            .directory(directory.toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
        try {
            assertTrue(application.waitFor(30, TimeUnit.SECONDS), () -> diagnostics(log));
            assertEquals(0, application.exitValue(), () -> diagnostics(log));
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
        } catch (java.io.IOException exception) {
            return exception.toString();
        }
    }
}
