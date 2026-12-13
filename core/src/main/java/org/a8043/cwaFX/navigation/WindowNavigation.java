package org.a8043.cwaFX.navigation;

import javafx.scene.Node;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Maintains the page history for one window.
 */
public final class WindowNavigation {
    private final PageRegistry pageRegistry;
    private final Consumer<Node> displayPage;
    private final Deque<PageEntry> history = new ArrayDeque<>();
    private final Object owner = new Object();
    private PageEntry current;
    private boolean transitioning;

    public WindowNavigation(PageRegistry pageRegistry, Consumer<Node> displayPage) {
        this.pageRegistry = Objects.requireNonNull(pageRegistry, "The page registry must not be null.");
        this.displayPage = Objects.requireNonNull(displayPage, "The page display callback must not be null.");
    }

    public <T> void navigate(String pageName, T parameter) {
        navigate(pageName, parameter, null);
    }

    public <T, R> void navigate(String pageName, T parameter, Consumer<? super R> onResult) {
        transition(() -> {
            changePage(pageName, parameter, onResult, false);
            return null;
        });
    }

    public <T> void replace(String pageName, T parameter) {
        transition(() -> {
            changePage(pageName, parameter, null, true);
            return null;
        });
    }

    private void changePage(String pageName, Object parameter, Consumer<?> onResult, boolean replacing) {
        PageEntry next = PageEntry.forPage(pageRegistry.get(pageName).create(), parameter, onResult, owner);
        PageEntry previous = current;
        try {
            activate(next);
        } catch (RuntimeException | Error failure) {
            restore(previous, failure);
            disposeAfterFailure(next, failure);
            throw failure;
        }
        current = next;
        if (previous != null) {
            if (replacing) previous.dispose();
            else history.push(previous);
        }
    }

    public boolean canGoBack() {
        return !history.isEmpty();
    }

    public void back() {
        back(null);
    }

    public <R> void back(R result) {
        PageEntry leaving = transition(this::popPage);
        Throwable resultFailure = null;
        try {
            leaving.deliverResult(result);
        } catch (RuntimeException | Error failure) {
            resultFailure = failure;
            throw failure;
        } finally {
            Throwable failure = resultFailure;
            transition(() -> {
                if (failure == null) leaving.dispose();
                else disposeAfterFailure(leaving, failure);
                return null;
            });
        }
    }

    private PageEntry popPage() {
        if (history.isEmpty()) {
            throw new IllegalStateException("Cannot go back because the current page is the root page.");
        }

        PageEntry leaving = current;
        PageEntry target = history.peek();
        try {
            activate(target);
        } catch (RuntimeException | Error failure) {
            restore(leaving, failure);
            throw failure;
        }
        current = history.pop();
        return leaving;
    }

    private void activate(PageEntry entry) {
        entry.notifyController();
        displayPage.accept(entry.node());
    }

    private void restore(PageEntry entry, Throwable failure) {
        try {
            displayPage.accept(entry == null ? null : entry.node());
        } catch (RuntimeException | Error restoreFailure) {
            if (failure != restoreFailure) failure.addSuppressed(restoreFailure);
        }
    }

    private static void disposeAfterFailure(PageEntry entry, Throwable failure) {
        try {
            entry.dispose();
        } catch (RuntimeException | Error releaseFailure) {
            if (failure != releaseFailure) failure.addSuppressed(releaseFailure);
        }
    }

    /**
     * Ensures no page transition is in progress before the owning window starts disposal.
     */
    public void requireIdle() {
        if (transitioning) throw new IllegalStateException("Page navigation is already in progress.");
    }

    private <T> T transition(Supplier<T> action) {
        requireIdle();
        transitioning = true;
        try {
            return action.get();
        } finally {
            transitioning = false;
        }
    }

    public void close() {
        transition(() -> {
            releasePages();
            return null;
        });
    }

    private void releasePages() {
        Throwable failure = null;
        if (current != null) {
            try {
                current.dispose();
            } catch (RuntimeException | Error exception) {
                failure = exception;
            }
        }
        for (PageEntry entry : history) {
            try {
                entry.dispose();
            } catch (RuntimeException | Error exception) {
                if (failure == null) failure = exception;
                else if (failure != exception) failure.addSuppressed(exception);
            }
        }
        history.clear();
        current = null;
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException exception) throw exception;
    }

    private record PageEntry(Node node, Object controller, Object parameter, Consumer<Object> onResult,
                             PageDefinition page, Object owner) {
        private static PageEntry forPage(PageDefinition page, Object parameter, Consumer<?> onResult, Object owner) {
            page.claim(owner);
            return new PageEntry(page.getNode(), page.getController(), parameter, castResultConsumer(onResult),
                page, owner);
        }

        @SuppressWarnings("unchecked")
        private void notifyController() {
            if (controller instanceof Page<?> page) {
                ((Page<Object>) page).onNavigate(parameter);
            }
        }

        private void deliverResult(Object result) {
            if (onResult != null) {
                onResult.accept(result);
            }
        }

        private void dispose() {
            page.release(owner);
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private static Consumer<Object> castResultConsumer(Consumer<?> onResult) {
            return onResult == null ? null : (Consumer) onResult;
        }
    }
}
