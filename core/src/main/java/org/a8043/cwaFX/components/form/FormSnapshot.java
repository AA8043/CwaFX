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

    /**
     * {@return the number of captured fields, including unnamed fields}
     */
    public int size() { return fields.size();
    }

    /**
     * {@return a copy of the converted value, or {@code null} for empty or invalid input}
     *
     * @param index the zero-based field index
     * @throws IndexOutOfBoundsException if the index is outside the snapshot
     */
    public Object getValue(int index) { return fields.get(index).valueCopy();
    }

    /**
     * {@return a copy of the converted value, or {@code null} for empty or invalid input}
     *
     * @param name the field name
     * @throws IllegalArgumentException if the snapshot has no field with that name
     */
    public Object getValue(String name) { return getValue(indexOf(name));
    }

    /**
     * {@return a copy of the input as captured from the control before conversion}
     *
     * @param index the zero-based field index
     * @throws IndexOutOfBoundsException if the index is outside the snapshot
     */
    public Object getRawInput(int index) { return fields.get(index).rawCopy();
    }

    /**
     * {@return a copy of the input as captured from the control before conversion}
     *
     * @param name the field name
     * @throws IllegalArgumentException if the snapshot has no field with that name
     */
    public Object getRawInput(String name) { return getRawInput(indexOf(name));
    }

    /**
     * {@return the input conversion error, or {@code null} if there was none}
     *
     * @param index the zero-based field index
     * @throws IndexOutOfBoundsException if the index is outside the snapshot
     */
    public ValidationResult getInputError(int index) { return fields.get(index).error();
    }

    /**
     * {@return the input conversion error, or {@code null} if there was none}
     *
     * @param name the field name
     * @throws IllegalArgumentException if the snapshot has no field with that name
     */
    public ValidationResult getInputError(String name) { return getInputError(indexOf(name));
    }

    /**
     * {@return the field name, or an empty string if unnamed}
     *
     * @param index the zero-based field index
     * @throws IndexOutOfBoundsException if the index is outside the snapshot
     */
    public String getName(int index) { return fields.get(index).name();
    }

    /** {@return a new array of copied converted values in item order} */
    public Object[] getValues() {
        Object[] result = new Object[size()];
        for (int i = 0; i < size(); i++) result[i] = getValue(i);
        return result;
    }

    /**
     * {@return an unmodifiable map of copied values in item order, including named fields whose value is {@code
     * null}}
     */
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

    /**
     * Stores the captured input and conversion result for one field.
     *
     * @param name the field name, or an empty string if unnamed
     * @param value the converted value
     * @param rawInput the unconverted control input
     * @param error the conversion error, or {@code null} if conversion succeeded
     * @param copier the function used to copy captured values
     */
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
