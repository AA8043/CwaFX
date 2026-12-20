package org.a8043.cwaFX.container;

import lombok.Getter;
import lombok.SneakyThrows;
import lombok.Value;

import java.lang.reflect.Field;

/**
 * Pairs a reflective field with its target instance for deferred injection.
 * Equality compares the field declaration and the target instance's identity.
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
    public Object get() {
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
        return other instanceof FieldAccessor accessor && field.equals(accessor.field) && object == accessor.object;
    }

    @Override
    public int hashCode() {
        return 31 * field.hashCode() + System.identityHashCode(object);
    }
}
