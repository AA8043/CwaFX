package org.a8043.cwaFX.startup;

import org.a8043.cwaFX.startupprogressfixture.StartupApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class StartupProgressTest {
    private static final String PREFIX = "[STARTUP-PROGRESS]";
    private static final String SESSION = "Loading session, cache";
    private static final String CATALOG = "Loading catalog";

    @TempDir
    Path directory;

    @Test
    void isDisabledByDefaultAndStillCallsBothInitializerPaths() throws Exception {
        assertTrue(start("success", "", 0).isEmpty());
    }

    @Test
    void reportsDefaultStageAndBeanWeightsInStartupOrder() throws Exception {
        List<Update> updates = start("success", ", \"startup-progress-report\": {\"enabled\": true}", 0);

        assertEquals(new Update("0", "Starting JavaFX"), updates.getFirst());
        assertTrue(updates.contains(new Update("0.1", "Scanning classes")));
        assertTrue(updates.contains(new Update("0.2", "Creating beans")));
        assertTrue(updates.contains(new Update("0.3", "Injecting dependencies and loading settings")));
        assertTrue(updates.contains(new Update("0.45", "Initializing beans")));
        assertEquals(List.of("0.45", "0.7"), beanUpdates(updates).stream().map(Update::progress).toList());
        assertTrue(updates.contains(new Update("0.95", "Finishing startup")));
        assertEquals(new Update("1", "Startup complete"), updates.getLast());
    }

    @Test
    void usesConfiguredStageAndSingletonWeightsAndReservesOneForSuccess() throws Exception {
        List<Update> updates = start("success", """
            , "startup-progress-report": {
                "enabled": true,
                "weights": {
                    "javafx": 2, "class-scan": 0, "bean-creation": 0,
                    "dependency-injection": 0, "bean-initialization": 8, "finalization": 0
                },
                "bean-weights": {"%s": 3, "%s": 100}
            }
            """.formatted(StartupApplication.Session.class.getName(), StartupApplication.Prototype.class.getName()), 0);

        List<Update> beans = beanUpdates(updates);
        assertEquals("0.2", beans.getFirst().progress());
        assertEquals(beans.getFirst().operation().equals(SESSION) ? "0.8" : "0.4", beans.getLast().progress());
        assertTrue(updates.contains(new Update("0.999999", "Finishing startup")));
        assertEquals("1", updates.getLast().progress());
    }

    @Test
    void fallsBackToDefaultsForZeroTotalsAndIgnoresUnknownKeys() throws Exception {
        List<Update> updates = start("success", """
            , "startup-progress-report": {
                "enabled": true,
                "weights": {
                    "javafx": 0, "class-scan": 0, "bean-creation": 0,
                    "dependency-injection": 0, "bean-initialization": 0, "finalization": 0, "other": 100
                },
                "bean-weights": {"%s": 0, "%s": 0}
            }
            """.formatted(StartupApplication.Session.class.getName(), StartupApplication.Catalog.class.getName()), 0);

        assertEquals(List.of("0.45", "0.7"), beanUpdates(updates).stream().map(Update::progress).toList());
    }

    @Test
    void fallsBackToDefaultsForInvalidWeightsWithNoSingletonInitializers() throws Exception {
        List<Update> updates = start("empty", """
            , "startup-progress-report": {
                "enabled": true,
                "weights": {"javafx": "50", "bean-initialization": -1, "finalization": true}
            }
            """, 0);

        assertEquals(List.of("0", "0.1", "0.2", "0.3", "0.45", "0.95", "1"),
            updates.stream().map(Update::progress).toList());
    }

    @Test
    void reservesCompletionUntilQueuedStartupEventsSucceed() throws Exception {
        List<Update> updates = start("failure", ", \"startup-progress-report\": {\"enabled\": true}", 1);

        assertEquals(new Update("0.95", "Finishing startup"), updates.getLast());
        assertTrue(updates.stream().noneMatch(update -> update.progress().equals("1")));
    }

    private List<Update> start(String mode, String settings, int expectedExitCode) throws Exception {
        Files.writeString(directory.resolve("app.json"), "{\"defaultLanguage\": \"en\"" + settings + "}");
        Path stdout = directory.resolve("stdout.log");
        Path stderr = directory.resolve("stderr.log");
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        String classpath = directory + File.pathSeparator + System.getProperty("cwafx.test.classpath");
        Process application = new ProcessBuilder(java.toString(), "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
            "-Duser.home=" + directory, "-Duser.language=de", "-Duser.country=DE", "-cp", classpath,
            StartupApplication.class.getName(), mode)
            .directory(directory.toFile())
            .redirectOutput(stdout.toFile())
            .redirectError(stderr.toFile())
            .start();
        try {
            assertTrue(application.waitFor(30, TimeUnit.SECONDS), () -> diagnostics(stdout, stderr));
            assertEquals(expectedExitCode, application.exitValue(), () -> diagnostics(stdout, stderr));
            String output = Files.readString(stdout);
            assertFalse(Files.readString(stderr).contains(PREFIX));
            if (mode.equals("failure")) assertTrue(diagnostics(stdout, stderr).contains("Expected startup failure"));
            if (mode.equals("success") && output.contains(PREFIX)) {
                int event = output.indexOf("Session loaded event");
                assertTrue(event >= 0 && event < output.indexOf(PREFIX + "1,Startup complete"));
            }
            List<Update> updates = output.lines().filter(line -> line.startsWith(PREFIX))
                .map(StartupProgressTest::parseUpdate).toList();
            BigDecimal previous = BigDecimal.ZERO;
            for (Update update : updates) {
                BigDecimal current = new BigDecimal(update.progress());
                assertTrue(current.compareTo(previous) >= 0);
                previous = current;
                assertNotEquals("Retained progress", update.operation());
                assertNotEquals("Creating isolated page", update.operation());
                assertFalse(update.operation().contains(StartupApplication.Prototype.class.getName()));
            }
            return updates;
        } finally {
            if (application.isAlive()) {
                application.destroyForcibly();
                application.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private static List<Update> beanUpdates(List<Update> updates) {
        List<Update> beanUpdates = updates.stream()
            .filter(update -> update.operation().equals(SESSION) || update.operation().equals(CATALOG))
            .toList();
        assertEquals(2, beanUpdates.size());
        assertNotEquals(beanUpdates.getFirst().operation(), beanUpdates.getLast().operation());
        return beanUpdates;
    }

    private static Update parseUpdate(String line) {
        String payload = line.substring(PREFIX.length());
        int separator = payload.indexOf(',');
        assertTrue(separator > 0, line);
        String progress = payload.substring(0, separator);
        assertTrue(progress.matches("(?:0(?:\\.\\d{1,6})?|1)"), line);
        return new Update(progress, payload.substring(separator + 1));
    }

    private static String diagnostics(Path stdout, Path stderr) {
        try {
            return Files.readString(stdout) + "\n" + Files.readString(stderr);
        } catch (IOException exception) {
            return exception.toString();
        }
    }

    private record Update(String progress, String operation) {
    }
}
