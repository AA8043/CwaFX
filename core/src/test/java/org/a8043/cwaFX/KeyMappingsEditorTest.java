package org.a8043.cwaFX;

import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import org.a8043.cwaFX.components.MaterialButton;
import org.a8043.cwaFX.events.KeyPressEvent;
import org.a8043.cwaFX.i18n.I18n;
import org.a8043.cwaFX.keymapping.KeyMapping;
import org.a8043.cwaFX.keymapping.KeyMappings;
import org.a8043.cwaFX.keymapping.KeyMappingsEditor;
import org.a8043.cwaFX.window.WindowCreator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.a8043.cwaFX.CommandTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(45)
class KeyMappingsEditorTest {
    @TempDir Path directory;
    @BeforeAll static void setup() throws Exception { startToolkit(); }

    @Test void recordingBlocksActionsAndConflictsRequireConfirmation() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                var keys = fixture.app().getContext().getBean(KeyMappings.class, "KeyMappings");
                keys.add(new KeyMapping("first", KeyCombination.valueOf("Ctrl+K"), null, "modal.info"));
                keys.add(new KeyMapping("second", KeyCombination.valueOf("Ctrl+S"), null));
                AtomicInteger calls = new AtomicInteger();
                fixture.app().addOnEvent(e -> { if (e instanceof KeyPressEvent) calls.incrementAndGet(); });
                try (var editor = new KeyMappingsEditor(keys)) {
                    var window = fixture.windows().create("settings", "modal.info", 640, 520);
                    window.getPane().getChildren().add(editor);
                    window.show();
                    assertEquals("modal.info", list(editor).getItems().getFirst().getDescriptionKey());
                    assertTrue(((Label) editor.lookup("#keys-details")).getText().contains(I18n.get("modal.info")));
                    list(editor).getSelectionModel().select(1);
                    button(editor, "record").fire();
                    key(input(editor), KeyEvent.KEY_PRESSED, KeyCode.CONTROL, true);
                    assertTrue(button(editor, "apply").isDisabled());
                    key(input(editor), KeyEvent.KEY_PRESSED, KeyCode.K, true);
                    key(input(editor), KeyEvent.KEY_RELEASED, KeyCode.K, true);
                    assertEquals(0, calls.get(), "Recording must block existing window actions");
                    assertEquals(KeyCombination.valueOf("Ctrl+S"), keys.getKey("second"));
                    assertTrue(((Label) editor.lookup("#keys-conflicts")).getText().contains("first"));
                    assertTrue(button(editor, "apply").isDisabled());
                    var confirm = (CheckBox) editor.lookup("#keys-confirm");
                    assertTrue(confirm.isVisible());
                    confirm.setSelected(true);
                    assertFalse(button(editor, "apply").isDisabled());
                    button(editor, "apply").fire();
                    assertEquals(KeyCombination.valueOf("Ctrl+K"), keys.getKey("second"));
                    assertTrue(keys.isOverridden("second"));
                    key(window.getPane(), KeyEvent.KEY_PRESSED, KeyCode.K, true);
                    assertEquals(1, calls.get());
                    button(editor, "reset").fire();
                    assertEquals(KeyCombination.valueOf("Ctrl+S"), keys.getKey("second"));
                    assertFalse(keys.isOverridden("second"));
                    keys.setKey("first", KeyCombination.valueOf("Ctrl+P"));
                    button(editor, "reset-all").fire();
                    assertFalse(keys.isOverridden("first"));
                }
                return null;
            });
        }
    }

    @Test void cancellationSceneDetachAndCloseReleaseCaptureAndListeners() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                var keys = fixture.app().getContext().getBean(KeyMappings.class, "KeyMappings");
                keys.add(new KeyMapping("first", KeyCombination.valueOf("Ctrl+K"), null));
                var editor = new KeyMappingsEditor(keys);
                StackPane root = new StackPane(editor);
                Scene oldScene = new Scene(root, 640, 480);
                root.applyCss();
                root.layout();
                AtomicInteger passed = new AtomicInteger();
                oldScene.addEventHandler(KeyEvent.KEY_PRESSED, _ -> passed.incrementAndGet());
                button(editor, "record").fire();
                key(input(editor), KeyEvent.KEY_PRESSED, KeyCode.ESCAPE, false);
                assertEquals(0, passed.get());
                assertTrue(button(editor, "apply").isDisabled());
                button(editor, "record").fire();
                root.getChildren().clear();
                key(root, KeyEvent.KEY_PRESSED, KeyCode.K, true);
                assertEquals(1, passed.get(), "Detaching must remove the old scene filter");
                StackPane newRoot = new StackPane(editor);
                Scene newScene = new Scene(newRoot, 640, 480);
                newRoot.applyCss();
                newRoot.layout();
                newScene.addEventHandler(KeyEvent.KEY_PRESSED, _ -> passed.incrementAndGet());
                button(editor, "record").fire();
                key(input(editor), KeyEvent.KEY_PRESSED, KeyCode.K, true);
                assertEquals(1, passed.get());
                editor.close();
                editor.close();
                key(newRoot, KeyEvent.KEY_PRESSED, KeyCode.K, true);
                assertEquals(2, passed.get());
                keys.add(new KeyMapping("second", KeyCombination.valueOf("Ctrl+S"), null));
                assertEquals(1, list(editor).getItems().size(), "Closed editor must no longer observe mappings");
                assertTrue(editor.isDisabled());
                return null;
            });
        }
    }

    @Test void languageAndBothThemesWorkInSmallScrollableLayouts() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                var keys = fixture.app().getContext().getBean(KeyMappings.class, "KeyMappings");
                for (int i = 0; i < 30; i++)
                    keys.add(new KeyMapping("action-" + i, KeyCombination.valueOf("Ctrl+K"), null, "modal.info"));
                try {
                    for (Locale locale : List.of(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE)) {
                        I18n.load(KeyMappingsEditorTest.class, locale);
                        for (String style : List.of(WindowCreator.LIGHT_STYLE, WindowCreator.DARK_STYLE)) {
                            try (var editor = new KeyMappingsEditor(keys)) {
                                StackPane root = new StackPane(editor);
                                Scene scene = new Scene(root, 420, 320);
                                scene.getStylesheets().add(style);
                                root.applyCss();
                                root.layout();
                                assertEquals(I18n.get("keys.record"), button(editor, "record").getText());
                                assertEquals(30, list(editor).getItems().size());
                                assertTrue(((Label) editor.lookup("#keys-details")).getText().contains(I18n.get("modal.info")));
                                ScrollPane scroll = (ScrollPane) editor.lookup(".key-editor-controls");
                                assertTrue(scroll.getViewportBounds().getHeight() > 0);
                                assertTrue(scroll.getContent().getLayoutBounds().getHeight() > scroll.getViewportBounds().getHeight());
                            }
                        }
                    }
                } finally { I18n.load(KeyMappingsEditorTest.class, Locale.ENGLISH); }
                return null;
            });
        }
    }

    private static void key(Node target, EventType<KeyEvent> type, KeyCode code, boolean ctrl) {
        target.fireEvent(new KeyEvent(type, "", "", code, false, ctrl, false, false));
    }
    private static TextField input(KeyMappingsEditor editor) { return (TextField) editor.lookup("#keys-input"); }

    private static MaterialButton button(KeyMappingsEditor editor, String name) {
        return (MaterialButton) editor.lookup("#keys-" + name);
    }
    @SuppressWarnings("unchecked")
    private static ListView<KeyMapping> list(KeyMappingsEditor editor) {
        return (ListView<KeyMapping>) editor.lookup("#keys-list");
    }
}
