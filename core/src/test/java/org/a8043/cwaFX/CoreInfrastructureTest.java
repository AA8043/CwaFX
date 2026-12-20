package org.a8043.cwaFX;

import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Initialize;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.container.Classes;
import org.a8043.cwaFX.container.FieldAccessor;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.a8043.cwaFX.userEvent.Event;
import org.a8043.cwaFX.userEvent.EventPublisher;
import org.a8043.cwaFX.userEvent.UserEventWrapper;
import org.junit.jupiter.api.Test;

import java.io.Serializable;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class CoreInfrastructureTest {
    @Test
    void beanKeyNormalizesNamesAndUsesBothFieldsForEquality() {
        BeanKey normalized = new BeanKey(String.class, "primary_service");

        assertEquals("primaryService", normalized.getName());
        assertEquals(new BeanKey(String.class, "primaryService"), normalized);
    }

    @Test
    void contextCreatesAndCachesSingletonBeansThenPublishesTheirCreation() {
        CwaFX cwaFX = new CwaFX(CoreInfrastructureTest.class, new String[0]);
        AppContext context = cwaFX.getContext();
        AtomicReference<NewBeanEvent> event = new AtomicReference<>();
        cwaFX.addOnEvent(received -> {
            if (received instanceof NewBeanEvent newBean) {
                event.set(newBean);
            }
        });

        PublicBean first = context.getBean(PublicBean.class, "");
        PublicBean second = context.getBean(PublicBean.class, "");

        assertNotNull(first);
        assertSame(first, second);
        assertSame(first, context.getBean(PublicBean.class, ""));
        assertNotNull(event.get());
        assertSame(first, event.get().getObject());
        assertEquals(new BeanKey(PublicBean.class, PublicBean.class.getSimpleName()), event.get().getKey());
    }

    @Test
    void contextReportsWhenItCannotConstructABean() {
        AppContext context = new CwaFX(CoreInfrastructureTest.class, new String[0]).getContext();

        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> context.getBean(PrivateConstructorBean.class, ""));
        assertTrue(failure.getMessage().contains(PrivateConstructorBean.class.getName()));
    }

    @Test
    void parameterizedSingletonCanBeCreatedBeforeAutomaticInitialization() {
        CwaFX cwaFX = new CwaFX(CoreInfrastructureTest.class, new String[0]);
        AppContext context = cwaFX.getContext();
        context.getClasses().register(ParameterizedSingleton.class,
            Arrays.stream(ParameterizedSingleton.class.getAnnotations()).toList());

        ParameterizedSingleton bean = context.getBean(ParameterizedSingleton.class, "", "configured");
        cwaFX.notifyEvent(new InitEvent(0));

        assertEquals("configured", bean.value);
        assertSame(bean, context.getBean(ParameterizedSingleton.class, ""));
    }

    @Test
    void resolvesPrimitiveConstructorParametersAndPreservesConstructorCause() {
        AppContext context = new CwaFX(CoreInfrastructureTest.class, new String[0]).getContext();

        PrimitiveBean primitive = context.getBean(PrimitiveBean.class, "", 42);
        assertEquals(42, primitive.value);
        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> context.getBean(ThrowingBean.class, ""));
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
    }

    @Test
    void rejectsAmbiguousOverloadsAndAllowsNullForReferenceParameters() {
        AppContext context = new CwaFX(CoreInfrastructureTest.class, new String[0]).getContext();

        assertThrows(IllegalStateException.class,
            () -> context.getBean(AmbiguousBean.class, "", 1));
        assertNull(context.getBean(NullableBean.class, "", (Object) null).value);
    }

    @Test
    void classesFindsRegisteredAnnotationsAndDeclaredMembers() {
        Classes classes = new Classes();
        classes.register(AnnotatedComponent.class,
            Arrays.stream(AnnotatedComponent.class.getAnnotations()).toList());

        assertNotNull(classes.getAnnotation(AnnotatedComponent.class, Bean.class));
        assertNull(classes.getAnnotation(PublicBean.class, Bean.class));
        assertEquals(1, classes.getFields(AnnotatedComponent.class, Autowired.class).size());
        assertEquals(1, classes.getMethods(AnnotatedComponent.class, Initialize.class).size());
    }

    @Test
    void fieldAccessorSupportsPrimitiveStaticAndOrdinaryFinalFields() throws Exception {
        InjectionFields fields = new InjectionFields();
        Object dependency = new Object();

        new FieldAccessor(InjectionFields.class.getDeclaredField("number"), fields).set(42);
        new FieldAccessor(InjectionFields.class.getDeclaredField("shared"), fields).set(dependency);
        new FieldAccessor(InjectionFields.class.getDeclaredField("fixed"), fields).set(dependency);

        assertEquals(42, fields.number);
        assertSame(dependency, InjectionFields.shared);
        assertSame(dependency, fields.fixed);
    }

    @Test
    void fieldAccessorCannotModifyStaticFinalFieldsOrRecordComponents() {
        assertThrows(IllegalAccessException.class, () ->
            new FieldAccessor(InjectionFields.class.getDeclaredField("CONSTANT"), new InjectionFields()).set(new Object()));
        assertThrows(IllegalAccessException.class, () ->
            new FieldAccessor(ImmutableDependency.class.getDeclaredField("value"), new ImmutableDependency(null))
                .set(new Object()));
    }

    @Test
    void eventPublisherWrapsApplicationEventsBeforeNotification() {
        CwaFX cwaFX = new CwaFX(CoreInfrastructureTest.class, new String[0]);
        AtomicReference<UserEventWrapper> received = new AtomicReference<>();
        cwaFX.addOnEvent(event -> {
            if (event instanceof UserEventWrapper wrapper) {
                received.set(wrapper);
            }
        });
        SampleUserEvent original = new SampleUserEvent();

        new EventPublisher(cwaFX).publish(original);

        assertNotNull(received.get());
        assertSame(original, received.get().getEvent());
    }

    public static class PublicBean {
    }

    static class InjectionFields {
        static final Object CONSTANT = new Object();
        static Object shared;
        final Object fixed = null;
        int number;
    }

    record ImmutableDependency(Object value) {}

    @Bean
    public static class ParameterizedSingleton {
        private final String value;

        public ParameterizedSingleton(String value) {
            this.value = value;
        }
    }

    public static class PrivateConstructorBean {
        private PrivateConstructorBean() {
        }
    }

    public static class PrimitiveBean {
        private final int value;
        public PrimitiveBean(int value) { this.value = value; }
    }

    public static class ThrowingBean {
        public ThrowingBean() { throw new IllegalArgumentException("constructor failure"); }
    }

    public static class AmbiguousBean {
        public AmbiguousBean(Number number) { }

        public AmbiguousBean(Serializable serializable) {
        }
    }

    public static class NullableBean {
        private final String value;
        public NullableBean(String value) { this.value = value; }
    }

    @Bean
    static class AnnotatedComponent {
        @Autowired
        private PublicBean dependency;

        @Initialize
        private void initialize() {
        }
    }

    static class SampleUserEvent extends Event {
    }
}
