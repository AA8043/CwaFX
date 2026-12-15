package org.a8043.cwaFX.keyMapping;

import cn.hutool.json.JSONObject;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.input.*;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.ConfigurationFile;
import org.a8043.cwaFX.JsonFileStore;
import org.a8043.cwaFX.events.DestroyEvent;

import java.util.*;

/**
 * Application shortcuts, ordered by registration. Mutations may be made during startup or on FX.
 * Snapshot queries are thread safe; observe {@link #getMappings()} and query conflicts on FX.
 * User overrides are saved on application destruction. Defaults are always supplied by registration.
 */
public class KeyMappings {
    private final Map<String, KeyMapping> mappings = new LinkedHashMap<>();
    private final ObservableList<KeyMapping> observable = FXCollections.observableArrayList();
    private final ObservableList<KeyMapping> readOnly = FXCollections.unmodifiableObservableList(observable);
    private final JSONObject json;
    private volatile List<KeyMapping> snapshot = List.of();

    public KeyMappings(CwaFX cwaFX) {
        ConfigurationFile configuration = cwaFX.getConfig().configurationFile("keyMappings.json");
        JSONObject loaded = JsonFileStore.readConfiguration(configuration, cwaFX, KeyMapping.class);
        try {
            for (String name : loaded.keySet()) decode(loaded.getStr(name));
        } catch (RuntimeException failure) {
            JsonFileStore.reportConfigurationCorruption(configuration, cwaFX, KeyMapping.class, failure);
            loaded = new JSONObject();
        }
        json = loaded;
        cwaFX.addOnEvent(e -> {
            if (e instanceof DestroyEvent) {
                String snapshot;
                synchronized (this) { snapshot = json.toString(); }
                cwaFX.saveConfiguration(configuration, snapshot);
            }
        });
    }

    /** Immutable snapshot, in registration order. Use getMappings() for observable FX updates. */
    public List<KeyMapping> getKeyMappings() { return snapshot; }

    /** Live, unmodifiable view. Access and attach listeners on the FX thread. */
    public ObservableList<KeyMapping> getMappings() { return readOnly; }

    /** Registers a unique action name and retains its default, even if an override was loaded. */
    public void add(KeyMapping mapping) {
        Objects.requireNonNull(mapping, "Mapping");
        synchronized (this) {
            if (mappings.containsKey(mapping.getName()))
                throw new IllegalArgumentException("Duplicate key mapping: " + mapping.getName());
            String saved = json.getStr(mapping.getName());
            mappings.put(mapping.getName(), saved == null ? mapping.withKey(mapping.getDefaultKey(), false)
                : mapping.withKey(decode(saved), true));
            snapshot = List.copyOf(mappings.values());
        }
        publish();
    }

    /** Sets an override for a registered action without changing its dispatch priority. */
    public void setKey(String name, KeyCombination key) {
        Objects.requireNonNull(key, "Key");
        synchronized (this) {
            KeyMapping mapping = requireMapping(name);
            json.set(name, key == KeyCombination.NO_MATCH ? "NO_MATCH" : key.getName());
            mappings.put(name, mapping.withKey(key, true));
            snapshot = List.copyOf(mappings.values());
        }
        publish();
    }

    public synchronized KeyCombination getKey(String name) {
        KeyMapping mapping = mappings.get(name);
        return mapping == null ? null : mapping.getKey();
    }

    public synchronized boolean isOverridden(String name) { return requireMapping(name).isOverridden(); }

    /** Whether any persisted override exists, including an action not registered in this run. */
    public synchronized boolean hasOverrides() { return !json.isEmpty(); }

    /** Removes the user override and uses the default supplied by the application. */
    public void resetToDefault(String name) {
        synchronized (this) {
            KeyMapping mapping = requireMapping(name);
            json.remove(name);
            mappings.put(name, mapping.withKey(mapping.getDefaultKey(), false));
            snapshot = List.copyOf(mappings.values());
        }
        publish();
    }

    /** Clears all overrides, including stored overrides for actions not currently registered. */
    public void resetAllToDefaults() {
        synchronized (this) {
            json.clear();
            mappings.replaceAll((_, mapping) -> mapping.withKey(mapping.getDefaultKey(), false));
            snapshot = List.copyOf(mappings.values());
        }
        publish();
    }

    /** Returns at most one action: exact focus first, then global; ties use registration order. */
    public KeyMapping resolve(KeyEvent event, Node focusOwner) {
        if (event.isConsumed() || event.getEventType() != KeyEvent.KEY_PRESSED) return null;
        List<KeyMapping> snapshot = getKeyMappings();
        if (focusOwner != null) {
            for (KeyMapping mapping : snapshot)
                if (mapping.getOnlyIn() == focusOwner && mapping.getKey().match(event)) return mapping;
        }
        for (KeyMapping mapping : snapshot)
            if (mapping.getOnlyIn() == null && mapping.getKey().match(event)) return mapping;
        return null;
    }

    /** Known overlaps of standard JavaFX combinations on the current platform and keyboard layout. */
    public List<KeyMappingConflict> getConflicts() {
        List<KeyMapping> snapshot = getKeyMappings();
        List<KeyMappingConflict> conflicts = new ArrayList<>();
        for (int i = 0; i < snapshot.size(); i++)
            for (int j = i + 1; j < snapshot.size(); j++)
                addConflict(conflicts, snapshot.get(i), snapshot.get(j));
        return List.copyOf(conflicts);
    }

    /** Previews a replacement without modifying mappings or persisted overrides. */
    public List<KeyMappingConflict> getConflicts(String name, KeyCombination candidate) {
        Objects.requireNonNull(candidate, "Candidate key");
        List<KeyMapping> snapshot = getKeyMappings();
        KeyMapping original = snapshot.stream().filter(m -> m.getName().equals(name)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unknown key mapping: " + name));
        List<KeyMappingConflict> conflicts = new ArrayList<>();
        KeyMapping replacement = original.withKey(candidate, true);
        for (KeyMapping other : snapshot)
            if (!other.getName().equals(name)) addConflict(conflicts, replacement, other);
        return List.copyOf(conflicts);
    }

    private static void addConflict(List<KeyMappingConflict> result, KeyMapping a, KeyMapping b) {
        if (a.getOnlyIn() != null && b.getOnlyIn() != null && a.getOnlyIn() != b.getOnlyIn()) return;
        if (!overlaps(a.getKey(), b.getKey())) return;
        KeyMappingConflict.Scope scope = a.getOnlyIn() == null && b.getOnlyIn() == null
            ? KeyMappingConflict.Scope.GLOBAL : a.getOnlyIn() == b.getOnlyIn()
            ? KeyMappingConflict.Scope.SAME_FOCUS : KeyMappingConflict.Scope.GLOBAL_AND_FOCUS;
        result.add(new KeyMappingConflict(a, b, scope));
    }

    private static boolean overlaps(KeyCombination a, KeyCombination b) {
        if (!standard(a) || !standard(b)) return false;
        // Delegate modifier, Shortcut alias and character layout semantics to JavaFX itself.
        KeyCode[] codes = a instanceof KeyCodeCombination code ? new KeyCode[]{code.getCode()}
            : b instanceof KeyCodeCombination code ? new KeyCode[]{code.getCode()} : KeyCode.values();
        for (KeyCode code : codes) {
            if (code == KeyCode.UNDEFINED) continue;
            for (int flags = 0; flags < 16; flags++) {
                KeyEvent event = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code,
                    (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, (flags & 8) != 0);
                if (a.match(event) && b.match(event)) return true;
            }
        }
        return false;
    }

    private static boolean standard(KeyCombination key) {
        return key instanceof KeyCodeCombination || key instanceof KeyCharacterCombination;
    }

    private synchronized KeyMapping requireMapping(String name) {
        KeyMapping result = mappings.get(name);
        if (result == null) throw new IllegalArgumentException("Unknown key mapping: " + name);
        return result;
    }

    private static KeyCombination decode(String text) {
        return "NO_MATCH".equals(text) ? KeyCombination.NO_MATCH : KeyCombination.valueOf(text);
    }

    private void publish() {
        Runnable update = () -> observable.setAll(getKeyMappings());
        if (Platform.isFxApplicationThread()) update.run();
        else {
            try { Platform.runLater(update); }
            catch (IllegalStateException notStarted) { update.run(); }
        }
    }
}
