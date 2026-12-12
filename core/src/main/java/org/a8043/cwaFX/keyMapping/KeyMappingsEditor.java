package org.a8043.cwaFX.keyMapping;

import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.event.EventHandler;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.a8043.cwaFX.I18n;
import org.a8043.cwaFX.components.MaterialButton;

import java.util.List;
import java.util.Objects;

/**
 * Embeddable shortcut settings. Construct, use and close on FX. Changes apply immediately;
 * the host application saves them on exit. Close this editor when its settings page is disposed.
 */
public final class KeyMappingsEditor extends VBox implements AutoCloseable {
    private final KeyMappings mappings;
    private final ListView<KeyMapping> list = new ListView<>();
    private final Label details = new Label();
    private final Label conflicts = new Label();
    private final Label policy = new Label(I18n.get("keys.policy"));
    private final TextField input = new TextField();
    private final MaterialButton record = new MaterialButton(I18n.get("keys.record"));
    private final MaterialButton apply = new MaterialButton(I18n.get("keys.use"));
    private final MaterialButton reset = new MaterialButton(I18n.get("keys.reset"));
    private final MaterialButton resetAll = new MaterialButton(I18n.get("keys.resetAll"));
    private final CheckBox confirm = new CheckBox(I18n.get("keys.confirm"));
    private boolean closed;
    private final ListChangeListener<KeyMapping> changed = change -> refresh();
    private final EventHandler<KeyEvent> capture = this::capture;
    private final javafx.beans.value.ChangeListener<Scene> sceneChanged = (observable, previous, current) -> {
        cancelRecording();
        if (previous != null) previous.removeEventFilter(KeyEvent.ANY, capture);
        if (current != null && !this.closed) current.addEventFilter(KeyEvent.ANY, capture);
    };
    private String selectedName;
    private KeyCombination candidate;
    private KeyCombination beforeRecording;
    private KeyCode capturedCode;
    private boolean recording;
    private boolean refreshing;

    public KeyMappingsEditor(KeyMappings mappings) {
        requireFxThread();
        this.mappings = Objects.requireNonNull(mappings, "Mappings");
        getStyleClass().add("key-mappings-editor");
        setSpacing(10);
        setMinSize(0, 0);
        setPrefSize(580, 450);
        list.setId("keys-list");
        list.setMinHeight(70);
        list.setPrefHeight(200);
        list.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(KeyMapping item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : label(item) + "  ·  " + display(item.getKey())
                    + (item.isOverridden() ? "  (" + I18n.get("keys.overridden") + ")" : ""));
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((observable, old, value) -> {
            if (refreshing) return;
            cancelRecording();
            selectedName = value == null ? null : value.getName();
            candidate = null;
            confirm.setSelected(false);
            updateDetails();
        });
        details.setId("keys-details");
        details.setWrapText(true);
        conflicts.setId("keys-conflicts");
        conflicts.setWrapText(true);
        conflicts.getStyleClass().add("key-conflict");
        policy.setWrapText(true);
        input.setId("keys-input");
        input.setEditable(false);
        input.setPromptText(I18n.get("keys.hint"));
        input.setAccessibleText(I18n.get("keys.hint"));
        record.setId("keys-record");
        apply.setId("keys-apply");
        reset.setId("keys-reset");
        resetAll.setId("keys-reset-all");
        confirm.setId("keys-confirm");
        confirm.setWrapText(true);
        record.setOnAction(event -> {
            if (recording) cancelRecording();
            else {
                beforeRecording = candidate;
                recording = true;
                capturedCode = null;
                record.setText(I18n.get("keys.cancel"));
                input.setText(I18n.get("keys.recording"));
                apply.setDisable(true);
                input.requestFocus();
            }
        });
        apply.setOnAction(event -> {
            if (candidate == null || selectedName == null || recording) return;
            if (!mappings.getConflicts(selectedName, candidate).isEmpty() && !confirm.isSelected()) return;
            KeyCombination accepted = candidate;
            candidate = null;
            confirm.setSelected(false);
            mappings.setKey(selectedName, accepted);
        });
        reset.setOnAction(event -> {
            if (selectedName == null) return;
            cancelRecording();
            candidate = null;
            mappings.resetToDefault(selectedName);
        });
        resetAll.setOnAction(event -> {
            cancelRecording();
            candidate = null;
            mappings.resetAllToDefaults();
        });
        confirm.selectedProperty().addListener((observable, old, value) -> updateApply());
        HBox entry = new HBox(8, input, record);
        HBox.setHgrow(input, Priority.ALWAYS);
        FlowPane actions = new FlowPane(8, 8, apply, reset, resetAll);
        VBox controls = new VBox(8, details, entry, conflicts, confirm, policy, actions);
        ScrollPane scroll = new ScrollPane(controls);
        scroll.setFitToWidth(true);
        scroll.setMinHeight(80);
        scroll.setPrefViewportHeight(220);
        scroll.getStyleClass().add("key-editor-controls");
        getChildren().addAll(list, scroll);
        VBox.setVgrow(list, Priority.ALWAYS);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        sceneProperty().addListener(sceneChanged);
        mappings.getMappings().addListener(changed);
        refresh();
    }

    private void refresh() {
        if (closed) return;
        refreshing = true;
        try {
            list.getItems().setAll(mappings.getKeyMappings());
            KeyMapping selected = list.getItems().stream().filter(m -> m.getName().equals(selectedName))
                .findFirst().orElse(list.getItems().isEmpty() ? null : list.getItems().getFirst());
            list.getSelectionModel().select(selected);
            selectedName = selected == null ? null : selected.getName();
        } finally { refreshing = false; }
        // A changed registry invalidates any prior confirmation of a conflict list.
        confirm.setSelected(false);
        updateDetails();
    }

    private void updateDetails() {
        KeyMapping selected = list.getSelectionModel().getSelectedItem();
        record.setDisable(selected == null || closed);
        reset.setDisable(selected == null || !selected.isOverridden() || closed);
        resetAll.setDisable(closed || !mappings.hasOverrides());
        if (selected == null) {
            details.setText(I18n.get("keys.empty"));
            conflicts.setText("");
            input.clear();
            visible(confirm, false);
        } else {
            String scope = selected.getOnlyIn() == null ? I18n.get("keys.global") : I18n.get("keys.focus");
            details.setText(I18n.get("keys.details", label(selected), selected.getName(),
                display(selected.getKey()), display(selected.getDefaultKey()), scope));
            if (!recording) input.setText(candidate == null ? "" : display(candidate));
            List<KeyMappingConflict> overlaps = mappings.getConflicts(selectedName,
                candidate == null ? selected.getKey() : candidate);
            conflicts.setText(overlaps.isEmpty() ? I18n.get("keys.noConflict") : I18n.get("keys.conflict",
                String.join(", ", overlaps.stream().map(c -> label(c.second()) + " [" + c.second().getName() + "]").toList())));
            visible(confirm, candidate != null && !overlaps.isEmpty());
        }
        updateApply();
    }

    private void updateApply() {
        apply.setDisable(closed || recording || candidate == null || selectedName == null
            || (confirm.isVisible() && !confirm.isSelected()));
    }

    private void capture(KeyEvent event) {
        if (!recording || closed) return;
        event.consume();
        if (event.getEventType() == KeyEvent.KEY_RELEASED && event.getCode() == capturedCode) {
            finishRecording();
            return;
        }
        if (event.getEventType() != KeyEvent.KEY_PRESSED) return;
        KeyCode code = event.getCode();
        if (code == KeyCode.ESCAPE) { cancelRecording(); return; }
        if (code.isModifierKey() || code == KeyCode.UNDEFINED || capturedCode != null) return;
        candidate = new KeyCodeCombination(code, down(event.isShiftDown()), down(event.isControlDown()),
            down(event.isAltDown()), down(event.isMetaDown()), KeyCombination.ModifierValue.UP);
        capturedCode = code;
        confirm.setSelected(false);
        input.setText(display(candidate));
        updateDetails();
    }

    private static KeyCombination.ModifierValue down(boolean pressed) {
        return pressed ? KeyCombination.ModifierValue.DOWN : KeyCombination.ModifierValue.UP;
    }

    private void cancelRecording() {
        if (recording) candidate = beforeRecording;
        finishRecording();
    }

    private void finishRecording() {
        recording = false;
        capturedCode = null;
        beforeRecording = null;
        record.setText(I18n.get("keys.record"));
        input.setText(candidate == null ? "" : display(candidate));
        updateDetails();
    }

    private static String label(KeyMapping mapping) {
        return mapping.getDescriptionKey() == null ? mapping.getName() : I18n.get(mapping.getDescriptionKey());
    }

    private static String display(KeyCombination key) {
        if (key == KeyCombination.NO_MATCH) return I18n.get("keys.unassigned");
        // getName retains ANY modifiers, which getDisplayText can omit.
        return key.getName();
    }

    private static void visible(javafx.scene.Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }

    private static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("Shortcut editor requires the FX thread.");
    }

    @Override public void close() {
        requireFxThread();
        if (closed) return;
        closed = true;
        cancelRecording();
        mappings.getMappings().removeListener(changed);
        sceneProperty().removeListener(sceneChanged);
        if (getScene() != null) getScene().removeEventFilter(KeyEvent.ANY, capture);
        setDisable(true);
    }
}
