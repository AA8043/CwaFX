package org.a8043.cwaFX.components.form;

import javafx.concurrent.Task;

/**
 * Creates a fresh, unsubmitted Task on FX. Perform blocking work only in Task.call(),
 * using the supplied snapshot, never live controls. The form submits the Task to Tasks.
 */
@FunctionalInterface
public interface FormSubmitHandler {
    Task<FormSubmitResult> createTask(FormSnapshot snapshot);
}
