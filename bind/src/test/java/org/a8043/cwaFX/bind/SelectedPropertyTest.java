package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SelectedPropertyTest {
    @Test
    void propagatesThroughChainsDiamondsAndCyclesWithOneNativeEntryPoint() {
        var nativePeer = new CountingProperty<>("initial");
        try (var first = CwaBind.selected(new SimpleStringProperty("initial"));
             var second = CwaBind.selected(new SimpleStringProperty("initial"));
             var last = CwaBind.selected(new SimpleStringProperty("initial"))) {
            first.bindBidirectional(nativePeer);
            second.bindBidirectional(nativePeer);
            first.bindBidirectional(last);
            second.bindBidirectional(last);
            assertEquals(1, nativePeer.listeners());

            List<String> writes = new ArrayList<>();
            last.onChange(writes::add);
            nativePeer.set("through the diamond");
            assertEquals("through the diamond", first.getValue());
            assertEquals("through the diamond", second.getValue());
            assertEquals(List.of("through the diamond"), writes);

            first.bindBidirectional(second);
            last.setValue("around the cycle");
            assertEquals("around the cycle", nativePeer.getValue());
            assertEquals("around the cycle", second.getValue());
            first.unbindBidirectional(nativePeer);
            assertEquals(1, nativePeer.listeners());
        }
        assertEquals(0, nativePeer.listeners());
    }

    @Test
    void usesReadBackValuesAndContinuesPastARejectedBranch() {
        var source = new SimpleObjectProperty<Number>(1);
        var restricted = new SimpleObjectProperty<Number>(1) {
            @Override
            public void set(Number value) {
                if (value.intValue() == 3) throw new IllegalArgumentException("Rejected value");
                super.set(value);
            }
        };
        var accepted = new SimpleObjectProperty<Number>(1);
        try (var start = CwaBind.selected(source);
             var coercing = CwaBind.selected(new SimpleIntegerProperty(1));
             var guarded = CwaBind.selected(restricted);
             var end = CwaBind.selected(accepted)) {
            start.bindBidirectional(coercing);
            coercing.bindBidirectional(guarded);
            coercing.bindBidirectional(end);
            assertThrows(IllegalArgumentException.class, () -> start.setValue(3.5));
            assertEquals(3.5, start.getValue());
            assertEquals(1, guarded.getValue());
            assertEquals(3, end.getValue());
            start.setValue(4.5);
            assertEquals(4, guarded.getValue());
            assertEquals(4, end.getValue());
        }
    }

    @Test
    void reportsTheBeanOfTheActiveInnerProperty() {
        var first = new Object();
        var second = new Object();
        var owner = new SimpleObjectProperty<>(new SimpleStringProperty(first, "one"));
        try (var selection = CwaBind.select(owner).selectProperty(property -> property)) {
            assertSame(first, selection.getBean());
            selection.addListener((InvalidationListener) ignored -> {});
            owner.set(new SimpleStringProperty(second, "two"));
            assertSame(second, selection.getBean());
            owner.set(null);
            assertNull(selection.getBean());
        }
    }

    @Test
    void writesToTheCurrentLeafAndChecksThePathAndType() {
        var first = new CountingProperty<>("first");
        var second = new CountingProperty<>("second");
        var owner = new SimpleObjectProperty<>(new Row(first));
        SelectedProperty<String> selected = CwaBind.select(owner).selectProperty(String.class, Row::valueProperty);

        selected.setValue("edited");
        assertEquals("edited", first.get());
        owner.set(new Row(second));
        assertThrows(ClassCastException.class, () -> writeRaw(selected, 10));
        selected.setValue(null);
        assertNull(second.get());
        second.bind(first);
        assertThrows(IllegalStateException.class, () -> selected.setValue("bound"));
        owner.set(null);
        assertNull(selected.getValue());
        assertThrows(IllegalStateException.class, () -> selected.setValue("missing"));
        assertEquals("edited", first.get());
    }

    @Test
    void bindsOneWayAcrossPathSwitchesAndLapses() {
        var first = new CountingProperty<>("first");
        var second = new CountingProperty<>("second");
        var owner = new SimpleObjectProperty<>(new Row(first));
        var selected = CwaBind.select(owner).selectProperty(Row::valueProperty);
        var source = new CountingProperty<>("source");
        var observer = new SimpleStringProperty();
        observer.bind(selected);
        selected.bind(source);

        assertTrue(selected.isBound());
        assertEquals("source", first.get());
        assertEquals("source", observer.get());
        first.set("external change");
        assertEquals("source", first.get());
        assertThrows(IllegalStateException.class, () -> selected.setValue("direct edit"));
        owner.set(null);
        assertEquals(0, first.listeners());
        assertNull(observer.get());
        source.set("while missing");
        owner.set(new Row(second));
        assertEquals("while missing", second.get());
        assertEquals("while missing", observer.get());
        assertEquals("source", first.get());
        selected.unbind();
        assertEquals(0, source.listeners());
        source.set("after unbind");
        assertEquals("while missing", second.get());
        selected.setValue("direct edit");
        assertEquals("direct edit", observer.get());
        observer.unbind();
        assertEquals(0, second.listeners());
    }

    @Test
    void synchronizesBothWaysAndResumesWithTheNewInnerValue() {
        var first = new CountingProperty<>("first");
        var second = new CountingProperty<>("second");
        var owner = new SimpleObjectProperty<>(new Row(first));
        var selected = CwaBind.select(owner).selectProperty(Row::valueProperty);
        var peer = new CountingProperty<>("peer");
        CwaBind.bindBidirectional(selected, peer);
        selected.bindBidirectional(peer);
        assertEquals(1, peer.listeners());
        assertEquals("first", peer.get());

        peer.set("from peer");
        assertEquals("from peer", first.get());
        first.set("from inner");
        assertEquals("from inner", peer.get());
        owner.set(null);
        assertNull(selected.getValue());
        assertEquals(0, first.listeners());
        assertEquals("from inner", peer.get());
        peer.set("while missing");
        owner.set(new Row(second));
        assertEquals("second", peer.get());
        assertEquals("from inner", first.get());
        peer.set("after recovery");
        assertEquals("after recovery", second.get());

        CwaBind.unbindBidirectional(selected, peer);
        assertEquals(0, peer.listeners());
        assertEquals(0, second.listeners());
        peer.set("unbound");
        assertEquals("after recovery", second.get());
    }

    @Test
    void canUnlinkFromEitherSelectionAndDisposeWhileThePathIsMissing() {
        var first = new CountingProperty<>("first");
        var second = new CountingProperty<>("second");
        var selected = CwaBind.select(new SimpleObjectProperty<>(new Row(first))).selectProperty(Row::valueProperty);
        var otherOwner = new SimpleObjectProperty<Row>();
        var other = CwaBind.select(otherOwner).selectProperty(Row::valueProperty);
        selected.bindBidirectional(other);
        otherOwner.set(new Row(second));
        assertEquals("second", first.get());
        other.unbindBidirectional(selected);
        assertEquals(0, first.listeners());
        assertEquals(0, second.listeners());
        otherOwner.set(null);
        var peer = new CountingProperty<>("peer");
        other.bindBidirectional(peer);
        other.dispose();
        assertEquals(0, peer.listeners());
        otherOwner.set(new Row(second));
        assertEquals("peer", peer.get());
        assertThrows(IllegalStateException.class, () -> other.setValue("disposed"));
    }

    @Test
    void rollsBackRejectedPeerEditsAndKeepsTheLinkUsable() {
        var guarded = new SimpleStringProperty("initial") {
            @Override
            public void set(String value) {
                if ("rejected".equals(value)) throw new IllegalArgumentException("Rejected value");
                super.set(value);
            }
        };
        var selected = CwaBind.select(new SimpleObjectProperty<>(guarded)).selectProperty(property -> property);
        var peer = new SimpleStringProperty();
        var failures = new ArrayList<Throwable>();
        selected.bindBidirectional(peer);

        Thread thread = Thread.currentThread();
        var previousHandler = thread.getUncaughtExceptionHandler();
        thread.setUncaughtExceptionHandler((ignored, failure) -> failures.add(failure));
        try {
            peer.set("rejected");
            // The link must re-arm the peer listener during rollback without an external read.
            peer.set("accepted");
        } finally {
            thread.setUncaughtExceptionHandler(previousHandler);
        }

        assertInstanceOf(IllegalArgumentException.class, failures.getFirst());
        assertEquals(1, failures.size());
        assertEquals("accepted", guarded.get());
        assertEquals("accepted", peer.get());
    }

    @Test
    void usesTheActualValueOfANativeNumericProperty() {
        var inner = new SimpleIntegerProperty(1);
        var owner = new SimpleObjectProperty<>(inner);
        SelectedProperty<Number> selected = CwaBind.select(owner).selectProperty(Number.class, value -> value);
        var peer = new SimpleObjectProperty<Number>(5.5);
        selected.bindBidirectional(peer);
        assertEquals(1, peer.get());
        peer.set(3.5);
        assertEquals(3, inner.get());
        assertEquals(List.of(3, 3), List.of(peer.get(), selected.getValue()));
    }

    @Test
    void equalNumericWritesFollowTheNativePropertyInvalidationSemantics() {
        var inner = new SimpleIntegerProperty(1000);
        var owner = new SimpleObjectProperty<>(inner);
        SelectedProperty<Number> selected = CwaBind.select(owner).selectProperty(value -> value);
        List<Number> invalidations = new ArrayList<>();
        selected.addListener((InvalidationListener) ignored -> invalidations.add(selected.getValue()));
        selected.setValue(1000);
        selected.setValue(1001);
        selected.setValue(1001);

        assertEquals(List.of(1001), invalidations);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void writeRaw(SelectedProperty property, Object value) {
        property.setValue(value);
    }

    private record Row(CountingProperty<String> valueProperty) {
    }
}
