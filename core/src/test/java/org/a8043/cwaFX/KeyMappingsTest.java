package org.a8043.cwaFX;

import javafx.collections.ListChangeListener;
import javafx.scene.control.TextField;
import javafx.scene.input.*;
import javafx.scene.layout.VBox;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.events.KeyPressEvent;
import org.a8043.cwaFX.keyMapping.KeyMapping;
import org.a8043.cwaFX.keyMapping.KeyMappingConflict;
import org.a8043.cwaFX.keyMapping.KeyMappings;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.a8043.cwaFX.CommandTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class KeyMappingsTest {
    @TempDir Path directory;
    @BeforeAll static void setup() throws Exception { startToolkit(); }

    @Test void defaultsOverridesPersistenceAndReadOnlyViews() throws Exception {
        Files.writeString(directory.resolve("keyMappings.json"), "{\"save\":\"Ctrl+L\",\"unregistered\":\"Ctrl+U\"}");
        onFx(() -> {
            CwaFX app = app();
            KeyMappings keys = new KeyMappings(app);
            AtomicInteger updates = new AtomicInteger();
            keys.getMappings().addListener((ListChangeListener<KeyMapping>) _ -> updates.incrementAndGet());
            KeyCombination defaultKey = key("Shortcut+S");
            keys.add(new KeyMapping("save", defaultKey, null, "save.description"));
            assertEquals(key("Ctrl+L"), keys.getKey("save"));
            assertEquals(defaultKey, keys.getMappings().getFirst().getDefaultKey());
            assertEquals("save.description", keys.getMappings().getFirst().getDescriptionKey());
            assertTrue(keys.isOverridden("save"));
            assertThrows(UnsupportedOperationException.class, () -> keys.getMappings().clear());
            assertThrows(UnsupportedOperationException.class, () -> keys.getKeyMappings().clear());
            assertThrows(IllegalArgumentException.class, () -> keys.add(new KeyMapping("save", defaultKey, null)));
            assertThrows(IllegalArgumentException.class, () -> keys.setKey("missing", defaultKey));
            keys.add(new KeyMapping("other", key("Ctrl+O"), null));
            keys.setKey("save", key("Ctrl+K"));
            assertEquals(List.of("save", "other"), keys.getKeyMappings().stream().map(KeyMapping::getName).toList());
            keys.resetToDefault("save");
            assertEquals(defaultKey, keys.getKey("save"));
            assertFalse(keys.isOverridden("save"));
            app.notifyEvent(new DestroyEvent());
            String persisted = Files.readString(directory.resolve("keyMappings.json"));
            assertFalse(persisted.contains("save"));
            assertFalse(persisted.contains("other"));
            assertTrue(persisted.contains("unregistered"));
            KeyMappings reloaded = new KeyMappings(app());
            reloaded.add(new KeyMapping("save", key("Ctrl+N"), null));
            assertEquals(key("Ctrl+N"), reloaded.getKey("save"), "New application default must take effect after reset");
            keys.setKey("save", KeyCombination.NO_MATCH);
            app.notifyEvent(new DestroyEvent());
            KeyMappings disabled = new KeyMappings(app());
            disabled.add(new KeyMapping("save", defaultKey, null));
            assertSame(KeyCombination.NO_MATCH, disabled.getKey("save"));
            keys.resetAllToDefaults();
            app.notifyEvent(new DestroyEvent());
            assertEquals("{}", Files.readString(directory.resolve("keyMappings.json")));
            assertTrue(updates.get() >= 6);
            return null;
        });
    }

    @Test void backgroundStartupRegistrationPublishesOnFx() throws Exception {
        KeyMappings keys = new KeyMappings(app());
        keys.add(new KeyMapping("save", key("Ctrl+S"), null));
        onFx(() -> {
            assertEquals("save", keys.getMappings().getFirst().getName());
            return null;
        });
    }

    @Test void detectsRealOverlapsAndFocusScopesWithoutMutating() throws Exception {
        onFx(() -> {
            KeyMappings keys = new KeyMappings(app());
            TextField first = new TextField(), second = new TextField();
            keys.add(new KeyMapping("global", key("Ctrl+K"), null));
            keys.add(new KeyMapping("local", key("Ctrl+K"), first));
            keys.add(new KeyMapping("otherNode", key("Ctrl+K"), second));
            keys.add(new KeyMapping("localAgain", key("Ctrl+K"), first));
            assertEquals(4, keys.getConflicts().size());
            assertEquals(1, keys.getConflicts().stream().filter(c -> c.getScope() == KeyMappingConflict.Scope.SAME_FOCUS).count());
            assertEquals(0, keys.getConflicts("global", key("Alt+X")).size());
            assertEquals(key("Ctrl+K"), keys.getKey("global"));
            keys.add(new KeyMapping("any", new KeyCodeCombination(KeyCode.S,
                KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_ANY), null));
            keys.add(new KeyMapping("shift", key("Ctrl+Shift+S"), null));
            assertEquals(1, keys.getConflicts("shift", key("Ctrl+Shift+S")).size());
            assertTrue(keys.getConflicts("shift", key("Alt+Shift+S")).isEmpty());
            KeyEvent ctrl = event(KeyCode.P, false, true, false, false);
            KeyEvent meta = event(KeyCode.P, false, false, false, true);
            KeyCombination platformKey = new KeyCodeCombination(KeyCode.P, KeyCombination.SHORTCUT_DOWN);
            keys.add(new KeyMapping("platform", platformKey, null));
            KeyCombination physical = platformKey.match(ctrl) ? key("Ctrl+P") : key("Meta+P");
            assertTrue(platformKey.match(ctrl) || platformKey.match(meta));
            assertEquals(1, keys.getConflicts("global", physical).size());
            keys.add(new KeyMapping("character", new KeyCharacterCombination("k", KeyCombination.CONTROL_DOWN), null));
            assertTrue(keys.getConflicts().stream().anyMatch(c -> c.getFirst().getName().equals("global")
                                                                  && c.getSecond().getName().equals("character")));
            keys.add(new KeyMapping("disabled", KeyCombination.NO_MATCH, null));
            assertTrue(keys.getConflicts("disabled", KeyCombination.NO_MATCH).isEmpty());
            return null;
        });
    }

    @Test void resolvesOneActionUsingFocusThenStableRegistrationOrder() throws Exception {
        onFx(() -> {
            KeyMappings keys = new KeyMappings(app());
            TextField focused = new TextField(), other = new TextField();
            keys.add(new KeyMapping("global", key("Ctrl+K"), null));
            keys.add(new KeyMapping("laterGlobal", key("Ctrl+K"), null));
            keys.add(new KeyMapping("local", key("Ctrl+K"), focused));
            keys.add(new KeyMapping("laterLocal", key("Ctrl+K"), focused));
            assertEquals("global", keys.resolve(press(KeyCode.K), null).getName());
            assertEquals("global", keys.resolve(press(KeyCode.K), other).getName());
            assertEquals("local", keys.resolve(press(KeyCode.K), focused).getName());
            keys.setKey("local", key("Ctrl+K"));
            assertEquals("local", keys.resolve(press(KeyCode.K), focused).getName());
            KeyEvent consumed = press(KeyCode.K);
            consumed.consume();
            assertNull(keys.resolve(consumed, focused));
            assertNull(keys.resolve(new KeyEvent(KeyEvent.KEY_RELEASED, "", "", KeyCode.K, false, true, false, false), focused));
            return null;
        });
    }

    @Test void existingWindowsUseNewKeysImmediatelyAndDispatchOnlyOnce() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                KeyMappings keys = fixture.app().getContext().getBean(KeyMappings.class, "KeyMappings");
                List<String> calls = new ArrayList<>();
                fixture.app().addOnEvent(e -> { if (e instanceof KeyPressEvent press) calls.add(press.getName()); });
                TextField focused = new TextField();
                VBox content = new VBox(focused);
                fixture.app().getContext().getBean(PageRegistry.class, "PageRegistry")
                    .register("input", content, null);
                var first = fixture.windows().create("first", "modal.info", 600, 450);
                var second = fixture.windows().create("second", "modal.info", 600, 450);
                first.navigate("input", null);
                first.show();
                focused.requestFocus();
                assertSame(focused, first.getStage().getScene().getFocusOwner());
                keys.add(new KeyMapping("global", key("Ctrl+K"), null));
                keys.add(new KeyMapping("later", key("Ctrl+K"), null));
                keys.add(new KeyMapping("local", key("Ctrl+K"), focused));
                focused.fireEvent(press(KeyCode.K));
                second.getPane().fireEvent(press(KeyCode.K));
                assertEquals(List.of("local", "global"), calls);
                calls.clear();
                keys.setKey("local", key("Ctrl+L"));
                focused.fireEvent(press(KeyCode.L));
                focused.fireEvent(press(KeyCode.K));
                assertEquals(List.of("local", "global"), calls);
                keys.resetToDefault("local");
                focused.fireEvent(press(KeyCode.K));
                assertEquals("local", calls.getLast());
                return null;
            });
        }
    }

    private CwaFX app() throws Exception {
        CwaFX app = new CwaFX(KeyMappingsTest.class, new String[0]);
        var field = AppConfig.class.getDeclaredField("settingsBaseDir");
        field.setAccessible(true);
        field.set(app.getConfig(), directory.toFile());
        return app;
    }
    private static KeyCombination key(String name) { return KeyCombination.valueOf(name); }
    static KeyEvent press(KeyCode code) { return event(code, false, true, false, false); }
    private static KeyEvent event(KeyCode code, boolean shift, boolean ctrl, boolean alt, boolean meta) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, ctrl, alt, meta);
    }
}
