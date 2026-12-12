package org.a8043.cwaFX.components.form;

import javafx.scene.Node;
import javafx.scene.control.Label;
import org.a8043.cwaFX.components.MaterialTextField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.a8043.cwaFX.components.form.FormTestSupport.onFx;
import static org.a8043.cwaFX.components.form.FormTestSupport.startToolkit;
import static org.junit.jupiter.api.Assertions.*;

class FormValuesTest {
    @BeforeAll static void setup() throws Exception { startToolkit(); }

    @Test void rejectsDuplicateNamesAndItemsBeforeChangingTheListOrProperty() throws Exception {
        onFx(() -> {
            Form form = new Form();
            TextFormItem first = named(new TextFormItem(), "first");
            TextFormItem second = named(new TextFormItem(), "second");
            form.getItems().addAll(first, second);
            assertThrows(IllegalArgumentException.class, () -> second.setName("first"));
            assertThrows(IllegalArgumentException.class, () -> second.nameProperty().set("first"));
            assertEquals("second", second.getName());
            assertThrows(IllegalArgumentException.class, () -> form.getItems().add(first));
            assertThrows(IllegalArgumentException.class, () -> form.getItems().addAll(
                named(new TextFormItem(), "third"), named(new TextFormItem(), "first")));
            assertEquals(List.of(first, second), form.getItems());
            assertThrows(IllegalArgumentException.class, () -> form.getItems().set(0, second));
            assertThrows(IllegalArgumentException.class, () -> new Form().getItems().add(first));
            form.getItems().addAll(new TextFormItem(), new TextFormItem());
            second.setName(null);
            assertEquals("", second.getName());
            return null;
        });
    }

    @Test void fillsAndResetsAllBuiltInTypesIncludingExplicitNulls() throws Exception {
        onFx(() -> {
            Form form = new Form();
            form.getItems().addAll(named(new TextFormItem(), "text"), named(new PasswordFormItem(), "password"),
                named(new TextAreaFormItem(), "area"), named(new NumberFormItem(), "number"),
                named(new CheckBoxFormItem(), "checked"), named(new DateFormItem(), "date"),
                named(new ComboBoxFormItem(), "choice"), new TextFormItem());
            LocalDate date = LocalDate.of(2026, 12, 7);
            Map<String, Object> initial = Map.of("text", "Ada", "password", "secret", "area", "paragraph",
                "number", 12, "checked", true, "date", date, "choice", "one");
            form.setInitialValues(initial);
            Map<String, Object> expected = new LinkedHashMap<>(initial);
            expected.put("number", 12d);
            assertEquals(expected, form.snapshot().getNamedValues());

            Map<String, Object> cleared = new LinkedHashMap<>();
            initial.keySet().forEach(name -> cleared.put(name, null));
            form.setValues(cleared);
            assertNull(form.snapshot().getValue("text"));
            assertNull(form.snapshot().getValue("number"));
            assertEquals(false, form.snapshot().getValue("checked"));
            form.reset();
            assertEquals(expected, form.snapshot().getNamedValues());
            assertEquals(8, form.snapshot().size());
            return null;
        });
    }

    @Test void validatesWholeBatchAndDoesNotSilentlyCoerceInvalidValues() throws Exception {
        onFx(() -> {
            Form form = new Form();
            form.getItems().addAll(named(new TextFormItem(), "text"), named(new NumberFormItem(), "number"));
            form.setValues(Map.of("text", "original", "number", 1));
            for (Map<String, ?> invalid : List.of(Map.of("text", "changed", "missing", 1),
                Map.of("text", "changed", "number", "12"), Map.of("number", Double.NaN),
                Map.of("number", Double.POSITIVE_INFINITY), Map.of("text", 123))) {
                assertThrows(IllegalArgumentException.class, () -> form.setValues(invalid));
                assertEquals("original", form.snapshot().getValue("text"));
                assertEquals(1d, form.snapshot().getValue("number"));
            }
            assertThrows(IllegalArgumentException.class, () -> form.snapshot().getValue("missing"));
            return null;
        });
    }

    @Test void keepsBaselinesAcrossRenamesReorderingAndRebuildsAndDropsRemovedState() throws Exception {
        onFx(() -> {
            Form form = new Form();
            TextFormItem first = named(new TextFormItem(), "first");
            TextFormItem second = named(new TextFormItem(), "second");
            form.getItems().addAll(first, second);
            form.setInitialValues(Map.of("first", "initial"));
            form.setValues(Map.of("first", "edited"));
            first.setName("renamed");
            first.setLabelKey("changed.label");
            form.getItems().setAll(second, first);
            assertEquals("edited", form.snapshot().getValue(1));
            form.reset();
            assertEquals("initial", form.snapshot().getValue("renamed"));
            form.getItems().remove(first);
            assertNull(first.getControl());
            form.getItems().add(first);
            form.reset();
            assertNull(form.snapshot().getValue("renamed"));
            return null;
        });
    }

    @Test void snapshotKeepsInvalidRawNumbersAndNullNamedValuesWithoutChangingTheUi() throws Exception {
        onFx(() -> {
            Form form = new Form();
            NumberFormItem number = named(new NumberFormItem(), "number");
            form.getItems().addAll(number, named(new TextFormItem(), "empty"));
            MaterialTextField field = (MaterialTextField) number.getControl();
            field.setText("12x");
            FormSnapshot snapshot = form.snapshot();
            assertEquals("12x", snapshot.getRawInput("number"));
            assertNull(snapshot.getValue("number"));
            assertEquals("form.validation.number", snapshot.getInputError("number").getMessageKey());
            assertTrue(snapshot.getNamedValues().containsKey("empty"));
            assertFalse(field.isError());
            field.setText("42");
            assertEquals("12x", snapshot.getRawInput(0));
            Object[] values = snapshot.getValues();
            values[0] = 100d;
            assertNull(snapshot.getValue(0));
            assertThrows(UnsupportedOperationException.class, () -> snapshot.getNamedValues().put("empty", "x"));
            return null;
        });
    }

    @Test void copiesMutableCustomValuesForInputSnapshotAndReset() throws Exception {
        onFx(() -> {
            Form form = new Form();
            MutableItem item = named(new MutableItem(), "custom");
            form.getItems().add(item);
            List<String> value = new ArrayList<>(List.of("initial"));
            form.setInitialValues(Map.of("custom", value));
            value.add("external change");
            FormSnapshot snapshot = form.snapshot();
            @SuppressWarnings("unchecked") List<String> copy = (List<String>) snapshot.getValue("custom");
            copy.add("snapshot change");
            assertEquals(List.of("initial"), snapshot.getValue("custom"));
            form.setValues(Map.of("custom", List.of("edited")));
            form.reset();
            assertEquals(List.of("initial"), form.snapshot().getValue("custom"));
            return null;
        });
    }

    @Test void runsCrossFieldRulesAfterIndividualValidationAndDisplaysAndClearsErrors() throws Exception {
        onFx(() -> {
            Form form = new Form();
            PasswordFormItem password = named(new PasswordFormItem(), "password");
            password.setRequired(true);
            PasswordFormItem confirm = named(new PasswordFormItem(), "confirm");
            form.getItems().addAll(password, confirm);
            AtomicInteger validations = new AtomicInteger();
            form.getValidators().add(values -> {
                validations.incrementAndGet();
                return Objects.equals(values.getValue("password"), values.getValue("confirm"))
                    ? FormValidationResult.success()
                    : FormValidationResult.fieldError("confirm", "password.mismatch");
            });
            AtomicReference<FormSubmitEvent> event = new AtomicReference<>();
            form.setOnSubmit(event::set);
            assertFalse(form.submit());
            assertEquals(0, validations.get());
            form.setValues(Map.of("password", "secret", "confirm", "different"));
            assertFalse(form.submit());
            assertNull(event.get());
            assertTrue(((MaterialTextField) confirm.getControl()).isError());
            assertEquals("password.mismatch", ((MaterialTextField) confirm.getControl()).getHelperText());
            form.setValues(Map.of("confirm", "secret"));
            assertFalse(((MaterialTextField) confirm.getControl()).isError());
            assertTrue(form.submit());
            assertEquals("secret", event.get().getValue("confirm"));
            assertEquals(FormSubmitResult.Status.SUCCESS, form.getLastResult().getStatus());
            return null;
        });
    }

    @Test void aggregatesDateAndFormRulesAndReportsInvalidRuleConfigurationSafely() throws Exception {
        onFx(() -> {
            Form form = new Form();
            form.getItems().addAll(named(new DateFormItem(), "start"), named(new DateFormItem(), "end"));
            LocalDate today = LocalDate.of(2026, 12, 7);
            form.setValues(Map.of("start", today, "end", today.minusDays(1)));
            form.getValidators().add(values -> ((LocalDate) values.getValue("end")).isBefore((LocalDate) values.getValue("start"))
                ? FormValidationResult.fieldError("end", "dates.invalid") : FormValidationResult.success());
            form.getValidators().add(_ -> FormValidationResult.formError("form.business.error"));
            assertFalse(form.submit());
            assertEquals("dates.invalid", form.getLastResult().getValidation().getFieldErrors().get("end").getMessageKey());
            assertTrue(message(form).contains("form.business.error"));
            form.getValidators().setAll(_ -> FormValidationResult.fieldError("typo", "error"));
            assertFalse(form.submit());
            assertEquals(FormSubmitResult.Status.FAILED, form.getLastResult().getStatus());
            assertFalse(form.isSubmitting());
            form.getValidators().setAll(_ -> {
                throw new IllegalStateException("sensitive details");
            });
            assertFalse(form.submit());
            assertFalse(message(form).contains("sensitive details"));
            return null;
        });
    }

    static <T extends FormItem> T named(T item, String name) { item.setName(name); return item; }
    static String message(Form form) {
        return form.getChildren().stream().filter(node -> node.getStyleClass().contains("form-error-message"))
            .map(node -> ((Label) node).getText()).findFirst().orElse("");
    }

    static final class MutableItem extends FormItem {
        private List<String> value = new ArrayList<>();
        @Override public Class<?> getValueType() { return List.class; }
        @Override protected Node createControl(String label, String helper) { return new Label(); }
        @Override protected InputValue readInput(Node control) { return value(value); }
        @Override @SuppressWarnings("unchecked") protected void writeValue(Node control, Object value) {
            this.value = value == null ? new ArrayList<>() : new ArrayList<>((List<String>) value);
        }
        @Override protected Object copyValue(Object value) { return value == null ? null : new ArrayList<>((List<?>) value); }
    }
}
