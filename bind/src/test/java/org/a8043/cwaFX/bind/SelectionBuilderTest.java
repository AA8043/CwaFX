package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.beans.property.Property;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SelectionBuilderTest {
    @Test
    void followsOnlyTheCurrentPathAndRewiresEqualOwners() {
        var oldCity = new CountingProperty<>("Paris");
        var newCity = new CountingProperty<>("Paris");
        var oldAddress = new CountingProperty<>(new Address(oldCity));
        var newAddress = new CountingProperty<>(new Address(newCity));
        var oldPerson = new Person(oldAddress);
        var newPerson = new Person(newAddress);
        assertEquals(oldPerson, newPerson);
        var root = new CountingProperty<>(oldPerson);

        SelectionBuilder<String> selection = CwaBind.select(root)
            .then(Person::addressProperty)
            .selectObject(Address::cityProperty);
        var rendered = new SimpleStringProperty();
        var displayCity = selection.defaultIfNull("(unknown)");
        var nativeBinding = Bindings.createStringBinding(() -> "City: " + displayCity.getValue(), displayCity);
        rendered.bind(nativeBinding);

        assertFalse(selection instanceof Property<?>);
        assertEquals("City: Paris", rendered.get());
        root.set(newPerson);
        assertEquals(0, oldAddress.listeners());
        assertEquals(0, oldCity.listeners());
        assertEquals(1, newAddress.listeners());
        assertEquals(1, newCity.listeners());
        oldCity.set("Dublin");
        assertEquals("City: Paris", rendered.get());
        newCity.set("Rome");
        assertEquals("City: Rome", rendered.get());
        newAddress.set(null);
        assertEquals(0, newCity.listeners());
        assertEquals("City: (unknown)", rendered.get());
        newAddress.set(new Address(oldCity));
        assertEquals("City: Dublin", rendered.get());
        root.set(null);
        assertEquals(0, newAddress.listeners());
        assertEquals(0, oldCity.listeners());
        assertEquals("City: (unknown)", rendered.get());

        rendered.unbind();
        nativeBinding.dispose();
        assertEquals(0, root.listeners());
    }

    @Test
    void cachesObservedMapsAndRecomputesLazily() {
        var source = new CountingProperty<>("abc");
        var calls = new AtomicInteger();
        var length = CwaBind.select(source).mapToInt(value -> {
            calls.incrementAndGet();
            return value.length();
        });
        InvalidationListener listener = ignored -> {
        };
        length.addListener(listener);
        int initialCalls = calls.get();
        assertEquals(3, length.getValue());
        assertTrue(length.isValid());

        source.set("abcd");
        source.set("abcde");
        assertFalse(length.isValid());
        assertEquals(initialCalls, calls.get());
        assertEquals(5, length.getValue());
        assertEquals(5, length.getValue());
        assertEquals(initialCalls + 1, calls.get());

        length.removeListener(listener);
        assertEquals(0, source.listeners());
        source.set(null);
        assertNull(length.getValue());
        assertEquals(initialCalls + 1, calls.get());
    }

    @Test
    void filterRetainsPassingValuesBeforeAndBetweenObservers() {
        var source = new CountingProperty<>(-1);
        var filtered = CwaBind.select(source).filter(value -> value > 0);
        assertNull(filtered.getValue());
        source.set(2);
        source.set(-2);
        assertEquals(2, filtered.getValue());

        List<Integer> values = new ArrayList<>();
        var distinct = filtered.distinctUntilChanged();
        AtomicInteger invalidations = new AtomicInteger();
        distinct.addListener((InvalidationListener) ignored -> invalidations.incrementAndGet());
        distinct.addListener((ignored, before, after) -> values.add(after));
        source.set(2);
        source.set(null);
        source.set(3);
        source.set(-3);
        source.set(3);
        assertEquals(List.of(3), values);
        assertEquals(1, invalidations.get());
        assertEquals("3", filtered.mapToString().getValue());
        assertTrue(filtered.mapToBoolean(value -> value > 2).getValue());

        distinct.dispose();
        filtered.dispose();
        assertEquals(0, source.listeners());
    }

    @Test
    void listensOnlyToTheSelectedConditionalBranchAndTreatsNullAsFalse() {
        var condition = new CountingProperty<Boolean>(null);
        var first = new CountingProperty<>("yes");
        var second = new CountingProperty<>("no");
        var selected = CwaBind.select(first).selectByCondition(condition, second);
        List<String> values = new ArrayList<>();
        selected.addListener((ignored, before, after) -> values.add(after));

        assertEquals("no", selected.getValue());
        assertEquals(0, first.listeners());
        assertEquals(1, second.listeners());
        condition.set(true);
        assertEquals(1, first.listeners());
        assertEquals(0, second.listeners());
        second.set("later");
        first.set("active");
        condition.set(null);
        assertEquals(List.of("yes", "active", "later"), values);
        selected.dispose();
        assertEquals(0, condition.listeners());
        assertEquals(0, second.listeners());
    }

    @Test
    void retainsNativeSuspensionSemanticsForTheSingleArgumentWhen() {
        var source = new SimpleStringProperty("initial");
        var enabled = new SimpleObjectProperty<>(true);
        SelectionBuilder<String> gated = CwaBind.select(source).when(enabled);
        List<String> values = new ArrayList<>();
        gated.addListener((observable, before, after) -> values.add(after));
        enabled.set(false);
        source.set("deferred");
        assertEquals("initial", gated.getValue());
        enabled.set(true);
        assertEquals(List.of("deferred"), values);
    }

    @Test
    void combinesInOrderAndDeduplicatesDependenciesByIdentity() {
        var first = new CountingProperty<>("a");
        var second = new CountingProperty<>("b");
        var combination = CwaBind.combineLatest(List.of(first, second, first), values -> String.join("", values));
        var binary = CwaBind.combine(first, first, String::concat);
        List<String> values = new ArrayList<>();
        combination.addListener((ignored, before, after) -> values.add(after));
        binary.addListener((InvalidationListener) ignored -> {
        });

        assertEquals(2, first.listeners());
        assertEquals(1, second.listeners());
        assertEquals("aba", combination.getValue());
        assertEquals("aa", binary.getValue());
        first.set("c");
        second.set(null);
        first.set("d");
        second.set("e");
        assertEquals(Arrays.asList("cbc", null, "ded"), values);
        assertEquals("dd", binary.getValue());

        binary.dispose();
        combination.dispose();
        assertEquals(0, first.listeners());
        assertEquals(0, second.listeners());
    }

    @Test
    void resolvesTheSelectedItemAndEvaluatesFallbacksOnlyForNull() {
        var selectedItem = new SimpleObjectProperty<Address>();
        var fallbacks = new AtomicInteger();
        var name = CwaBind.select(selectedItem).flatMap(Address::cityProperty)
            .orElseGet(() -> "placeholder " + fallbacks.incrementAndGet());
        assertEquals("placeholder 1", name.getValue());
        selectedItem.set(new Address(new CountingProperty<>("Rome")));
        assertEquals("Rome", name.getValue());
        assertEquals(1, fallbacks.get());
    }

    private record Address(CountingProperty<String> cityProperty) {
    }

    private record Person(CountingProperty<Address> addressProperty) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Person;
        }

        @Override
        public int hashCode() {
            return Person.class.hashCode();
        }
    }
}
