package org.a8043.cwaFX;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import org.a8043.cwaFX.commands.*;
import org.a8043.cwaFX.components.MaterialButton;
import org.a8043.cwaFX.i18n.I18n;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.a8043.cwaFX.window.WindowCreator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.a8043.cwaFX.CommandTestSupport.*;
import static org.a8043.cwaFX.commands.CommandParameter.Type.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(45)
class CommandPaletteTest {
    @TempDir Path directory;
    @BeforeAll static void setup() throws Exception { startToolkit(); }

    @Test void searchRanksPrefixesAndFindsDescriptionsAndKeywords() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                var registry = fixture.registry();
                registry.register(CommandDefinition.builder("a", "Zebra").description("opening a page").handler((_, _) -> null));
                registry.register(CommandDefinition.builder("b", "Open settings").handler((_, _) -> null));
                registry.register(CommandDefinition.builder("c", "About").keywords("help", "version").handler((_, _) -> null));
                try (var palette = palette(registry)) {
                    search(palette).setText("OPEN");
                    assertEquals(List.of("b", "a"), list(palette).getItems().stream().map(CommandDescriptor::getId).toList());
                    key(search(palette), KeyCode.DOWN);
                    assertEquals("a", list(palette).getSelectionModel().getSelectedItem().getId());
                    key(search(palette), KeyCode.UP);
                    assertEquals("b", list(palette).getSelectionModel().getSelectedItem().getId());
                    search(palette).setText("VERSION");
                    assertEquals("c", list(palette).getItems().getFirst().getId());
                    assertTrue(registry.unregister("c"));
                    assertTrue(list(palette).getItems().isEmpty());
                    registry.register(CommandDefinition.builder("c", "Version history").handler((_, _) -> null));
                    assertEquals("Version history", list(palette).getItems().getFirst().getTitle());
                    search(palette).setText("missing");
                    assertTrue(list(palette).getItems().isEmpty());
                    assertTrue(run(palette).isDisabled());
                    assertFalse(status(palette).getText().isBlank());
                }
                return null;
            });
        }
    }

    @Test void parametersValidateInPlaceAndFailurePreservesEditors() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                AtomicReference<Map<String, Object>> received = new AtomicReference<>();
                fixture.registry().register(CommandDefinition.builder("edit", "Edit")
                    .parameters(CommandParameter.getRequired("count", "Count", INTEGER),
                        new CommandParameter("mode", "Mode", ENUM, true, "fast", List.of("fast", "slow")),
                        CommandParameter.optional("flag", "Flag", BOOLEAN, false))
                    .handler((_, args) -> {
                        received.set(args);
                        throw new IllegalStateException("business failure");
                    }));
                try (var palette = palette(fixture.registry())) {
                    key(search(palette), KeyCode.ENTER);
                    var count = (TextField) palette.lookup("#command-argument-count");
                    assertNotNull(count);
                    count.setText("not a number");
                    key(count, KeyCode.ENTER);
                    assertNull(received.get());
                    assertTrue(palette.lookupAll(".command-error").stream().map(Label.class::cast)
                        .anyMatch(label -> !label.getText().isBlank()));
                    count.setText("9223372036854775807");
                    key(count, KeyCode.ENTER);
                    assertEquals(Long.MAX_VALUE, received.get().get("count"));
                    assertEquals("fast", received.get().get("mode"));
                    assertEquals(false, received.get().get("flag"));
                    assertEquals("9223372036854775807", count.getText());
                    assertEquals(I18n.get("command.result.FAILED"), status(palette).getText());
                    assertFalse(run(palette).isDisabled());
                    key(count, KeyCode.ESCAPE);
                    assertTrue(search(palette).isVisible());
                }
                return null;
            });
        }
    }

    @Test void confirmationRequiresSecondActionAndFreezesSubmittedValues() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                AtomicReference<String> received = new AtomicReference<>();
                AtomicInteger dismiss = new AtomicInteger();
                fixture.registry().register(CommandDefinition.builder("confirm", "Confirm")
                    .parameters(CommandParameter.getRequired("text", "Text", STRING))
                    .requiresConfirmation().handler((_, args) -> {
                        received.set((String) args.get("text"));
                        return null;
                    }));
                try (var palette = palette(fixture.registry())) {
                    palette.setOnCloseRequest(dismiss::incrementAndGet);
                    key(search(palette), KeyCode.ENTER);
                    var text = (TextField) palette.lookup("#command-argument-text");
                    text.setText("original");
                    run(palette).fire();
                    assertNull(received.get());
                    assertTrue(text.isDisabled());
                    text.setText("changed programmatically");
                    assertEquals(I18n.get("command.confirm"), run(palette).getText());
                    run(palette).fire();
                    assertEquals("original", received.get());
                    assertEquals(1, dismiss.get());
                }
                return null;
            });
        }
    }

    @Test void availabilityRefreshDisablesActionsAndClosedViewsDetach() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                AtomicBoolean enabled = new AtomicBoolean(false);
                fixture.registry().register(CommandDefinition.builder("state", "State")
                    .availableWhen(_ -> enabled.get()).handler((_, _) -> fail("Unavailable command ran")));
                var palette = palette(fixture.registry());
                assertEquals(1, list(palette).getItems().size());
                assertTrue(run(palette).isDisabled());
                key(search(palette), KeyCode.ENTER);
                assertTrue(search(palette).isVisible());
                enabled.set(true);
                fixture.registry().refresh();
                assertFalse(run(palette).isDisabled());
                palette.close();
                fixture.registry().unregister("state");
                assertEquals(1, list(palette).getItems().size(), "Closed view must no longer observe registry");
                assertTrue(palette.isDisabled());
                palette.close();
                return null;
            });
        }
    }

    @Test void unregisteringACommandDiscardsItsPendingConfirmation() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                var definition = CommandDefinition.builder("replace", "Original action").requiresConfirmation()
                    .handler((_, _) -> fail("An obsolete confirmation must not execute"));
                fixture.registry().register(definition);
                try (var palette = palette(fixture.registry())) {
                    key(search(palette), KeyCode.ENTER);
                    assertEquals(I18n.get("command.confirm"), run(palette).getText());
                    fixture.registry().unregister("replace");
                    assertTrue(search(palette).isVisible());
                    assertEquals(I18n.get("command.run"), run(palette).getText());
                    assertTrue(run(palette).isDisabled());
                    fixture.registry().register(definition);
                    key(search(palette), KeyCode.ENTER);
                    assertEquals(I18n.get("command.confirm"), run(palette).getText());
                }
                return null;
            });
        }
    }

    @Test void backgroundWorkDisablesSubmitAndClosingDoesNotCancelItOrUpdateClosedView() throws Exception {
        try (var fixture = fixture(directory)) {
            CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1), finished = new CountDownLatch(1);
            AtomicInteger calls = new AtomicInteger(), dismiss = new AtomicInteger();
            var palette = onFx(() -> {
                fixture.registry().register(CommandDefinition.builder("work", "Work").background().handler((_, _) -> {
                    calls.incrementAndGet();
                    started.countDown();
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                    finished.countDown();
                    return null;
                }));
                var view = palette(fixture.registry());
                view.setOnCloseRequest(dismiss::incrementAndGet);
                key(search(view), KeyCode.ENTER);
                return view;
            });
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                String runningText = onFx(() -> {
                    assertTrue(run(palette).isDisabled());
                    key(palette, KeyCode.ENTER);
                    String text = status(palette).getText();
                    palette.close();
                    return text;
                });
                release.countDown();
                assertTrue(finished.await(5, TimeUnit.SECONDS));
                onFx(() -> {
                    assertEquals(runningText, status(palette).getText());
                    assertEquals(0, dismiss.get());
                    assertEquals(1, calls.get());
                    return null;
                });
            } finally { release.countDown(); }
        }
    }

    @Test void windowEntryIsExplicitReusableAndKeepsWindowContextsIsolated() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                AtomicReference<String> target = new AtomicReference<>();
                fixture.registry().register(CommandDefinition.builder("window", "Window")
                    .availableWhen(context -> context.getWindow() != null)
                    .handler((context, _) -> {
                        target.set(context.getWindow().getName());
                        return null;
                    }));
                var first = fixture.windows().create("first", "modal.info", 640, 480);
                var second = fixture.windows().create("second", "modal.info", 640, 480);
                assertNull(first.getPane().lookup(".command-palette"));
                var firstModal = first.showCommandPalette();
                AtomicInteger closed = new AtomicInteger();
                firstModal.setOnClose(closed::incrementAndGet);
                assertSame(firstModal, first.showCommandPalette());
                var secondModal = second.showCommandPalette();
                assertNotSame(firstModal.getNode(), secondModal.getNode());
                key(search(secondModal.getNode()), KeyCode.ENTER);
                assertEquals("second", target.get());
                second.dispose();
                first.dispose();
                assertTrue(firstModal.getNode().isDisabled());
                assertEquals(1, closed.get(), "Public close callbacks must not replace internal cleanup");
                fixture.registry().unregister("window");
                assertEquals(1, list(firstModal.getNode()).getItems().size());
                return null;
            });
        }
    }

    @Test void longParameterFormsScrollInsideSmallLightAndDarkLayouts() throws Exception {
        try (var fixture = fixture(directory)) {
            onFx(() -> {
                CommandParameter[] parameters = IntStream.range(0, 12)
                    .mapToObj(index -> CommandParameter.getRequired("field" + index, "Field " + index, STRING))
                    .toArray(CommandParameter[]::new);
                fixture.registry().register(CommandDefinition.builder("form", "Long form")
                    .parameters(parameters).handler((_, _) -> null));
                for (String style : List.of(WindowCreator.LIGHT_STYLE, WindowCreator.DARK_STYLE)) {
                    try (var palette = new CommandPalette(fixture.registry(), CommandContext.EMPTY)) {
                        StackPane root = new StackPane(palette);
                        Scene scene = new Scene(root, 420, 320);
                        scene.getStylesheets().add(style);
                        key(search(palette), KeyCode.ENTER);
                        root.applyCss();
                        root.layout();
                        ScrollPane scroll = (ScrollPane) palette.lookup(".command-fields");
                        assertTrue(scroll.getViewportBounds().getHeight() > 0);
                        assertTrue(scroll.getContent().getLayoutBounds().getHeight() > scroll.getViewportBounds().getHeight());
                        assertTrue(run(palette).localToScene(run(palette).getBoundsInLocal()).getMaxY() <= scene.getHeight());
                    }
                }
                return null;
            });
        }
    }

    @Test void closingWindowPaletteRestoresOriginalFocusAndRetainsPublicCallback() throws Exception {
        try (var fixture = fixture(directory)) {
            CompletableFuture<Void> closed = new CompletableFuture<>();
            var controller = onFx(() -> {
                var input = new TextField("Original input");
                fixture.app().getContext().getBean(PageRegistry.class, "PageRegistry")
                    .register("input", input, null);
                var window = fixture.windows().create("focus", "modal.info", 640, 480);
                window.navigate("input", null);
                window.show();
                input.requestFocus();
                assertSame(input, window.getStage().getScene().getFocusOwner());
                var modal = window.showCommandPalette();
                modal.setOnClose(() -> {
                    try {
                        assertTrue(modal.getNode().isDisabled());
                        assertSame(input, window.getStage().getScene().getFocusOwner());
                        closed.complete(null);
                    } catch (Throwable failure) { closed.completeExceptionally(failure); }
                });
                return modal;
            });
            onFx(() -> {
                assertSame(search(controller.getNode()), controller.getNode().getScene().getFocusOwner());
                controller.close();
                return null;
            });
            await(closed);
        }
    }

    private static void key(Node node, KeyCode code) {
        node.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
        if (node.getScene() != null) {
            node.getScene().getRoot().applyCss();
            node.getScene().getRoot().layout();
        }
    }
    private static CommandPalette palette(CommandRegistry registry) {
        var palette = new CommandPalette(registry, CommandContext.EMPTY);
        var root = new StackPane(palette);
        new Scene(root, 640, 480);
        root.applyCss();
        root.layout();
        return palette;
    }
    private static TextField search(CommandPalette palette) { return (TextField) palette.lookup("#command-search"); }
    @SuppressWarnings("unchecked")
    private static ListView<CommandDescriptor> list(CommandPalette palette) { return (ListView<CommandDescriptor>) palette.lookup("#command-list"); }

    private static MaterialButton run(CommandPalette palette) {
        return (MaterialButton) palette.lookup("#command-execute");
    }
    private static Label status(CommandPalette palette) { return (Label) palette.lookup("#command-status"); }
}
