package org.a8043.cwaFX;

import cn.hutool.core.annotation.Alias;
import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.annotationhandlers.SettingsHandler;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.settings.Deserializer;
import org.a8043.cwaFX.annotations.settings.Ignore;
import org.a8043.cwaFX.config.ConfigurationCorruptedEvent;
import org.a8043.cwaFX.config.SettingsUpdate;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.userEvent.Event;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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

    @Test
    void mapsOnlyBackedPropertiesAndSkipsAutowiredAccessors(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.json");
        Files.writeString(file, """
            {"title":"  saved  ","dependency":{"secret":"old"},"computed":"ignore"}
            """);
        RecordingCwaFX app = new RecordingCwaFX();
        setSettingsBaseDir(app, directory);
        AppContext context = app.getContext();
        context.getClasses().register(FilteredSettings.class, List.of(FilteredSettings.class.getAnnotations()));
        SettingsDependency dependency = new SettingsDependency();
        context.addBean(new BeanKey(SettingsDependency.class, "dependency"), dependency);

        app.notifyEvent(new InitEvent(0));
        app.notifyEvent(new InitEvent(1));

        FilteredSettings bean = context.findBean(FilteredSettings.class, "");
        assertSame(dependency, bean.dependency);
        assertEquals("saved", bean.title);
        assertTrue(app.corruptions.isEmpty());

        app.notifyEvent(new DestroyEvent());
        JSONObject saved = new JSONObject(Files.readString(file));
        assertEquals("[saved]", saved.getStr("title"));
        assertFalse(saved.containsKey("dependency"));
        assertFalse(saved.containsKey("computed"));
    }

    @Test
    void preservesInheritedFieldsLegacyKeysAndGenericTypes(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.json");
        Files.writeString(file, """
            {"limit_count":12,"page_size":24,"isEnabled":true,"modes":["ACTIVE"],
             "readOnly":"overwrite","shadowed":"overwrite"}
            """);
        RecordingCwaFX app = new RecordingCwaFX();
        setSettingsBaseDir(app, directory);
        AppContext context = app.getContext();
        Settings settings = CompatibleSettings.class.getAnnotation(Settings.class);
        SettingsHandler handler = new SettingsHandler();

        handler.onEvent(CompatibleSettings.class, settings, new InitEvent(1), context);

        CompatibleSettings bean = context.findBean(CompatibleSettings.class, "");
        assertEquals(12, bean.limit);
        assertEquals(24, bean.pageSize);
        assertTrue(bean.isEnabled());
        assertEquals(List.of(Mode.ACTIVE), bean.getModes());
        assertEquals("initial", bean.getReadOnly());
        assertEquals("superclass", ((SettingsBase<?>) bean).shadowed);
        assertEquals("subclass", bean.shadowed);
        assertTrue(app.corruptions.isEmpty());

        handler.onEvent(CompatibleSettings.class, settings, new DestroyEvent(), context);
        JSONObject saved = new JSONObject(Files.readString(file));
        assertEquals(12, saved.getInt("limit_count"));
        assertEquals(24, saved.getInt("pageSize"));
        assertTrue(saved.getBool("isEnabled"));
        assertEquals("ACTIVE", saved.getJSONArray("modes").getStr(0));
        assertEquals("initial", saved.getStr("readOnly"));
        assertFalse(saved.containsKey("shadowed"));
    }

    @Test
    void loadsAndSavesNestedBeansRecordsAndFiles(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.json");
        Files.writeString(file, """
            {"profile":{"display_name":"  main  ","details":{"label":"concrete setter"},
                        "internal":"override","dependency":{"secret":"old"},
                        "readOnly":"override","writeOnly":"updated"},
             "selection":{"profile":{"displayName":"selected"},"secret":"ignore"},
             "history":[{"profile":{"displayName":"first"},"priority":1},
                        {"profile":{"displayName":"second"},"priority":2}],
             "profiles":{"z":{"displayName":"last"},"a":{"displayName":"first"}},
             "sortedProfiles":{"42":{"displayName":"typed key"}},
             "profileArray":[{"displayName":"array"}],
             "recent":{"nested":[[{"profile":{"displayName":"nested"}}]]},
             "folder":"~/custom~folder","folders":["relative", "~\\\\another"],"internal":"override"}
            """);
        RecordingCwaFX writer = new RecordingCwaFX();
        setSettingsBaseDir(writer, directory);
        SettingsHandler handler = new SettingsHandler();
        Settings settings = NestedSettings.class.getAnnotation(Settings.class);

        handler.onEvent(NestedSettings.class, settings, new InitEvent(1), writer.getContext());

        NestedSettings bean = writer.getContext().findBean(NestedSettings.class, "");
        assertNestedSettings(bean);
        assertEquals("updated", bean.profile.getWriteOnly());
        assertTrue(writer.corruptions.isEmpty());
        handler.onEvent(NestedSettings.class, settings, new DestroyEvent(), writer.getContext());
        JSONObject saved = new JSONObject(Files.readString(file));
        assertFalse(saved.containsKey("internal"));
        JSONObject profile = saved.getJSONObject("profile");
        assertFalse(profile.containsKey("internal"));
        assertFalse(profile.containsKey("dependency"));
        assertFalse(profile.containsKey("writeOnly"));
        assertEquals("read default", profile.getStr("readOnly"));
        assertFalse(saved.getJSONObject("selection").containsKey("secret"));

        RecordingCwaFX reader = new RecordingCwaFX();
        setSettingsBaseDir(reader, directory);
        handler.onEvent(NestedSettings.class, settings, new InitEvent(1), reader.getContext());

        NestedSettings restored = reader.getContext().findBean(NestedSettings.class, "");
        assertNestedSettings(restored);
        assertEquals("write default", restored.profile.getWriteOnly());
        assertTrue(reader.corruptions.isEmpty());
    }

    private static void assertNestedSettings(NestedSettings bean) {
        assertEquals("main", bean.profile.getDisplayName());
        assertEquals(new ProfileDetails("concrete setter"), bean.profile.getDetails());
        assertEquals("unchanged", bean.profile.internal);
        assertNull(bean.profile.dependency);
        assertEquals("read default", bean.profile.getReadOnly());
        assertEquals("selected", bean.selection.profile().getDisplayName());
        assertEquals(0, bean.selection.priority());
        assertEquals("record default", bean.selection.secret());
        assertEquals(List.of("first", "second"), bean.history.stream().map(value -> value.profile().getDisplayName()).toList());
        assertEquals(List.of("z", "a"), new ArrayList<>(bean.profiles.keySet()));
        assertEquals("typed key", bean.sortedProfiles.get(42).getDisplayName());
        assertEquals("array", bean.profileArray[0].getDisplayName());
        assertEquals("nested", bean.recent.nested.getFirst().getFirst().profile().getDisplayName());
        assertEquals(new File(System.getProperty("user.home"), "custom~folder"), bean.folder);
        assertEquals(List.of(new File("relative"), new File(System.getProperty("user.home"), "another")), bean.folders);
        assertEquals("unchanged", bean.internal);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "\"profile\":{\"displayName\":\" \"}",
        "\"selection\":{\"profile\":{\"displayName\":\"valid\"},\"priority\":-1}",
        "\"folder\":{}"
    })
    void invalidNestedValuesLeaveTheLiveSettingsUnchanged(String invalidField, @TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("settings.json"), "{\"value\":\"changed\"," + invalidField + "}");
        RecordingCwaFX app = new RecordingCwaFX();
        setSettingsBaseDir(app, directory);
        AppContext context = app.getContext();
        NestedSettings bean = context.getBean(NestedSettings.class, "");
        Profile original = bean.profile;

        new SettingsHandler().onEvent(NestedSettings.class, NestedSettings.class.getAnnotation(Settings.class),
            new InitEvent(1), context);

        assertEquals("default", bean.getValue());
        assertSame(original, bean.profile);
        assertNull(bean.selection);
        assertNull(bean.folder);
        assertEquals(1, app.corruptions.size());
        assertInstanceOf(IllegalArgumentException.class, app.corruptions.getFirst().getCause());
        assertTrue(app.corruptions.getFirst().isBackupCreated());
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

    @Bean
    @Settings("settings.json")
    public static class FilteredSettings {
        private String title = "default";

        @Autowired
        private SettingsDependency dependency;

        private String getTitle() {
            return "[" + title + "]";
        }

        private void setTitle(String title) {
            this.title = title.strip();
        }

        public SettingsDependency getDependency() {
            throw new AssertionError("Getter for @Autowired field called");
        }

        public void setDependency(SettingsDependency dependency) {
            throw new AssertionError("Setter for @Autowired field called");
        }

        public String getComputed() {
            throw new AssertionError("Getter without a field called");
        }

        public void setComputed(String computed) {
            throw new AssertionError("Setter without a field called");
        }
    }

    public static class SettingsDependency {
        public String secret = "injected";
    }

    enum Mode { ACTIVE }

    public static class SettingsBase<T> {
        @Alias("limit_count")
        public int limit = 1;
        public int pageSize = 1;
        public String shadowed = "superclass";
        private boolean isEnabled;
        private List<T> modes = List.of();
        private final String readOnly = "initial";

        public boolean isEnabled() {
            return isEnabled;
        }

        public void setEnabled(boolean enabled) {
            isEnabled = enabled;
        }

        public List<T> getModes() {
            return modes;
        }

        public void setModes(List<T> modes) {
            this.modes = modes;
        }

        public String getReadOnly() {
            return readOnly;
        }
    }

    @Settings("settings.json")
    public static class CompatibleSettings extends SettingsBase<Mode> {
        private transient String shadowed = "subclass";
    }

    @Settings("settings.json")
    public static class NestedSettings extends SavedSettings {
        public Profile profile = new Profile();
        public Selection<Profile> selection;
        public List<Selection<Profile>> history;
        public Map<String, Profile> profiles;
        public TreeMap<Integer, Profile> sortedProfiles;
        public Profile[] profileArray;
        public RecentSelections recent;
        public File folder;
        public List<File> folders;
        @Ignore
        public String internal = "unchanged";
    }

    public static class Profile {
        private String displayName = "default";
        private Details details;
        @Ignore
        public String internal = "unchanged";
        @Autowired
        public SettingsDependency dependency;
        private String readOnly = "read default";
        private String writeOnly = "write default";

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            if (displayName.isBlank()) throw new IllegalArgumentException("Missing profile name");
            this.displayName = displayName.strip();
        }

        public Details getDetails() {
            return details;
        }

        public void setDetails(ProfileDetails details) {
            this.details = details;
        }

        public String getReadOnly() {
            return readOnly;
        }

        @Ignore
        public void setReadOnly(String readOnly) {
            this.readOnly = readOnly;
        }

        @Ignore
        public String getWriteOnly() {
            return writeOnly;
        }

        public void setWriteOnly(String writeOnly) {
            this.writeOnly = writeOnly;
        }
    }

    public interface Details {
    }

    public record ProfileDetails(String label) implements Details {
    }

    private record Selection<T>(T profile, int priority, @Ignore String secret) {
        private Selection {
            if (priority < 0) throw new IllegalArgumentException("Negative priority");
            secret = secret == null ? "record default" : secret;
        }
    }

    public static class Recent<T> {
        public List<List<T>> nested;
    }

    public static class RecentSelections extends Recent<Selection<Profile>> {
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
