package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.beans.property.Property;

import java.util.Objects;

final class BidirectionalLink<T> {
    private final WritableSelection<?, T> selected;
    private final Property<T> peer;
    private final WritableSelection<?, T> selectedPeer;
    private final InvalidationListener peerListener;
    private final WeakInvalidationListener weakPeerListener;
    private boolean listeningToPeer;
    private boolean connected;
    private boolean syncing;

    BidirectionalLink(WritableSelection<?, T> selected, Property<T> peer) {
        this.selected = selected;
        this.peer = peer;
        selectedPeer = asWritableSelection(peer);
        peerListener = ignored -> syncFrom(peer, true);
        weakPeerListener = new WeakInvalidationListener(peerListener);
    }

    void connect() {
        try {
            selected.addLink(peer, this);
            if (selectedPeer == null) {
                listeningToPeer = true;
                peer.addListener(weakPeerListener);
            } else {
                selectedPeer.addLink(selected, this);
            }
            connected = true;
            syncFrom(selected, false);
        } catch (RuntimeException | Error failure) {
            disconnect();
            throw failure;
        }
    }

    void disconnect() {
        connected = false;
        if (listeningToPeer) {
            listeningToPeer = false;
            peer.removeListener(weakPeerListener);
        }
        if (selectedPeer != null) selectedPeer.removeLink(selected, this);
        selected.removeLink(peer, this);
    }

    void syncFrom(Property<T> source, boolean restoreOnFailure) {
        if (!connected || syncing) return;
        T value = source.getValue();
        if (!selected.hasActiveLeaf() || (selectedPeer != null && !selectedPeer.hasActiveLeaf())) return;

        Property<T> target = source == selected ? peer : selected;
        T before = target.getValue();
        if (Objects.equals(value, before)) return;
        syncing = true;
        try {
            target.setValue(value);
            T actual = target.getValue();
            if (restoreOnFailure && !Objects.equals(actual, value)) writeAndRead(source, actual);
        } catch (RuntimeException failure) {
            restoreAfterFailure(source, target, before, restoreOnFailure, failure);
            throw failure;
        } finally {
            syncing = false;
        }
    }

    private void restoreAfterFailure(Property<T> source, Property<T> target, T previous,
                                     boolean restoreSource, RuntimeException failure) {
        try {
            if (!Objects.equals(previous, target.getValue())) writeAndRead(target, previous);
            if (restoreSource && !Objects.equals(previous, source.getValue())) writeAndRead(source, previous);
        } catch (RuntimeException rollback) {
            if (failure != rollback) failure.addSuppressed(rollback);
            disconnect();
        }
    }

    private void writeAndRead(Property<T> property, T value) {
        property.setValue(value);
        property.getValue();
    }

    @SuppressWarnings("unchecked")
    private static <T> WritableSelection<?, T> asWritableSelection(Property<T> property) {
        return property instanceof WritableSelection<?, ?> selected ? (WritableSelection<?, T>) selected : null;
    }
}
