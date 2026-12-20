package org.a8043.cwaFX;

import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.container.FieldAccessor;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class BeanRemovalTest {
    @Test
    void rejectsIncompatibleRegistrationsBeforeDispatchOrReplacement() {
        CwaFX app = new CwaFX(BeanRemovalTest.class, new String[0]);
        AppContext context = app.getContext();
        AtomicInteger events = new AtomicInteger();
        app.addOnEvent(event -> {
            if (event instanceof NewBeanEvent) events.incrementAndGet();
        });
        BeanKey parent = new BeanKey(Number.class, "value");
        BeanKey service = new BeanKey(CharSequence.class, "text");
        BeanKey primitive = new BeanKey(int.class, "primitive");
        Integer value = 12;
        context.addBean(parent, value);
        context.addBean(service, "service");
        context.addBean(primitive, value);

        assertThrows(IllegalArgumentException.class, () -> context.addBean(parent, "wrong"));
        assertThrows(IllegalArgumentException.class, () -> context.addBean(primitive, 12L));
        assertThrows(IllegalArgumentException.class, () -> context.addBean(new BeanKey(void.class, "void"), value));
        assertSame(value, context.findBeanExact(Number.class, "value"));
        assertEquals("service", context.findBean(CharSequence.class, ""));
        assertSame(value, context.getBean(int.class, "primitive"));
        assertEquals(3, events.get());
    }

    @Test
    void removalUsesIdentityAndKeepsLifecycleRecordsUntilLastAliasIsRemoved() throws Exception {
        AppContext context = new CwaFX(BeanRemovalTest.class, new String[0]).getContext();
        EqualBean bean = new EqualBean();
        BeanKey first = new BeanKey(EqualBean.class, "first");
        BeanKey second = new BeanKey(EqualBean.class, "second");
        context.addBean(first, bean);
        context.addBean(second, bean);
        context.markBeanInitialized(bean);
        FieldAccessor field = new FieldAccessor(EqualBean.class.getDeclaredField("dependency"), bean);
        context.recordInjectionFailure(field, "missing", true, false);

        assertFalse(context.removeBean(first, new EqualBean()));
        assertSame(bean, context.findBeanExact(EqualBean.class, "first"));
        assertTrue(context.removeBean(first, bean));
        assertTrue(context.getInitializedBeans().contains(bean));
        assertTrue(context.getInjectionFailures().containsKey(field));
        assertTrue(context.removeBean(second, bean));
        assertFalse(context.removeBean(second, bean));
        assertTrue(context.getBeans().isEmpty());
        assertTrue(context.getInitializedBeans().isEmpty());
        assertTrue(context.getInjectionFailures().isEmpty());
    }

    @Test
    void removalInsideNewBeanCallbackDoesNotRestoreRemovedRegistration() {
        CwaFX app = new CwaFX(BeanRemovalTest.class, new String[0]);
        AppContext context = app.getContext();
        BeanKey key = new BeanKey(EqualBean.class, "bean");
        context.addBean(key, new EqualBean());
        app.addOnEvent(event -> {
            if (event instanceof NewBeanEvent added) {
                context.removeBean(key, added.getObject());
                throw new IllegalStateException("callback failed after removal");
            }
        });
        assertThrows(IllegalStateException.class, () -> context.addBean(key, new EqualBean()));
        assertNull(context.findBeanExact(EqualBean.class, "bean"));
    }

    private static class EqualBean {
        Object dependency;
        @Override public boolean equals(Object other) { return other instanceof EqualBean; }
        @Override public int hashCode() { return 0; }
    }
}
