package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class OnKeyPressedProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsParameterlessCallbacksIncludingRepeatedKeyNames() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.OnKeyPressed;
            class TestCase {
                @OnKeyPressed("save") private void save() {}
                @OnKeyPressed("save") int alsoSave() { return 1; }
            }
            """, new OnKeyPressedProcessor()).assertSuccess();
    }

    @Test
    void rejectsParameters() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.OnKeyPressed;
            class TestCase {
                @OnKeyPressed("save") void save(Object event) {}
            }
            """, new OnKeyPressedProcessor()).assertError("@OnKeyPressed method must accept no parameters");
    }

    @Test
    void discoversProcessorAndRejectsVarargs() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.OnKeyPressed;
            class TestCase {
                @OnKeyPressed("save") void save(String... arguments) {}
            }
            """).assertError("@OnKeyPressed method must accept no parameters");
    }
}
