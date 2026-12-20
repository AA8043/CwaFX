package org.a8043.cwaFX.keymapping;

import javafx.scene.Node;
import javafx.scene.input.KeyCombination;
import lombok.Value;

import java.util.Objects;

/** Immutable mapping metadata. The three-argument constructor uses the action name as its label. */
@Value
public class KeyMapping {
    String name;
    KeyCombination key;
    Node onlyIn;
    String descriptionKey;
    KeyCombination defaultKey;
    boolean overridden;

    public KeyMapping(String name, KeyCombination key, Node onlyIn) {
        this(name, key, onlyIn, null);
    }

    public KeyMapping(String name, KeyCombination key, Node onlyIn, String descriptionKey) {
        this(name, key, onlyIn, descriptionKey, key, false);
    }

    KeyMapping(String name, KeyCombination key, Node onlyIn, String descriptionKey,
               KeyCombination defaultKey, boolean overridden) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Action name must not be blank.");
        this.name = name;
        this.key = Objects.requireNonNull(key, "Key");
        this.onlyIn = onlyIn;
        this.descriptionKey = descriptionKey == null || descriptionKey.isBlank() ? null : descriptionKey;
        this.defaultKey = Objects.requireNonNull(defaultKey, "Default key");
        this.overridden = overridden;
    }

    KeyMapping withKey(KeyCombination value, boolean override) {
        return new KeyMapping(name, value, onlyIn, descriptionKey, defaultKey, override);
    }
}
