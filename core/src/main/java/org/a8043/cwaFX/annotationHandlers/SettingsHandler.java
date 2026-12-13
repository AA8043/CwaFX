package org.a8043.cwaFX.annotationHandlers;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.json.JSONObject;
import com.google.auto.service.AutoService;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.ConfigurationFile;
import org.a8043.cwaFX.JsonFileStore;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.settings.Deserializer;
import org.a8043.cwaFX.annotations.settings.Serializer;
import org.a8043.cwaFX.annotations.settings.SettingsUpdate;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.events.Event;
import org.a8043.cwaFX.events.InitEvent;

import java.io.File;
import java.lang.reflect.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@AutoService(AnnotationHandler.class)
public class SettingsHandler implements AnnotationHandler<Settings> {
    @Override
    public void onEvent(Class<?> clazz, Settings annotation, Event event, AppContext context) {
        if (event instanceof InitEvent e && e.getSequence() == 1) {
            ConfigurationFile configuration = configurationFile(context, annotation);
            File file = configuration.checkedFile();
            Object bean = context.getBean(clazz, "");
            JSONObject json = JsonFileStore.readIfValid(file, context.getCwaFX(), clazz);
            if (json != null) {
                applySettings(json, bean, configuration, clazz, context);
            }
        } else if (event instanceof DestroyEvent && context.canSaveSettings()) {
            Object bean = context.findBean(clazz, "");
            if (bean == null) return;
            JSONObject json = serializeSettings(bean, clazz, context);
            context.getCwaFX().saveConfiguration(configurationFile(context, annotation), json.toString());
        }
    }

    private static ConfigurationFile configurationFile(AppContext context, Settings annotation) {
        return new ConfigurationFile(context.getCwaFX().getConfig().getSettingsBaseDir(), annotation.value());
    }

    private static JSONObject serializeSettings(Object bean, Class<?> clazz, AppContext context) {
        List<Method> serializers = context.getClasses().getMethods(clazz, Serializer.class);

        if (serializers.size() > 1) {
            IllegalStateException e = new IllegalStateException("Multiple @Serializer methods found in " + clazz);
            log.error(e.getMessage(), e);
            throw e;
        }

        if (!serializers.isEmpty()) {
            Method serializer = serializers.getFirst();

            if (serializer.getParameterCount() != 0) {
                IllegalStateException e = new IllegalStateException(
                    "@Serializer method " + serializer + " must accept no parameters");
                log.error(e.getMessage(), e);
                throw e;
            }

            if (serializer.getReturnType() != JSONObject.class) {
                IllegalStateException e = new IllegalStateException(
                    "@Serializer method " + serializer + " must return JSONObject");
                log.error(e.getMessage(), e);
                throw e;
            }

            try {
                serializer.setAccessible(true);
                return (JSONObject) serializer.invoke(bean);
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Unable to invoke @Serializer method " + serializer, exception);
            } catch (Exception e) {
                throw new IllegalStateException("Unable to serialize settings in " + clazz, e);
            }
        }

        return new JSONObject(bean);
    }

    private static void applySettings(JSONObject json, Object bean, ConfigurationFile configuration,
                                      Class<?> clazz, AppContext context) {
        List<Method> deserializers = context.getClasses().getMethods(clazz, Deserializer.class);
        if (deserializers.size() > 1) {
            throw new IllegalStateException("Multiple @Deserializer methods found in " + clazz);
        }

        Method deserializer = deserializers.isEmpty() ? null : deserializers.getFirst();
        if (deserializer != null) validateDeserializer(deserializer, clazz);
        Object draft = deserializer == null ? newSettingsDraft(bean.getClass()) : null;
        SettingsUpdate<Object> update;
        try {
            update = deserializer == null ? prepareFields(json, draft) : parseUpdate(deserializer, json);
        } catch (InvocationTargetException | RuntimeException exception) {
            Throwable failure = exception instanceof InvocationTargetException invocation
                ? invocation.getTargetException()
                : exception;
            if (failure instanceof Error error) {
                throw error;
            }
            JsonFileStore.reportCorruption(configuration.checkedFile(), context.getCwaFX(), clazz, failure);
            log.warn("Ignoring invalid settings for {}", clazz.getName(), failure);
            return;
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException("Unable to invoke @Deserializer method " + deserializer, exception);
        }
        context.commitSettingsUpdate(() -> update.apply(bean));
    }

    private static void validateDeserializer(Method method, Class<?> clazz) {
        if (method.getParameterCount() != 1 || method.getParameterTypes()[0] != JSONObject.class) {
            throw new IllegalStateException("@Deserializer method " + method + " must accept a single JSONObject parameter");
        }
        if (!Modifier.isStatic(method.getModifiers()) || !returnsUpdateFor(method, clazz)) {
            throw new IllegalStateException("@Deserializer method " + method
                                            + " must be static and return SettingsUpdate<" + clazz.getSimpleName() + ">");
        }
        method.setAccessible(true);
    }

    private static boolean returnsUpdateFor(Method method, Class<?> clazz) {
        if (!(method.getGenericReturnType() instanceof ParameterizedType result)
            || result.getRawType() != SettingsUpdate.class) return false;
        Type target = result.getActualTypeArguments()[0];
        return (target instanceof ParameterizedType parameterized ? parameterized.getRawType() : target) == clazz;
    }

    @SuppressWarnings("unchecked")
    private static SettingsUpdate<Object> parseUpdate(Method method, JSONObject json)
        throws InvocationTargetException, IllegalAccessException {
        SettingsUpdate<Object> update = (SettingsUpdate<Object>) method.invoke(null, json);
        if (update == null) throw new IllegalStateException("@Deserializer returned no settings update: " + method);
        return update;
    }

    private static Object newSettingsDraft(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to create an independent settings draft for " + type.getName()
                                            + "; provide a no-argument constructor or a transactional @Deserializer", exception);
        }
    }

    private static SettingsUpdate<Object> prepareFields(JSONObject json, Object draft) {
        List<Field> fields = new ArrayList<>();
        CopyOptions options = CopyOptions.create().setIgnoreError(false).setPropertiesFilter((field, value) -> {
            int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers)
                || field.isAnnotationPresent(Autowired.class)) return false;
            fields.add(field);
            return true;
        });
        BeanUtil.fillBeanWithMap(json, draft, options);
        Map<Field, Object> values = new LinkedHashMap<>();
        for (Field field : fields) {
            field.setAccessible(true);
            values.put(field, readField(field, draft));
        }
        return bean -> values.forEach((field, value) -> writeField(field, bean, value));
    }

    private static Object readField(Field field, Object draft) {
        try {
            return field.get(draft);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException("Unable to read settings draft field " + field, exception);
        }
    }

    private static void writeField(Field field, Object bean, Object value) {
        try {
            field.set(bean, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException("Unable to commit settings field " + field, exception);
        }
    }

    @Override
    public Class<Settings> getType() {
        return Settings.class;
    }

    @Override
    public Set<Class<? extends Event>> getEventTypes() {
        return Set.of(InitEvent.class, DestroyEvent.class);
    }
}
