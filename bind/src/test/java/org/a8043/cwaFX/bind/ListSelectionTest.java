package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleMapProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleSetProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;
import javafx.collections.ObservableSet;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ListSelectionTest {
    @Test
    void nativeCollectionPropertiesForwardExactlyOneInvalidationForContentChanges() {
        var list = new SimpleListProperty<>(FXCollections.observableArrayList("a"));
        var set = new SimpleSetProperty<>(FXCollections.observableSet("a"));
        var map = new SimpleMapProperty<>(FXCollections.<String, Integer>observableHashMap());
        var owner = CwaBind.constant("owner");
        try (var listSize = CwaBind.selectList(list).size();
             var setSize = owner.selectSet(ignored -> set).mapToInt(ObservableSet::size);
             var mapSize = owner.selectMap(ignored -> map).mapToInt(ObservableMap::size)) {
            List<Integer> invalidations = new ArrayList<>();
            List.of(listSize, setSize, mapSize).forEach(size ->
                size.addListener((InvalidationListener) ignored -> invalidations.add(size.getValue())));

            list.add("b");
            set.add("b");
            map.put("b", 1);

            assertEquals(List.of(2, 2, 1), invalidations);
        }
    }

    @Test
    void derivesOrderedSnapshotsAndScalarResultsFromCurrentListContents() {
        var list = FXCollections.observableArrayList(3, null, 1, 3, 2);
        var selection = CwaBind.list(list);
        assertEquals(5, selection.size().getValue());
        assertFalse(selection.isEmpty().getValue());
        assertEquals(3, selection.first().getValue());
        assertEquals(2, selection.last().getValue());
        assertEquals(1, selection.findFirst(value -> value != null && value < 2).getValue());
        assertEquals(1, selection.indexOf(null).getValue());
        assertEquals(-1, selection.indexOf(8).getValue());
        assertTrue(selection.contains(null).getValue());
        assertNull(selection.elementAt(-1).getValue());
        assertNull(selection.elementAt(5).getValue());
        assertThrows(IllegalArgumentException.class, () -> selection.take(-1));
        assertThrows(IllegalArgumentException.class, () -> selection.skip(-1));

        assertEquals(Arrays.asList(1, 2, 3, 3, null), selection.sorted().getValue());
        assertEquals(Arrays.asList(3, 3, 2, 1, null),
            selection.sortedBy(value -> value == null ? null : -value).getValue());
        assertEquals(Arrays.asList(3, null, 1, 2), selection.distinct().getValue());
        assertEquals(Arrays.asList(3, null), selection.take(2).getValue());
        assertEquals(List.of(1, 3, 2), selection.skip(2).getValue());
        assertEquals(List.of(3, -3, 1, -1, 3, -3, 2, -2),
            selection.concatMap(value -> value == null ? null : List.of(value, -value)).getValue());
        assertEquals(Arrays.asList(3, null, 1, 2), new ArrayList<>(selection.toSet().getValue()));
        assertEquals(1, selection.min(Comparator.nullsLast(Comparator.naturalOrder())).getValue());
        assertEquals(3, selection.max(Comparator.nullsFirst(Comparator.naturalOrder())).getValue());
        assertEquals(9.0, selection.sum(value -> value == null ? 0 : value).getValue());

        assertThrows(IllegalStateException.class, () -> selection.toMap(value -> value, value -> value).getValue());
        var map = selection.toMap(value -> value, value -> value == null ? 0 : value, Integer::sum).getValue();
        assertEquals(Arrays.asList(3, null, 1, 2), new ArrayList<>(map.keySet()));
        assertEquals(6, map.get(3));
        assertThrows(UnsupportedOperationException.class, () -> map.put(0, 0));
        assertThrows(UnsupportedOperationException.class, () -> selection.sorted().getValue().clear());
        list.clear();
        assertEquals(0.0, selection.sum(Integer::doubleValue).getValue());
        assertNull(selection.first().getValue());
        assertEquals(Map.of(), selection.toMap(value -> value, value -> value).getValue());

        var missing = CwaBind.<ObservableList<Integer>>empty();
        assertTrue(CwaBind.selectList(missing).isEmpty().getValue());
        assertFalse(CwaBind.selectList(missing).contains(null).getValue());
    }

    @Test
    void contentBindingFollowsEqualReferenceReplacementsAndPausesOnMissingPaths() {
        var leftList = FXCollections.observableArrayList("a", "b");
        var rightList = FXCollections.observableArrayList("peer");
        var leftLeaf = new SimpleObjectProperty<>(leftList);
        var rightLeaf = new SimpleListProperty<>(rightList);
        var root = new SimpleObjectProperty<>(leftLeaf);
        try (var left = CwaBind.select(root).selectListProperty(property -> property);
             var right = CwaBind.selectedList(rightLeaf)) {
            var size = left.size();
            List<Integer> sizes = new ArrayList<>();
            size.onChange(sizes::add);
            left.bindContentBidirectional(right);
            assertEquals(List.of("a", "b"), rightList);
            assertSame(leftList, leftLeaf.get());
            assertSame(rightList, rightLeaf.get());
            FXCollections.reverse(rightList);
            assertEquals(List.of("b", "a"), leftList);

            var replacement = FXCollections.observableArrayList(leftList);
            leftLeaf.set(replacement);
            leftList.add("obsolete");
            rightList.add("current");
            assertEquals(List.of("b", "a", "current"), replacement);
            assertEquals(List.of(3), sizes);

            root.set(null);
            rightList.add("while missing");
            assertEquals(3, replacement.size());
            var restored = FXCollections.observableArrayList("restored");
            root.set(new SimpleObjectProperty<>(restored));
            assertEquals(List.of("restored"), rightList);

            var rightReplacement = FXCollections.observableArrayList("from right");
            rightLeaf.set(rightReplacement);
            assertEquals(List.of("from right"), restored);
            right.unbindContentBidirectional(left);
            rightReplacement.clear();
            assertEquals(List.of("from right"), restored);
            size.close();
        }
    }

    @Test
    void supportsSharedListsContentCyclesAndCleanupAfterRejectedTargets() {
        var first = FXCollections.observableArrayList("a");
        var second = FXCollections.observableArrayList("b");
        var raw = FXCollections.observableArrayList("raw");
        try (var left = CwaBind.selectedList(new SimpleListProperty<>(first));
             var right = CwaBind.selectedList(new SimpleListProperty<>(second))) {
            left.bindContentBidirectional(first);
            left.bindContentBidirectional(right);
            right.bindContentBidirectional(raw);
            left.bindContentBidirectional(raw);
            raw.add("from raw");
            assertEquals(List.of("a", "from raw"), first);
            assertEquals(first, second);

            var rejecting = FXCollections.unmodifiableObservableList(FXCollections.observableArrayList("fixed"));
            assertThrows(UnsupportedOperationException.class, () -> left.bindContentBidirectional(rejecting));
            first.setAll("after rejection");
            assertEquals(first, second);
            assertEquals(first, raw);
        }
        first.add("after closing");
        assertEquals(List.of("after rejection"), raw);
    }

    @Test
    void selectionsSharingOneLeafLeaveItsFormerListAlone() {
        var old = FXCollections.observableArrayList("old");
        var replacement = FXCollections.observableArrayList("new");
        var leaf = new SimpleListProperty<>(old);
        try (var first = CwaBind.selectedList(leaf); var second = CwaBind.selectedList(leaf)) {
            first.bindContentBidirectional(second);
            leaf.set(replacement);
            assertEquals(List.of("old"), old);
            assertSame(replacement, second.getValue());
        }
    }

    @Test
    void replacesBothEndsTogetherWhenContentSelectionsShareARoot() {
        record Pair(SimpleListProperty<String> left, SimpleListProperty<String> right) {}
        var oldLeft = new SimpleListProperty<>(FXCollections.observableArrayList("old left"));
        var oldRight = new SimpleListProperty<>(FXCollections.observableArrayList("old right"));
        var path = new SimpleObjectProperty<>(new Pair(oldLeft, oldRight));
        try (var root = CwaBind.select(path);
             var left = root.selectListProperty(Pair::left);
             var right = root.selectListProperty(Pair::right)) {
            left.bindContentBidirectional(right);
            var newLeft = new SimpleListProperty<>(FXCollections.observableArrayList("new left"));
            var newRight = new SimpleListProperty<>(FXCollections.observableArrayList("new right"));
            path.set(new Pair(newLeft, newRight));
            assertEquals(List.of("old left"), oldRight.get());
            assertEquals(List.of("new left"), newRight.get());
            newRight.add("still connected");
            assertEquals(List.of("new left", "still connected"), newLeft.get());
        }
    }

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
