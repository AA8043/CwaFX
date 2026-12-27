package org.a8043.cwaFX.bind;

import javafx.beans.Observable;
import javafx.beans.property.Property;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableList;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

final class WritableListSelection<S, E> extends WritableSelection<S, ObservableList<E>> implements SelectedListProperty<E> {
    private final Map<Object, ListContentLink<E>> contentLinks = new IdentityHashMap<>();

    WritableListSelection(ObservableValue<? extends S> root,
                          Function<? super S, ? extends Property<ObservableList<E>>> selector) {
        super(root, selector, null);
    }

    @Override
    protected Observable contentsDependency(Property<ObservableList<E>> leaf) {
        return SwitchingValue.contentDependency(leaf);
    }

    @Override
    boolean tracksListContents() {
        return true;
    }

    ObservableList<E> currentList() {
        Property<ObservableList<E>> leaf = leafForContentBinding();
        return leaf == null ? null : leaf.getValue();
    }

    @Override
    public void bindContentBidirectional(ObservableList<E> peer) {
        requireOpen();
        Objects.requireNonNull(peer, "peer");
        if (!contentLinks.containsKey(peer)) new ListContentLink<>(this, peer).connect();
    }

    @Override
    public void bindContentBidirectional(SelectedListProperty<E> peer) {
        requireOpen();
        Objects.requireNonNull(peer, "peer");
        if (peer == this) throw new IllegalArgumentException("A selection cannot bind to itself");
        if (!contentLinks.containsKey(peer)) new ListContentLink<>(this, peer).connect();
    }

    @Override
    public void unbindContentBidirectional(ObservableList<E> peer) {
        unlink(peer);
    }

    @Override
    public void unbindContentBidirectional(SelectedListProperty<E> peer) {
        unlink(peer);
    }

    private void unlink(Object peer) {
        ListContentLink<E> link = contentLinks.get(Objects.requireNonNull(peer, "peer"));
        if (link != null) link.disconnect();
    }

    void addContentLink(Object peer, ListContentLink<E> link) {
        contentLinks.put(peer, link);
    }

    void removeContentLink(Object peer, ListContentLink<E> link) {
        contentLinks.remove(peer, link);
    }

    @Override
    public void dispose() {
        try {
            for (ListContentLink<E> link : List.copyOf(contentLinks.values())) link.disconnect();
        } finally {
            super.dispose();
        }
    }
}
