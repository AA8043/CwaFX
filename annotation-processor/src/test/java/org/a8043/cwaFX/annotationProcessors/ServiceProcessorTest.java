package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class ServiceProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsMultipleDirectInterfacesWithoutRequiringBean() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Service;
            interface First {}
            interface Second {}
            @Service class TestCase implements First, Second {}
            @Service record RecordService() implements First {}
            @Service enum EnumService implements First { INSTANCE }
            """, new ServiceProcessor()).assertSuccess();
    }

    @Test
    void rejectsMissingInterfacesThroughServiceDiscovery() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Service;
            @Service class TestCase {}
            """).assertError("@Service class must directly implement at least one interface");
    }

    @Test
    void rejectsInterfacesOnlyImplementedBySuperclass() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Service;
            interface Contract {}
            class Base implements Contract {}
            @Service class TestCase extends Base {}
            """, new ServiceProcessor()).assertError("@Service class must directly implement at least one interface");
    }

    @Test
    void rejectsNonConcreteTypes() throws Exception {
        for (String declaration : new String[] {
            "interface TestCase extends Runnable {}",
            "abstract class TestCase implements Runnable {}",
            "@interface TestCase {}"
        }) {
            compile("""
                import org.a8043.cwaFX.annotations.bean.Service;
                @Service %s
                """.formatted(declaration), new ServiceProcessor()).assertError("@Service must annotate a concrete class");
        }
    }
}
