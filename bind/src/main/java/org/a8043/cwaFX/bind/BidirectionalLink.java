package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.beans.property.Property;

import java.lang.ref.WeakReference;
import java.util.*;

final class BidirectionalLink<T> {
    private static final ThreadLocal<List<WeakReference<Endpoint<?>>>> NATIVE_ENDPOINTS =
        ThreadLocal.withInitial(ArrayList::new);
    private static final ThreadLocal<Set<Endpoint<?>>> WRITING = new ThreadLocal<>();

    private final Endpoint<T> selected;
    private final Endpoint<T> peer;
    private boolean connected;

    BidirectionalLink(Endpoint<T> selected, Property<T> peer) {
        this.selected = selected;
        this.peer = endpointFor(peer);
    }

    void connect() {
        try {
            selected.attach(this);
            peer.attach(this);
            connected = true;
            if (!isActive()) return;
            T actual = transfer(selected, peer, selected.property.getValue(), false);
            new Propagation<>(selected).continueAfterInitialization(peer, actual);
        } catch (RuntimeException | Error failure) {
            try {
                disconnect();
            } catch (RuntimeException | Error rollback) {
                if (failure != rollback) failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    void disconnect() {
        connected = false;
        try {
            peer.detach(this);
        } finally {
            selected.detach(this);
        }
    }

    private boolean isActive() {
        return connected && selected.hasProperty() && peer.hasProperty();
    }

    private Endpoint<T> other(Endpoint<T> endpoint) {
        return endpoint == selected ? peer : selected;
    }

    private T transfer(Endpoint<T> source, Endpoint<T> target, T value, boolean restoreSource) {
        T before = target.property.getValue();
        if (source.sameValue(target, value, before)) return before;
        try {
            T actual = target.write(value);
            if (restoreSource && !source.sameValue(target, actual, value)) source.write(actual);
            return actual;
        } catch (RuntimeException failure) {
            try {
                if (!source.sameValue(target, before, target.property.getValue())) target.write(before);
                if (restoreSource && !source.sameValue(target, before, source.property.getValue())) source.write(before);
            } catch (RuntimeException rollback) {
                if (failure != rollback) failure.addSuppressed(rollback);
                try {
                    disconnect();
                } catch (RuntimeException cleanup) {
                    if (failure != cleanup) failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Endpoint<T> endpointFor(Property<T> peer) {
        if (peer instanceof WritableSelection<?, ?> writable) return (Endpoint<T>) writable.endpoint();
        List<WeakReference<Endpoint<?>>> endpoints = NATIVE_ENDPOINTS.get();
        for (var iterator = endpoints.iterator(); iterator.hasNext();) {
            Endpoint<?> endpoint = iterator.next().get();
            if (endpoint == null) iterator.remove();
            else if (endpoint.property == peer) return (Endpoint<T>) endpoint;
        }
        Endpoint<T> endpoint = new Endpoint<>(peer, null);
        endpoints.add(new WeakReference<>(endpoint));
        return endpoint;
    }

    static final class Endpoint<T> {
        private final Property<T> property;
        private final WritableSelection<?, T> selection;
        private final List<BidirectionalLink<T>> links = new ArrayList<>();
        private final InvalidationListener invalidated = ignored -> propagate(true);
        private final WeakInvalidationListener weakInvalidated = new WeakInvalidationListener(invalidated);

        Endpoint(Property<T> property, WritableSelection<?, T> selection) {
            this.property = property;
            this.selection = selection;
        }

        private void attach(BidirectionalLink<T> link) {
            if (selection != null) {
                selection.holdObservation();
                links.add(link);
            } else {
                links.add(link);
                if (links.size() == 1) property.addListener(weakInvalidated);
            }
        }

        private void detach(BidirectionalLink<T> link) {
            if (!links.remove(link)) return;
            if (selection != null) {
                selection.releaseObservation();
            } else if (links.isEmpty()) {
                NATIVE_ENDPOINTS.get().removeIf(reference -> {
                    Endpoint<?> endpoint = reference.get();
                    return endpoint == null || endpoint == this;
                });
                property.removeListener(weakInvalidated);
            }
        }

        boolean hasLinks() {
            return !links.isEmpty();
        }

        BidirectionalLink<T> linkTo(Property<T> peer) {
            for (BidirectionalLink<T> link : links) {
                if (link.other(this).property == peer) return link;
            }
            return null;
        }

        void disconnectAll() {
            for (BidirectionalLink<T> link : List.copyOf(links)) link.disconnect();
        }

        void propagate(boolean restoreSource) {
            Set<Endpoint<?>> writing = WRITING.get();
            if (links.isEmpty() || writing != null && writing.contains(this)) return;
            T value = property.getValue();
            if (!hasProperty()) return;

            List<BidirectionalLink<T>> active = activeLinks();
            if (active.size() == 1) {
                BidirectionalLink<T> link = active.getFirst();
                Endpoint<T> target = link.other(this);
                if (target.activeLinks().size() == 1) {
                    link.transfer(this, target, value, restoreSource);
                    return;
                }
            }
            new Propagation<>(this).run(value);
        }

        private boolean hasProperty() {
            return selection == null || selection.hasActiveLeaf();
        }

        private List<BidirectionalLink<T>> activeLinks() {
            return links.stream().filter(BidirectionalLink::isActive).toList();
        }

        private boolean sameValue(Endpoint<T> other, T first, T second) {
            if (bindsByIdentity() || other.bindsByIdentity()) return first == second;
            return Objects.equals(first, second);
        }

        private boolean bindsByIdentity() {
            return selection != null && selection.tracksListContents();
        }

        private T write(T value) {
            Set<Endpoint<?>> writing = WRITING.get();
            if (writing == null) {
                writing = Collections.newSetFromMap(new IdentityHashMap<>());
                WRITING.set(writing);
            }
            boolean entered = writing.add(this);
            try {
                property.setValue(value);
                return property.getValue();
            } finally {
                if (entered) writing.remove(this);
                if (writing.isEmpty()) WRITING.remove();
            }
        }
    }

    private static final class Propagation<T> {
        private final Endpoint<T> source;
        private final Set<Endpoint<T>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Deque<Step<T>> pending = new ArrayDeque<>();
        private RuntimeException failure;

        private Propagation(Endpoint<T> source) {
            this.source = source;
            visited.add(source);
        }

        private void run(T value) {
            pending.add(new Step<>(source, value));
            drain();
        }

        private void continueAfterInitialization(Endpoint<T> target, T actual) {
            visited.add(target);
            pending.add(new Step<>(source, source.property.getValue()));
            pending.add(new Step<>(target, actual));
            drain();
        }

        private void drain() {
            while (!pending.isEmpty()) {
                Step<T> step = pending.remove();
                for (BidirectionalLink<T> link : step.endpoint().activeLinks()) {
                    Endpoint<T> target = link.other(step.endpoint());
                    if (!link.isActive() || !visited.add(target)) continue;
                    try {
                        T actual = link.transfer(step.endpoint(), target, step.value(), false);
                        pending.add(new Step<>(target, actual));
                    } catch (RuntimeException exception) {
                        if (failure == null) failure = exception;
                        else if (exception != failure) failure.addSuppressed(exception);
                    }
                }
            }
            if (failure != null) throw failure;
        }
    }

    private record Step<T>(Endpoint<T> endpoint, T value) {
    }
}
