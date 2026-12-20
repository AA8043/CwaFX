package org.a8043.cwaFX.internal;

import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.Util;
import org.a8043.cwaFX.annotations.settings.Deserializer;
import org.a8043.cwaFX.annotations.settings.SettingsUpdate;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Prepares a configuration update without modifying the live bean. */
public final class ConfigurationBinding {
    private ConfigurationBinding() {
    }

    @FunctionalInterface
    public interface Reader {
        SettingsUpdate<Object> read(JSONObject json) throws InvocationTargetException, IllegalAccessException;
    }

    public static Reader reader(Class<?> type, Class<?> draftType) {
        List<Method> methods = Util.getMethods(type, Deserializer.class);
        if (methods.size() > 1) {
            throw new IllegalStateException("Multiple @Deserializer methods found in " + type);
        }
        if (methods.isEmpty()) {
            Object draft = newDraft(draftType);
            return json -> prepareFields(json, draft);
        }
        Method deserializer = methods.getFirst();
        validateDeserializer(deserializer, type);
        return json -> parseUpdate(deserializer, json);
    }

    private static void validateDeserializer(Method method, Class<?> type) {
        if (method.getParameterCount() != 1 || method.getParameterTypes()[0] != JSONObject.class) {
            throw new IllegalStateException("@Deserializer method " + method + " must accept a single JSONObject parameter");
        }
        if (!Modifier.isStatic(method.getModifiers()) || !returnsUpdateFor(method, type)) {
            throw new IllegalStateException("@Deserializer method " + method
                                            + " must be static and return SettingsUpdate<" + type.getSimpleName() + ">");
        }
        method.setAccessible(true);
    }

    private static boolean returnsUpdateFor(Method method, Class<?> type) {
        if (!(method.getGenericReturnType() instanceof ParameterizedType result)
            || result.getRawType() != SettingsUpdate.class) return false;
        Type target = result.getActualTypeArguments()[0];
        return (target instanceof ParameterizedType parameterized ? parameterized.getRawType() : target) == type;
    }

    @SuppressWarnings("unchecked")
    private static SettingsUpdate<Object> parseUpdate(Method method, JSONObject json)
        throws InvocationTargetException, IllegalAccessException {
        SettingsUpdate<Object> update = (SettingsUpdate<Object>) method.invoke(null, json);
        if (update == null) throw new IllegalStateException("@Deserializer returned no settings update: " + method);
        return update;
    }

    private static Object newDraft(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to create an independent settings draft for " + type.getName()
                                            + "; provide a no-argument constructor or a transactional @Deserializer", exception);
        }
    }

    private static SettingsUpdate<Object> prepareFields(JSONObject json, Object draft) throws InvocationTargetException {
        Map<Field, Object> values = new LinkedHashMap<>();
        try {
            var changed = ConfigurationFieldInjector.injectSettings(json, draft);
            // Capture the draft after every setter has run so validation never changes the live bean.
            for (Field field : changed) values.put(field, field.get(draft));
        } catch (InvocationTargetException failure) {
            throw failure;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Unable to prepare settings draft for " + draft.getClass().getName(), failure);
        }
        return bean -> commit(bean, values);
    }

    private static void commit(Object bean, Map<Field, Object> values) {
        for (var entry : values.entrySet()) {
            Field field = entry.getKey();
            try {
                field.set(bean, entry.getValue());
            } catch (IllegalAccessException failure) {
                throw new IllegalStateException("Unable to commit settings field " + field, failure);
            }
        }
    }
}
