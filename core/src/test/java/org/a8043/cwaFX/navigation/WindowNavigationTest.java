package org.a8043.cwaFX.navigation;

import javafx.scene.Node;
import javafx.scene.shape.Rectangle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class WindowNavigationTest {
    @Test
    void rejectsReentryDuringPushReplaceAndBackBeforeCreatingAnotherPage() {
        PageRegistry registry = new PageRegistry();
        AtomicReference<Node> displayed = new AtomicReference<>();
        WindowNavigation navigation = new WindowNavigation(registry, displayed::set);
        Node first = new Rectangle();
        Node second = new Rectangle();
        AtomicInteger firstReleased = new AtomicInteger();
        AtomicInteger secondReleased = new AtomicInteger();
        AtomicInteger failedReleased = new AtomicInteger();
        AtomicInteger nestedCreated = new AtomicInteger();
        AtomicReference<Runnable> firstActivation = new AtomicReference<>(() -> {
        });
        registry.registerFactory("first", () -> new PageDefinition("first", first,
            (Page<Object>) parameter -> firstActivation.get().run(), firstReleased::incrementAndGet));
        registry.registerFactory("second", () -> new PageDefinition("second", second, null, secondReleased::incrementAndGet));
        registry.registerFactory("nested", () -> {
            nestedCreated.incrementAndGet();
            return new PageDefinition("nested", new Rectangle(), null);
        });
        registry.registerFactory("failed", () -> new PageDefinition("failed", new Rectangle(),
            (Page<Object>) parameter -> navigation.navigate("nested", null), failedReleased::incrementAndGet));
        navigation.navigate("first", null);

        assertThrows(IllegalStateException.class, () -> navigation.navigate("failed", null));
        assertThrows(IllegalStateException.class, () -> navigation.replace("failed", null));
        assertSame(first, displayed.get());
        assertFalse(navigation.canGoBack());
        assertEquals(2, failedReleased.get());

        navigation.navigate("second", null);
        firstActivation.set(navigation::close);
        assertThrows(IllegalStateException.class, navigation::back);
        assertSame(second, displayed.get());
        assertTrue(navigation.canGoBack());
        assertEquals(0, nestedCreated.get());
        assertEquals(0, secondReleased.get());

        firstActivation.set(() -> {
        });
        navigation.back();
        assertSame(first, displayed.get());
        assertFalse(navigation.canGoBack());
        navigation.close();
        assertEquals(1, firstReleased.get());
        assertEquals(1, secondReleased.get());
    }

    @Test
    void deliversBackResultAfterCommitAndGuardsTheLeavingPageDisposer() {
        PageRegistry registry = new PageRegistry();
        AtomicReference<Node> displayed = new AtomicReference<>();
        WindowNavigation navigation = new WindowNavigation(registry, displayed::set);
        Node first = new Rectangle();
        Node next = new Rectangle();
        AtomicInteger released = new AtomicInteger();
        registry.register("first", first, null);
        registry.register("next", next, null);
        registry.registerFactory("leaving", () -> new PageDefinition("leaving", new Rectangle(), null, () -> {
            assertThrows(IllegalStateException.class, () -> navigation.replace("first", null));
            released.incrementAndGet();
        }));
        navigation.navigate("first", null);
        navigation.navigate("leaving", null, result -> {
            assertEquals("done", result);
            assertSame(first, displayed.get());
            assertFalse(navigation.canGoBack());
            navigation.navigate("next", null);
        });
        navigation.back("done");
        assertSame(next, displayed.get());
        assertTrue(navigation.canGoBack());
        assertEquals(1, released.get());
        navigation.close();
        assertEquals(1, released.get());
    }

    @Test
    void closeReleasesHistoryEvenWhenCurrentPageThrowsAnError() {
        PageRegistry registry = new PageRegistry();
        AtomicInteger released = new AtomicInteger();
        registry.registerFactory("first", () -> new PageDefinition("first", new Rectangle(), null,
            released::incrementAndGet));
        registry.registerFactory("second", () -> new PageDefinition("second", new Rectangle(), null, () -> {
            released.incrementAndGet();
            throw new AssertionError("page cleanup failed");
        }));
        WindowNavigation navigation = new WindowNavigation(registry, _ -> {
        });
        navigation.navigate("first", null);
        navigation.navigate("second", null);
        assertThrows(AssertionError.class, navigation::close);
        assertFalse(navigation.canGoBack());
        navigation.close();
        assertEquals(2, released.get());
    }

    @Test
    void pushesPagesAndDeliversResultWhenGoingBack() {
        PageRegistry registry = new PageRegistry();
        TestPage home = new TestPage();
        TestPage detail = new TestPage();
        Node homeNode = new Rectangle();
        Node detailNode = new Rectangle();
        registry.register("home_page", homeNode, home);
        registry.register("detail", detailNode, detail);
        AtomicReference<Object> displayed = new AtomicReference<>();
        AtomicReference<Object> result = new AtomicReference<>();
        WindowNavigation navigation = new WindowNavigation(registry, displayed::set);

        navigation.navigate("home_page", "initial");
        navigation.navigate("detail", 42, result::set);

        assertSame(detailNode, displayed.get());
        assertEquals(List.of("initial"), home.parameters);
        assertEquals(List.of(42), detail.parameters);
        assertTrue(navigation.canGoBack());

        navigation.back("saved");

        assertSame(homeNode, displayed.get());
        assertEquals(List.of("initial", "initial"), home.parameters);
        assertEquals("saved", result.get());
        assertFalse(navigation.canGoBack());
    }

    @Test
    void replaceDiscardsCurrentPageAndPreservesEarlierHistory() {
        PageRegistry registry = new PageRegistry();
        TestPage home = new TestPage();
        TestPage detail = new TestPage();
        TestPage replacement = new TestPage();
        registry.register("home", new Rectangle(), home);
        registry.register("detail", new Rectangle(), detail);
        registry.register("replacement", new Rectangle(), replacement);
        AtomicReference<Node> displayed = new AtomicReference<>();
        WindowNavigation navigation = new WindowNavigation(registry, displayed::set);

        navigation.navigate("home", null);
        navigation.navigate("detail", null);
        navigation.replace("replacement", "new");

        assertTrue(navigation.canGoBack());
        navigation.back();
        assertEquals(2, home.parameters.size());
        assertNull(home.parameters.get(0));
        assertNull(home.parameters.get(1));
        assertFalse(navigation.canGoBack());
        assertThrows(IllegalStateException.class, navigation::back);
    }

    @Test
    void reportsInvalidPageNamesAndRootBack() {
        PageRegistry registry = new PageRegistry();
        TestPage home = new TestPage();
        AtomicReference<Node> displayed = new AtomicReference<>();
        WindowNavigation navigation = new WindowNavigation(registry, displayed::set);

        assertThrows(IllegalArgumentException.class, () -> navigation.navigate("missing", null));
        assertThrows(IllegalStateException.class, navigation::back);
        Node homeNode = new Rectangle();
        registry.register("home", homeNode, home);
        navigation.navigate("home", "initial");
        assertThrows(IllegalArgumentException.class, () -> navigation.navigate("missing", null));
        assertSame(homeNode, displayed.get());
        assertFalse(navigation.canGoBack());
        assertThrows(IllegalStateException.class, () -> registry.register("home", new Rectangle(), new TestPage()));
    }

    @Test
    void factoryPagesAreIndependentAcrossWindows() {
        PageRegistry registry = new PageRegistry();
        AtomicInteger created = new AtomicInteger();
        registry.registerFactory("home", () -> new PageDefinition("home", new Rectangle(),
            new TestPage(created.incrementAndGet())));
        AtomicReference<Node> firstDisplayed = new AtomicReference<>();
        AtomicReference<Node> secondDisplayed = new AtomicReference<>();
        WindowNavigation first = new WindowNavigation(registry, firstDisplayed::set);
        WindowNavigation second = new WindowNavigation(registry, secondDisplayed::set);

        first.navigate("home", null);
        second.navigate("home", null);

        assertNotSame(firstDisplayed.get(), secondDisplayed.get());
        assertEquals(2, created.get());
    }

    @Test
    void failedNavigationLeavesCurrentPageAndHistoryUnchanged() {
        PageRegistry registry = new PageRegistry();
        TestPage home = new TestPage();
        TestPage failing = new TestPage();
        failing.failOnNavigate = true;
        Node homeNode = new Rectangle();
        registry.register("home", homeNode, home);
        registry.register("failing", new Rectangle(), failing);
        AtomicReference<Node> displayed = new AtomicReference<>();
        WindowNavigation navigation = new WindowNavigation(registry, displayed::set);
        navigation.navigate("home", null);

        assertThrows(IllegalStateException.class, () -> navigation.navigate("failing", null));
        assertSame(homeNode, displayed.get());
        assertFalse(navigation.canGoBack());
    }

    private static final class TestPage implements Page<Object> {
        private final List<Object> parameters = new ArrayList<>();
        private final int id;
        private boolean failOnNavigate;

        private TestPage() { this(0); }
        private TestPage(int id) { this.id = id; }

        @Override
        public void onNavigate(Object parameter) {
            if (failOnNavigate) throw new IllegalStateException("navigation failure");
            parameters.add(parameter);
        }
    }
}
