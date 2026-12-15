package org.a8043.cwaFX;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class LoggingConfigurationTest {
    @Test
    void hostExceptionsAreQuietByDefaultAndCanBeEnabledByTheHost(@TempDir Path directory) throws Exception {
        String standard = launch(directory, null);
        assertTrue(standard.contains("Configuration probe visible"));
        assertFalse(standard.contains("Configuration probe debug"));
        assertFalse(standard.contains("sensitive-exception-marker"));
        assertFalse(Files.exists(directory.resolve(".simpleCode")));

        Path configuration = directory.resolve("host-log4j2.xml");
        Files.writeString(configuration, """
            <Configuration>
              <Appenders>
                <Console name="host"><PatternLayout pattern="%msg%n%ex{full}"/></Console>
              </Appenders>
              <Loggers><Root level="info"><AppenderRef ref="host"/></Root></Loggers>
            </Configuration>
            """);
        assertTrue(launch(directory, configuration).contains("sensitive-exception-marker"));
    }

    private static String launch(Path directory, Path configuration) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path log = Files.createTempFile(directory, "console-", ".log");
        List<String> command = new ArrayList<>(List.of(java.toString(), "-Duser.home=" + directory));
        var logConfiguration = configuration == null ? LogEmitter.class.getResource("/log4j2.xml").toURI() : configuration.toUri();
        command.add("-Dlog4j2.configurationFile=" + logConfiguration);
        command.addAll(List.of("-cp", System.getProperty("cwafx.test.classpath"), LogEmitter.class.getName()));
        Process child = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(child.waitFor(20, TimeUnit.SECONDS));
            String output = Files.readString(log);
            assertEquals(0, child.exitValue(), output);
            return output;
        } finally {
            if (child.isAlive()) child.destroyForcibly();
        }
    }

    public static class LogEmitter {
        public static void main(String[] args) {
            var log = LoggerFactory.getLogger(LogEmitter.class);
            log.debug("Configuration probe debug");
            log.error("Configuration probe visible", new IllegalStateException("sensitive-exception-marker"));
        }
    }
}
