package org.a8043.cwaFX;

import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.annotationHandlers.SettingsHandler;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.annotations.settings.Deserializer;
import org.a8043.cwaFX.annotations.settings.SettingsUpdate;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.userEvent.Event;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SettingsHandlerTest {
    @Test
    void persistsSettingsAndRestoresThemInANewContext() throws Exception {
        Path directory = Files.createTempDirectory("cwafx-settings-test-");
        Path settingsFile = directory.resolve("settings.json");
        SettingsHandler handler = new SettingsHandler();
        Settings settings = SavedSettings.class.getAnnotation(Settings.class);
        try {
            CwaFX writer = new CwaFX(SettingsHandlerTest.class, new String[0]);
            setSettingsBaseDir(writer, directory);
            SavedSettings saved = writer.getContext().getBean(SavedSettings.class, "");
            saved.setValue("saved value");

            handler.onEvent(SavedSettings.class, settings, new DestroyEvent(), writer.getContext());
            assertTrue(Files.exists(settingsFile));

            CwaFX reader = new CwaFX(SettingsHandlerTest.class, new String[0]);
            setSettingsBaseDir(reader, directory);
            handler.onEvent(SavedSettings.class, settings, new InitEvent(1), reader.getContext());

            assertEquals("saved value", reader.getContext().getBean(SavedSettings.class, "").getValue());
        } finally {
            Files.deleteIfExists(settingsFile);
            Files.deleteIfExists(directory);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void restoresFieldsAndReportsCustomDeserializerFailures(boolean checked, @TempDir Path directory)
        throws Exception {
        Path settingsFile = directory.resolve("settings.json");
        String contents = "{\"value\":\"saved value\",\"checked\":" + checked + "}";
        Files.writeString(settingsFile, contents);
        RecordingCwaFX cwaFX = new RecordingCwaFX();
        setSettingsBaseDir(cwaFX, directory);
        FailingSettings bean = cwaFX.getContext().getBean(FailingSettings.class, "", List.of("original"));

        SettingsHandler handler = new SettingsHandler();
        Settings settings = FailingSettings.class.getAnnotation(Settings.class);
        assertDoesNotThrow(() -> handler.onEvent(FailingSettings.class, settings, new InitEvent(1), cwaFX.getContext()));

        assertEquals("default", bean.getValue());
        assertEquals(List.of("original"), bean.getNested().getFirst());
        assertEquals(1, cwaFX.corruptions.size());
        ConfigurationCorruptedEvent corrupted = cwaFX.corruptions.getFirst();
        assertEquals(checked ? IOException.class : IllegalArgumentException.class, corrupted.getCause().getClass());
        assertEquals(settingsFile.toFile(), corrupted.getFile());
        assertEquals(FailingSettings.class, corrupted.getConfigurationType());
        assertTrue(corrupted.isBackupCreated());
        assertEquals(contents, Files.readString(settingsFile));
        try (var files = Files.list(directory)) {
            List<Path> backups = files.filter(path -> path.getFileName().toString()
                .startsWith("settings.json.corrupt-")).toList();
            assertEquals(1, backups.size());
            assertEquals(contents, Files.readString(backups.getFirst()));
        }
        handler.onEvent(FailingSettings.class, settings, new DestroyEvent(), cwaFX.getContext());
        JSONObject saved = new JSONObject(Files.readString(settingsFile));
        assertEquals("original", saved.getJSONArray("nested").getJSONArray(0).getStr(0));
    }

    @Test
    void commitsValidatedCustomUpdateToExistingBean(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("settings.json"), "{\"value\":\"saved value\"}");
        CwaFX app = new CwaFX(SettingsHandlerTest.class, new String[0]);
        setSettingsBaseDir(app, directory);
        FailingSettings bean = app.getContext().getBean(FailingSettings.class, "", List.of("original"));

        new SettingsHandler().onEvent(FailingSettings.class, FailingSettings.class.getAnnotation(Settings.class),
            new InitEvent(1), app.getContext());

        assertSame(bean, app.getContext().findBean(FailingSettings.class, ""));
        assertEquals(List.of("saved value"), bean.getNested().getFirst());
    }

    @Test
    void failedAutomaticSetterLeavesNestedDataAndWritebackIntact(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.json");
        Files.writeString(file, "{\"value\":\"changed\",\"nested\":[[\"invalid\"]]}");
        RecordingCwaFX app = new RecordingCwaFX();
        setSettingsBaseDir(app, directory);
        AppContext context = app.getContext();
        AutomaticSettings bean = context.getBean(AutomaticSettings.class, "");
        List<List<String>> original = bean.getNested();
        Settings settings = AutomaticSettings.class.getAnnotation(Settings.class);
        SettingsHandler handler = new SettingsHandler();

        handler.onEvent(AutomaticSettings.class, settings, new InitEvent(1), context);
        assertEquals("default", bean.getValue());
        assertSame(original, bean.getNested());
        assertEquals(List.of("original"), original.getFirst());
        assertEquals(1, app.corruptions.size());
        handler.onEvent(AutomaticSettings.class, settings, new DestroyEvent(), context);
        JSONObject saved = new JSONObject(Files.readString(file));
        assertEquals("default", saved.getStr("value"));
        assertEquals("original", saved.getJSONArray("nested").getJSONArray(0).getStr(0));
    }

    @Test
    void invalidJsonDoesNotInvokeTheCustomParser(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("settings.json"), "invalid JSON");
        RecordingCwaFX app = new RecordingCwaFX();
        setSettingsBaseDir(app, directory);
        FailingSettings bean = app.getContext().getBean(FailingSettings.class, "", List.of("original"));

        new SettingsHandler().onEvent(FailingSettings.class, FailingSettings.class.getAnnotation(Settings.class),
            new InitEvent(1), app.getContext());

        assertEquals(1, app.corruptions.size());
        assertEquals(List.of("original"), bean.getNested().getFirst());
    }

    @Test
    void propagatesDeserializerErrorsWithoutReportingCorruption(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("settings.json"), "{}");
        RecordingCwaFX cwaFX = new RecordingCwaFX();
        setSettingsBaseDir(cwaFX, directory);

        Error thrown = assertThrows(AssertionError.class, () -> new SettingsHandler().onEvent(
            ErrorSettings.class, ErrorSettings.class.getAnnotation(Settings.class),
            new InitEvent(1), cwaFX.getContext()));

        assertEquals("Deserializer failed", thrown.getMessage());
        assertTrue(cwaFX.corruptions.isEmpty());
    }

    @Test
    void rejectsInvalidDeserializerSignaturesWithoutReportingCorruption(@TempDir Path directory)
        throws Exception {
        Files.writeString(directory.resolve("settings.json"), "{}");
        RecordingCwaFX cwaFX = new RecordingCwaFX();
        setSettingsBaseDir(cwaFX, directory);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> new SettingsHandler().onEvent(InvalidSettings.class,
                InvalidSettings.class.getAnnotation(Settings.class), new InitEvent(1), cwaFX.getContext()));

        assertTrue(failure.getMessage().contains("must accept a single JSONObject parameter"));
        assertTrue(cwaFX.corruptions.isEmpty());
    }

    private static void setSettingsBaseDir(CwaFX cwaFX, Path directory) throws ReflectiveOperationException {
        Field field = AppConfig.class.getDeclaredField("settingsBaseDir");
        field.setAccessible(true);
        field.set(cwaFX.getConfig(), directory.toFile());
    }

    @Settings("settings.json")
    public static class SavedSettings {
        private String value = "default";

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }
    }

    private static class RecordingCwaFX extends CwaFX {
        private final List<ConfigurationCorruptedEvent> corruptions = new ArrayList<>();

        private RecordingCwaFX() {
            super(SettingsHandlerTest.class, new String[0]);
        }

        @Override
        public synchronized void publishUserEvent(Event event) {
            if (event instanceof ConfigurationCorruptedEvent corrupted) {
                corruptions.add(corrupted);
            }
            super.publishUserEvent(event);
        }
    }

    @Settings("settings.json")
    public static class FailingSettings extends SavedSettings {
        private List<List<String>> nested;

        public FailingSettings(List<String> initial) {
            nested = List.of(new ArrayList<>(initial));
        }

        @Deserializer
        private static SettingsUpdate<FailingSettings> deserialize(JSONObject json) throws Exception {
            List<List<String>> draft = List.of(new ArrayList<>());
            draft.getFirst().add(json.getStr("value"));
            if (json.containsKey("checked")) {
                if (json.getBool("checked")) throw new IOException("Invalid custom settings");
                throw new IllegalArgumentException("Invalid custom settings");
            }
            return bean -> bean.nested = draft;
        }

        public List<List<String>> getNested() {
            return nested;
        }
    }

    @Settings("settings.json")
    public static class AutomaticSettings extends SavedSettings {
        private List<List<String>> nested = List.of(new ArrayList<>(List.of("original")));

        public List<List<String>> getNested() {
            return nested;
        }

        public void setNested(List<List<String>> values) {
            nested.getFirst().addAll(values.getFirst());
            throw new IllegalArgumentException("Invalid nested settings");
        }
    }

    @Settings("settings.json")
    public static class ErrorSettings extends SavedSettings {
        @Deserializer
        private static SettingsUpdate<ErrorSettings> deserialize(JSONObject json) {
            throw new AssertionError("Deserializer failed");
        }
    }

    @Settings("settings.json")
    public static class InvalidSettings {
        @Deserializer
        private void deserialize() {
        }
    }
}
