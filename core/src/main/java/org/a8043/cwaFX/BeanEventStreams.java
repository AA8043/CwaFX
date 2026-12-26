package org.a8043.cwaFX;

import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.bean.OnEventStream;
import org.a8043.cwaFX.container.FieldAccessor;
import org.a8043.cwaFX.internal.stream.EventSource;
import org.a8043.cwaFX.userEvent.Event;
import org.a8043.cwaFX.userEvent.EventStream;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.util.*;

/**
 * Owns injected sources under the context lifecycle monitor.
 */
final class BeanEventStreams {
    private final Map<Object, List<EventSource<?>>> byBean = new IdentityHashMap<>();
    private final List<Runnable> cleanup = new ArrayList<>();
    private boolean closed;

    private record Binding(FieldAccessor accessor, EventSource<?> source) {
    }

    void inject(Object bean, List<Field> fields, AppContext context) {
        if (fields.isEmpty() || byBean.containsKey(bean)) return;
        if (closed) throw new IllegalStateException("Bean event streams are closed.");
        List<Binding> bindings = fields.stream().map(field -> binding(bean, field, context)).toList();
        try {
            for (Binding binding : bindings) binding.accessor().set(binding.source().stream());
        } catch (RuntimeException | Error failure) {
            bindings.forEach(binding -> binding.source().closeInto(cleanup));
            throw failure;
        }
        byBean.put(bean, bindings.stream().map(Binding::source).toList());
    }

    private static Binding binding(Object bean, Field field, AppContext context) {
        Class<? extends Event> eventType = field.getAnnotation(OnEventStream.class).value();
        int modifiers = field.getModifiers();
        if (Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers) || field.isAnnotationPresent(Autowired.class)
            || field.getType() != EventStream.class || !(field.getGenericType() instanceof ParameterizedType stream)
            || !(stream.getActualTypeArguments()[0] instanceof Class<?> elementType)
            || !Event.class.isAssignableFrom(elementType) || !elementType.isAssignableFrom(eventType)) {
            throw new IllegalStateException("Invalid @OnEventStream field " + field
                                            + ": expected a non-static, non-final EventStream with event type " + eventType.getTypeName()
                                            + " or an event superclass, without @Autowired");
        }
        return new Binding(new FieldAccessor(field, bean), new EventSource<>(eventType, context));
    }

    boolean isEmpty() {
        return byBean.isEmpty();
    }

    List<Runnable> deliveries(Event event, Set<Object> visibleBeans) {
        List<Runnable> deliveries = new ArrayList<>();
        byBean.forEach((bean, sources) -> {
            if (visibleBeans.contains(bean)) {
                sources.forEach(source -> source.collectDeliveries(event, deliveries));
            }
        });
        return deliveries;
    }

    void retainBeans(Set<Object> retainedBeans) {
        byBean.entrySet().removeIf(entry -> {
            if (retainedBeans.contains(entry.getKey())) return false;
            closeSources(entry.getValue());
            return true;
        });
    }

    void discard(Object bean) {
        List<EventSource<?>> sources = byBean.remove(bean);
        if (sources != null) closeSources(sources);
    }

    void close() {
        closed = true;
        byBean.values().forEach(this::closeSources);
        byBean.clear();
    }

    private void closeSources(List<EventSource<?>> sources) {
        sources.forEach(source -> source.closeInto(cleanup));
    }

    List<Runnable> takeCleanup() {
        List<Runnable> actions = List.copyOf(cleanup);
        cleanup.clear();
        return actions;
    }
}
