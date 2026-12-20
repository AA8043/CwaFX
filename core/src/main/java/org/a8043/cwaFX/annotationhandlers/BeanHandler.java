package org.a8043.cwaFX.annotationhandlers;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.Util;
import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.OnEvent;
import org.a8043.cwaFX.annotations.bean.OnKeyPressed;
import org.a8043.cwaFX.container.BeanInjection;
import org.a8043.cwaFX.container.BeanLifecycle;
import org.a8043.cwaFX.events.*;
import org.a8043.cwaFX.spi.AnnotationHandler;
import org.a8043.cwaFX.userEvent.UserEventWrapper;

import java.lang.reflect.Method;
import java.util.*;

@AutoService(AnnotationHandler.class)
public class BeanHandler implements AnnotationHandler<Bean> {
    private record EventMethods(Map<Class<?>, List<Method>> userEvents, Map<String, List<Method>> hotkeys) {
    }

    private static final ClassValue<EventMethods> EVENT_METHODS = new ClassValue<>() {
        @Override
        protected EventMethods computeValue(Class<?> type) {
            Map<Class<?>, List<Method>> userEvents = new HashMap<>();
            Map<String, List<Method>> hotkeys = new HashMap<>();
            for (Method method : type.getDeclaredMethods()) {
                OnEvent event = method.getAnnotation(OnEvent.class);
                if (event != null) userEvents.computeIfAbsent(event.value(), key -> new ArrayList<>()).add(method);
                OnKeyPressed hotkey = method.getAnnotation(OnKeyPressed.class);
                if (hotkey != null) hotkeys.computeIfAbsent(hotkey.value(), key -> new ArrayList<>()).add(method);
            }
            return new EventMethods(userEvents, hotkeys);
        }
    };

    @Override
    public void onEvent(Class<?> clazz, Bean annotation, Event event, AppContext context) {
        switch (event) {
            case InitEvent init -> {
                if (init.getSequence() == 0 && annotation.single()) {
                    context.getBean(clazz, "");
                } else if (init.getSequence() == 1) {
                    BeanInjection.inject(clazz, context);
                } else if (init.getSequence() == 2) {
                    context.getBeans(clazz).forEach(context::initializeBean);
                }
            }

            case DestroyEvent ignored -> BeanLifecycle.destroyBeans(clazz, context);

            case NewBeanEvent newBean -> {
                if (newBean.getObject().getClass().equals(clazz)) {
                    context.getClasses().getFields(clazz, Autowired.class)
                        .forEach(field -> BeanInjection.injectField(field, newBean.getObject(), context));
                    if (context.isInitializationComplete()) {
                        context.assertBeanInjected(newBean.getObject());
                        context.initializeBean(newBean.getObject());
                    }
                }

                BeanInjection.injectPendingDependencies(newBean.getKey(), newBean.getObject(), context);
            }

            case UserEventWrapper wrapper -> invokeEventMethods(clazz, context,
                EVENT_METHODS.get(clazz).userEvents().get(wrapper.getEvent().getClass()), wrapper.getEvent());

            case KeyPressEvent key -> invokeEventMethods(clazz, context, EVENT_METHODS.get(clazz).hotkeys().get(key.getName()));

            default -> {
            }
        }
    }

    private static void invokeEventMethods(Class<?> clazz, AppContext context, List<Method> methods, Object... args) {
        if (methods == null) return;
        for (Method method : methods) {
            for (Object bean : context.getBeans(clazz)) Util.invokeMethod(method, bean, args);
        }
    }

    @Override
    public Class<Bean> getType() {
        return Bean.class;
    }

    @Override
    public Set<Class<? extends Event>> getEventTypes() {
        return Set.of(InitEvent.class, DestroyEvent.class, NewBeanEvent.class, UserEventWrapper.class, KeyPressEvent.class);
    }
}
