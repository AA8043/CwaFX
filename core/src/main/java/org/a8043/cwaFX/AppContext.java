package org.a8043.cwaFX;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Initialize;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.a8043.cwaFX.window.Window;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Coordinates bean creation and publishes instances after lifecycle callbacks complete.
 * Ordinary background readers wait for readiness; the FX thread fails fast rather than
 * waiting for another lifecycle. Framework callbacks in the same lifecycle may reenter.
 */
@Slf4j
@RequiredArgsConstructor
@Getter
public class AppContext {
    private final CwaFX cwaFX;
    private final String[] args;

    private final Classes classes = new Classes();
    @Getter(AccessLevel.NONE)
    private final Map<BeanKey, Registration> registrations = new LinkedHashMap<>();
    @Getter(AccessLevel.NONE)
    private final Object lifecycleMonitor = new Object();
    @Getter(AccessLevel.NONE)
    private final Thread bootstrapThread = Thread.currentThread();
    private static final ThreadLocal<Lifecycle> CURRENT = new ThreadLocal<>();
    @Getter(AccessLevel.NONE)
    private Lifecycle activeLifecycle;
    private final Map<String, Window> windows = new HashMap<>();
    private final Map<FieldAccessor, PendingDependency> injectionFailures = new LinkedHashMap<>();
    private final Set<Object> initializedBeans = Collections.newSetFromMap(new IdentityHashMap<>());
    private volatile boolean initializationComplete;

    private static final class Registration {
        final BeanKey key;
        final CompletableFuture<Object> ready = new CompletableFuture<>();
        volatile Object bean;
        Registration previous;
        boolean removed;

        Registration(BeanKey key) { this.key = key; }
    }

    private static final class Lifecycle {
        final CompletableFuture<Void> finished = new CompletableFuture<>();
        final List<Registration> changed = new ArrayList<>();
    }

    /** Carries a synchronous framework callback's lifecycle across a thread handoff. */
    public static <T> Supplier<T> carryLifecycle(Supplier<T> callback) {
        Lifecycle captured = CURRENT.get();
        return () -> {
            Lifecycle previous = CURRENT.get();
            if (captured != null) CURRENT.set(captured);
            try { return callback.get(); }
            finally {
                if (previous == null) CURRENT.remove();
                else CURRENT.set(previous);
            }
        };
    }

    private boolean ownsLifecycle() {
        return activeLifecycle != null && CURRENT.get() == activeLifecycle;
    }

    /** Serializes lifecycle changes without holding a monitor while invoking user code. */
    <T> T lifecycle(Supplier<T> action) {
        boolean nested;
        synchronized (lifecycleMonitor) {
            nested = ownsLifecycle();
        }
        return nested ? action.get() : beginLifecycle(action);
    }

    private <T> T beginLifecycle(Supplier<T> action) {
        Lifecycle transaction;
        for (;;) {
            CompletableFuture<Void> pending;
            synchronized (lifecycleMonitor) {
                if (activeLifecycle == null) {
                    transaction = new Lifecycle();
                    activeLifecycle = transaction;
                    break;
                }
                pending = activeLifecycle.finished;
            }
            await(pending, "another container lifecycle");
        }
        Lifecycle previous = CURRENT.get();
        CURRENT.set(transaction);
        Throwable failure = null;
        try { return action.get(); }
        catch (RuntimeException | Error exception) {
            failure = exception;
            throw exception;
        } finally {
            synchronized (lifecycleMonitor) {
                for (Registration registration : transaction.changed.reversed()) {
                    if (registration.removed) continue;
                    if (failure != null) {
                        registration.ready.completeExceptionally(failure);
                        if (registration.previous != null) registrations.put(registration.key, registration.previous);
                        discardFailedBean(registration.bean);
                    } else if (registration.ready.isCompletedExceptionally()) {
                        if (registration.previous != null) registrations.put(registration.key, registration.previous);
                    } else if (!deferred(registration)) {
                        registration.ready.complete(registration.bean);
                        for (Registration replaced = registration.previous;
                             replaced != null && !replaced.ready.isDone(); replaced = replaced.previous) {
                            replaced.ready.complete(registration.bean);
                        }
                        registration.previous = null;
                    }
                }
                activeLifecycle = null;
                transaction.finished.complete(null);
            }
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    private boolean deferred(Registration registration) {
        return !initializationComplete && registration.bean != null
            && classes.getAnnotation(registration.bean.getClass(), Bean.class) != null;
    }

    private synchronized void discardFailedBean(Object bean) {
        initializedBeans.remove(bean);
        injectionFailures.keySet().removeIf(accessor -> accessor.getObject() == bean);
    }

    private static <T> T await(CompletableFuture<T> future, String description) {
        if (!future.isDone() && javafx.application.Platform.isFxApplicationThread()) {
            throw new IllegalStateException("JavaFX thread cannot wait for " + description);
        }
        try { return future.get(); }
        catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for " + description, exception);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("Unable to obtain " + description, cause);
        }
    }

    private Object read(Registration registration) {
        if (registration == null) return null;
        synchronized (lifecycleMonitor) {
            if (!registration.ready.isDone() && (ownsLifecycle()
                || (activeLifecycle == null && !initializationComplete
                    && Thread.currentThread() == bootstrapThread))) {
                if (registration.bean == null) {
                    throw new IllegalStateException("Circular bean construction: " + registration.key);
                }
                return registration.bean;
            }
        }
        return await(registration.ready, registration.key.toString());
    }

    private List<Registration> snapshot() {
        synchronized (lifecycleMonitor) { return List.copyOf(registrations.values()); }
    }

    public Map<BeanKey, Object> getBeans() {
        Map<BeanKey, Object> result = new LinkedHashMap<>();
        snapshot().forEach(registration -> result.put(registration.key, read(registration)));
        return Collections.unmodifiableMap(result);
    }

    public synchronized Map<FieldAccessor, PendingDependency> getInjectionFailures() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(injectionFailures));
    }

    public Set<Object> getInitializedBeans() {
        Collection<Object> visible = getBeans().values();
        synchronized (this) {
            Set<Object> result = Collections.newSetFromMap(new IdentityHashMap<>());
            visible.stream().filter(initializedBeans::contains).forEach(result::add);
            return Collections.unmodifiableSet(result);
        }
    }

    /** Returns a matching bean or null if absent/ambiguous; waits if it is not yet ready. */
    public <T> T findBean(Class<T> clazz, String name) {
        return (T) read(locate(clazz, name, false));
    }

    private Registration locate(Class<?> clazz, String name, boolean creating) {
        if (name.isEmpty()) {
            List<Registration> matches = snapshot().stream()
                .filter(entry -> entry.key.getClazz().equals(clazz)).toList();
            if (matches.size() == 1) return matches.getFirst();
            if (!creating) return null;
        }

        Bean annotation = classes.getAnnotation(clazz, Bean.class);
        String keyName = (annotation != null && annotation.single())
            || (creating && annotation == null && name.isEmpty())
            ? clazz.getSimpleName()
            : name;
        if (creating) {
            BeanKey key = new BeanKey(clazz, keyName);
            return snapshot().stream().filter(entry -> entry.key.equals(key)).findFirst().orElse(null);
        }
        return locateExact(clazz, keyName);
    }

    public <T> T findBeanExact(Class<T> clazz, String name) {
        if (name == null || name.isEmpty()) return null;
        return (T) read(locateExact(clazz, name));
    }

    private Registration locateExact(Class<?> clazz, String name) {
        return snapshot().stream()
            .filter(entry -> entry.key.getClazz().equals(clazz))
            .filter(entry -> entry.key.getName().equalsIgnoreCase(new BeanKey(clazz, name).getName()))
            .findFirst().orElse(null);
    }

    /**
     * Retrieves a cached bean, or creates it through a compatible public constructor.
     * A scanned singleton {@link Bean} uses its class's simple name as the key, regardless
     * of {@code name}. Other beans are cached by type and normalized name; an empty name
     * first selects an existing bean if it is the only registration of that type.
     * Constructor arguments are ignored when an existing registration is found.
     *
     * <p>Matching supports primitive wrapper arguments and null reference arguments.
     * Equally ranked constructors are rejected. Creation and lifecycle failures are
     * retained and propagated without automatically retrying the constructor.
     *
     * <p>Background callers wait for construction and synchronous lifecycle callbacks.
     * The JavaFX thread fails fast if waiting would be required. Before startup completes,
     * the bootstrap thread and callbacks in the same framework lifecycle may access
     * provisional instances; ordinary callers must wait for readiness.
     *
     * <p>The context retains named instances, including non-singletons. Scanned beans
     * receive {@link org.a8043.cwaFX.annotations.bean.PreDestroy} callbacks on application
     * shutdown; they must release their own resources. Arbitrary {@link AutoCloseable}
     * beans are not automatically closed.
     *
     * @param clazz the registered type or concrete class to instantiate
     * @param name the bean name, or an empty string for type-based resolution; never null
     * @param args constructor arguments used only for creation; use {@code (Object) null}
     *             for one null argument, whereas a null varargs array means no arguments
     * @param <T> the requested bean type
     * @return the cached or newly created bean
     * @throws IllegalStateException if no unique public constructor matches, construction
     *         fails (with the original cause), a required dependency is unresolved,
     *         construction is circular, or waiting is interrupted or required on the FX thread
     * @throws RuntimeException if a synchronous lifecycle callback fails
     */
    public <T> T getBean(Class<T> clazz, String name, Object... args) {
        Registration existing = locate(clazz, name, true);
        if (existing != null) return (T) read(existing);
        Bean annotation = classes.getAnnotation(clazz, Bean.class);
        String keyName;
        if (annotation == null && name.isEmpty()) {
            keyName = clazz.getSimpleName();
        } else if (annotation != null && annotation.single()) {
            keyName = clazz.getSimpleName();
        } else {
            keyName = name;
        }

        BeanKey key = new BeanKey(clazz, keyName);
        Registration result = lifecycle(() -> {
            Registration found = locate(clazz, name, true);
            if (found != null) return found;
            Registration registration = reserve(key);
            try {
                registration.bean = instantiate(clazz, args, key);
                cwaFX.notifyEvent(new NewBeanEvent(key, registration.bean));
                return registration;
            } catch (RuntimeException | Error failure) {
                registration.ready.completeExceptionally(failure);
                discardFailedBean(registration.bean);
                throw failure;
            }
        });
        return (T) read(result);
    }

    /** Creates a controller instance owned by a page navigation entry. */
    public <T> T createPageBean(Class<T> clazz) {
        BeanKey key = new BeanKey(clazz, "page-" + UUID.randomUUID());
        return (T) instantiate(clazz, new Object[0], key);
    }

    public List<Object> getBeans(Class<?> clazz) {
        return snapshot().stream()
            .filter(entry -> entry.bean == null ? entry.key.getClazz() == clazz : entry.bean.getClass() == clazz)
            .map(this::read)
            .collect(Collectors.toList());
    }

    /**
     * Returns beans registered under the supplied type, including interface and
     * superclass registrations whose concrete instance has a different class.
     */
    public List<Object> getBeansByKeyClass(Class<?> clazz) {
        return snapshot().stream()
            .filter(entry -> entry.key.getClazz().equals(clazz))
            .map(this::read)
            .toList();
    }

    /** Registers an instance through the lifecycle, retaining the old entry if replacement fails. */
    public void addBean(BeanKey key, Object bean) {
        Objects.requireNonNull(key, "Bean key must not be null.");
        Objects.requireNonNull(bean, "Bean must not be null.");
        lifecycle(() -> {
            Registration registration = reserve(key);
            registration.bean = bean;
            try { cwaFX.notifyEvent(new NewBeanEvent(key, bean)); }
            catch (RuntimeException | Error failure) {
                registration.ready.completeExceptionally(failure);
                discardFailedBean(bean);
                throw failure;
            }
            return null;
        });
    }

    /**
     * Removes a registration only if it still refers to {@code expectedBean} by identity.
     * Does not invoke destruction callbacks or clear references injected into other beans.
     * Lifecycle coordination follows the same thread rules as {@link #addBean}.
     * @return whether the matching registration was removed
     */
    public boolean removeBean(BeanKey key, Object expectedBean) {
        Objects.requireNonNull(key, "Bean key must not be null.");
        Objects.requireNonNull(expectedBean, "Expected bean must not be null.");
        return lifecycle(() -> {
            synchronized (lifecycleMonitor) {
                Registration registration = registrations.get(key);
                boolean removed = registration != null && registration.bean == expectedBean;
                if (removed) {
                    registrations.remove(key);
                    for (Registration entry = registration; entry != null; entry = entry.previous) {
                        entry.removed = true;
                        entry.ready.completeExceptionally(new IllegalStateException("Bean removed: " + key));
                    }
                    registration.previous = null;
                }
                if (registrations.values().stream().noneMatch(entry -> entry.bean == expectedBean)) {
                    discardFailedBean(expectedBean);
                }
                return removed;
            }
        });
    }

    private Registration reserve(BeanKey key) {
        synchronized (lifecycleMonitor) {
            Registration registration = new Registration(key);
            registration.previous = registrations.put(key, registration);
            activeLifecycle.changed.add(registration);
            return registration;
        }
    }

    void completeInitialization() {
        // Initializers can register more beans, including prototypes of their own class.
        // Drain those additions before opening the startup readiness gate.
        for (;;) {
            List<Object> pending = snapshot().stream()
                .filter(entry -> entry.bean != null && !entry.ready.isCompletedExceptionally())
                .map(entry -> entry.bean)
                .filter(bean -> classes.getAnnotation(bean.getClass(), Bean.class) != null)
                .filter(this::needsInitialization)
                .toList();
            if (pending.isEmpty()) break;
            for (Object bean : pending) {
                assertBeanInjected(bean);
                initializeBean(bean);
            }
        }
        synchronized (lifecycleMonitor) {
            initializationComplete = true;
            activeLifecycle.changed.addAll(registrations.values().stream()
                .filter(entry -> !entry.ready.isDone() && !activeLifecycle.changed.contains(entry)).toList());
        }
    }

    void failInitialization(Throwable failure) {
        synchronized (lifecycleMonitor) {
            for (Registration current : registrations.values()) {
                for (Registration entry = current; entry != null; entry = entry.previous) {
                    entry.ready.completeExceptionally(failure);
                }
            }
        }
    }

    public synchronized void assertBeanInjected(Object bean) {
        if (injectionFailures.keySet().stream().anyMatch(accessor -> accessor.getObject() == bean)) {
            throw new IllegalStateException("Unresolved required @Autowired dependencies for " + bean.getClass().getName());
        }
    }

    public synchronized boolean markBeanInitialized(Object bean) {
        return initializedBeans.add(bean);
    }

    private synchronized boolean needsInitialization(Object bean) {
        return !initializedBeans.contains(bean);
    }

    /** Runs initialization once per instance within the current framework lifecycle. */
    public void initializeBean(Object bean) {
        lifecycle(() -> {
            if (markBeanInitialized(bean)) {
                classes.getMethods(bean.getClass(), Initialize.class)
                    .forEach(method -> Util.invokeMethod(method, bean));
            }
            return null;
        });
    }

    public synchronized void recordInjectionFailure(FieldAccessor accessor, String name, boolean explicitName,
                                                    boolean typeFallback) {
        injectionFailures.put(accessor, new PendingDependency(name, explicitName, typeFallback));
    }

    public synchronized void clearInjectionFailure(FieldAccessor accessor) {
        injectionFailures.remove(accessor);
    }

    public synchronized Map<FieldAccessor, PendingDependency> pendingInjections() {
        return new LinkedHashMap<>(injectionFailures);
    }

    synchronized void assertNoPendingInjections() {
        if (injectionFailures.isEmpty()) {
            return;
        }
        String details = injectionFailures.entrySet().stream()
            .map(entry -> entry.getKey().getObject().getClass().getName() + "."
                + entry.getKey().getField().getName() + " -> "
                + entry.getKey().getField().getType().getTypeName() + " named '"
                + entry.getValue().name() + "'")
            .sorted()
            .collect(Collectors.joining(", "));
        throw new IllegalStateException("Unresolved required @Autowired dependencies: " + details);
    }

    private Object instantiate(Class<?> clazz, Object[] suppliedArgs, BeanKey key) {
        Object[] args = suppliedArgs == null ? new Object[0] : suppliedArgs;
        List<Constructor<?>> matches = Arrays.stream(clazz.getConstructors())
            .filter(constructor -> constructor.getParameterCount() == args.length)
            .filter(constructor -> compatible(constructor.getParameterTypes(), args))
            .sorted(Comparator.comparingInt(constructor -> matchScore(constructor.getParameterTypes(), args)))
            .toList();
        if (matches.isEmpty()) {
            throw new IllegalStateException("No compatible public constructor for " + key
                + " with argument types " + argumentTypes(args));
        }
        int bestScore = matchScore(matches.getFirst().getParameterTypes(), args);
        List<Constructor<?>> best = matches.stream()
            .filter(constructor -> matchScore(constructor.getParameterTypes(), args) == bestScore)
            .toList();
        if (best.size() != 1) {
            throw new IllegalStateException("Ambiguous public constructors for " + key
                + " with argument types " + argumentTypes(args) + ": " + best);
        }
        Constructor<?> constructor = best.getFirst();
        try {
            return constructor.newInstance(args);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            throw new IllegalStateException("Constructor " + constructor + " failed while creating " + key, cause);
        } catch (ReflectiveOperationException | IllegalArgumentException exception) {
            throw new IllegalStateException("Unable to invoke constructor " + constructor + " for " + key, exception);
        }
    }

    private static boolean compatible(Class<?>[] parameterTypes, Object[] args) {
        for (int index = 0; index < args.length; index++) {
            Class<?> parameter = parameterTypes[index];
            Object argument = args[index];
            if (argument == null) {
                if (parameter.isPrimitive()) return false;
            } else if (!wrap(parameter).isAssignableFrom(argument.getClass())) {
                return false;
            }
        }
        return true;
    }

    private static int matchScore(Class<?>[] parameterTypes, Object[] args) {
        int score = 0;
        for (int index = 0; index < args.length; index++) {
            Class<?> parameter = parameterTypes[index];
            Object argument = args[index];
            if (argument == null) {
                score += 16;
            } else if (parameter.equals(argument.getClass())) {
                score += 0;
            } else if (wrap(parameter).equals(argument.getClass())) {
                score += 1;
            } else {
                score += 4 + inheritanceDistance(argument.getClass(), wrap(parameter));
            }
        }
        return score;
    }

    private static int inheritanceDistance(Class<?> concrete, Class<?> target) {
        if (concrete.equals(target)) return 0;
        if (target.isInterface()) return 1;
        int distance = 0;
        for (Class<?> type = concrete; type != null && !type.equals(target); type = type.getSuperclass()) {
            distance++;
        }
        return distance;
    }

    private static Class<?> wrap(Class<?> type) {
        if (!type.isPrimitive()) return type;
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == double.class) return Double.class;
        if (type == float.class) return Float.class;
        if (type == short.class) return Short.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        if (type == boolean.class) return Boolean.class;
        return Void.class;
    }

    private static List<String> argumentTypes(Object[] args) {
        return Arrays.stream(args).map(arg -> arg == null ? "null" : arg.getClass().getTypeName()).toList();
    }

    public record PendingDependency(String name, boolean explicitName, boolean typeFallback) {
    }
}
