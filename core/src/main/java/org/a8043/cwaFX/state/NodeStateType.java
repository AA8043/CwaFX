package org.a8043.cwaFX.state;

import javafx.scene.Node;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Service;

import java.util.Map;

/**
 * Defines the state that {@link NodesStateRecorder} captures and restores for a JavaFX node type.
 * Register a custom implementation as a singleton {@link Bean} and mark it with {@link Service}.
 * The service must be usable after dependency injection, since other beans may register nodes during
 * their initializers. The recorder calls all methods on the JavaFX Application Thread.
 *
 * @param <T> the node type handled by this implementation
 */
public interface NodeStateType<T extends Node> {
    /**
     * Returns the non-null class that defines the scope of this state type, including subclasses.
     * The recorder selects the most specific matching class for each node.
     *
     * @return the node class handled by this implementation
     */
    Class<T> getType();

    /**
     * Restores a saved snapshot to a node. Validate values before changing the node and ignore
     * missing or incompatible values so snapshots from earlier versions can be read safely.
     * Read numeric values as {@link Number}, since their Java type can change after a JSON round trip.
     *
     * @param state a read-only snapshot previously produced for this state type
     * @param node  the node being registered
     */
    void apply(Map<String, Object> state, T node);

    /**
     * Reads the current state without modifying the node. This method may run while the node is
     * detached or its window is hidden, and may be called repeatedly during the node's lifetime.
     * Values must be JSON-compatible strings, booleans, finite numbers, nulls, lists, or nested
     * maps with string keys. The recorder takes a recursive copy of the returned data.
     *
     * @param node the node to inspect
     * @return a non-null map of state values keyed by name
     */
    Map<String, Object> capture(T node);
}
