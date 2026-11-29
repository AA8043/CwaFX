package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class FxmlViewProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsDefaultNameAndFxmlPathWithoutRequiringBean() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.view.FxmlView;
            @FxmlView class TestCase {}
            """).assertSuccess();
    }

    @Test
    void acceptsParameterizedControllersAndRuntimeResources() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.view.FxmlView;
            import org.a8043.cwaFX.annotations.bean.Bean;
            @Bean(single = false) @FxmlView(value = "session-view", fxml = "runtime/views/Session.fxml")
            public class TestCase {
                public TestCase(String session) {}
            }
            """).assertSuccess();
    }

    @Test
    void acceptsManuallyRegisteredSingletonControllersWithArguments() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.view.FxmlView;
            import org.a8043.cwaFX.annotations.bean.Bean;
            @Bean @FxmlView(fxml = "runtime/views/Session.fxml")
            public class TestCase {
                public TestCase(String session) {}
            }
            """).assertSuccess();
    }

    @Test
    void rejectsExplicitWhitespaceNames() throws Exception {
        for (String name : new String[] {" ", "\\t", "\\n", "\u2003"}) {
            compile("""
                import org.a8043.cwaFX.annotations.view.FxmlView;
                @FxmlView("%s") class TestCase {}
                """.formatted(name), new FxmlViewProcessor())
                .assertError("@FxmlView explicit view name must not be blank");
        }
    }

    @Test
    void discoversProcessorThroughServiceLoader() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.view.FxmlView;
            @FxmlView("   ") class TestCase {}
            """).assertError("@FxmlView explicit view name must not be blank");
    }
}
