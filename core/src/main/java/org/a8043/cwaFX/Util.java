package org.a8043.cwaFX;

import javafx.application.Platform;
import org.a8043.cwaFX.annotations.bean.OnFXThread;

import java.lang.annotation.Annotation;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reflection helpers used by framework lifecycle and event callbacks.
 */
public class Util {
    /**
     * Finds directly declared methods carrying the specified annotation.
     *
     * @param clazz the class to inspect
     * @param annotation the annotation class
     * @return the matching methods; inherited methods are excluded
     */
    public static List<Method> getMethods(Class<?> clazz, Class<? extends Annotation> annotation) {
        return Stream.of(clazz.getDeclaredMethods())
            .filter(method -> method.isAnnotationPresent(annotation))
            .collect(Collectors.toList());
    }

    /**
     * Invokes a method with reflective access enabled. {@link OnFXThread} methods run
     * synchronously on the FX thread; the caller waits and retains its framework lifecycle context.
     * Runtime exceptions and errors from the method propagate unchanged; checked exceptions are wrapped.
     *
     * @param method the method to invoke
     * @param object the target instance, or {@code null} for a static method
     * @param args the invocation arguments
     * @throws IllegalStateException if reflective invocation fails or the method throws a checked exception
     * @throws RuntimeException if the callback fails or synchronous FX dispatch fails
     */
    public static void invokeMethod(Method method, Object object, Object... args) {
        method.setAccessible(true);
        Runnable invocation = () -> invoke(method, object, args);
        if (method.isAnnotationPresent(OnFXThread.class)
            && !Platform.isFxApplicationThread()) {
            CwaPlatform.runOnFxThread(() -> {
                invocation.run();
                return null;
            });
        } else {
            invocation.run();
        }
    }

    private static void invoke(Method method, Object object, Object[] args) {
        AppContext.checkCancellation();
        try {
            method.invoke(object, args);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            if (cause instanceof RuntimeException runtimeException) throw runtimeException;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("Error invoking method " + method, cause);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Error invoking method " + method, exception);
        }
    }
}
