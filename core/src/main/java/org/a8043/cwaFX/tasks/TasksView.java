package org.a8043.cwaFX.tasks;

import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import org.a8043.cwaFX.components.MaterialButton;
import org.a8043.cwaFX.components.MaterialProgressBar;

/**
 * A view that displays a list of tasks.
 */
public class TasksView extends ListView<Task<?>> {
    public TasksView(ObservableList<Task<?>> tasks) {
        super(tasks);
        setCellFactory(_ -> new ListCell<>() {
            @Override
            protected void updateItem(Task<?> item, boolean empty) {
                super.updateItem(item, empty);
                if (item != null) {
                    setGraphic(new TaskBox(item));
                } else {
                    setGraphic(null);
                }
            }
        });
    }

    private static class TaskBox extends HBox {
        public TaskBox(Task<?> task) {
            MaterialProgressBar progressBar = new MaterialProgressBar() {{
                setMaxWidth(Double.MAX_VALUE);
                progressProperty().bind(task.progressProperty());
            }};
            getChildren().addAll(
                new Label() {{
                    textProperty().bind(task.titleProperty());
                }},
                progressBar,
                new MaterialButton("x") {{
                    getStyleClass().add("cancel-task-button");
                    setOnAction(_ -> task.cancel());
                }}
            );
            HBox.setHgrow(progressBar, Priority.ALWAYS);

            setAlignment(Pos.CENTER);
            setSpacing(5);
        }
    }
}
