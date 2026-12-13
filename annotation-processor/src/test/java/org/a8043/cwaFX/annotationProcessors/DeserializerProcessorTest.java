package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class DeserializerProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsPrivateMethodsAndIndependentNestedClasses() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Deserializer;
            import org.a8043.cwaFX.annotations.settings.SettingsUpdate;
            class TestCase {
                @Deserializer private static SettingsUpdate<TestCase> load(JSONObject json) { return bean -> {}; }
                static class Other {
                    @Deserializer static SettingsUpdate<Other> load(JSONObject json) { return bean -> {}; }
                }
            }
            """, new DeserializerProcessor()).assertSuccess();
    }

    @Test
    void rejectsIncorrectParameterCounts() throws Exception {
        for (String parameters : new String[] {"", "JSONObject json, int version"}) {
            compile("""
                import cn.hutool.json.JSONObject;
                import org.a8043.cwaFX.annotations.settings.Deserializer;
                class TestCase {
                    @Deserializer void load(%s) {}
                }
                """.formatted(parameters), new DeserializerProcessor())
                .assertError("@Deserializer method must accept a single JSONObject parameter");
        }
    }

    @Test
    void rejectsIncorrectParameterTypesIncludingVarargsAndSubclasses() throws Exception {
        for (String type : new String[] {"Object", "String", "CustomJson", "JSONObject..."}) {
            compile("""
                import cn.hutool.json.JSONObject;
                import org.a8043.cwaFX.annotations.settings.Deserializer;
                class CustomJson extends JSONObject {}
                class TestCase {
                    @Deserializer void load(%s json) {}
                }
                """.formatted(type), new DeserializerProcessor())
                .assertError("@Deserializer method must accept a single JSONObject parameter");
        }
    }

    @Test
    void rejectsLegacyInstanceDeserializer() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Deserializer;
            class TestCase {
                @Deserializer void load(JSONObject json) {}
            }
            """, new DeserializerProcessor()).assertError("@Deserializer method must be static");
    }

    @Test
    void rejectsWrongUpdateType() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Deserializer;
            import org.a8043.cwaFX.annotations.settings.SettingsUpdate;
            class TestCase {
                @Deserializer static SettingsUpdate<String> load(JSONObject json) { return null; }
            }
            """, new DeserializerProcessor()).assertError("@Deserializer method must return SettingsUpdate");
    }

    @Test
    void rejectsDuplicateDeserializersThroughServiceDiscovery() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Deserializer;
            class TestCase {
                @Deserializer void load(JSONObject json) {}
                @Deserializer void restore(JSONObject json) {}
            }
            """).assertError("Only one @Deserializer method is allowed per class");
    }

    @Test
    void doesNotCountInheritedDeserializers() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Deserializer;
            import org.a8043.cwaFX.annotations.settings.SettingsUpdate;
            class Base {
                @Deserializer static SettingsUpdate<Base> load(JSONObject json) { return bean -> {}; }
            }
            class TestCase extends Base {
                @Deserializer static SettingsUpdate<TestCase> restore(JSONObject json) { return bean -> {}; }
            }
            """, new DeserializerProcessor()).assertSuccess();
    }
}
