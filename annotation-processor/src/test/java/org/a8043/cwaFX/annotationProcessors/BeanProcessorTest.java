package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class BeanProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsImplicitAndExplicitPublicNoArgConstructors() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Bean;
            @Bean public class TestCase {
                @Bean public static class Nested {
                    public Nested() {}
                    public Nested(String argument) {}
                }
                @Bean public record EmptyRecord() {}
            }
            """).assertSuccess();
    }

    @Test
    void allowsNamedBeansWithArgumentsAndManuallyRegisteredInstances() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Bean;
            @Bean(single = false) class TestCase {
                public TestCase(String argument) {}
                @Bean(single = false) public class Inner {
                    public Inner(String argument) {}
                }
                @Bean(single = false) record Value(String name) {}
            }
            """, new BeanProcessor()).assertSuccess();
    }

    @Test
    void rejectsNonConcreteTypes() throws Exception {
        for (String declaration : new String[] {
            "interface TestCase {}", "abstract class TestCase {}",
            "@interface TestCase {}"
        }) {
            compile("""
                import org.a8043.cwaFX.annotations.bean.Bean;
                @Bean(single = false) %s
                """.formatted(declaration), new BeanProcessor()).assertError("@Bean must annotate a concrete class");
        }
    }

    @Test
    void acceptsParameterizedConstructorsForSingletonsAndNamedBeans() throws Exception {
        for (String single : new String[] {"true", "false"}) {
            compile("""
                import org.a8043.cwaFX.AppContext;
                import org.a8043.cwaFX.annotations.bean.Bean;
                @Bean(single = %s) public class TestCase {
                    public TestCase(String argument) {}
                    public TestCase(int argument, Object dependency) {}
                    static TestCase create(AppContext context) {
                        return context.getBean(TestCase.class, "test", "argument");
                    }
                }
                """.formatted(single)).assertSuccess();
        }
    }

    @Test
    void doesNotRestrictConstructorsOfManuallyRegisteredSingletons() throws Exception {
        for (String constructor : new String[] {
            "private TestCase() {}", "TestCase() {}", "protected TestCase() {}",
            "public TestCase(String argument) {}", "public TestCase(String... arguments) {}"
        }) {
            compile("""
                import org.a8043.cwaFX.annotations.bean.Bean;
                @Bean public class TestCase { %s }
                """.formatted(constructor), new BeanProcessor()).assertSuccess();
        }
    }

    @Test
    void acceptsNonPublicManuallyRegisteredSingletonClass() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Bean;
            @Bean class TestCase { public TestCase() {} }
            """, new BeanProcessor()).assertSuccess();
    }

    @Test
    void acceptsNonStaticNestedSingletonWithSuppliedOuterInstance() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Bean;
            public class TestCase {
                @Bean public class Inner { public Inner() {} }
            }
            """, new BeanProcessor()).assertSuccess();
    }

    @Test
    void acceptsManuallyRegisteredEnumSingletons() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Bean;
            @Bean enum TestCase { INSTANCE }
            """, new BeanProcessor()).assertSuccess();
    }
}
