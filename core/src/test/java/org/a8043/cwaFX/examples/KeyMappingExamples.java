package org.a8043.cwaFX.examples;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import org.a8043.cwaFX.keyMapping.KeyMapping;
import org.a8043.cwaFX.keyMapping.KeyMappings;
import org.a8043.cwaFX.keyMapping.KeyMappingsEditor;

/** Compiled example. Call on FX and close the returned editor when its page is disposed. */
public final class KeyMappingExamples {
    private KeyMappingExamples() { }

    public static KeyMappingsEditor settings(KeyMappings mappings) {
        // Add shortcut.save to the application's language resources.
        mappings.add(new KeyMapping("save", new KeyCodeCombination(KeyCode.S,
            KeyCombination.SHORTCUT_DOWN), null, "shortcut.save"));
        return new KeyMappingsEditor(mappings);
    }
}
