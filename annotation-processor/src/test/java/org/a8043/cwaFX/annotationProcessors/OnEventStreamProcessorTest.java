package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OnEventStreamProcessorTest extends ProcessorTestSupport {
    private static final String BEAN_SOURCE = """
        import org.a8043.cwaFX.annotations.bean.*;
        import org.a8043.cwaFX.userEvent.*;
        
        @Bean class TestCase {
            static class Parent extends Event {}
            static class Child extends Parent {}
            static class Other extends Event {}
            %s
        }
        """;

    @Test
    void acceptsExactAndParentEventTypesThroughServiceDiscovery() throws Exception {
        compile(BEAN_SOURCE.formatted("""
            @OnEventStream(Child.class) private EventStream<Child> exact;
            @OnEventStream(Child.class) private EventStream<Parent> parent;
            @OnEventStream(Child.class) private EventStream<Event> base;
            """)).assertSuccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {"EventStream<Other>", "EventStream<Object>", "EventStream", "EventStream<? super Child>", "Child"})
    void rejectsIncompatibleFieldTypes(String type) throws Exception {
        compile(BEAN_SOURCE.formatted("@OnEventStream(Child.class) " + type + " events;"))
            .assertError("must be EventStream parameterized with the specified event class or an event superclass");
    }

    @Test
    void rejectsInvalidFieldModifiersAndInjectionConflict() throws Exception {
        Compilation compilation = compile(BEAN_SOURCE.formatted("""
            @OnEventStream(Child.class) static EventStream<Child> shared;
            @OnEventStream(Child.class) final EventStream<Child> fixed = null;
            @OnEventStream(Child.class) @Autowired EventStream<Child> conflicting;
            """));
        compilation.assertError("must be non-static and non-final");
        compilation.assertError("cannot also use @Autowired");
    }

    @Test
    void rejectsFieldsOutsideOfBeans() throws Exception {
        String source = BEAN_SOURCE.formatted("@OnEventStream(Child.class) EventStream<Child> events;");
        compile(source.replace("@Bean class", "class")).assertError("must be declared in a @Bean class");
    }
}
