package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class PreDestroyProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsMultipleParameterlessCallbacks() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.PreDestroy;
            class TestCase {
                @PreDestroy private void close() {}
                @PreDestroy boolean save() { return true; }
            }
            """, new PreDestroyProcessor()).assertSuccess();
    }

    @Test
    void rejectsParameters() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.PreDestroy;
            class TestCase {
                @PreDestroy void close(boolean force) {}
            }
            """, new PreDestroyProcessor()).assertError("@PreDestroy method must accept no parameters");
    }

    @Test
    void discoversProcessorAndRejectsVarargs() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.PreDestroy;
            class TestCase {
                @PreDestroy void close(Object... values) {}
            }
            """).assertError("@PreDestroy method must accept no parameters");
    }
}
