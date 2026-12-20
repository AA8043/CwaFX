package org.a8043.cwaFX.navigation;

import javafx.scene.Node;
import org.a8043.cwaFX.container.BeanKey;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Registry of FXML pages available to windows in the application.
 */
public class PageRegistry {
    private final Map<String, Entry> pages = new ConcurrentHashMap<>();

    private record Entry(PageDefinition definition, BooleanSupplier visible) {
    }

    public void register(String name, Node node, Object controller) {
        String normalizedName = normalize(name);
        PageDefinition definition = new PageDefinition(normalizedName,
            Objects.requireNonNull(node, "The page node must not be null."), controller);
        insert(new Entry(definition, () -> true));
    }

    public void registerFactory(String name, Supplier<PageDefinition> factory) {
        String normalizedName = normalize(name);
        insert(new Entry(new PageDefinition(normalizedName, factory), () -> true));
    }

    /** Reserves a factory for a container lifecycle until its companion bean commits. */
    public Reservation reserveFactory(String name, Supplier<PageDefinition> factory, BooleanSupplier visible) {
        Entry entry = new Entry(new PageDefinition(normalize(name), factory), Objects.requireNonNull(visible));
        insert(entry);
        return new Reservation(entry);
    }

    private void insert(Entry entry) {
        String name = entry.definition().getName();
        if (pages.putIfAbsent(name, entry) != null) {
            throw new IllegalStateException("A page named '" + name + "' is already registered.");
        }
    }

    /** A reservation can only commit or discard the entry it inserted. */
    public final class Reservation {
        private final Entry entry;

        private Reservation(Entry entry) {
            this.entry = entry;
        }

        public void commit() {
            pages.replace(entry.definition().getName(), entry, new Entry(entry.definition(), () -> true));
        }

        public void discard() {
            pages.remove(entry.definition().getName(), entry);
        }
    }

    public PageDefinition get(String name) {
        String normalizedName = normalize(name);
        Entry entry = pages.get(normalizedName);
        if (entry == null || !entry.visible().getAsBoolean()) {
            throw new IllegalArgumentException("No page named '" + normalizedName + "' is registered.");
        }
        return entry.definition();
    }

    private static String normalize(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("The page name must not be blank.");
        }
        return new BeanKey(Node.class, name).getName();
    }
}
