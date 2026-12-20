package org.a8043.cwaFX.startupprogressfixture;

import javafx.application.Platform;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Initialize;
import org.a8043.cwaFX.annotations.bean.OnEvent;
import org.a8043.cwaFX.annotations.bean.OnFXThread;
import org.a8043.cwaFX.annotations.view.FxmlView;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.a8043.cwaFX.startup.StartupProgress;
import org.a8043.cwaFX.startupprogressfixture.empty.EmptyApplication;
import org.a8043.cwaFX.userEvent.Event;

import static org.junit.jupiter.api.Assertions.*;

public final class StartupApplication {
    public static void main(String[] args) {
        boolean empty = args[0].equals("empty");
        try {
            CwaFX.start(empty ? EmptyApplication.class : StartupApplication.class, args);
            if (empty) return;

            var context = CwaFX.getInstance().getContext();
            Session session = context.getBean(Session.class, "");
            assertTrue(session.initialized);
            assertTrue(context.getBean(Prototype.class, "test").initialized);

            var page = context.getBean(PageRegistry.class, "").get("startupFixture").create();
            try {
                Session controller = assertInstanceOf(Session.class, page.getController());
                assertNotSame(session, controller);
                assertTrue(controller.initialized);
            } finally {
                page.dispose();
            }
        } finally {
            Platform.exit();
        }
    }

    @Bean
    @FxmlView(value = "startupFixture", fxml = "org/a8043/cwaFX/annotationhandlers/FxmlViewHandlerTest.fxml")
    public static class Session {
        private boolean initialized;
        private StartupProgress progress;

        @Initialize
        @OnFXThread
        private void load(StartupProgress progress) {
            assertTrue(Platform.isFxApplicationThread());
            initialized = true;
            this.progress = progress;
            CwaFX app = CwaFX.getInstance();
            if (app.getContext().isInitializationComplete()) {
                progress.setOperation("Creating isolated page");
            } else {
                progress.setOperation("Loading\r\nsession, cache");
                app.getContext().getBean(Prototype.class, "test");
                app.publishUserEvent(new SessionLoaded());
            }
        }

        @OnEvent(SessionLoaded.class)
        private void onSessionLoaded(SessionLoaded event) {
            progress.setOperation("Retained progress");
            System.out.println("Session loaded event");
            if (CwaFX.getInstance().getContext().getArgs()[0].equals("failure")) {
                throw new IllegalStateException("Expected startup failure");
            }
        }
    }

    @Bean
    public static class Catalog {
        @Initialize
        private void load(StartupProgress progress) {
            progress.setOperation("Loading catalog");
        }

        @Initialize
        private void ready() {
        }
    }

    @Bean(single = false)
    public static class Prototype {
        private boolean initialized;

        @Initialize
        private void load() {
            initialized = true;
        }
    }

    public static class SessionLoaded extends Event {
    }
}
