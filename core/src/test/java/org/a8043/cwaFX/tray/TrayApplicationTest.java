package org.a8043.cwaFX.tray;

import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.tray.fixture.TrayApplication;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;

class TrayApplicationTest {
    @ParameterizedTest
    @ValueSource(strings = {"disabled", "headless", "last-window", "click"})
    void preservesWindowAndShutdownBehavior(String mode, @TempDir Path directory) throws Exception {
        Path log = directory.resolve("application.log");
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Files.writeString(directory.resolve("app.json"), """
            {"defaultLanguage":"en", "systemTray": {
                "enabled": %s, "icon":"/tray.png", "tooltip":"Configured tooltip"
            }}
            """.formatted(!mode.equals("disabled")));
        BufferedImage icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        icon.setRGB(0, 0, 0xFF00FF00);
        assertTrue(ImageIO.write(icon, "png", directory.resolve("tray.png").toFile()));

        List<String> command = new ArrayList<>(List.of(java.toString(), "-Duser.home=" + directory));
        if (mode.equals("headless")) command.add("-Djava.awt.headless=true");
        command.addAll(List.of("-cp", directory + File.pathSeparator + System.getProperty("cwafx.test.classpath"),
            TrayApplication.class.getName(), mode));
        Process application = new ProcessBuilder(command)
            .directory(directory.toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
        try {
            assertTrue(application.waitFor(35, TimeUnit.SECONDS), () -> diagnostics(log));
            assertEquals(0, application.exitValue(), () -> diagnostics(log));
            Path settings = directory.resolve(".cwafx/app-" + TrayApplication.class.getName());
            JSONObject windowStatus = new JSONObject(Files.readString(settings.resolve("windowStatus.json")));
            assertNotNull(windowStatus.getJSONObject("main"));
            if (mode.equals("click") && "true".equals(System.getenv("CWAFX_TEST_NATIVE_TRAY"))) {
                assertTrue(diagnostics(log).contains("native tray actions verified"), () -> diagnostics(log));
            }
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
