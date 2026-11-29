package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class DeserializerProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsPrivateMethodsAndIndependentNestedClasses() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Deserializer;
            class TestCase {
                @Deserializer private void load(JSONObject json) {}
                static class Other {
                    @Deserializer <T extends JSONObject> void load(T json) {}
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
    void rejectsNonVoidReturnType() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Deserializer;
            class TestCase {
                @Deserializer Void load(JSONObject json) { return null; }
            }
            """, new DeserializerProcessor()).assertError("@Deserializer method must return void");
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
    void DoesNotCountInheritedDeserializers() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Deserializer;
            class Base {
                @Deserializer void load(JSONObject json) {}
            }
            class TestCase extends Base {
                @Deserializer void restore(JSONObject json) {}
            }
            """, new DeserializerProcessor()).assertSuccess();
    }
}
