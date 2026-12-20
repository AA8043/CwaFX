package org.a8043.cwaFX.container;

import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.Util;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Initialize;
import org.a8043.cwaFX.annotations.bean.PreDestroy;
import org.a8043.cwaFX.startup.StartupProgress;

import java.lang.reflect.Method;

/**
 * Lifecycle callbacks shared by container beans and isolated page controllers.
 */
public final class BeanLifecycle {
    private static final StartupProgress NO_STARTUP_PROGRESS = operation -> {
    };

    private BeanLifecycle() {
    }

    public static void preparePageBean(Class<?> type, Object bean, AppContext context) {
        BeanInjection.injectPage(type, bean, context);
        Util.getMethods(type, Initialize.class).forEach(method -> invokeInitializer(method, bean, null));
    }

    /**
     * Invokes an initializer with its supported lifecycle arguments.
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

    public static void destroyPageBean(Class<?> type, Object bean) {
        Util.getMethods(type, PreDestroy.class).forEach(method -> Util.invokeMethod(method, bean));
    }

    public static void destroyBeans(Class<?> type, AppContext context) {
        Throwable failure = null;
        for (Method method : context.getClasses().getMethods(type, PreDestroy.class)) {
            for (Object bean : context.getBeans(type)) {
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
}
