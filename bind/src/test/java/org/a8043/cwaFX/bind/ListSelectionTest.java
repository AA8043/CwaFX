package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;
import javafx.collections.ObservableSet;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ListSelectionTest {
    @Test
    void observesElementPropertiesMembershipAndListReplacement() {
        var shared = new CountingProperty<>(2);
        var remaining = new CountingProperty<>(5);
        var one = new Row(shared);
        var two = new Row(shared);
        var three = new Row(remaining);
        var oldList = FXCollections.observableArrayList(one, two, three);
        var root = new SimpleObjectProperty<>(new Group(new SimpleListProperty<>(oldList)));
        ListSelection<Row, ObservableList<Row>> selection = CwaBind.select(root).selectList(Group::rowsProperty);
        var scores = selection.mapObservableElements(Row::scoreProperty);
        var total = scores.fold(() -> 0, Integer::sum);
        List<Integer> changes = new ArrayList<>();
        total.addListener((source, before, after) -> changes.add(after));

        assertEquals(1, shared.listeners());
        assertEquals(9, total.getValue());
        List<Integer> snapshot = scores.getValue();
        assertThrows(UnsupportedOperationException.class, () -> snapshot.add(7));
        shared.set(3);
        assertEquals(List.of(2, 2, 5), snapshot);
        oldList.removeFirst();
        assertEquals(1, shared.listeners());
        oldList.removeFirst();
        assertEquals(0, shared.listeners());
        shared.set(12);

        var newList = FXCollections.observableArrayList(one);
        root.get().rowsProperty().set(newList);
        assertEquals(0, remaining.listeners());
        assertEquals(1, shared.listeners());
        oldList.add(two);
        assertEquals(12, total.getValue());
        root.set(null);
        assertEquals(0, shared.listeners());
        newList.add(two);
        assertEquals(List.of(11, 8, 5, 12, 0), changes);
    }

    @Test
    void supportsExtractorsFilteringQuantifiersAndEmptyReductions() {
        var first = new Row(new CountingProperty<>(2));
        var second = new Row(new CountingProperty<>(1));
        var list = FXCollections.observableArrayList(first, second);
        var selection = CwaBind.list(list).observeElements(row -> new Observable[]{row.scoreProperty()});
        var evens = selection.filterElements(row -> row.scoreProperty().get() % 2 == 0)
            .mapElements(row -> row.scoreProperty().get());
        var count = evens.mapToInt(List::size);
        var reduced = evens.reduce(Integer::sum);
        List<Integer> counts = new ArrayList<>();
        count.addListener((observable, before, after) -> counts.add(after));
        assertEquals(1, first.scoreProperty().listeners());
        assertEquals(2, reduced.getValue());
        assertFalse(selection.allMatch(row -> row.scoreProperty().get() == 2).getValue());
        assertTrue(selection.anyMatch(row -> row.scoreProperty().get() == 1).getValue());
        assertTrue(selection.noneMatch(row -> row.scoreProperty().get() < 0).getValue());

        second.scoreProperty().set(4);
        FXCollections.reverse(list);
        assertEquals(List.of(4, 2), evens.getValue());
        assertEquals(6, reduced.getValue());
        list.clear();
        assertEquals(0, first.scoreProperty().listeners());
        assertEquals(0, second.scoreProperty().listeners());
        assertEquals(List.of(2, 0), counts);
        assertNull(reduced.getValue());
        assertTrue(selection.allMatch(row -> false).getValue());
        assertFalse(selection.anyMatch(row -> true).getValue());
        assertTrue(selection.noneMatch(row -> true).getValue());
    }

    @Test
    void mapsNullElementsAndNullObservableResults() {
        var empty = new Row(new CountingProperty<>(null));
        var filled = new Row(new CountingProperty<>(7));
        var source = FXCollections.observableArrayList(Arrays.asList(null, empty, filled));
        assertEquals(Arrays.asList(null, null, 7), CwaBind.list(source).mapObservableElements(Row::scoreProperty)
            .getValue());
        assertEquals(Arrays.asList(null, 1, 1), CwaBind.list(source).mapElements(row -> row == null ? null : 1)
            .getValue());
    }

    @Test
    void observesContentOnceWhenSelectingAnExistingListBinding() {
        var list = FXCollections.observableArrayList("a");
        var owner = new SimpleObjectProperty<>(CwaBind.list(list));
        var size = CwaBind.select(owner).selectList(binding -> binding).mapToInt(List::size);
        List<Integer> invalidations = new ArrayList<>();
        size.addListener((InvalidationListener) ignored -> invalidations.add(size.getValue()));

        list.add("b");

        assertEquals(List.of(2), invalidations);
    }

    @Test
    void observesPlainPropertiesHoldingCollectionsAndDetachesTheOldCollections() {
        var oldSet = FXCollections.observableSet("a");
        var sets = new SimpleObjectProperty<ObservableSet<String>>(oldSet);
        var oldMap = FXCollections.<String, Integer>observableHashMap();
        var maps = new SimpleObjectProperty<ObservableMap<String, Integer>>(oldMap);
        var owner = new SimpleObjectProperty<>(new CollectionsOwner(sets, maps));
        var setSize = CwaBind.select(owner).selectSet(CollectionsOwner::sets).mapToInt(ObservableSet::size);
        var mapSize = CwaBind.select(owner).selectMap(CollectionsOwner::maps).mapToInt(ObservableMap::size);
        List<Integer> setChanges = new ArrayList<>();
        List<Integer> mapChanges = new ArrayList<>();
        setSize.addListener((ignored, before, after) -> setChanges.add(after));
        mapSize.addListener((ignored, before, after) -> mapChanges.add(after));
        oldSet.add("b");
        oldMap.put("a", 1);
        sets.set(FXCollections.observableSet("c"));
        maps.set(FXCollections.observableHashMap());
        oldSet.clear();
        oldMap.clear();
        sets.get().add("d");
        maps.get().put("b", 2);
        assertEquals(List.of(2, 1, 2), setChanges);
        assertEquals(List.of(1, 0, 1), mapChanges);

        var lists = new SimpleObjectProperty<ObservableList<String>>(FXCollections.observableArrayList());
        var size = CwaBind.selectList(lists).mapToInt(List::size);
        List<Integer> invalidations = new ArrayList<>();
        size.addListener((InvalidationListener) ignored -> invalidations.add(size.getValue()));
        lists.get().add("a");
        lists.set(FXCollections.observableArrayList("b"));
        lists.get().clear();
        assertEquals(List.of(1, 1, 0), invalidations);
    }

    private record Row(CountingProperty<Integer> scoreProperty) {
    }

    private record Group(SimpleListProperty<Row> rowsProperty) {
    }

    private record CollectionsOwner(SimpleObjectProperty<ObservableSet<String>> sets,
                                    SimpleObjectProperty<ObservableMap<String, Integer>> maps) {
    }
}
