package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class InitializeProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsParameterlessMethodsRegardlessOfVisibilityOrReturnType() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Initialize;
            class TestCase {
                @Initialize private void initialize() {}
                @Initialize int another() { return 1; }
            }
            """, new InitializeProcessor()).assertSuccess();
    }

    @Test
    void rejectsParameters() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Initialize;
            class TestCase {
                @Initialize void initialize(String dependency) {}
            }
            """, new InitializeProcessor()).assertError("@Initialize method must accept no parameters");
    }

    @Test
    void discoversProcessorThroughServiceLoader() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.Initialize;
            class TestCase {
                @Initialize void initialize(String... dependencies) {}
            }
            """).assertError("@Initialize method must accept no parameters");
    }
}
