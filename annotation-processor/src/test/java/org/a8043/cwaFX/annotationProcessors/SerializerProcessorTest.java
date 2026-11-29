package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class SerializerProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsPrivateSerializersAndIndependentNestedClasses() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Serializer;
            class TestCase {
                @Serializer private JSONObject save() { return new JSONObject(); }
                static class Other {
                    @Serializer JSONObject save() { return null; }
                }
            }
            """, new SerializerProcessor()).assertSuccess();
    }

    @Test
    void acceptsReturnTypeWhoseErasureIsJSONObject() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Serializer;
            class TestCase {
                @Serializer <T extends JSONObject> T save() { return null; }
            }
            """, new SerializerProcessor()).assertSuccess();
    }

    @Test
    void rejectsParameters() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Serializer;
            class TestCase {
                @Serializer JSONObject save(int version) { return null; }
            }
            """, new SerializerProcessor()).assertError("@Serializer method must accept no parameters");
    }

    @Test
    void rejectsIncorrectReturnTypesIncludingSubclasses() throws Exception {
        for (String type : new String[] {"Object", "String", "CustomJson", "void"}) {
            compile("""
                import cn.hutool.json.JSONObject;
                import org.a8043.cwaFX.annotations.settings.Serializer;
                class CustomJson extends JSONObject {}
                abstract class TestCase {
                    @Serializer abstract %s save();
                }
                """.formatted(type), new SerializerProcessor()).assertError("@Serializer method must return JSONObject");
        }
    }

    @Test
    void rejectsDuplicateSerializersThroughServiceDiscovery() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Serializer;
            class TestCase {
                @Serializer JSONObject save() { return null; }
                @Serializer JSONObject backup() { return null; }
            }
            """).assertError("Only one @Serializer method is allowed per class");
    }

    @Test
    void doesNotCountInheritedSerializers() throws Exception {
        compile("""
            import cn.hutool.json.JSONObject;
            import org.a8043.cwaFX.annotations.settings.Serializer;
            class Base {
                @Serializer JSONObject save() { return null; }
            }
            class TestCase extends Base {
                @Serializer JSONObject backup() { return null; }
            }
            """, new SerializerProcessor()).assertSuccess();
    }
}
