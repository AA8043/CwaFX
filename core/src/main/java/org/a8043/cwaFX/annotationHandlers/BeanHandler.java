package org.a8043.cwaFX.annotationHandlers;

import com.google.auto.service.AutoService;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.FieldAccessor;
import org.a8043.cwaFX.StartupProgress;
import org.a8043.cwaFX.Util;
import org.a8043.cwaFX.annotations.bean.*;
import org.a8043.cwaFX.events.*;
import org.a8043.cwaFX.userEvent.UserEventWrapper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.util.*;

@Slf4j
@AutoService(AnnotationHandler.class)
public class BeanHandler implements AnnotationHandler<Bean> {
    private static final StartupProgress NO_STARTUP_PROGRESS = operation -> {
    };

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

    @SneakyThrows
    @Override
    public void onEvent(Class<?> clazz, Bean annotation, Event event, AppContext context) {
        switch (event) {
            case InitEvent init -> {
                if (init.getSequence() == 0 && annotation.single()) {
                    context.getBean(clazz, "");
                } else if (init.getSequence() == 1) {
                    injectDependency(clazz, context);
                } else if (init.getSequence() == 2) {
                    context.getBeans(clazz).forEach(context::initializeBean);
                }
            }

            case DestroyEvent ignored -> destroyBeans(clazz, context);

            case NewBeanEvent newBean -> {
                if (newBean.getObject().getClass().equals(clazz)) {
                    context.getClasses().getFields(clazz, Autowired.class)
                        .forEach(field -> injectField(field, newBean.getObject(), context));
                    if (context.isInitializationComplete()) {
                        context.assertBeanInjected(newBean.getObject());
                        context.initializeBean(newBean.getObject());
                    }
                }

                injectPendingDependencies(newBean, context);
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

    private static void injectDependency(Class<?> clazz, AppContext context) {
        context.getClasses().getFields(clazz, Autowired.class).forEach(field ->
            context.getBeans(clazz).forEach(bean -> injectField(field, bean, context)));
    }

    public static void preparePageBean(Class<?> clazz, Object bean, AppContext context) {
        for (Field field : context.getClasses().getFields(clazz, Autowired.class)) {
            Autowired annotation = field.getAnnotation(Autowired.class);
            boolean explicitName = !annotation.name().isEmpty();
            String name = explicitName ? annotation.name() : field.getName();
            Object dependency = findDependency(field, name, explicitName, context);
            if (dependency == null && !explicitName && !(field.getGenericType() instanceof ParameterizedType)) {
                dependency = context.findBean(field.getType(), "");
            }
            if (dependency == null) {
                throw new IllegalStateException("Unresolved @Autowired page dependency "
                                                + clazz.getName() + "." + field.getName() + " named '" + name + "'");
            }
            new FieldAccessor(field, bean).set(dependency);
        }
        Util.getMethods(clazz, Initialize.class).forEach(method -> invokeInitializer(method, bean, null));
    }

    /**
     * Invokes a container or page initializer with its supported lifecycle arguments.
     */
    public static void invokeInitializer(Method method, Object bean, StartupProgress progress) {
        if (method.getParameterCount() == 0) {
            Util.invokeMethod(method, bean);
            return;
        }
        Bean annotation = method.getDeclaringClass().getAnnotation(Bean.class);
        if (annotation != null && annotation.single() && method.getParameterCount() == 1
            && method.getParameterTypes()[0] == StartupProgress.class) {
            Util.invokeMethod(method, bean, progress == null ? NO_STARTUP_PROGRESS : progress);
            return;
        }
        throw new IllegalStateException("Invalid @Initialize signature: " + method
                                        + " must accept no parameters or a single StartupProgress parameter on a singleton @Bean");
    }

    public static void destroyPageBean(Class<?> clazz, Object bean) {
        Util.getMethods(clazz, PreDestroy.class).forEach(method -> Util.invokeMethod(method, bean));
    }

    private static void injectField(Field field, Object bean, AppContext context) {
        Autowired annotation = field.getAnnotation(Autowired.class);
        boolean explicitName = !annotation.name().isEmpty();
        String dependencyName = explicitName ? annotation.name() : field.getName();
        FieldAccessor accessor = new FieldAccessor(field, bean);
        Object dependency = findDependency(field, dependencyName, explicitName, context);
        boolean allowTypeFallback = !explicitName && !(field.getGenericType() instanceof ParameterizedType);
        if (dependency == null && allowTypeFallback) {
            dependency = context.findBean(field.getType(), "");
        }
        if (dependency == null) {
            log.debug("Injection pending: {}.{} ({})", bean.getClass().getName(), field.getName(), field.getType());
            context.recordInjectionFailure(accessor, dependencyName, explicitName, allowTypeFallback);
            return;
        }
        context.injectDependency(accessor, dependency);
    }

    private static Object findDependency(Field field, String name, boolean explicitName, AppContext context) {
        List<?> services = explicitName ? null : findServices(field, context);
        return services != null ? services : context.findBeanExact(field.getType(), name);
    }

    private static List<?> findServices(Field field, AppContext context) {
        if (field.getType() == List.class && field.getGenericType() instanceof ParameterizedType list
            && list.getActualTypeArguments()[0] instanceof Class<?> type && type.isInterface()) {
            return ServiceHandler.findList(context, type);
        }
        return null;
    }

    private static void injectPendingDependencies(NewBeanEvent newBean, AppContext context) {
        for (Map.Entry<FieldAccessor, AppContext.PendingDependency> entry : context.pendingInjections().entrySet()) {
            FieldAccessor accessor = entry.getKey();
            AppContext.PendingDependency pending = entry.getValue();
            Field field = accessor.getField();
            if (ServiceHandler.isServiceListRegistration(newBean) && !pending.getExplicitName()) {
                List<?> services = findServices(field, context);
                if (services != null) context.injectDependency(accessor, services);
            }
            if (!newBean.getKey().getClazz().equals(field.getType())) continue;

            boolean exactName = newBean.getKey().getName().equalsIgnoreCase(pending.getName());
            Object dependency = exactName ? newBean.getObject() : null;
            if (dependency == null && pending.getTypeFallback()) {
                dependency = context.findBean(field.getType(), "");
            }
            if (dependency != null) {
                context.injectDependency(accessor, dependency);
            }
        }
    }

    private static void destroyBeans(Class<?> clazz, AppContext context) {
        Throwable failure = null;
        for (Method method : context.getClasses().getMethods(clazz, PreDestroy.class)) {
            for (Object bean : context.getBeans(clazz)) {
                try {
                    Util.invokeMethod(method, bean);
                } catch (RuntimeException | Error destroyFailure) {
                    if (failure == null) failure = destroyFailure;
                    else if (failure != destroyFailure) failure.addSuppressed(destroyFailure);
                }
            }
        }
        if (failure instanceof Error error) throw error;
        if (failure != null) throw new IllegalStateException("One or more bean cleanup callbacks failed", failure);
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
