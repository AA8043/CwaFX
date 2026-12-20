package org.a8043.cwaFX.commands;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import org.a8043.cwaFX.components.MaterialButton;
import org.a8043.cwaFX.i18n.I18n;

import java.util.*;
import java.util.function.Supplier;

/** Searchable, embeddable command UI. Construct, use and close on FX. Close detaches registry listeners. */
public final class CommandPalette extends VBox implements AutoCloseable {
    private final CommandRegistry registry;
    private final CommandContext context;
    private final TextField search = new TextField();
    private final ListView<CommandDescriptor> list = new ListView<>();
    private final VBox fields = new VBox(8);
    private final ScrollPane fieldsScroll = new ScrollPane(fields);
    private final Label heading = new Label();
    private final Label status = new Label();
    private final MaterialButton execute = new MaterialButton(I18n.get("command.run"));
    private final MaterialButton back = new MaterialButton(I18n.get("command.back"));
    private final MaterialButton cancel = new MaterialButton(I18n.get("command.cancel"));
    private final ProgressIndicator progress = new ProgressIndicator();
    private final Map<String, Editor> editors = new LinkedHashMap<>();
    private final InvalidationListener registryChanged = _ -> refresh();
    private final EventHandler<KeyEvent> keys = this::handleKey;
    private List<CommandDescriptor> indexedCommands = List.of();
    private List<SearchEntry> searchEntries = List.of();
    private CommandDescriptor editing;
    private Map<String, Object> confirmationArguments;
    private Runnable onCloseRequest;
    private boolean executing;
    private boolean closed;

    public CommandPalette(CommandRegistry registry, CommandContext context) {
        requireFxThread();
        this.registry = Objects.requireNonNull(registry, "Registry");
        this.context = Objects.requireNonNull(context, "Context");
        getStyleClass().add("command-palette");
        setSpacing(10);
        setPrefWidth(560);
        setMaxWidth(560);
        setMinSize(0, 0);
        search.setId("command-search");
        search.setPromptText(I18n.get("command.search"));
        list.setId("command-list");
        list.setPrefHeight(260);
        list.setMinHeight(60);
        fieldsScroll.setFitToWidth(true);
        fieldsScroll.setPrefViewportHeight(220);
        fieldsScroll.setMinHeight(60);
        fieldsScroll.getStyleClass().add("command-fields");
        list.setCellFactory(_ -> new ListCell<>() {
            @Override protected void updateItem(CommandDescriptor item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setOpacity(1);
                    return;
                }
                boolean available = registry.isAvailable(item.getId(), context);
                setText(item.getTitle() + "  ·  " + item.getId()
                    + (available ? "" : "  (" + I18n.get("command.unavailable") + ")"));
                setOpacity(available ? 1 : 0.55);
            }
        });
        list.setOnMouseClicked(event -> { if (event.getClickCount() == 2) select(); });
        search.textProperty().addListener((_, _, _) -> refresh());
        list.getSelectionModel().selectedItemProperty().addListener((_, _, _) -> updateAction());
        heading.setWrapText(true);
        heading.setId("command-heading");
        status.setWrapText(true);
        status.setId("command-status");
        execute.setId("command-execute");
        back.setId("command-back");
        cancel.setId("command-cancel");
        execute.setDefaultButton(false);
        execute.setOnAction(_ -> {
            if (editing == null) select();
            else submit();
        });
        back.setOnAction(_ -> showList());
        cancel.setOnAction(_ -> {
            if (editing != null) registry.cancel(editing.getId());
        });
        progress.setMaxSize(20, 20);
        HBox actions = new HBox(8, execute, back, cancel, progress);
        getChildren().addAll(search, list, heading, fieldsScroll, status, actions);
        VBox.setVgrow(list, Priority.ALWAYS);
        VBox.setVgrow(fieldsScroll, Priority.ALWAYS);
        addEventFilter(KeyEvent.KEY_PRESSED, keys);
        registry.revisionProperty().addListener(registryChanged);
        showList();
    }

    /** Host callback for Escape or a successful invocation. Embedded hosts choose how to dismiss. */
    public void setOnCloseRequest(Runnable callback) { requireFxThread(); onCloseRequest = callback; }

    public void focusSearch() {
        requireFxThread();
        if (!closed && editing == null) search.requestFocus();
    }

    private void refresh() {
        if (closed) return;
        List<CommandDescriptor> commands = registry.getCommands();
        if (editing != null && !executing && !commands.contains(editing)) {
            showList();
            status.setText(I18n.get("command.result.NOT_FOUND"));
            return;
        }
        if (editing == null) {
            String selected = list.getSelectionModel().getSelectedItem() == null ? null
                : list.getSelectionModel().getSelectedItem().getId();
            String query = search.getText().strip().toLowerCase(Locale.ROOT);
            if (indexedCommands != commands) {
                searchEntries = commands.stream().map(SearchEntry::new)
                    .sorted(Comparator.comparing(SearchEntry::title).thenComparing(entry -> entry.command().getId()))
                    .toList();
                indexedCommands = commands;
            }
            List<CommandDescriptor> matches = new ArrayList<>();
            List<CommandDescriptor> otherMatches = new ArrayList<>();
            for (SearchEntry entry : searchEntries) {
                if (entry.title().startsWith(query) || entry.id().startsWith(query)) matches.add(entry.command());
                else if (entry.matches(query)) otherMatches.add(entry.command());
            }
            matches.addAll(otherMatches);
            list.getItems().setAll(matches);
            list.getSelectionModel().select(matches.stream().filter(command -> command.getId().equals(selected))
                .findFirst().orElse(matches.isEmpty() ? null : matches.getFirst()));
            status.setText(matches.isEmpty() ? I18n.get("command.empty") : "");
            list.refresh();
        }
        updateAction();
    }

    private record SearchEntry(CommandDescriptor command, String title, String id, String description, List<String> keywords) {
        SearchEntry(CommandDescriptor command) {
            this(command, command.getTitle().toLowerCase(Locale.ROOT), command.getId().toLowerCase(Locale.ROOT),
                command.getDescription().toLowerCase(Locale.ROOT),
                command.getKeywords().stream().map(keyword -> keyword.toLowerCase(Locale.ROOT)).toList());
        }

        boolean matches(String query) {
            if (title.contains(query) || id.contains(query) || description.contains(query)) return true;
            for (String keyword : keywords) {
                if (keyword.contains(query)) return true;
            }
            return false;
        }
    }

    private void select() {
        if (closed || executing) return;
        CommandDescriptor command = list.getSelectionModel().getSelectedItem();
        if (command == null || !registry.isAvailable(command.getId(), context)) return;
        editing = command;
        confirmationArguments = null;
        heading.setText(command.getTitle() + (command.getDescription().isBlank() ? "" : "\n" + command.getDescription()));
        editors.clear();
        fields.getChildren().clear();
        for (CommandParameter parameter : command.getParameters()) {
            Node control;
            Supplier<Object> read;
            if (parameter.getType() == CommandParameter.Type.BOOLEAN) {
                ComboBox<Boolean> input = new ComboBox<>();
                input.getItems().addAll(true, false);
                input.setConverter(new StringConverter<>() {
                    @Override public String toString(Boolean value) {
                        return value == null ? "" : I18n.get("command.boolean." + value);
                    }
                    @Override public Boolean fromString(String value) {
                        throw new UnsupportedOperationException("The boolean selector is not editable.");
                    }
                });
                input.setValue((Boolean) parameter.getDefaultValue());
                control = input;
                read = input::getValue;
            } else if (parameter.getType() == CommandParameter.Type.ENUM) {
                ComboBox<String> input = new ComboBox<>();
                input.getItems().setAll(parameter.getChoices());
                input.setValue((String) parameter.getDefaultValue());
                control = input;
                read = input::getValue;
            } else {
                TextField input = new TextField(parameter.getDefaultValue() == null ? "" : parameter.getDefaultValue().toString());
                control = input;
                read = () -> input.getText().isEmpty() && !parameter.getRequired() && parameter.getDefaultValue() == null
                    ? null : parameter.parse(input.getText());
            }
            control.setId("command-argument-" + parameter.getName());
            Label error = new Label();
            error.getStyleClass().add("command-error");
            error.setWrapText(true);
            Label label = new Label(parameter.getLabel() + (parameter.getRequired() ? " *" : ""));
            label.setLabelFor(control);
            fields.getChildren().add(new VBox(3, label, control, error));
            editors.put(parameter.getName(), new Editor(parameter, control, read, error));
        }
        visible(search, false);
        visible(list, false);
        visible(heading, true);
        visible(fieldsScroll, true);
        visible(back, true);
        status.setText("");
        updateAction();
        if (editors.isEmpty()) submit();
        else editors.values().iterator().next().control.requestFocus();
    }

    private void submit() {
        if (closed || executing || editing == null || !registry.isAvailable(editing.getId(), context)) return;
        Map<String, Object> arguments = confirmationArguments;
        boolean confirmed = arguments != null;
        if (!confirmed) {
            arguments = new LinkedHashMap<>();
            boolean valid = true;
            for (Editor editor : editors.values()) {
                editor.error.setText("");
                try {
                    arguments.put(editor.parameter.getName(), editor.parameter.normalize(editor.read.get()));
                }
                catch (IllegalArgumentException failure) {
                    editor.error.setText(I18n.get(failure.getMessage()));
                    valid = false;
                }
            }
            if (!valid) return;
        }
        Map<String, Object> submitted = Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
        executing = true;
        status.setText(I18n.get("command.running"));
        updateAction();
        registry.execute(editing.getId(), submitted, confirmed ? context.withConfirmation() : context)
            .whenComplete((result, failure) -> {
                Runnable update = () -> {
                    if (closed) return;
                    executing = false;
                    CommandResult actual = failure == null ? result : CommandResult.of(CommandResult.Code.FAILED);
                    if (actual.getCode() == CommandResult.Code.CONFIRMATION_REQUIRED) {
                        confirmationArguments = submitted;
                        status.setText(I18n.get("command.confirm.prompt", editing.getTitle()));
                    } else {
                        confirmationArguments = null;
                        status.setText(I18n.get(actual.messageKey()));
                        actual.getParameterErrors().forEach((name, key) -> {
                            Editor editor = editors.get(name);
                            if (editor != null) editor.error.setText(I18n.get(key));
                        });
                    }
                    updateAction();
                    if (actual.succeeded() && onCloseRequest != null) onCloseRequest.run();
                };
                if (Platform.isFxApplicationThread()) update.run();
                else Platform.runLater(update);
            });
    }

    private void showList() {
        if (closed || executing) return;
        editing = null;
        confirmationArguments = null;
        editors.clear();
        fields.getChildren().clear();
        visible(search, true);
        visible(list, true);
        visible(heading, false);
        visible(fieldsScroll, false);
        visible(back, false);
        refresh();
        search.requestFocus();
    }

    private void updateAction() {
        CommandDescriptor command = editing == null ? list.getSelectionModel().getSelectedItem() : editing;
        execute.setDisable(closed || executing || command == null || !registry.isAvailable(command.getId(), context));
        execute.setText(I18n.get(confirmationArguments == null ? "command.run" : "command.confirm"));
        back.setDisable(executing);
        fields.setDisable(executing || confirmationArguments != null);
        visible(progress, executing);
        visible(cancel, executing && editing != null && editing.getThread() == CommandDescriptor.ExecutionThread.BACKGROUND);
    }

    private void handleKey(KeyEvent event) {
        if (closed) return;
        if (event.getCode() == KeyCode.ESCAPE) {
            if (editing != null && !executing) showList();
            else if (onCloseRequest != null) onCloseRequest.run();
            event.consume();
        } else if (event.getCode() == KeyCode.ENTER) {
            if (event.getTarget() instanceof ButtonBase) return;
            if (event.getTarget() instanceof ComboBox<?> combo && combo.isShowing()) return;
            if (editing == null) select(); else submit();
            event.consume();
        } else if (editing == null && (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP)) {
            if (event.getCode() == KeyCode.DOWN) list.getSelectionModel().selectNext();
            else list.getSelectionModel().selectPrevious();
            list.scrollTo(list.getSelectionModel().getSelectedIndex());
            event.consume();
        }
    }

    private static void visible(Node node, boolean value) { node.setVisible(value); node.setManaged(value); }

    @Override public void close() {
        requireFxThread();
        if (closed) return;
        closed = true;
        registry.revisionProperty().removeListener(registryChanged);
        removeEventFilter(KeyEvent.KEY_PRESSED, keys);
        onCloseRequest = null;
        setDisable(true);
    }

    private static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("Command palette requires the FX thread.");
    }

    private record Editor(CommandParameter parameter, Node control, Supplier<Object> read, Label error) { }
}
