package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class SettingsProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsSingletonBeanAndFilesWhichDoNotYetExist() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.Settings;
            import org.a8043.cwaFX.annotations.bean.Bean;
            @Bean @Settings("config/not-created-yet.json")
            public class TestCase {}
            """).assertSuccess();
    }

    @Test
    void acceptsManuallyRegisteredSettingsWithoutBeanAnnotation() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.Settings;
            @Settings("settings.json")
            class TestCase { TestCase(String value) {} }
            """, new SettingsProcessor()).assertSuccess();
    }

    @Test
    void rejectsNonSingletonBeansThroughServiceDiscovery() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.Settings;
            import org.a8043.cwaFX.annotations.bean.Bean;
            @Bean(single = false) @Settings("settings.json")
            public class TestCase {}
            """).assertError("@Settings class must not use @Bean(single = false)");
    }

    @Test
    void rejectsBlankPaths() throws Exception {
        for (String path : new String[] {"", " ", "\\t"}) {
            compile("""
                import org.a8043.cwaFX.annotations.Settings;
                @Settings("%s") class TestCase {}
                """.formatted(path), new SettingsProcessor()).assertError("@Settings file path must not be blank");
        }
    }

    @Test
    void rejectsPathsOutsideTheSettingsDirectory() throws Exception {
        for (String path : new String[] {"../settings.json", "nested/../settings.json",
            "/settings.json", "C:/settings.json", "C:settings.json", "\\\\server\\share\\settings.json"}) {
            compile("""
                import org.a8043.cwaFX.annotations.Settings;
                @Settings("%s") class TestCase {}
                """.formatted(path.replace("\\", "\\\\")), new SettingsProcessor())
                .assertError("must name a file relative to settingsBaseDir");
        }
    }

    @Test
    void rejectsNonConcreteTypes() throws Exception {
        for (String declaration : new String[] {
            "interface TestCase {}", "abstract class TestCase {}",
            "@interface TestCase {}", "enum TestCase { INSTANCE }"
        }) {
            compile("""
                import org.a8043.cwaFX.annotations.Settings;
                @Settings("settings.json") %s
                """.formatted(declaration), new SettingsProcessor()).assertError("@Settings must annotate a concrete class");
        }
    }
}
