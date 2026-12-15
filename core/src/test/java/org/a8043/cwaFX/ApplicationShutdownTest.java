package org.a8043.cwaFX;

import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.shutdownfixture.ShutdownApplication;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationShutdownTest {
    @ParameterizedTest
    @ValueSource(strings = {"explicit", "last-window", "write-failure"})
    void finishesShutdownWhileBackgroundLifecycleIsStillActive(String exitMode, @TempDir Path directory)
        throws Exception {
        Path log = directory.resolve("application.log");
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Process application = new ProcessBuilder(java.toString(), "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
            "-Duser.home=" + directory, "-cp", System.getProperty("cwafx.test.classpath"),
            ShutdownApplication.class.getName(), exitMode)
            .directory(directory.toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
        try {
            assertTrue(application.waitFor(30, TimeUnit.SECONDS), () -> diagnostics(log));
            assertEquals(0, application.exitValue(), () -> diagnostics(log));
            Path settings = directory.resolve(".cwafx/app-" + ShutdownApplication.class.getName());
            if (exitMode.equals("write-failure")) {
                assertTrue(diagnostics(log).contains("Expected an ordinary configuration file"), () -> diagnostics(log));
            } else {
                JSONObject options = new JSONObject(Files.readString(settings.resolve("options.json")));
                assertEquals("persisted before shutdown", options.getStr("value"));
            }
            JSONObject windowStatus = new JSONObject(Files.readString(settings.resolve("windowStatus.json")));
            assertNotNull(windowStatus.getJSONObject("main"));
            assertTrue(Files.isRegularFile(settings.resolve("keyMappings.json")));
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
