package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
    void acceptsStartupProgressOnSingletons() throws Exception {
        compile("""
            import org.a8043.cwaFX.startup.StartupProgress;
            import org.a8043.cwaFX.annotations.bean.*;
            @Bean class TestCase {
                @Initialize @OnFXThread private void initialize(StartupProgress progress) {}
            }
            """, new InitializeProcessor(), new OnFXThreadProcessor()).assertSuccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "@Bean(single = false) class TestCase { @Initialize void initialize(StartupProgress progress) {} }",
        "class TestCase { @Initialize void initialize(StartupProgress progress) {} }",
        "@Bean class TestCase { @Initialize void initialize(StartupProgress... progress) {} }",
        "@Bean class TestCase { @Initialize void initialize(StartupProgress first, StartupProgress second) {} }"
    })
    void rejectsUnsupportedStartupProgressSignatures(String declaration) throws Exception {
        compile("""
                    import org.a8043.cwaFX.startup.StartupProgress;
                    import org.a8043.cwaFX.annotations.bean.*;
                    """ + declaration, new InitializeProcessor()).assertError("a single StartupProgress parameter on a singleton @Bean");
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
