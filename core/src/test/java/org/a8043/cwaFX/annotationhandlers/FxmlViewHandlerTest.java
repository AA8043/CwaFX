package org.a8043.cwaFX.annotationhandlers;

import javafx.application.Platform;
import javafx.scene.Node;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.annotations.bean.Initialize;
import org.a8043.cwaFX.annotations.bean.PreDestroy;
import org.a8043.cwaFX.annotations.view.FxmlView;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class FxmlViewHandlerTest {
    @BeforeAll
    static void startToolkit() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
            assertTrue(started.await(10, TimeUnit.SECONDS));
        } catch (IllegalStateException ignored) {
        }
    }

    @Test
    void loadsFxmlWithoutWaitingForTheFxThreadToRunLater() throws Exception {
        CwaFX cwaFX = new CwaFX(TestView.class, new String[0]);
        AppContext context = cwaFX.getContext();
        TestView controller = new TestView();
        FxmlViewHandler handler = new FxmlViewHandler();
        FutureTask<Void> task = new FutureTask<>(() -> {
            handler.onEvent(TestView.class, TestView.class.getAnnotation(FxmlView.class),
                new NewBeanEvent(new BeanKey(TestView.class, "TestView"), controller), context);
            return null;
        });

        Platform.runLater(task);

        task.get(5, TimeUnit.SECONDS);
        assertNotNull(context.getBean(Node.class, "TestViewNode"));
    }

    @Test
    void usesTheNamedPrototypeBeanToNameItsViewNode() {
        CwaFX cwaFX = new CwaFX(TestView.class, new String[0]);
        AppContext context = cwaFX.getContext();
        FxmlViewHandler handler = new FxmlViewHandler();
        BeanKey key = new BeanKey(TestView.class, "session-42");

        handler.onEvent(TestView.class, TestView.class.getAnnotation(FxmlView.class),
            new NewBeanEvent(key, new TestView()), context);

        assertNotNull(context.getBean(Node.class, key.getName() + "Node"));
    }

    @Test
    void failedTemplateSubscriptionRollsBackTheFactoryAndAllowsRetry() {
        CwaFX cwaFX = new CwaFX(TestView.class, new String[0]);
        AppContext context = cwaFX.getContext();
        PageRegistry pages = context.getBean(PageRegistry.class, "PageRegistry");
        BeanKey key = new BeanKey(TestView.class, "TestView");
        BeanKey nodeKey = new BeanKey(Node.class, "TestViewNode");
        AtomicBoolean reject = new AtomicBoolean(true);
        cwaFX.addOnEvent(event -> {
            if (event instanceof NewBeanEvent bean && bean.getKey().equals(nodeKey) && reject.get()) {
                assertNotNull(pages.get(nodeKey.getName()));
                throw new IllegalStateException("Reject template");
            }
        });
        FxmlViewHandler handler = new FxmlViewHandler();
        Runnable register = () -> handler.onEvent(TestView.class, TestView.class.getAnnotation(FxmlView.class),
            new NewBeanEvent(key, new TestView()), context);

        assertThrows(IllegalStateException.class, register::run);
        assertThrows(IllegalArgumentException.class, () -> pages.get(nodeKey.getName()));
        assertNull(context.findBeanExact(Node.class, nodeKey.getName()));

        reject.set(false);
        register.run();
        assertNotNull(pages.get(nodeKey.getName()));
        assertNotNull(context.findBeanExact(Node.class, nodeKey.getName()));
    }

    @Test
    void preservesThePagePreparationFailureWhenControllerCleanupAlsoFails() {
        AppContext context = new CwaFX(FailingView.class, new String[0]).getContext();
        BeanKey key = new BeanKey(FailingView.class, "failing");
        new FxmlViewHandler().onEvent(FailingView.class, FailingView.class.getAnnotation(FxmlView.class),
            new NewBeanEvent(key, new FailingView()), context);

        var page = context.getBean(PageRegistry.class, "PageRegistry").get("failingNode");
        IllegalArgumentException primary = assertThrows(IllegalArgumentException.class, page::create);
        assertEquals("Page preparation failed", primary.getMessage());
        assertEquals(1, primary.getSuppressed().length);
        assertEquals("Page cleanup failed", primary.getSuppressed()[0].getMessage());
    }

    @FxmlView(fxml = "org/a8043/cwaFX/annotationhandlers/FxmlViewHandlerTest.fxml")
    public static class TestView {
    }

    @FxmlView(fxml = "org/a8043/cwaFX/annotationhandlers/FxmlViewHandlerTest.fxml")
    public static class FailingView {
        @Initialize
        public void prepare() {
            throw new IllegalArgumentException("Page preparation failed");
        }

        @PreDestroy
        public void cleanup() {
            throw new IllegalStateException("Page cleanup failed");
        }
    }
}
