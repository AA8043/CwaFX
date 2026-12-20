package org.a8043.cwaFX.components.form;

import javafx.application.Platform;
import javafx.beans.DefaultProperty;
import javafx.beans.InvalidationListener;
import javafx.beans.property.*;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.concurrent.Worker;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.CwaPlatform;
import org.a8043.cwaFX.components.MaterialButton;
import org.a8043.cwaFX.components.MaterialTextField;
import org.a8043.cwaFX.i18n.I18n;
import org.a8043.cwaFX.tasks.Tasks;

import java.util.*;

/**
 * Dynamic form with local validation and optional background submission. Access controls,
 * configuration and form operations on FX. Only detached snapshots may be read in Task.call().
 */
@Slf4j
@DefaultProperty("items")
public class Form extends VBox {
    /**
     * Default localization key for the submit button label.
     */
    public static final String DEFAULT_SUBMIT_TEXT_KEY = "form.submit";

    /**
     * Returns the live, mutable list of form items in display order. Mutations check that items and non-blank field
     * names are unique, that each item belongs to this form or is unattached, and that the item's requirements
     * accept its value type.
     *
     * @return the form item list
     */
    @Getter
    private final ObservableList<FormItem> items = new FormItems(this);
    /** {@return the live list of cross-field validators, invoked in registration order after field validation} */
    @Getter
    private final ObservableList<FormValidator> validators = FXCollections.observableArrayList();
    private final Map<FormItem, RenderedItem> renderedItems = new IdentityHashMap<>();
    private final Map<FormItem, Object> initialValues = new IdentityHashMap<>();
    /** {@return the button that starts validation and submission} */
    @Getter
    private final MaterialButton submitButton = new MaterialButton();
    /** {@return the button shown during asynchronous submission to request cancellation} */
    @Getter
    private final MaterialButton cancelButton = new MaterialButton();
    private final Label formError = new Label();
    private final ReadOnlyBooleanWrapper submitting = new ReadOnlyBooleanWrapper(this, "submitting", false);
    private final ReadOnlyObjectWrapper<FormSubmitResult> lastResult =
        new ReadOnlyObjectWrapper<>(this, "lastResult");
    private final StringProperty submitTextKey = new SimpleStringProperty(this, "submitTextKey", DEFAULT_SUBMIT_TEXT_KEY);
    private final ObjectProperty<EventHandler<FormSubmitEvent>> onSubmit =
        new CheckedObjectProperty<>(this, "onSubmit", handler -> {
            requireFxThread();
            requireIdle();
            if (handler != null && getAsyncSubmitHandler() != null) throw handlerConflict();
        });
    private final ObjectProperty<FormSubmitHandler> asyncSubmitHandler =
        new CheckedObjectProperty<>(this, "asyncSubmitHandler", handler -> {
            requireFxThread();
            requireIdle();
            if (handler != null && getOnSubmit() != null) throw handlerConflict();
        });
    private final InvalidationListener itemConfigurationListener = _ -> rebuild();
    private long revision;
    private long attempt;
    private Tasks tasks;
    private Submission active;

    /** Creates an empty form with a localized submit button. */
    public Form() {
        getStyleClass().add("form");
        setSpacing(12);
        setFillWidth(true);
        formError.getStyleClass().add("form-error-message");
        formError.setWrapText(true);
        submitButton.getStyleClass().add("form-submit-button");
        submitButton.disableProperty().bind(submitting);
        submitButton.setOnAction(_ -> submit());
        cancelButton.getStyleClass().add("form-cancel-button");
        cancelButton.setText(resolve("form.submit.cancel"));
        cancelButton.setOnAction(_ -> cancelSubmit());
        submitting.addListener(_ -> refreshChildren());
        onSubmit.addListener(_ -> setEventHandler(FormSubmitEvent.FORM_SUBMIT, getOnSubmit()));
        submitTextKey.addListener(_ -> updateSubmitButtonText());
        items.addListener((ListChangeListener<FormItem>) change -> {
            while (change.next()) {
                if (change.wasRemoved()) {
                    change.getRemoved().stream().filter(item -> !containsIdentity(items, item)).forEach(this::detachItem);
                }
                if (change.wasAdded()) change.getAddedSubList().forEach(this::attachItem);
            }
            rebuild();
        });
        updateSubmitButtonText();
        rebuild();
    }

    /**
     * Validates the current input and either dispatches a {@link FormSubmitEvent} or submits a background task.
     * Validation errors are displayed on the corresponding fields or on the form.
     *
     * @return {@code true} if synchronous submission completed or a background task was started, or {@code false}
     *     if the form is busy, the input is invalid, or submission could not start
     * @throws IllegalStateException if called outside the JavaFX application thread
     */
    public boolean submit() {
        requireFxThread();
        if (isSubmitting()) return false;
        attempt++;
        submitting.set(true); // Also protects against reentry from validators and factories.
        try {
            long snapshotVersion = revision;
            lastResult.set(null);
            clearErrors();
            FormSnapshot values = snapshot();
            if (!validateFields(values)) {
                complete(null);
                return false;
            }
            FormValidationResult crossField = validateForm(values);
            if (!crossField.isValid()) {
                applyErrors(crossField);
                complete(FormSubmitResult.invalid(crossField));
                return false;
            }
            if (getAsyncSubmitHandler() == null) {
                fireEvent(new FormSubmitEvent(this, values));
                complete(FormSubmitResult.success());
                return true;
            }
            Tasks executor = tasks != null ? tasks : CwaPlatform.getBean("Tasks", Tasks.class);
            if (executor == null) throw new IllegalStateException("No Tasks service is available");
            Task<FormSubmitResult> task = Objects.requireNonNull(getAsyncSubmitHandler().createTask(values),
                "The submission handler returned no task");
            if (task.getState() != Worker.State.READY || executor.getTasks().contains(task)) {
                throw new IllegalArgumentException("Return a new, unsubmitted Task");
            }
            Submission submission = new Submission(task, snapshotVersion);
            active = submission;
            task.stateProperty().addListener(submission);
            executor.executeTask(task);
            return true;
        } catch (RuntimeException | Error failure) {
            if (active != null) {
                active.task.stateProperty().removeListener(active);
                active = null;
            }
            fail(failure);
            return false;
        }
    }

    /**
     * Requests cooperative cancellation of the active submission task. The task may already have performed side
     * effects.
     *
     * @return whether an active task accepted the cancellation request
     * @throws IllegalStateException if called outside the JavaFX application thread
     */
    public boolean cancelSubmit() {
        requireFxThread();
        return active != null && active.task.cancel();
    }

    /**
     * {@return the property holding the task factory used for asynchronous submissions}
     *
     * @see #setAsyncSubmitHandler(FormSubmitHandler)
     */
    public ObjectProperty<FormSubmitHandler> asyncSubmitHandlerProperty() { return asyncSubmitHandler;
    }

    /** {@return the configured task factory, or {@code null} if submission is synchronous} */
    public FormSubmitHandler getAsyncSubmitHandler() { return asyncSubmitHandler.get();
    }

    /**
     * Configures a task factory for asynchronous submission.
     *
     * @param handler the task factory, or {@code null} to clear it
     * @throws IllegalStateException if called outside the JavaFX application thread or while submitting
     * @throws IllegalArgumentException if a synchronous submission handler is already set and {@code handler} is
     *     non-null
     */
    public void setAsyncSubmitHandler(FormSubmitHandler handler) { asyncSubmitHandler.set(handler);
    }

    /**
     * Selects the service that executes submission tasks.
     *
     * @param tasks the task service, or {@code null} to use the application service
     * @throws IllegalStateException if called outside the JavaFX application thread or while submitting
     */
    public void setTasks(Tasks tasks) { requireFxThread(); requireIdle(); this.tasks = tasks;
    }

    /** {@return the explicitly configured task service, or {@code null} to use the application service} */
    public Tasks getTasks() { return tasks;
    }

    /**
     * {@return the read-only property holding the latest submission outcome}
     *
     * @see #getLastResult()
     */
    public ReadOnlyObjectProperty<FormSubmitResult> lastResultProperty() { return lastResult.getReadOnlyProperty();
    }

    /**
     * {@return the latest submission outcome, or {@code null} before submission, during validation or submission,
     * after individual field validation fails, or after the result is cleared}
     */
    public FormSubmitResult getLastResult() { return lastResult.get();
    }

    /**
     * Captures raw input, converted values, and conversion errors in item order. The UI and validation state are
     * unaffected.
     *
     * @return a detached snapshot of the current input
     * @throws IllegalStateException if called outside the JavaFX application thread
     */
    public FormSnapshot snapshot() {
        requireFxThread();
        List<FormSnapshot.Field> fields = new ArrayList<>(items.size());
        for (FormItem item : items) {
            Node control = renderedItems.get(item).control();
            FormItem.InputValue input = item.readInput(control);
            fields.add(new FormSnapshot.Field(item.getName(), input.value(), item.captureInput(control),
                input.error(), item::copyValue));
        }
        return new FormSnapshot(fields);
    }

    /**
     * Updates the named fields supplied in the map and clears displayed validation errors and the last submission
     * result. All supplied values are normalized before any field is written.
     *
     * @param values the named values to write, with {@code null} values clearing their fields
     * @throws NullPointerException if {@code values} is {@code null}
     * @throws IllegalArgumentException if a field name is unknown or an item rejects its value
     * @throws IllegalStateException if called outside the JavaFX application thread or while submitting
     */
    public void setValues(Map<String, ?> values) { writeValues(values, false);
    }

    /**
     * Updates reset baselines for the supplied named fields and writes those values immediately.
     *
     * @param values the named initial values, with {@code null} values clearing their fields
     * @throws NullPointerException if {@code values} is {@code null}
     * @throws IllegalArgumentException if a field name is unknown or an item rejects its value
     * @throws IllegalStateException if called outside the JavaFX application thread or while submitting
     */
    public void setInitialValues(Map<String, ?> values) { writeValues(values, true); }

    private void writeValues(Map<String, ?> values, boolean initial) {
        requireFxThread();
        requireIdle();
        List<Map.Entry<FormItem, Object>> normalized = new ArrayList<>();
        Objects.requireNonNull(values, "values").forEach((name, value) -> {
            FormItem item = namedItem(name);
            normalized.add(new AbstractMap.SimpleImmutableEntry<>(item, item.copyValue(item.normalizeValue(value))));
        });
        normalized.forEach(entry -> {
            FormItem item = entry.getKey();
            Node control = renderedItems.get(item).control();
            item.writeValue(control, entry.getValue());
            if (initial) initialValues.put(item, item.copyValue(item.captureInput(control)));
        });
        clearErrors();
        lastResult.set(null);
    }

    /**
     * Restores all current items, including unnamed items, to their initial input and clears validation errors and
     * the last submission result.
     *
     * @throws IllegalStateException if called outside the JavaFX application thread or while submitting
     */
    public void reset() {
        requireFxThread();
        requireIdle();
        for (FormItem item : items) {
            item.writeValue(renderedItems.get(item).control(), item.copyValue(initialValues.get(item)));
        }
        clearErrors();
        lastResult.set(null);
    }

    private boolean validateFields(FormSnapshot snapshot) {
        boolean valid = true;
        for (int index = 0; index < items.size(); index++) {
            FormItem item = items.get(index);
            ValidationResult failure = snapshot.getInputError(index);
            Object value = snapshot.getValue(index);
            if (failure == null && item.isMissing(value) && item.isRequired()) {
                failure = ValidationResult.invalid(item.getRequiredMessageKey());
            }
            if (failure == null && value != null) {
                for (Requirement requirement : item.getRequirements()) {
                    ValidationResult result = Objects.requireNonNull(requirement.validate(value), "validation result");
                    if (!result.isValid()) { failure = result; break; }
                }
            }
            if (failure != null) {
                showFieldError(item, failure);
                valid = false;
            }
        }
        return valid;
    }

    private FormValidationResult validateForm(FormSnapshot snapshot) {
        Map<String, ValidationResult> fields = new LinkedHashMap<>();
        List<ValidationResult> errors = new ArrayList<>();
        // The registration list may be edited by user callbacks.
        for (FormValidator validator : List.copyOf(validators)) {
            FormValidationResult result = Objects.requireNonNull(validator.validate(snapshot), "validation result");
            result.getFieldErrors().forEach((name, error) -> {
                snapshot.getValue(name); // A misspelled field is a configuration error.
                fields.putIfAbsent(name, error);
            });
            errors.addAll(result.getFormErrors());
        }
        return new FormValidationResult(fields, errors);
    }

    private void clearErrors() {
        formError.setText("");
        renderedItems.forEach((item, rendered) ->
            item.clearError(rendered.row(), rendered.control(), resolve(item.getHelperTextKey())));
        refreshChildren();
    }

    private void applyErrors(FormValidationResult result) {
        // Resolve all names before applying any errors.
        result.getFieldErrors().keySet().forEach(this::namedItem);
        result.getFieldErrors().forEach((name, error) -> showFieldError(namedItem(name), error));
        formError.setText(String.join("\n", result.getFormErrors().stream().map(this::resolve).toList()));
        refreshChildren();
    }

    private void showFieldError(FormItem item, ValidationResult error) {
        RenderedItem rendered = renderedItems.get(item);
        item.showError(rendered.row(), rendered.control(), resolve(error));
    }

    private void fail(Throwable failure) {
        log.error("Form submission failed", failure);
        FormSubmitResult result = FormSubmitResult.failed();
        try {
            // A custom field renderer may itself have failed. Do not invoke it again here.
            formError.setText(resolve("form.submit.failed"));
        } finally {
            complete(result);
        }
    }

    private void complete(FormSubmitResult result) {
        long completedAttempt = attempt;
        submitting.set(false);
        // A busy-state observer may immediately start another submission. Do not overwrite it.
        if (attempt == completedAttempt) lastResult.set(result);
    }

    private FormItem namedItem(String name) {
        if (name != null && !name.isBlank()) for (FormItem item : items) {
            if (name.equals(item.getName())) return item;
        }
        throw new IllegalArgumentException("Unknown form field: " + name);
    }

    private void requireIdle() {
        if (isSubmitting()) throw new IllegalStateException("The form is submitting");
    }

    private static IllegalArgumentException handlerConflict() {
        return new IllegalArgumentException("onSubmit and asyncSubmitHandler are mutually exclusive");
    }

    private static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("Form operations require the FX thread");
    }

    /**
     * Observes one task through completion and applies its validation errors if the form layout still matches the
     * submitted version.
     */
    private final class Submission implements ChangeListener<Worker.State> {
        private final Task<FormSubmitResult> task;
        private final long version;
        Submission(Task<FormSubmitResult> task, long version) { this.task = task; this.version = version;
        }

        /**
         * Completes the submission when its task reaches a terminal state.
         *
         * @param observable the observed task state property
         * @param oldState the previous task state
         * @param state the new task state
         */
        @Override
        public void changed(ObservableValue<? extends Worker.State> observable,
                                      Worker.State oldState, Worker.State state) {
            if (state != Worker.State.SUCCEEDED && state != Worker.State.FAILED && state != Worker.State.CANCELLED) return;
            task.stateProperty().removeListener(this);
            if (active != this) return;
            active = null;
            try {
                FormSubmitResult result;
                if (state == Worker.State.CANCELLED) result = FormSubmitResult.cancelled();
                else if (state == Worker.State.FAILED) {
                    log.error("Form task failed", task.getException());
                    result = FormSubmitResult.failed();
                } else result = Objects.requireNonNull(task.getValue(), "The submission task returned no result");
                if (version == revision) applyErrors(result.getValidation());
                complete(result);
            } catch (RuntimeException | Error failure) {
                fail(failure);
            }
        }
    }

    /** {@return the read-only property indicating whether validation or submission is in progress} */
    public ReadOnlyBooleanProperty submittingProperty() {
        return submitting.getReadOnlyProperty();
    }

    /** {@return whether the form is validating input or processing a submission} */
    public boolean isSubmitting() {
        return submitting.get();
    }

    /** {@return the localization key property for the submit button label} */
    public StringProperty submitTextKeyProperty() {
        return submitTextKey;
    }

    /** {@return the configured localization key for the submit button label} */
    public String getSubmitTextKey() {
        return submitTextKey.get();
    }

    /**
     * Updates the submit button's localized label.
     *
     * @param submitTextKey the localization key, or {@code null} or blank to restore {@link
     *     #DEFAULT_SUBMIT_TEXT_KEY}
     */
    public void setSubmitTextKey(String submitTextKey) {
        this.submitTextKey.set(submitTextKey == null || submitTextKey.isBlank()
            ? DEFAULT_SUBMIT_TEXT_KEY : submitTextKey);
    }

    /**
     * {@return the property holding the synchronous submission event handler}
     *
     * @see #setOnSubmit(EventHandler)
     */
    public ObjectProperty<EventHandler<FormSubmitEvent>> onSubmitProperty() {
        return onSubmit;
    }

    /** {@return the synchronous submission event handler, or {@code null} if unset} */
    public EventHandler<FormSubmitEvent> getOnSubmit() {
        return onSubmit.get();
    }

    /**
     * Sets the handler for successful synchronous submissions.
     *
     * @param onSubmit the event handler, or {@code null} to clear it
     * @throws IllegalStateException if called outside the JavaFX application thread or while submitting
     * @throws IllegalArgumentException if a background task factory is already set and {@code onSubmit} is non-null
     */
    public void setOnSubmit(EventHandler<FormSubmitEvent> onSubmit) {
        this.onSubmit.set(onSubmit);
    }

    void validateName(FormItem changing, String name) {
        requireFxThread();
        if (name.isBlank()) return;
        for (FormItem item : items) {
            if (item != changing && name.equals(item.getName())) {
                throw new IllegalArgumentException("Duplicate form field: " + name);
            }
        }
    }

    void validateItems(List<FormItem> candidate) {
        Set<String> names = new HashSet<>();
        Set<FormItem> identities = Collections.newSetFromMap(new IdentityHashMap<>());
        for (FormItem item : candidate) {
            Objects.requireNonNull(item, "form item");
            if (!identities.add(item)) throw new IllegalArgumentException("A form item cannot appear twice");
            if (item.owner != null && item.owner != this) throw new IllegalArgumentException("Item belongs to another form");
            if (!item.getName().isBlank() && !names.add(item.getName())) {
                throw new IllegalArgumentException("Duplicate form field: " + item.getName());
            }
            validateRequirements(item);
        }
    }

    private static boolean containsIdentity(List<FormItem> list, FormItem item) {
        return list.stream().anyMatch(candidate -> candidate == item);
    }

    private void attachItem(FormItem item) {
        if (item.owner == this) return;
        item.owner = this;
        item.configurationVersionProperty().addListener(itemConfigurationListener);
    }

    private void detachItem(FormItem item) {
        item.configurationVersionProperty().removeListener(itemConfigurationListener);
        renderedItems.remove(item);
        initialValues.remove(item);
        item.owner = null;
        item.setControl(null);
    }

    private void rebuild() {
        revision++;
        Map<FormItem, EditorState> currentValues = new IdentityHashMap<>();
        renderedItems.forEach((item, rendered) -> currentValues.put(item, captureState(item, rendered.control())));
        renderedItems.clear();
        formError.setText("");
        for (FormItem item : items) {
            validateRequirements(item);
            String label = resolve(item.getLabelKey());
            String helperText = resolve(item.getHelperTextKey());
            Node control = item.createControl(label, helperText);
            Node row = item.createRow(control, label, helperText);
            EditorState currentValue = currentValues.get(item);
            if (currentValue != null) item.writeValue(control, item.copyValue(currentValue.value()));
            if (!initialValues.containsKey(item)) initialValues.put(item, item.copyValue(item.captureInput(control)));
            StackPane container = new StackPane(row);
            VBox.setVgrow(container, item.growsVertically() ? Priority.ALWAYS : Priority.NEVER);
            renderedItems.put(item, new RenderedItem(row, control, container));
            item.setControl(control);
        }
        refreshChildren();
        currentValues.forEach((item, state) -> {
            RenderedItem rendered = renderedItems.get(item);
            if (rendered != null) restoreState(rendered.control(), state);
        });
    }

    private void refreshChildren() {
        boolean busy = isSubmitting() && getAsyncSubmitHandler() != null;
        submitButton.setLoading(busy);
        List<Node> children = new ArrayList<>();
        for (FormItem item : items) {
            RenderedItem rendered = renderedItems.get(item);
            if (rendered != null) {
                rendered.container().setDisable(busy);
                children.add(rendered.container());
            }
        }
        if (!formError.getText().isEmpty()) children.add(formError);
        children.add(submitButton);
        if (busy) children.add(cancelButton);
        if (!getChildren().equals(children)) getChildren().setAll(children);
    }

    private static EditorState captureState(FormItem item, Node control) {
        Object value = item.captureInput(control);
        if (control instanceof MaterialTextField textField) {
            return new EditorState(value, textField.getAnchor(), textField.getCaretPosition(),
                textField.isInputFocused());
        }
        if (control instanceof TextArea textArea) {
            return new EditorState(value, textArea.getAnchor(), textArea.getCaretPosition(), textArea.isFocused());
        }
        return new EditorState(value, 0, 0, control.isFocused());
    }

    private static void restoreState(Node control, EditorState state) {
        if (control instanceof MaterialTextField textField) {
            textField.restoreInputSelection(state.anchor(), state.caretPosition(), state.focused());
        } else if (control instanceof TextArea textArea) {
            textArea.selectRange(Math.min(state.anchor(), textArea.getLength()),
                Math.min(state.caretPosition(), textArea.getLength()));
            if (state.focused()) textArea.requestFocus();
        } else if (state.focused()) {
            control.requestFocus();
        }
    }

    private void validateRequirements(FormItem item) {
        for (Requirement requirement : item.getRequirements()) {
            if (!requirement.supports(item.getValueType())) {
                throw new IllegalArgumentException(requirement.getClass().getSimpleName()
                                                   + " does not support " + item.getValueType().getTypeName());
            }
        }
    }

    private String resolve(ValidationResult result) {
        String[] arguments = Arrays.stream(result.getArguments()).map(String::valueOf).toArray(String[]::new);
        return I18n.get(result.getMessageKey(), arguments);
    }

    private String resolve(String key) {
        return key == null || key.isBlank() ? "" : I18n.get(key);
    }

    private void updateSubmitButtonText() {
        submitButton.setText(resolve(submitTextKey.get()));
        submitButton.setAlignment(Pos.CENTER);
    }

    /**
     * Holds the scene graph nodes created for one form item.
     *
     * @param row the rendered field row
     * @param control the input control
     * @param container the wrapper attached to the form
     */
    private record RenderedItem(Node row, Node control, Node container) {
    }

    /**
     * Captures editor state across a rebuild.
     *
     * @param value the raw input
     * @param anchor the selection anchor for a text editor
     * @param caretPosition the caret position for a text editor
     * @param focused whether the editor had focus
     */
    private record EditorState(Object value, int anchor, int caretPosition, boolean focused) {
    }
}
