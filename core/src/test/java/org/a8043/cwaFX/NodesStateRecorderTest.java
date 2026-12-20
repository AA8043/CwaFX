package org.a8043.cwaFX;

import cn.hutool.json.JSONObject;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.Pane;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.nodestatefixture.NodeStateApplication;
import org.a8043.cwaFX.state.NodesStateRecorder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class NodesStateRecorderTest {
    @TempDir
    Path directory;

    @BeforeAll
    static void startToolkit() throws Exception {
        CommandTestSupport.startToolkit();
    }

    @Test
    void namesRepeatedCallsAndReturnsDetachedSnapshots() throws Exception {
        var recorder = new NodesStateRecorder(application());
        assertThrows(IllegalStateException.class, () -> recorder.getState("missing"));
        CommandTestSupport.onFx(() -> {
            SplitPane first = new SplitPane(new Pane(), new Pane());
            SplitPane second = new SplitPane(new Pane(), new Pane());
            first.setDividerPosition(0, 0.2);
            second.setDividerPosition(0, 0.8);
            int line = new Throwable().getStackTrace()[0].getLineNumber() + 1;
            for (SplitPane pane : List.of(first, second)) recorder.manage(pane);
            String base = "NodesStateRecorderTest:" + line;
            var original = recorder.getState(base);
            assertEquals(List.of(0.2), original.get("dividerPositions"));
            assertEquals(List.of(0.8), recorder.getState(base + "-2").get("dividerPositions"));
            assertThrows(UnsupportedOperationException.class, () -> original.put("another", 1));
            assertThrows(UnsupportedOperationException.class, () -> ((List<?>) original.get("dividerPositions")).clear());
            first.setDividerPosition(0, 0.4);
            assertEquals(List.of(0.4), recorder.getState(base).get("dividerPositions"));
            assertEquals(List.of(0.2), original.get("dividerPositions"));
            recorder.manage("unsupported", new Pane());
            assertNull(recorder.getState("unsupported"));
            assertNull(recorder.getState("missing"));
            recorder.close(false);
            return null;
        });
    }

    @Test
    void ignoresDividerStateWhenThePaneHasDifferentItems() throws Exception {
        var recorder = new NodesStateRecorder(application());
        CommandTestSupport.onFx(() -> {
            SplitPane old = new SplitPane(new Pane(), new Pane());
            old.setDividerPosition(0, 0.2);
            recorder.manage("layout", old);
            SplitPane differentlySized = new SplitPane(new Pane(), new Pane(), new Pane());
            differentlySized.setDividerPositions(0.3, 0.7);
            recorder.manage("layout", differentlySized);
            assertArrayEquals(new double[]{0.3, 0.7}, differentlySized.getDividerPositions(), 0.001);
            recorder.close(false);
            return null;
        });
    }

    @Test
    void savesAndRestoresAcrossProcessesWithoutLosingUnvisitedState() throws Exception {
        Path file = stateFile();
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
            {"unvisited":{"type":"example.Pane","state":{"marker":"kept"}}}
            """);
        start("write", 0);
        JSONObject saved = new JSONObject(Files.readString(file));
        assertEquals(73, saved.getJSONObject("value").getJSONObject("state").getInt("value"));
        assertEquals("kept", saved.getJSONObject("unvisited").getJSONObject("state").getStr("marker"));
        start("restore", 0);
    }

    @Test
    void reportsAndBacksUpCorruptStateBeforeRecordingNewState() throws Exception {
        Path file = stateFile();
        Files.createDirectories(file.getParent());
        Files.writeString(file, "[\"not an object\"]");
        start("corrupt", 0);
        assertTrue(new JSONObject(Files.readString(file)).containsKey("value"));
        try (var files = Files.list(file.getParent())) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().startsWith("nodesState.json.corrupt-")));
        }
    }

    @Test
    void leavesExistingSnapshotsInPlaceWhenStartupFails() throws Exception {
        Path file = stateFile();
        Files.createDirectories(file.getParent());
        String saved = "{\"value\":{\"type\":\"example.Pane\",\"state\":{\"value\":12}}}";
        Files.writeString(file, saved);
        String log = start("fail-startup", 1);
        assertTrue(log.contains("Intentional startup failure"), log);
        assertEquals(saved, Files.readString(file));
    }

    @Test
    void reservesTheStateFileForTheRecorder() {
        var failure = assertThrows(IllegalStateException.class,
            () -> application().validateConfigurationOwners(Set.of(CollidingSettings.class)));
        assertTrue(failure.getMessage().contains("nodesState.json"));
        assertTrue(failure.getMessage().contains(NodesStateRecorder.class.getName()));
    }

    private CwaFX application() {
        var app = new CwaFX(NodesStateRecorderTest.class, new String[0]);
        app.getConfig().load(new JSONObject().set("settingsBaseDir", directory.toString()));
        return app;
    }

    private Path stateFile() {
        return directory.resolve(".cwafx/app-" + NodeStateApplication.class.getName()).resolve("nodesState.json");
    }

    private String start(String mode, int exitCode) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path log = directory.resolve(mode + ".log");
        Process application = new ProcessBuilder(java.toString(), "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
            "-Duser.home=" + directory,
            "-cp", System.getProperty("cwafx.test.classpath"), NodeStateApplication.class.getName(), mode)
            .directory(directory.toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
        try {
            assertTrue(application.waitFor(30, TimeUnit.SECONDS), () -> diagnostics(log));
            assertEquals(exitCode, application.exitValue(), () -> diagnostics(log));
            return diagnostics(log);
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

    @Settings("nodesState.json")
    private static class CollidingSettings {}
}
