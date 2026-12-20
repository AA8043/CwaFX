package org.a8043.cwaFX.nodestatefixture;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.a8043.cwaFX.ConfigurationCorruptedEvent;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.NodeStateType;
import org.a8043.cwaFX.NodesStateRecorder;
import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Initialize;
import org.a8043.cwaFX.annotations.bean.OnEvent;
import org.a8043.cwaFX.annotations.bean.OnFXThread;
import org.a8043.cwaFX.annotations.bean.PreDestroy;
import org.a8043.cwaFX.annotations.bean.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public final class NodeStateApplication {
    public static void main(String[] args) {
        CwaFX.start(NodeStateApplication.class, args);
        try {
            var context = CwaFX.getInstance().getContext();
            var client = context.getBean(Client.class, "");
            context.callOnFxThread(() -> {
                Platform.setImplicitExit(false);
                assertSame(client.recorder, context.getBean(NodesStateRecorder.class, "NodesStateRecorder"));
                switch (args[0]) {
                    case "write" -> client.writeState();
                    case "restore" -> client.verifyRestoration();
                    case "corrupt" -> {
                        assertTrue(client.reportedCorruption);
                        assertNull(client.recorder.getState("value"));
                        client.writeState();
                    }
                    default -> fail("Unexpected mode: " + args[0]);
                }
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    @Bean
    public static final class Client {
        @Autowired
        private NodesStateRecorder recorder;
        @Autowired
        private CwaFX app;
        private StatefulPane pane;
        private SplitPane split;
        private boolean reportedCorruption;

        @Initialize
        @OnFXThread
        public void initialize() {
            if (app.getContext().getArgs()[0].equals("fail-startup")) {
                pane = new StatefulPane();
                recorder.manage("value", pane);
                pane.value = 99;
                throw new IllegalStateException("Intentional startup failure");
            }
        }

        @OnEvent(ConfigurationCorruptedEvent.class)
        public void onCorruption(ConfigurationCorruptedEvent event) {
            if (event.getConfigurationType() == NodesStateRecorder.class) {
                assertEquals("nodesState.json", event.getFile().getName());
                reportedCorruption = true;
            }
        }

        @PreDestroy
        public void destroy() {
            if (pane != null) pane.value = -1;
            if (split != null) split.setDividerPosition(0, 0.9);
        }

        private void writeState() {
            verifyReplacement();
            verifyHiddenWindow();
            pane = new SpecializedPane();
            split = new SplitPane(new Pane(), new Pane());
            recorder.manage("value", pane);
            recorder.manage("split", split);
            pane.value = 73;
            split.setDividerPosition(0, 0.27);
        }

        private void verifyRestoration() {
            assertEquals(73, recorder.getState("value").get("value"));
            assertEquals("kept", recorder.getState("unvisited").get("marker"));
            pane = new SpecializedPane();
            split = new SplitPane(new Pane(), new Pane());
            recorder.manage("value", pane);
            recorder.manage("split", split);
            assertEquals(73, pane.value);
            assertEquals(List.of("saved"), pane.details.get("items"));
            assertTrue(pane.details.containsKey("nullable"));
            assertNull(pane.details.get("nullable"));
            StackPane root = new StackPane(split);
            new Scene(root, 600, 300);
            root.applyCss();
            root.layout();
            assertEquals(0.27, split.getDividerPositions()[0], 0.01);
        }

        private void verifyReplacement() {
            StatefulPane first = new StatefulPane();
            StackPane root = new StackPane(first);
            new Scene(root);
            recorder.manage("page", first);
            first.value = 42;
            root.getChildren().clear();
            first.failCapture = true;
            assertEquals(42, recorder.getState("page").get("value"));

            StatefulPane failed = new StatefulPane();
            failed.failApply = true;
            failed.failCapture = true;
            recorder.manage("page", failed);
            assertEquals(42, recorder.getState("page").get("value"));

            StatefulPane replacement = new StatefulPane();
            recorder.manage("page", replacement);
            assertEquals(42, replacement.value);
            first.failCapture = false;
            first.value = 99;
            root.getChildren().add(first);
            root.getChildren().clear();
            replacement.failCapture = true;
            assertEquals(42, recorder.getState("page").get("value"));

            SpecializedPane specialized = new SpecializedPane();
            recorder.manage("specialized", specialized);
            assertEquals("specialized", recorder.getState("specialized").get("kind"));
            assertNull(recorder.getState("page").get("kind"));
        }

        private void verifyHiddenWindow() {
            StatefulPane hidden = new StatefulPane();
            Stage stage = new Stage();
            stage.setScene(new Scene(new StackPane(hidden)));
            recorder.manage("window", hidden);
            stage.show();
            hidden.value = 58;
            stage.hide();
            assertNotNull(hidden.getScene());
            hidden.failCapture = true;
            assertEquals(58, recorder.getState("window").get("value"));
        }
    }

    public static class StatefulPane extends Pane {
        int value;
        boolean failApply;
        boolean failCapture;
        final Map<String, Object> details = new LinkedHashMap<>();

        StatefulPane() {
            details.put("items", new ArrayList<>(List.of("saved")));
            details.put("nullable", null);
        }
    }

    public static final class SpecializedPane extends StatefulPane {}

    @Bean
    @Service
    public static final class PaneState implements NodeStateType<StatefulPane> {
        @Override
        public Class<StatefulPane> getType() {
            return StatefulPane.class;
        }

        @Override
        public void apply(Map<String, Object> state, StatefulPane node) {
            if (node.failApply) throw new IllegalArgumentException("Intentionally invalid state");
            node.value = ((Number) state.get("value")).intValue();
        }

        @Override
        public Map<String, Object> capture(StatefulPane node) {
            if (node.failCapture) throw new IllegalStateException("Intentional capture failure");
            return Map.of("value", node.value);
        }
    }

    @Bean
    @Service
    public static final class SpecializedState implements NodeStateType<SpecializedPane> {
        @Override
        public Class<SpecializedPane> getType() {
            return SpecializedPane.class;
        }

        @Override
        public void apply(Map<String, Object> state, SpecializedPane node) {
            node.value = ((Number) state.get("value")).intValue();
            node.details.clear();
            ((Map<?, ?>) state.get("details")).forEach((key, value) -> node.details.put((String) key, value));
        }

        @Override
        public Map<String, Object> capture(SpecializedPane node) {
            return Map.of("value", node.value, "kind", "specialized", "details", node.details);
        }
    }
}
