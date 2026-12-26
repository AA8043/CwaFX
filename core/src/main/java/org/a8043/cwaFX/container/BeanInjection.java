package org.a8043.cwaFX.container;

import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.bean.OnEventStream;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.util.List;
import java.util.Map;

/**
 * Resolves ordinary, deferred and page-controller dependencies and injects bean event streams.
 */
@Slf4j
public final class BeanInjection {
    private BeanInjection() {
    }

    public static void inject(Class<?> type, AppContext context) {
        context.getClasses().getFields(type, Autowired.class).forEach(field ->
            context.getBeans(type).forEach(bean -> injectField(field, bean, context)));
        List<Field> streamFields = context.getClasses().getFields(type, OnEventStream.class);
        if (!streamFields.isEmpty())
            context.getBeans(type).forEach(bean -> context.injectEventStreams(bean, streamFields));
    }

    /**
     * Injects ordinary dependencies and event streams into a newly registered bean.
     *
     * @param type    the bean's scanned class
     * @param bean    the registered instance
     * @param context the owning application context
     */
    public static void injectRegisteredBean(Class<?> type, Object bean, AppContext context) {
        context.getClasses().getFields(type, Autowired.class).forEach(field -> injectField(field, bean, context));
        context.injectEventStreams(bean, context.getClasses().getFields(type, OnEventStream.class));
    }

    public static void injectPage(Class<?> type, Object bean, AppContext context) {
        for (Field field : context.getClasses().getFields(type, Autowired.class)) {
            Autowired annotation = field.getAnnotation(Autowired.class);
            boolean explicitName = !annotation.name().isEmpty();
            String name = explicitName ? annotation.name() : field.getName();
            Object dependency = findDependency(field, name, explicitName, context);
            if (dependency == null && !explicitName && !(field.getGenericType() instanceof ParameterizedType)) {
                dependency = context.findBean(field.getType(), "");
            }
            if (dependency == null) {
                throw new IllegalStateException("Unresolved @Autowired page dependency "
                                                + type.getName() + "." + field.getName() + " named '" + name + "'");
            }
            new FieldAccessor(field, bean).set(dependency);
        }
    }

    public static void injectField(Field field, Object bean, AppContext context) {
        Autowired annotation = field.getAnnotation(Autowired.class);
        boolean explicitName = !annotation.name().isEmpty();
        String dependencyName = explicitName ? annotation.name() : field.getName();
        FieldAccessor accessor = new FieldAccessor(field, bean);
        Object dependency = findDependency(field, dependencyName, explicitName, context);
        boolean allowTypeFallback = !explicitName && !(field.getGenericType() instanceof ParameterizedType);
        if (dependency == null && allowTypeFallback) dependency = context.findBean(field.getType(), "");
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
            return ServiceRegistry.findList(context, type);
        }
        return null;
    }

    public static void injectPendingDependencies(BeanKey key, Object bean, AppContext context) {
        for (Map.Entry<FieldAccessor, AppContext.PendingDependency> entry : context.pendingInjections().entrySet()) {
            FieldAccessor accessor = entry.getKey();
            AppContext.PendingDependency pending = entry.getValue();
            Field field = accessor.getField();
            if (ServiceRegistry.isServiceListRegistration(key) && !pending.isExplicitName()) {
                List<?> services = findServices(field, context);
                if (services != null) context.injectDependency(accessor, services);
            }
            if (!key.getClazz().equals(field.getType())) continue;
            boolean exactName = key.getName().equalsIgnoreCase(pending.getName());
            Object dependency = exactName ? bean : null;
            if (dependency == null && pending.isTypeFallback()) dependency = context.findBean(field.getType(), "");
            if (dependency != null) context.injectDependency(accessor, dependency);
        }
    }
}
