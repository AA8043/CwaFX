package org.a8043.cwaFX.state;

import cn.hutool.json.JSONConfig;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.SplitPane;
import javafx.stage.Window;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.config.ConfigurationFile;
import org.a8043.cwaFX.config.JsonFileStore;

import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;

/**
 * Records and restores JavaFX node state. Obtain this built-in bean by type or by the name
 * {@code NodesStateRecorder}. A node's name identifies its state in {@code nodesState.json} in the
 * application's settings directory. State is saved to disk on normal application shutdown.
 *
 * <p>The recorder holds nodes weakly. It takes a snapshot when a node leaves its scene or its window
 * is hidden, so the snapshot remains available even after the node is collected. Register a
 * {@link SplitPane} after adding its items so its saved divider positions can be restored. For other
 * node classes, register a {@link NodeStateType} service. Make subsequent changes to managed nodes
 * and their scene membership on the JavaFX Application Thread.
 */
@Slf4j
public final class NodesStateRecorder {
    /**
     * Reserved configuration filename for node snapshots.
     */
    public static final String FILE_NAME = "nodesState.json";
    private static final StackWalker CALLERS = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final NodeStateType<SplitPane> SPLIT_PANE = new SplitPaneStateType();

    private final CwaFX app;
    private final ConfigurationFile file;
    private final Map<String, Snapshot> snapshots = new LinkedHashMap<>();
    private final Map<String, ManagedNode<?>> managed = new LinkedHashMap<>();
    private final Map<String, Integer> automaticNumbers = new HashMap<>();
    private boolean changed;
    private boolean closed;

    /**
     * Creates a recorder for an application; normally obtained as a built-in bean.
     */
    public NodesStateRecorder(CwaFX app) {
        this.app = app;
        file = app.getConfig().configurationFile(FILE_NAME);
        load();
    }

    /**
     * Manages a node under a case-sensitive name and applies the latest snapshot for the matching
     * state type. When another node currently uses the name, its state is captured before the new
     * node takes over the registration. Re-registering the same name and node has no effect.
     * If no state type matches, the recorder logs a warning and leaves the registration unchanged.
     * Errors from capturing or applying state are logged and the last valid snapshot is retained.
     *
     * @param name the non-blank name used for lookup and restoration across runs
     * @param node the node to manage
     * @throws NullPointerException     if the name or node is null
     * @throws IllegalArgumentException if the name is blank
     * @throws IllegalStateException    if called outside the JavaFX Application Thread or during
     *                                  shutdown, or multiple application services handle the same node class
     */
    public void manage(String name, Node node) {
        requireRegistration();
        checkName(name);
        Objects.requireNonNull(node, "node");
        ManagedNode<?> previous = managed.get(name);
        if (previous != null && previous.node.get() == node) return;
        NodeStateType<?> type = findType(node);
        if (type == null) {
            warnUnsupported(name, node);
            return;
        }
        register(name, node, type, previous);
    }

    /**
     * Manages a node under a name derived from the direct caller's simple class name and source
     * line, such as {@code MainView:42}. The second successful registration for that base name
     * uses {@code MainView:42-2}, and later ones use successive numbers. Names already registered
     * in the current run are skipped. Missing line numbers use {@code -1}; anonymous classes use
     * the unqualified binary class name.
     *
     * <p>Source edits and changes in registration order can change these names. Use
     * {@link #manage(String, Node)} for names that must survive those changes.
     *
     * @param node the node to manage
     * @throws NullPointerException  if the node is null
     * @throws IllegalStateException if called outside the JavaFX Application Thread or during
     *                               shutdown, or multiple application services handle the same node class
     */
    public void manage(Node node) {
        requireRegistration();
        Objects.requireNonNull(node, "node");
        StackWalker.StackFrame caller = CALLERS.walk(frames -> frames.skip(1).findFirst().orElseThrow());
        String simpleName = caller.getDeclaringClass().getSimpleName();
        if (simpleName.isEmpty()) {
            String binaryName = caller.getClassName();
            simpleName = binaryName.substring(binaryName.lastIndexOf('.') + 1);
        }
        String base = simpleName + ":" + Math.max(-1, caller.getLineNumber());
        NodeStateType<?> type = findType(node);
        if (type == null) {
            warnUnsupported(base, node);
            return;
        }
        int number = automaticNumbers.getOrDefault(base, 0);
        String name;
        do {
            number++;
            name = number == 1 ? base : base + "-" + number;
        } while (managed.containsKey(name));
        automaticNumbers.put(base, number);
        register(name, node, type, null);
    }

    /**
     * Gets the current state of a managed node or its last valid snapshot. A snapshot loaded at
     * startup can be queried before the corresponding node is registered. If a new capture fails,
     * the most recent valid snapshot for the node's state type is returned, when available.
     * The returned map and its nested collections are read-only and unaffected by later captures.
     *
     * @param name the non-blank name used to register the node
     * @return a snapshot of the state, or {@code null} when there is no usable state for the name
     * @throws NullPointerException     if the name is null
     * @throws IllegalArgumentException if the name is blank
     * @throws IllegalStateException    if called outside the JavaFX Application Thread
     */
    public Map<String, Object> getState(String name) {
        requireFxThread();
        checkName(name);
        ManagedNode<?> registration = managed.get(name);
        if (registration != null) registration.capture();
        Snapshot snapshot = snapshots.get(name);
        return snapshot != null && (registration == null || registration.typeName.equals(snapshot.type()))
            ? snapshot.state() : null;
    }

    private void load() {
        JSONObject saved = JsonFileStore.readConfiguration(file, app, NodesStateRecorder.class);
        RuntimeException invalidEntry = null;
        for (var entry : saved.entrySet()) {
            try {
                if (!(entry.getValue() instanceof Map<?, ?> record)
                    || !(record.get("type") instanceof String type) || type.isBlank()
                    || !(record.get("state") instanceof Map<?, ?> state)) {
                    throw new IllegalArgumentException("Expected a type and a state object");
                }
                checkName(entry.getKey());
                snapshots.put(entry.getKey(), new Snapshot(type, copyState(state)));
            } catch (RuntimeException failure) {
                log.warn("Ignoring invalid node state for '{}'", entry.getKey(), failure);
                if (invalidEntry == null) {
                    invalidEntry = new IllegalArgumentException("Invalid node state for " + entry.getKey(), failure);
                }
            }
        }
        if (invalidEntry != null) {
            JsonFileStore.reportConfigurationCorruption(file, app, NodesStateRecorder.class, invalidEntry);
        }
    }

    private NodeStateType<?> findType(Node node) {
        Map<Class<?>, NodeStateType<?>> types = new HashMap<>();
        for (NodeStateType<?> service : app.getContext().getServices(NodeStateType.class)) {
            Class<?> type = Objects.requireNonNull(service.getType(), "node state type");
            NodeStateType<?> previous = types.putIfAbsent(type, service);
            if (previous != null && previous != service) {
                throw new IllegalStateException("Multiple node state services for " + type.getName());
            }
        }
        types.putIfAbsent(SplitPane.class, SPLIT_PANE);
        for (Class<?> type = node.getClass(); type != null; type = type.getSuperclass()) {
            NodeStateType<?> match = types.get(type);
            if (match != null) return match;
        }
        return null;
    }

    private void register(String name, Node node, NodeStateType<?> type, ManagedNode<?> previous) {
        ManagedNode<?> registration = new ManagedNode<>(name, node, type);
        if (previous != null) {
            previous.capture();
            previous.detachListeners();
        }
        managed.put(name, registration);
        boolean restored = registration.restore();
        if (managed.get(name) == registration) {
            if (restored) registration.capture();
            registration.attachListeners();
        }
        Reference.reachabilityFence(node);
    }

    /**
     * Detaches managed nodes and optionally saves snapshots during application shutdown.
     */
    public void close(boolean save) {
        closed = true;
        try {
            if (save) managed.values().forEach(ManagedNode::capture);
        } finally {
            managed.values().forEach(ManagedNode::detachListeners);
            managed.clear();
            automaticNumbers.clear();
        }
        if (save && changed) {
            Map<String, Object> saved = new LinkedHashMap<>();
            snapshots.forEach((name, snapshot) -> saved.put(name, Map.of("type", snapshot.type(), "state", snapshot.state())));
            app.saveConfiguration(file, JSONUtil.toJsonStr(saved, JSONConfig.create().setIgnoreNullValue(false)));
        }
    }

    private static Map<String, Object> copyState(Map<?, ?> state) {
        Objects.requireNonNull(state, "captured state");
        return copyMap(state, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static Map<String, Object> copyMap(Map<?, ?> map, Set<Object> ancestors) {
        checkCycle(map, ancestors);
        try {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (var entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    throw new IllegalArgumentException("Node state object keys must be strings");
                }
                copy.put(key, copyValue(entry.getValue(), ancestors));
            }
            return Collections.unmodifiableMap(copy);
        } finally {
            ancestors.remove(map);
        }
    }

    private static Object copyValue(Object value, Set<Object> ancestors) {
        if (JSONUtil.isNull(value)) return null;
        if (value instanceof Map<?, ?> map) return copyMap(map, ancestors);
        if (value instanceof List<?> list) {
            checkCycle(list, ancestors);
            try {
                return list.stream().map(item -> copyValue(item, ancestors)).toList();
            } finally {
                ancestors.remove(list);
            }
        }
        if (value instanceof String || value instanceof Boolean || value instanceof Byte || value instanceof Short
            || value instanceof Integer || value instanceof Long || value instanceof BigInteger || value instanceof BigDecimal
            || value instanceof Double decimal && Double.isFinite(decimal)
            || value instanceof Float single && Float.isFinite(single)) return value;
        throw new IllegalArgumentException("Unsupported node state value: " + value.getClass().getName());
    }

    private static void checkCycle(Object collection, Set<Object> ancestors) {
        if (!ancestors.add(collection)) throw new IllegalArgumentException("Node state contains a circular reference");
    }

    private static void checkName(String name) {
        if (Objects.requireNonNull(name, "name").isBlank())
            throw new IllegalArgumentException("Node state name is blank");
    }

    private void requireRegistration() {
        requireFxThread();
        if (closed || app.getContext().isFxStopping()) throw new IllegalStateException("The application is stopping");
    }

    private static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Node state operations require the JavaFX Application Thread");
        }
    }

    private static void warnUnsupported(String name, Node node) {
        log.warn("No node state type for '{}' ({})", name, node.getClass().getName());
    }

    private record Snapshot(String type, Map<String, Object> state) {
    }

    private final class ManagedNode<T extends Node> {
        private final String name;
        private final NodeStateType<T> type;
        private final String typeName;
        private final WeakReference<T> node;
        private WeakReference<Scene> scene = new WeakReference<>(null);
        private WeakReference<Window> window = new WeakReference<>(null);

        // The recorder must not retain the scene or window through a listener registration.
        private final ChangeListener<Boolean> showingChanged = (property, oldValue, showing) -> {
            if (!showing) capture();
        };
        private final WeakChangeListener<Boolean> showingListener = new WeakChangeListener<>(showingChanged);
        private final ChangeListener<Window> windowChanged = (property, oldWindow, newWindow) -> {
            if (oldWindow != null) capture();
            observeWindow(newWindow);
        };
        private final WeakChangeListener<Window> windowListener = new WeakChangeListener<>(windowChanged);
        private final ChangeListener<Scene> sceneListener = (property, oldScene, newScene) -> {
            if (oldScene != null) capture();
            observeScene(newScene);
        };

        private ManagedNode(String name, Node node, NodeStateType<T> type) {
            this.name = name;
            this.type = type;
            Class<T> nodeType = type.getType();
            typeName = nodeType.getName();
            this.node = new WeakReference<>(nodeType.cast(node));
        }

        private boolean restore() {
            T current = node.get();
            Snapshot saved = snapshots.get(name);
            if (current == null || saved == null || !typeName.equals(saved.type())) return true;
            try {
                type.apply(saved.state(), current);
                return true;
            } catch (RuntimeException failure) {
                log.warn("Could not restore node state for '{}' ({})", name, typeName, failure);
                return false;
            }
        }

        private void capture() {
            T current = node.get();
            if (current == null) return;
            try {
                Snapshot captured = new Snapshot(typeName, copyState(type.capture(current)));
                if (!captured.equals(snapshots.put(name, captured))) changed = true;
            } catch (RuntimeException failure) {
                log.warn("Could not capture node state for '{}' ({})", name, typeName, failure);
            }
        }

        private void attachListeners() {
            T current = node.get();
            if (current == null) return;
            current.sceneProperty().addListener(sceneListener);
            observeScene(current.getScene());
        }

        private void detachListeners() {
            T current = node.get();
            if (current != null) current.sceneProperty().removeListener(sceneListener);
            observeScene(null);
        }

        private void observeScene(Scene next) {
            Scene previous = scene.get();
            if (previous != null) previous.windowProperty().removeListener(windowListener);
            scene = new WeakReference<>(next);
            if (next != null) next.windowProperty().addListener(windowListener);
            observeWindow(next == null ? null : next.getWindow());
        }

        private void observeWindow(Window next) {
            Window previous = window.get();
            if (previous != null) previous.showingProperty().removeListener(showingListener);
            window = new WeakReference<>(next);
            if (next != null) next.showingProperty().addListener(showingListener);
        }
    }
}
