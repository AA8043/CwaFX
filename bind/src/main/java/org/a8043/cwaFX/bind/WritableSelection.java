package org.a8043.cwaFX.bind;

import javafx.beans.Observable;
import javafx.beans.property.Property;
import javafx.beans.value.ObservableValue;

import java.util.*;
import java.util.function.Function;

class WritableSelection<S, T> extends DerivedValue<T> implements SelectedProperty<T> {
    private final ObservableValue<? extends S> root;
    private final Function<? super S, ? extends Property<T>> selector;
    private final Class<T> valueType;
    private final BidirectionalLink.Endpoint<T> endpoint = new BidirectionalLink.Endpoint<>(this, this);
    private S activeOwner;
    private Property<T> active;
    private Leaf<S, T> nextLeaf;
    private Property<T> writing;
    private boolean writeInvalidated;
    private ObservableValue<? extends T> boundSource;

    WritableSelection(ObservableValue<? extends S> root, Function<? super S, ? extends Property<T>> selector,
                      Class<T> valueType) {
        this.root = root;
        this.selector = Objects.requireNonNull(selector, "selector");
        this.valueType = valueType;
    }

    @Override
    protected T computeValue() {
        Property<T> leaf = currentLeaf();
        return leaf == null ? null : leaf.getValue();
    }

    @Override
    protected void startObserving() {
        selectActiveLeaf();
        watchPath();
    }

    protected Observable contentsDependency(Property<T> leaf) {
        return null;
    }

    @Override
    protected void stopObserving() {
        activeOwner = null;
        active = null;
        nextLeaf = null;
    }

    @Override
    protected void dependencyInvalidated(Observable input) {
        if (input == writing && input != root && input != boundSource) {
            writeInvalidated = true;
            return;
        }

        Property<T> previous = active;
        try {
            if (input == root) {
                try {
                    selectActiveLeaf();
                } finally {
                    watchPath();
                }
            }
            if (isBound()) applyBoundValue();
        } catch (RuntimeException failure) {
            unbind();
            invalidate();
            throw failure;
        }
        publishChange(previous != active);
    }

    @Override
    public void setValue(T value) {
        requireOpen();
        if (isBound()) throw new IllegalStateException("A bound selection cannot be written directly");
        Property<T> leaf = currentLeaf();
        if (leaf == null) throw new IllegalStateException("The selected property is absent");
        if (writeTo(leaf, value)) publishChange(false);
    }

    @Override
    public void bind(ObservableValue<? extends T> source) {
        requireOpen();
        Objects.requireNonNull(source, "source");
        if (source == this) throw new IllegalArgumentException("A property cannot bind to itself");
        if (endpoint.hasLinks()) throw new IllegalStateException("The selected property has a bidirectional binding");
        if (source == boundSource) return;

        ObservableValue<? extends T> previous = boundSource;
        if (previous == null) holdObservation();
        boundSource = source;
        boolean changed;
        try {
            watchPath();
            changed = applyBoundValue();
        } catch (RuntimeException | Error failure) {
            boundSource = previous;
            try {
                watchPath();
            } catch (RuntimeException | Error rollback) {
                if (failure != rollback) failure.addSuppressed(rollback);
            } finally {
                if (previous == null) releaseObservation();
            }
            throw failure;
        }
        if (changed) publishChange(false);
    }

    @Override
    public void unbind() {
        if (!isBound()) return;
        boundSource = null;
        watchPath();
        releaseObservation();
    }

    @Override
    public boolean isBound() {
        return boundSource != null;
    }

    @Override
    public void bindBidirectional(Property<T> peer) {
        requireOpen();
        Objects.requireNonNull(peer, "peer");
        if (peer == this) throw new IllegalArgumentException("A property cannot bind to itself");
        if (endpoint.linkTo(peer) != null) return;
        if (isBound() || peer.isBound()) throw new IllegalStateException("A linked property is already bound");
        new BidirectionalLink<>(endpoint, peer).connect();
    }

    @Override
    public void unbindBidirectional(Property<T> peer) {
        Objects.requireNonNull(peer, "peer");
        BidirectionalLink<T> link = endpoint.linkTo(peer);
        if (link != null) link.disconnect();
    }

    BidirectionalLink.Endpoint<T> endpoint() {
        return endpoint;
    }

    boolean tracksListContents() {
        return false;
    }

    boolean hasActiveLeaf() {
        return active != null;
    }

    @Override
    public Object getBean() {
        Property<T> leaf = isDisposed() ? null : currentLeaf();
        return leaf == null ? null : leaf.getBean();
    }

    @Override
    public String getName() {
        return "";
    }

    @Override
    public void dispose() {
        unbind();
        endpoint.disconnectAll();
        super.dispose();
    }

    private Property<T> selectLeaf(S owner) {
        Property<T> leaf = owner == null ? null : selector.apply(owner);
        if (leaf == this) throw new IllegalArgumentException("A property cannot select itself");
        return leaf;
    }

    private Property<T> currentLeaf() {
        return isObserving() ? active : selectLeaf(root.getValue());
    }

    private void selectActiveLeaf() {
        active = null;
        activeOwner = root.getValue();
        Leaf<S, T> prepared = nextLeaf;
        nextLeaf = null;
        active = prepared != null && prepared.owner() == activeOwner ? prepared.property() : selectLeaf(activeOwner);
    }

    protected final Property<T> leafForContentBinding() {
        S owner = root.getValue();
        if (!isObserving()) return selectLeaf(owner);
        if (owner == activeOwner) return active;
        // Both ends can share a root whose invalidation has only reached one end so far.
        if (nextLeaf == null || nextLeaf.owner() != owner) nextLeaf = new Leaf<>(owner, selectLeaf(owner));
        return nextLeaf.property();
    }

    private void watchPath() {
        List<Observable> inputs = new ArrayList<>(4);
        inputs.add(root);
        if (active != null) {
            inputs.add(active);
            Observable contents = contentsDependency(active);
            if (contents != null) inputs.add(contents);
        }
        if (boundSource != null) inputs.add(boundSource);
        watch(inputs);
    }

    private boolean applyBoundValue() {
        T value = checkedValue(boundSource.getValue());
        if (active == null) return false;
        if (active == boundSource) throw new IllegalStateException("The bound source is the selected property");
        return writeTo(active, value);
    }

    private T checkedValue(T value) {
        return valueType == null ? value : valueType.cast(value);
    }

    private boolean writeTo(Property<T> leaf, T value) {
        T checked = checkedValue(value);
        if (leaf.isBound()) throw new IllegalStateException("The inner property is bound");
        T before = leaf.getValue();
        Property<T> previousWrite = writing;
        boolean previousInvalidation = writeInvalidated;
        writing = leaf;
        writeInvalidated = false;
        try {
            leaf.setValue(checked);
            leaf.getValue();
            return writeInvalidated;
        } catch (RuntimeException failure) {
            try {
                if (!Objects.equals(leaf.getValue(), before)) {
                    leaf.setValue(before);
                    leaf.getValue();
                }
            } catch (RuntimeException rollback) {
                if (failure != rollback) failure.addSuppressed(rollback);
            }
            throw failure;
        } finally {
            writing = previousWrite;
            writeInvalidated = previousInvalidation;
        }
    }

    private void publishChange(boolean switchedPath) {
        try {
            if (tracksListContents() && !switchedPath && isObserving()) watchPath();
        } finally {
            invalidate();
        }
        endpoint.propagate(!switchedPath);
    }

    private record Leaf<S, T>(S owner, Property<T> property) {
    }
}
