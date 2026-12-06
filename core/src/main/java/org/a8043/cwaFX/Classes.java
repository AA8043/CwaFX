package org.a8043.cwaFX;

import lombok.AccessLevel;
import lombok.Getter;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Stores annotations from scanned classes and locates directly declared annotated members.
 * Member lookup does not include inherited methods or fields.
 */
public class Classes {
    @Getter(AccessLevel.PACKAGE)
    private final Map<Class<?>, List<Annotation>> classMap = new ConcurrentHashMap<>();

    /**
     * Looks up an annotation recorded during package scanning.
     *
     * @param <T> the annotation type
     * @param clazz the scanned class
     * @param type the annotation class
     * @return the annotation, or {@code null} if the class or annotation was not recorded
     */
    public <T extends Annotation> T getAnnotation(Class<?> clazz, Class<T> type) {
        if (!classMap.containsKey(clazz)) {
            return null;
        }
        return classMap.get(clazz).stream()
            .filter(a -> a.annotationType().equals(type))
            .findFirst()
            .map(type::cast)
            .orElse(null);
    }

    /**
     * Finds directly declared methods carrying an annotation, regardless of visibility.
     *
     * @param clazz the class to inspect
     * @param type the annotation class
     * @return the matching methods, without a guaranteed order
     */
    public List<Method> getMethods(Class<?> clazz, Class<? extends Annotation> type) {
        return Stream.of(clazz.getDeclaredMethods())
            .filter(m -> m.isAnnotationPresent(type))
            .toList();
    }

    /**
     * Finds directly declared fields carrying an annotation, regardless of visibility.
     *
     * @param clazz the class to inspect
     * @param type the annotation class
     * @return the matching fields, without a guaranteed order
     */
    public List<Field> getFields(Class<?> clazz, Class<? extends Annotation> type) {
        return Stream.of(clazz.getDeclaredFields())
            .filter(f -> f.isAnnotationPresent(type))
            .toList();
    }
}
