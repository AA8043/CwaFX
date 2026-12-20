package org.a8043.cwaFX.annotationHandlers;

import cn.hutool.json.JSONObject;
import com.google.auto.service.AutoService;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.ConfigurationFile;
import org.a8043.cwaFX.JsonFileStore;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.annotations.settings.Serializer;
import org.a8043.cwaFX.annotations.settings.SettingsUpdate;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.events.Event;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.internal.ConfigurationBinding;
import org.a8043.cwaFX.internal.ConfigurationFieldInjector;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

@Slf4j
@AutoService(AnnotationHandler.class)
public class SettingsHandler implements AnnotationHandler<Settings> {
    @Override
    public void onEvent(Class<?> clazz, Settings annotation, Event event, AppContext context) {
        if (event instanceof InitEvent e && e.getSequence() == 1) {
            ConfigurationFile configuration = configurationFile(context, annotation);
            Object bean = context.getBean(clazz, "");
            JSONObject json = JsonFileStore.readConfigurationIfValid(configuration, context.getCwaFX(), clazz);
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
        return context.getCwaFX().getConfig().configurationFile(annotation.value());
    }

    private static JSONObject serializeSettings(Object bean, Class<?> clazz, AppContext context) {
        List<Method> serializers = context.getClasses().getMethods(clazz, Serializer.class);

        if (serializers.size() > 1) {
            throw new IllegalStateException("Multiple @Serializer methods found in " + clazz);
        }

        if (!serializers.isEmpty()) {
            Method serializer = serializers.getFirst();

            if (serializer.getParameterCount() != 0) {
                throw new IllegalStateException("@Serializer method " + serializer + " must accept no parameters");
            }

            if (serializer.getReturnType() != JSONObject.class) {
                throw new IllegalStateException("@Serializer method " + serializer + " must return JSONObject");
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

        return ConfigurationFieldInjector.serializeSettings(bean);
    }

    private static void applySettings(JSONObject json, Object bean, ConfigurationFile configuration,
                                      Class<?> clazz, AppContext context) {
        var reader = ConfigurationBinding.reader(clazz, bean.getClass());
        SettingsUpdate<Object> update;
        try {
            update = reader.read(json);
        } catch (InvocationTargetException | RuntimeException exception) {
            Throwable failure = exception instanceof InvocationTargetException invocation
                ? invocation.getTargetException()
                : exception;
            if (failure instanceof Error error) {
                throw error;
            }
            JsonFileStore.reportConfigurationCorruption(configuration, context.getCwaFX(), clazz, failure);
            log.warn("Ignoring invalid settings for {}", clazz.getName(), failure);
            return;
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException("Unable to invoke @Deserializer in " + clazz.getName(), exception);
        }
        context.commitSettingsUpdate(() -> update.apply(bean));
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
