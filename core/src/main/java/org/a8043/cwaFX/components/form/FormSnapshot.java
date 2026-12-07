package org.a8043.cwaFX.components.form;

import java.util.*;
import java.util.function.UnaryOperator;

/**
 * A detached view of the form at one instant. Collection order matches the item order.
 * Conversion errors are separate from null (empty) values; taking a snapshot does not validate
 * requirements or change the UI. Custom items must supply a thread-safe value copier.
 */
public final class FormSnapshot {
    private final List<Field> fields;
    private final Map<String, Integer> names;

    FormSnapshot(List<Field> fields) {
        this.fields = List.copyOf(fields);
        Map<String, Integer> indices = new LinkedHashMap<>();
        for (int i = 0; i < fields.size(); i++) {
            String name = fields.get(i).name();
            if (!name.isBlank()) indices.put(name, i);
        }
        names = Collections.unmodifiableMap(indices);
    }

    static FormSnapshot of(Object[] values) {
        List<Field> fields = new ArrayList<>();
        if (values != null) for (Object value : values) {
            fields.add(new Field("", value, value, null, UnaryOperator.identity()));
        }
        return new FormSnapshot(fields);
    }

    public int size() { return fields.size(); }
    public Object getValue(int index) { return fields.get(index).valueCopy(); }
    public Object getValue(String name) { return getValue(indexOf(name)); }
    public Object getRawInput(int index) { return fields.get(index).rawCopy(); }
    public Object getRawInput(String name) { return getRawInput(indexOf(name)); }
    public ValidationResult getInputError(int index) { return fields.get(index).error(); }
    public ValidationResult getInputError(String name) { return getInputError(indexOf(name)); }
    public String getName(int index) { return fields.get(index).name(); }

    public Object[] getValues() {
        Object[] result = new Object[size()];
        for (int i = 0; i < size(); i++) result[i] = getValue(i);
        return result;
    }

    /** Includes named fields even when their value is null. */
    public Map<String, Object> getNamedValues() {
        Map<String, Object> result = new LinkedHashMap<>();
        names.forEach((name, index) -> result.put(name, getValue(index)));
        return Collections.unmodifiableMap(result);
    }

    private int indexOf(String name) {
        Integer index = names.get(name);
        if (index == null) throw new IllegalArgumentException("Unknown form field: " + name);
        return index;
    }

    record Field(String name, Object value, Object rawInput, ValidationResult error,
                 UnaryOperator<Object> copier) {
        Field {
            value = copier.apply(value);
            rawInput = copier.apply(rawInput);
        }
        Object valueCopy() { return copier.apply(value); }
        Object rawCopy() { return copier.apply(rawInput); }
    }
}
