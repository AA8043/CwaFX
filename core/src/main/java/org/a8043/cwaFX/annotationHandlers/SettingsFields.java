package org.a8043.cwaFX.annotationHandlers;

import cn.hutool.core.annotation.Alias;
import cn.hutool.core.annotation.PropIgnore;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.ClassUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.TypeUtil;
import cn.hutool.json.JSON;
import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.settings.SettingsUpdate;

import java.beans.Transient;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class SettingsFields {
    private SettingsFields() {
    }

    static SettingsUpdate<Object> prepare(JSONObject json, Object draft) throws InvocationTargetException {
        Class<?> type = draft.getClass();
        Map<String, Field> fields = fieldsByKey(type);
        List<Method> accessors = accessorMethods(type);
        Set<Field> changed = new LinkedHashSet<>();
        Map<Field, Object> values = new LinkedHashMap<>();
        try {
            for (var entry : json.entrySet()) {
                Field field = fields.get(entry.getKey());
                if (field == null) field = fields.get(StrUtil.toCamelCase(entry.getKey()));
                if (field == null || isExcluded(field) || Modifier.isFinal(field.getModifiers())) continue;

                Method setter = findSetter(accessors, field);
                if (isExcluded(setter) || (setter == null && !Modifier.isPublic(field.getModifiers()))) continue;
                field.setAccessible(true);
                Type valueType = TypeUtil.getActualType(type, field);
                Object raw = entry.getValue();
                Object value = raw instanceof JSON jsonValue ? jsonValue.toBean(valueType) : Convert.convert(valueType, raw);
                if (setter == null) {
                    field.set(draft, value == null ? ClassUtil.getDefaultValue(field.getType()) : value);
                } else {
                    setter.setAccessible(true);
                    setter.invoke(draft, value);
                }
                changed.add(field);
            }
            // Capture the draft after every setter has run so validation never changes the live bean.
            for (Field field : changed) values.put(field, field.get(draft));
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException("Unable to access settings draft for " + type.getName(), exception);
        }
        return bean -> commit(bean, values);
    }

    static JSONObject serialize(Object bean) {
        Class<?> type = bean.getClass();
        List<Method> accessors = accessorMethods(type);
        JSONObject json = new JSONObject();
        for (var entry : fieldsByKey(type).entrySet()) {
            Field field = entry.getValue();
            if (isExcluded(field)) continue;

            Method getter = findGetter(accessors, field);
            if (isExcluded(getter) || (getter == null && !Modifier.isPublic(field.getModifiers()))) continue;
            try {
                Object value;
                if (getter == null) {
                    field.setAccessible(true);
                    value = field.get(bean);
                } else {
                    getter.setAccessible(true);
                    value = getter.invoke(bean);
                }
                json.set(entry.getKey(), value);
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Unable to read settings field " + field, exception);
            }
        }
        return json;
    }

    private static Map<String, Field> fieldsByKey(Class<?> type) {
        Map<String, Field> fieldsByName = new LinkedHashMap<>();
        for (Class<?> current = type; current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (!field.isSynthetic()) fieldsByName.putIfAbsent(field.getName(), field);
            }
        }
        Map<String, Field> fieldsByKey = new LinkedHashMap<>();
        for (Field field : fieldsByName.values()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            Alias alias = field.getAnnotation(Alias.class);
            fieldsByKey.putIfAbsent(alias == null ? field.getName() : alias.value(), field);
        }
        return fieldsByKey;
    }

    private static boolean isExcluded(Field field) {
        return Modifier.isTransient(field.getModifiers()) || field.isAnnotationPresent(Autowired.class)
            || field.isAnnotationPresent(PropIgnore.class);
    }

    private static boolean isExcluded(Method method) {
        return method != null && (method.isAnnotationPresent(Transient.class) || method.isAnnotationPresent(PropIgnore.class));
    }

    private static Method findGetter(List<Method> accessors, Field field) {
        List<Method> methods = accessors.stream()
            .filter(method -> canAccessField(method, field))
            .filter(method -> method.getParameterCount() == 0 && method.getReturnType() != void.class)
            .toList();
        String name = field.getName();
        String suffix = StrUtil.upperFirst(name);
        if (field.getDeclaringClass().isRecord()) return findNamed(methods, name);
        if (isBoolean(field)) {
            return findNamed(methods, "is" + booleanSuffix(field, suffix), "get" + suffix, "is" + suffix);
        }
        return findNamed(methods, "get" + suffix);
    }

    private static Method findSetter(List<Method> accessors, Field field) {
        Class<?> fieldType = field.getType();
        List<Method> methods = accessors.stream()
            .filter(method -> canAccessField(method, field))
            .filter(method -> method.getParameterCount() == 1 && fieldType.isAssignableFrom(method.getParameterTypes()[0]))
            .sorted(Comparator.comparing(method -> method.getParameterTypes()[0] != fieldType))
            .toList();
        String suffix = StrUtil.upperFirst(field.getName());
        return findNamed(methods, "set" + booleanSuffix(field, suffix), "set" + suffix);
    }

    private static boolean isBoolean(Field field) {
        return field.getType() == boolean.class || field.getType() == Boolean.class;
    }

    private static String booleanSuffix(Field field, String suffix) {
        String name = field.getName();
        return isBoolean(field) && name.startsWith("is") && name.length() > 2 ? name.substring(2) : suffix;
    }

    private static List<Method> accessorMethods(Class<?> type) {
        List<Method> methods = new ArrayList<>();
        for (Class<?> current = type; current != Object.class; current = current.getSuperclass()) {
            methods.addAll(Arrays.asList(current.getDeclaredMethods()));
        }
        Arrays.stream(type.getMethods()).filter(Method::isDefault).forEach(methods::add);
        return methods.stream().filter(method -> !Modifier.isStatic(method.getModifiers()) && !method.isSynthetic()).toList();
    }

    private static boolean canAccessField(Method method, Field field) {
        // A superclass accessor above the field's declaration could access a shadowed field.
        Class<?> owner = method.getDeclaringClass();
        return owner.isInterface() || field.getDeclaringClass().isAssignableFrom(owner);
    }

    private static Method findNamed(List<Method> methods, String... names) {
        for (String name : names) {
            for (Method method : methods) {
                if (method.getName().equals(name)) return method;
            }
        }
        for (String name : names) {
            for (Method method : methods) {
                if (method.getName().equalsIgnoreCase(name)) return method;
            }
        }
        return null;
    }

    private static void commit(Object bean, Map<Field, Object> values) {
        for (var entry : values.entrySet()) {
            Field field = entry.getKey();
            try {
                field.set(bean, entry.getValue());
            } catch (IllegalAccessException exception) {
                throw new IllegalStateException("Unable to commit settings field " + field, exception);
            }
        }
    }
}
