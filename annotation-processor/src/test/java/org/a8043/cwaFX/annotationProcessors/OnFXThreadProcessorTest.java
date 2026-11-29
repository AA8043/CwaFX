package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.Test;

class OnFXThreadProcessorTest extends ProcessorTestSupport {
    @Test
    void acceptsEverySupportedCallback() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.*;
            import org.a8043.cwaFX.userEvent.Event;
            class TestCase {
                @OnFXThread @Initialize private void initialize() {}
                @OnFXThread @PreDestroy void close() {}
                @OnFXThread @OnEvent(Event.class) void event(Event event) {}
                @OnFXThread @OnKeyPressed("save") void save() {}
            }
            """).assertSuccess();
    }

    @Test
    void acceptsOrdinaryMethodsInvokedThroughPublicUtil() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.OnFXThread;
            import org.a8043.cwaFX.Util;
            class TestCase {
                @OnFXThread private String execute(String value) { return value; }
                void dispatch() throws Exception {
                    Util.invokeMethod(TestCase.class.getDeclaredMethod("execute", String.class), this, "argument");
                }
            }
            """).assertSuccess();
    }

    @Test
    void warnsAboutSettingsHooksWhichAreNotDispatchedThroughUtil() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.OnFXThread;
            import org.a8043.cwaFX.annotations.settings.Deserializer;
            import cn.hutool.json.JSONObject;
            class TestCase {
                @OnFXThread @Deserializer void load(JSONObject json) {}
            }
            """, new OnFXThreadProcessor()).assertWarning("@OnFXThread does not switch threads when invoked by SettingsHandler");
    }

    @Test
    void letsCallbackProcessorsValidateTheSignature() throws Exception {
        compile("""
            import org.a8043.cwaFX.annotations.bean.*;
            class TestCase {
                @OnFXThread @Initialize void initialize(String argument) {}
            }
            """).assertError("@Initialize method must accept no parameters");
    }
}
