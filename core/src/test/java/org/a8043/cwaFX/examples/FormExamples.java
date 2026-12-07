package org.a8043.cwaFX.examples;

import javafx.concurrent.Task;
import org.a8043.cwaFX.components.form.*;
import org.a8043.cwaFX.tasks.Tasks;

import java.util.Map;
import java.util.Objects;

/** Compile-checked example: editing a record with confirmation and background persistence. */
public final class FormExamples {
    private FormExamples() { }

    public static Form editAccount(Tasks tasks, AccountStore store, String existingName) {
        Form form = new Form();
        TextFormItem name = new TextFormItem();
        name.setName("username");
        name.setLabelKey("account.username");
        name.setRequired(true);
        PasswordFormItem password = new PasswordFormItem();
        password.setName("password");
        password.setLabelKey("account.password");
        PasswordFormItem confirm = new PasswordFormItem();
        confirm.setName("confirm");
        confirm.setLabelKey("account.confirm");
        form.getItems().addAll(name, password, confirm);
        form.setInitialValues(Map.of("username", existingName));
        form.getValidators().add(values -> Objects.equals(values.getValue("password"), values.getValue("confirm"))
            ? FormValidationResult.success()
            : FormValidationResult.fieldError("confirm", "account.password.mismatch"));
        form.setTasks(tasks);
        form.setAsyncSubmitHandler(values -> new Task<>() {
            @Override protected FormSubmitResult call() throws Exception {
                updateTitle("Save account");
                return store.save((String) values.getValue("username"), (String) values.getValue("password"))
                    ? FormSubmitResult.success()
                    : FormSubmitResult.invalid(FormValidationResult.fieldError("username", "account.name.taken"));
            }
        });
        return form;
    }

    @FunctionalInterface
    public interface AccountStore {
        boolean save(String name, String password) throws Exception;
    }
}
