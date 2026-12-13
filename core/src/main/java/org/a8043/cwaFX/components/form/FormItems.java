package org.a8043.cwaFX.components.form;

import javafx.collections.ModifiableObservableListBase;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** Validates a complete candidate list before publishing any changes. */
final class FormItems extends ModifiableObservableListBase<FormItem> {
    private final Form form;
    private final List<FormItem> values = new ArrayList<>();

    FormItems(Form form) { this.form = form; }

    /**
     * {@return the item at the specified index}
     *
     * @param index the zero-based item index
     * @throws IndexOutOfBoundsException if the index is outside this list
     */
    @Override public FormItem get(int index) { return values.get(index); }

    /**
     * {@return the number of items in this list}
     */
    @Override public int size() { return values.size(); }
    @Override protected void doAdd(int index, FormItem value) {
        List<FormItem> candidate = new ArrayList<>(values);
        candidate.add(index, value);
        form.validateItems(candidate);
        values.add(index, value);
    }
    @Override protected FormItem doSet(int index, FormItem value) {
        List<FormItem> candidate = new ArrayList<>(values);
        candidate.set(index, value);
        form.validateItems(candidate);
        return values.set(index, value);
    }
    @Override protected FormItem doRemove(int index) { return values.remove(index);
    }

    /**
     * Appends a batch after validating the resulting list.
     *
     * @param added the items to append
     * @return whether items were added
     * @throws IllegalArgumentException if the resulting list violates the form's item rules
     */
    @Override public boolean addAll(Collection<? extends FormItem> added) { return addAll(size(), added);
    }

    /**
     * Inserts a batch after validating the resulting list.
     *
     * @param index the zero-based insertion position
     * @param added the items to insert
     * @return whether items were added
     * @throws IllegalArgumentException if the resulting list violates the form's item rules
     * @throws IndexOutOfBoundsException if the position is outside this list
     */
    @Override public boolean addAll(int index, Collection<? extends FormItem> added) {
        List<FormItem> candidate = new ArrayList<>(values);
        candidate.addAll(index, added);
        form.validateItems(candidate);
        if (added.isEmpty()) return false;
        List<FormItem> copy = new ArrayList<>(added);
        beginChange();
        values.addAll(index, copy);
        modCount++;
        nextAdd(index, index + copy.size());
        endChange();
        return true;
    }

    /**
     * Validates and replaces the entire list, publishing the replacement in one change.
     *
     * @param replacement the proposed list contents
     * @return whether the item identities or their order changed
     * @throws IllegalArgumentException if the new list violates the form's item rules
     */
    @Override public boolean setAll(Collection<? extends FormItem> replacement) {
        List<FormItem> candidate = new ArrayList<>(replacement);
        form.validateItems(candidate);
        if (values.size() == candidate.size()) {
            boolean identical = true;
            for (int i = 0; i < size(); i++) identical &= values.get(i) == candidate.get(i);
            if (identical) return false;
        }
        List<FormItem> old = new ArrayList<>(values);
        beginChange();
        values.clear();
        values.addAll(candidate);
        modCount++;
        nextReplace(0, size(), old);
        endChange();
        return true;
    }

    /**
     * Sorts the items and publishes the new order as a list replacement when it changes.
     *
     * @param comparator the ordering strategy, or {@code null} for natural ordering
     */
    @Override public void sort(Comparator<? super FormItem> comparator) {
        List<FormItem> sorted = new ArrayList<>(values);
        sorted.sort(comparator);
        setAll(sorted);
    }
}
