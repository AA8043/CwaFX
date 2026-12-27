package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.WeakInvalidationListener;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.WeakListChangeListener;

import java.lang.ref.WeakReference;
import java.util.*;

final class ListContentLink<E> {
    private static final ThreadLocal<List<WeakReference<Endpoint<?>>>> ENDPOINTS =
        ThreadLocal.withInitial(ArrayList::new);

    private final WritableListSelection<?, E> selection;
    private final SelectedListProperty<E> selectedPeer;
    private final ObservableList<E> fixedPeer;
    private final InvalidationListener pathInvalidated = this::pathInvalidated;
    private final WeakInvalidationListener weakPathInvalidated = new WeakInvalidationListener(pathInvalidated);
    private ObservableList<E> leftList;
    private ObservableList<E> rightList;
    private Endpoint<E> left;
    private Endpoint<E> right;
    private boolean listeningToLeft;
    private boolean listeningToRight;
    private boolean connected;

    ListContentLink(WritableListSelection<?, E> selection, ObservableList<E> peer) {
        this.selection = selection;
        this.fixedPeer = peer;
        selectedPeer = null;
    }

    ListContentLink(WritableListSelection<?, E> selection, SelectedListProperty<E> peer) {
        this.selection = selection;
        selectedPeer = peer;
        fixedPeer = null;
    }

    void connect() {
        try {
            selection.addContentLink(peerKey(), this);
            if (selectedPeer instanceof WritableListSelection<?, E> writablePeer) {
                writablePeer.addContentLink(selection, this);
            }
            listeningToLeft = true;
            selection.addListener(weakPathInvalidated);
            if (selectedPeer != null) {
                listeningToRight = true;
                selectedPeer.addListener(weakPathInvalidated);
            }
            connected = true;
            reconnect(true);
        } catch (RuntimeException | Error failure) {
            disconnectAfterFailure(failure);
            throw failure;
        }
    }

    void disconnect() {
        connected = false;
        try {
            detachEndpoints();
        } finally {
            leftList = null;
            rightList = null;
            selection.removeContentLink(peerKey(), this);
            if (selectedPeer instanceof WritableListSelection<?, E> writablePeer) {
                writablePeer.removeContentLink(selection, this);
            }
            try {
                if (listeningToLeft) {
                    listeningToLeft = false;
                    selection.removeListener(weakPathInvalidated);
                }
            } finally {
                if (listeningToRight) {
                    listeningToRight = false;
                    selectedPeer.removeListener(weakPathInvalidated);
                }
            }
        }
    }

    private Object peerKey() {
        return selectedPeer == null ? fixedPeer : selectedPeer;
    }

    private void pathInvalidated(Observable source) {
        if (connected) reconnect(source == selection);
    }

    private void reconnect(boolean fromLeft) {
        ObservableList<E> newLeft = readList(selection);
        ObservableList<E> newRight = selectedPeer == null ? fixedPeer : readList(selectedPeer);
        if (newLeft == leftList && newRight == rightList) return;

        Endpoint<E> source;
        Endpoint<E> target;
        try {
            detachEndpoints();
            leftList = newLeft;
            rightList = newRight;
            if (newLeft == null || newRight == null || newLeft == newRight) return;
            left = endpointFor(newLeft);
            right = endpointFor(newRight);
            left.attach(this);
            right.attach(this);
            source = fromLeft ? left : right;
            target = fromLeft ? right : left;
            target.copyFrom(new ArrayList<>(source.list));
        } catch (RuntimeException | Error failure) {
            disconnectAfterFailure(failure);
            throw failure;
        }
        source.propagate(target);
    }

    private ObservableList<E> readList(SelectedListProperty<E> property) {
        ObservableList<E> value = property.getValue();
        // Two selections can share a leaf. Read it even if this selection's invalidation is still pending.
        return property instanceof WritableListSelection<?, E> writable ? writable.currentList() : value;
    }

    private void detachEndpoints() {
        Endpoint<E> previousLeft = left;
        Endpoint<E> previousRight = right;
        left = null;
        right = null;
        try {
            if (previousLeft != null) previousLeft.detach(this);
        } finally {
            if (previousRight != null) previousRight.detach(this);
        }
    }

    private void disconnectAfterFailure(Throwable failure) {
        try {
            disconnect();
        } catch (RuntimeException | Error cleanup) {
            if (cleanup != failure) failure.addSuppressed(cleanup);
        }
    }

    private Endpoint<E> other(Endpoint<E> endpoint) {
        if (endpoint == left) return right;
        if (endpoint == right) return left;
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <E> Endpoint<E> endpointFor(ObservableList<E> list) {
        List<WeakReference<Endpoint<?>>> endpoints = ENDPOINTS.get();
        for (var iterator = endpoints.iterator(); iterator.hasNext();) {
            Endpoint<?> endpoint = iterator.next().get();
            if (endpoint == null) iterator.remove();
            else if (endpoint.list == list) return (Endpoint<E>) endpoint;
        }
        Endpoint<E> endpoint = new Endpoint<>(list);
        endpoints.add(new WeakReference<>(endpoint));
        return endpoint;
    }

    private static final class Endpoint<E> {
        private final ObservableList<E> list;
        private final List<ListContentLink<E>> links = new ArrayList<>();
        private final ListChangeListener<E> changed = ignored -> propagate(null);
        private final WeakListChangeListener<E> weakChanged = new WeakListChangeListener<>(changed);
        private boolean writing;

        private Endpoint(ObservableList<E> list) {
            this.list = list;
        }

        private void attach(ListContentLink<E> link) {
            links.add(link);
            if (links.size() == 1) list.addListener(weakChanged);
        }

        private void detach(ListContentLink<E> link) {
            if (!links.remove(link) || !links.isEmpty()) return;
            ENDPOINTS.get().removeIf(reference -> {
                Endpoint<?> endpoint = reference.get();
                return endpoint == null || endpoint == this;
            });
            list.removeListener(weakChanged);
        }

        private void copyFrom(List<E> values) {
            if (matches(values)) return;
            List<E> previous = new ArrayList<>(list);
            boolean wasWriting = writing;
            writing = true;
            try {
                list.setAll(values);
                if (!matches(values)) throw new IllegalStateException("The target list rejected the bound contents");
            } catch (RuntimeException failure) {
                try {
                    if (!matches(previous)) list.setAll(previous);
                } catch (RuntimeException rollback) {
                    if (rollback != failure) failure.addSuppressed(rollback);
                }
                throw failure;
            } finally {
                writing = wasWriting;
            }
        }

        private boolean matches(List<E> values) {
            if (list.size() != values.size()) return false;
            Iterator<E> elements = list.iterator();
            for (E value : values) {
                if (elements.next() != value) return false;
            }
            return true;
        }

        private void propagate(Endpoint<E> initialized) {
            if (writing || links.isEmpty()) return;
            Set<Endpoint<E>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            Deque<Endpoint<E>> pending = new ArrayDeque<>();
            visited.add(this);
            pending.add(this);
            if (initialized != null) {
                visited.add(initialized);
                pending.add(initialized);
            }

            RuntimeException failure = null;
            while (!pending.isEmpty()) {
                Endpoint<E> source = pending.remove();
                List<E> values = new ArrayList<>(source.list);
                for (ListContentLink<E> link : List.copyOf(source.links)) {
                    Endpoint<E> target = link.other(source);
                    if (target == null || !visited.add(target)) continue;
                    try {
                        target.copyFrom(values);
                        pending.add(target);
                    } catch (RuntimeException exception) {
                        link.disconnectAfterFailure(exception);
                        if (failure == null) failure = exception;
                        else if (exception != failure) failure.addSuppressed(exception);
                    }
                }
            }
            if (failure != null) throw failure;
        }
    }
}
