package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class AutowiredProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsPrivateReferencesGenericsArraysAndManualDependencies() throws Exception {
        compile("""
            import java.util.List;
            import org.a8043.cwaFX.annotations.bean.Autowired;
            class TestCase<T> {
                @Autowired private Object manuallyRegistered;
                @Autowired(name = "GreetingServices") List<?> services;
                @Autowired T dependency;
                @Autowired int[] numbers;
                @Autowired String[] names;
            }
            """, new AutowiredProcessor()).assertSuccess();
    }

    @Test
    void acceptsStaticMutableFields() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Autowired;
            class TestCase {
                @Autowired static Object dependency;
            }
            """, new AutowiredProcessor()).assertSuccess();
    }

    @Test
    void acceptsOrdinaryFinalInstanceFieldsThroughServiceDiscovery() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Autowired;
            class TestCase {
                @Autowired final Object dependency = null;
            }
            """).assertSuccess();
    }

    @Test
    void acceptsPrimitiveFieldsForManuallyRegisteredDependencies() throws Exception {
        for (String type : new String[] {"boolean", "byte", "short", "int", "long", "char", "float", "double"}) {
            compile("""
                import org.a8043.cwaFX.annotations.bean.Autowired;
                class TestCase {
                    @Autowired %s dependency;
                }
                """.formatted(type), new AutowiredProcessor()).assertSuccess();
        }
    }

    @Test
    void rejectsStaticFinalFields() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Autowired;
            class TestCase {
                @Autowired static final Object dependency = new Object();
            }
            """).assertError("@Autowired cannot inject static final fields or record components");
    }

    @Test
    void rejectsRecordComponents() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Autowired;
            record TestCase(@Autowired Object dependency) {}
            """, new AutowiredProcessor()).assertError("@Autowired cannot inject static final fields or record components");
    }
}
