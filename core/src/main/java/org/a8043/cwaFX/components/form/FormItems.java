package org.a8043.cwaFX.components.form;

import javafx.collections.ModifiableObservableListBase;

import java.util.*;

/** Validates a complete candidate list before publishing any changes. */
final class FormItems extends ModifiableObservableListBase<FormItem> {
    private final Form form;
    private final List<FormItem> values = new ArrayList<>();

    FormItems(Form form) { this.form = form; }
    @Override public FormItem get(int index) { return values.get(index); }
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
    @Override protected FormItem doRemove(int index) { return values.remove(index); }

    @Override public boolean addAll(Collection<? extends FormItem> added) { return addAll(size(), added); }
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

    @Override public void sort(Comparator<? super FormItem> comparator) {
        List<FormItem> sorted = new ArrayList<>(values);
        sorted.sort(comparator);
        setAll(sorted);
    }
}
