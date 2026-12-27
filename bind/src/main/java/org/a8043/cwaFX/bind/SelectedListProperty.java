package org.a8043.cwaFX.bind;

import javafx.collections.ObservableList;

/**
 * A writable list selection with bindings for both the list reference and its contents.
 *
 * @param <E> the element type
 */
public interface SelectedListProperty<E> extends SelectedProperty<ObservableList<E>>, ListSelection<E, ObservableList<E>> {
    /**
     * Copies the current contents to the peer and synchronizes subsequent edits in either direction.
     * @param peer the list to synchronize
     */
    void bindContentBidirectional(ObservableList<E> peer);

    /**
     * Removes the content binding to a list.
     * @param peer the list to disconnect
     */
    void unbindContentBidirectional(ObservableList<E> peer);

    /**
     * Links the current contents of both selections and follows changes to either selected list.
     * @param peer the other selected list property
     */
    void bindContentBidirectional(SelectedListProperty<E> peer);

    /**
     * Removes the content binding from both selections.
     * @param peer the other selected list property
     */
    void unbindContentBidirectional(SelectedListProperty<E> peer);
}
