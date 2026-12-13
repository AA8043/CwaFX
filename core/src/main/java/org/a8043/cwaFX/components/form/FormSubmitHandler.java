package org.a8043.cwaFX.components.form;

import javafx.concurrent.Task;

/**
 * Creates a fresh, unsubmitted Task on FX. Perform blocking work only in Task.call(),
 * using the supplied snapshot, never live controls. The form submits the Task to Tasks.
 */
@FunctionalInterface
public interface FormSubmitHandler {
    /**
     * Creates the task to execute for this submission on the JavaFX application thread.
     *
     * @param snapshot the detached input for the submission
     * @return a fresh task in the {@link javafx.concurrent.Worker.State#READY READY} state
     */
    Task<FormSubmitResult> createTask(FormSnapshot snapshot);
}
