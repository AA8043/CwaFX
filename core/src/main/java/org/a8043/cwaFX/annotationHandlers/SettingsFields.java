package org.a8043.cwaFX.annotationHandlers;

import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.annotations.settings.SettingsUpdate;
import org.a8043.cwaFX.internal.ConfigurationFieldInjector;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.LinkedHashMap;
import java.util.Map;

final class SettingsFields {
    private SettingsFields() {
    }

    static SettingsUpdate<Object> prepare(JSONObject json, Object draft) throws InvocationTargetException {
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
