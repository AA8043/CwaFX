package org.a8043.cwaFX;

import lombok.Getter;
import lombok.SneakyThrows;
import lombok.Value;

import java.lang.reflect.Field;

/**
 * Pairs a reflective field with its target instance for deferred injection.
 * Equality compares both objects by identity, including the {@link Field} object.
 */
@Value
@Getter
public class FieldAccessor {
    /**
     * Reflective field to write.
     */
    Field field;
    /**
     * Target instance; may be {@code null} for a static field.
     */
    Object object;

    @SneakyThrows
    Object get() {
        field.setAccessible(true);
        return field.get(object);
    }

    /**
     * Enables reflective access and assigns the field. Reflection failures propagate to the caller.
     *
     * @param value the value to assign, compatible with the field type
     */
    @SneakyThrows
    public void set(Object value) {
        field.setAccessible(true);
        field.set(object, value);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof FieldAccessor accessor && field == accessor.field && object == accessor.object;
    }

    @Override
    public int hashCode() {
        return 31 * System.identityHashCode(field) + System.identityHashCode(object);
    }
}
