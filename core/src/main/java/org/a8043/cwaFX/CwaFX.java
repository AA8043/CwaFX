package org.a8043.cwaFX;

import cn.hutool.core.convert.AbstractConverter;
import cn.hutool.core.convert.ConverterRegistry;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.ClassUtil;
import cn.hutool.json.JSONObject;
import javafx.application.Platform;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.commands.CommandRegistry;
import org.a8043.cwaFX.config.ConfigurationCorruptedEvent;
import org.a8043.cwaFX.config.ConfigurationFile;
import org.a8043.cwaFX.config.ConfigurationFileOwners;
import org.a8043.cwaFX.config.JsonFileStore;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.container.Classes;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.events.Event;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.internal.plugin.AppPlugins;
import org.a8043.cwaFX.internal.plugin.PluginClassLoader;
import org.a8043.cwaFX.keymapping.KeyMappings;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.a8043.cwaFX.spi.AnnotationHandler;
import org.a8043.cwaFX.startup.StartupProgressReporter;
import org.a8043.cwaFX.startup.StartupProgressReporter.Stage;
import org.a8043.cwaFX.state.NodesStateRecorder;
import org.a8043.cwaFX.tasks.Tasks;
import org.a8043.cwaFX.tray.TrayService;
import org.a8043.cwaFX.userEvent.EventPublisher;
import org.a8043.cwaFX.userEvent.UserEventWrapper;
import org.a8043.cwaFX.window.WindowCreator;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Bootstraps the JavaFX application, scans components and dispatches framework lifecycle events.
 * Use {@link #start(Class, String[])} to launch an application; construction alone does not start JavaFX.
 */
@Slf4j
public class CwaFX {
    private static final List<AnnotationHandler<?>> ANNOTATION_HANDLERS = new ArrayList<>();

    static {
        ServiceLoader<AnnotationHandler> annotationHandlers = ServiceLoader.load(AnnotationHandler.class);
        annotationHandlers.forEach(ANNOTATION_HANDLERS::add);
    }

    /**
     * Application created by {@link #start(Class, String[])}; {@code null} before launch.
     */
    @Getter
    private static CwaFX instance;

    /**
     * Loads configuration, launches JavaFX and initializes scanned components.
     * JavaFX application launch is supported only once per JVM.
     *
     * @param clazz entry class defining the scan package and resource class loader
     * @param args application arguments
     * @throws IllegalStateException if configuration loading, JavaFX startup or component initialization fails
     */
    public static void start(Class<?> clazz, String[] args) {
        (instance = new CwaFX(clazz, args)).startApp();
    }

    /**
     * Application entry class whose package and subpackages are scanned.
     */
    @Getter
    private final Class<?> clazz;
    /**
     * Container and shared state for this application.
     */
    @Getter
    private final AppContext context;
    /**
     * Configuration populated from {@code /app.json} during startup.
     */
    @Getter
    private final AppConfig config;
    @Getter(AccessLevel.PACKAGE)
    private volatile StartupProgressReporter startupProgress;
    @Getter(AccessLevel.PACKAGE)
    private final CountDownLatch fxLoadLatch = new CountDownLatch(1);
    private final AtomicReference<Throwable> fxLoadFailure = new AtomicReference<>();
    @Getter(AccessLevel.PACKAGE)
    private final FxDispatcher fxDispatcher = new FxDispatcher();
    private volatile boolean dispatchingDestroy;
    private List<ConfigurationWrite> collectingWrites;
    private volatile List<ConfigurationWrite> shutdownWrites = List.of();
    private volatile boolean startupSucceeded;
    private NodesStateRecorder nodesStateRecorder;
    private final List<FrameworkListener> onEventList = new CopyOnWriteArrayList<>();
    private final Map<Class<?>, List<AnnotationCallback>> eventCallbacks = new HashMap<>();
    private long indexedRevision = -1;
    private final Object userEventMonitor = new Object();
    private final Deque<org.a8043.cwaFX.userEvent.Event> pendingUserEvents = new ArrayDeque<>();
    private final Set<String> corruptionEvents = new HashSet<>();
    private boolean startupEventsDispatched;
    private boolean userEventsClosed;
    private AppPlugins appPlugins;
    private boolean fxLauncherStarted;

    private record ConfigurationWrite(ConfigurationFile file, String json) {
        void write() {
            JsonFileStore.writeConfiguration(file, json);
        }
    }

    private record AnnotationCallback(Class<?> clazz, Annotation annotation, AnnotationHandler<Annotation> handler) {
        void invoke(Event event, AppContext context) {
            try {
                handler.onEvent(clazz, annotation, event, context);
            } catch (RuntimeException | LinkageError failure) {
                if (event instanceof InitEvent && clazz.getClassLoader() instanceof PluginClassLoader loader) {
                    throw AppPlugins.failure(loader.jar(), "unable to initialize " + clazz.getName(), failure);
                }
                throw failure;
            }
        }
    }

    /**
     * Creates an unstarted application and installs it in {@link CwaPlatform}.
     * The static {@link #getInstance()} is assigned only by {@link #start(Class, String[])}.
     *
     * @param clazz the application entry class
     * @param args the application arguments
     */
    public CwaFX(Class<?> clazz, String[] args) {
        this.clazz = clazz;
        config = new AppConfig(clazz);
        context = new AppContext(this, args);
        CwaPlatform.setCwa(this);
    }

    private void startApp() {
        try {
            startApplication();
        } catch (RuntimeException | Error failure) {
            closeUserEvents();
            context.failInitialization(failure);
            try {
                if (fxLauncherStarted) Platform.exit();
                else if (appPlugins != null) appPlugins.close();
            } catch (IOException | RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        } finally {
            startupProgress = null;
        }
    }

    private void startApplication() {
        log.info("Starting application with class: {}", clazz.getName());

        try (InputStream input = clazz.getResourceAsStream("/app.json")) {
            JSONObject json = new JSONObject(IoUtil.readUtf8(Objects.requireNonNull(input, "Missing /app.json")));
            config.load(json);
            startupProgress = StartupProgressReporter.fromAppConfig(json);
        } catch (Exception e) {
            log.error("Error reading app.json configuration file.", e);
            throw new IllegalStateException("Unable to read app.json configuration", e);
        }

        reportStage(Stage.JAVAFX);
        // Discover settings owners before constructing services that read configuration.
        log.info("Scanning classes...");
        Set<Class<?>> scannedClasses = ClassUtil.scanPackage(clazz.getPackageName());
        Set<Class<?>> configurationOwners = scannedClasses;
        if (config.getAppPlugin().enabled()) {
            appPlugins = AppPlugins.discover(config.getAppPlugin().dir().toPath(), scannedClasses, clazz.getClassLoader());
            configurationOwners = new HashSet<>(scannedClasses);
            configurationOwners.addAll(appPlugins.classes());
        }
        validateConfigurationOwners(configurationOwners);

        context.addBean(new BeanKey(CwaFX.class, "CwaFX"), this);
        context.addBean(new BeanKey(AppContext.class, "AppContext"), context);
        context.addBean(new BeanKey(WindowCreator.class, "WindowCreator"), new WindowCreator(context));
        context.addBean(new BeanKey(PageRegistry.class, "PageRegistry"), new PageRegistry());
        context.addBean(new BeanKey(EventPublisher.class, "EventPublisher"), new EventPublisher(this));
        context.addBean(new BeanKey(KeyMappings.class, "KeyMappings"), new KeyMappings(this));
        nodesStateRecorder = new NodesStateRecorder(this);
        context.addBean(new BeanKey(NodesStateRecorder.class, "NodesStateRecorder"), nodesStateRecorder);

        log.info("Starting JavaFX application...");
        Thread fxThread = new Thread(this::launchFx, "cwafx-javafx-launcher");
        fxThread.setDaemon(false);
        fxThread.start();
        fxLauncherStarted = true;
        try {
            if (!fxLoadLatch.await(30, TimeUnit.SECONDS)) {
                IllegalStateException timeout = new IllegalStateException("Timed out waiting for JavaFX to start");
                signalFxLoadFailure(timeout);
                throw timeout;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            var failure = new IllegalStateException("Interrupted while waiting for JavaFX to start", e);
            signalFxLoadFailure(failure);
            throw failure;
        }
        Throwable startupFailure = fxLoadFailure.get();
        if (startupFailure != null) {
            if (startupFailure instanceof RuntimeException runtimeException) throw runtimeException;
            throw new IllegalStateException("Unable to start JavaFX", startupFailure);
        }
        initializeComponents(scannedClasses);
    }

    void validateConfigurationOwners(Set<Class<?>> scannedClasses) {
        Map<ConfigurationFile, Class<?>> declarations = new LinkedHashMap<>();
        declarations.put(config.keyMappingsFile(), KeyMappings.class);
        declarations.put(config.windowStatusFile(), WindowCreator.class);
        declarations.put(config.configurationFile(NodesStateRecorder.FILE_NAME), NodesStateRecorder.class);
        scannedClasses.stream().filter(type -> type.isAnnotationPresent(org.a8043.cwaFX.annotations.Settings.class))
            .sorted(Comparator.comparing(Class::getName))
            .forEach(type -> declarations.put(
                config.configurationFile(type.getAnnotation(org.a8043.cwaFX.annotations.Settings.class).value()), type));
        ConfigurationFileOwners.validate(declarations);
    }

    private void initializeComponents(Set<Class<?>> scannedClasses) {
        context.addBean(new BeanKey(FXApp.class, "FXApp"), FXApp.getInstance());
        Tasks tasks = new Tasks(this);
        context.addBean(new BeanKey(Tasks.class, "Tasks"), tasks);
        context.addBean(new BeanKey(CommandRegistry.class, "CommandRegistry"), new CommandRegistry(this, tasks));
        TrayService tray = context.callOnFxThread(() -> new TrayService(this));
        context.addBean(new BeanKey(TrayService.class, "TrayService"), tray);
        if (config.getSystemTray().enabled()) context.callOnFxThread(tray::enable);

        reportStage(Stage.CLASS_SCAN);
        scannedClasses.forEach(c ->
            context.getClasses().register(c, Arrays.asList(c.getAnnotations())));
        if (appPlugins != null) appPlugins.registerClasses(context.getClasses());

        reportStage(Stage.BEAN_CREATION);
        log.info("Initializing for the first time...");
        notifyEvent(new InitEvent(0));

        reportStage(Stage.DEPENDENCY_INJECTION);
        log.info("Initializing for the second time...");
        notifyEvent(new InitEvent(1));

        reportStage(Stage.BEAN_INITIALIZATION);
        if (startupProgress != null) startupProgress.scheduleBeans(context.pendingStartupSingletons());
        log.info("Initializing for the third time...");
        notifyEvent(new InitEvent(2));

        reportStage(Stage.FINALIZATION);
        log.info("Initialization for the fourth time...");
        notifyEvent(new InitEvent(3));

        dispatchPendingUserEvents();

        log.info("Done starting application.");
        if (startupProgress != null) startupProgress.complete();
        startupSucceeded = true;
    }

    private void reportStage(Stage stage) {
        if (startupProgress != null) startupProgress.startStage(stage);
    }

    private void launchFx() {
        List<Throwable> failures = new ArrayList<>();
        try {
            FXApp.launch(FXApp.class, context.getArgs());
        } catch (Throwable failure) {
            if (isFxStartupPending()) signalFxLoadFailure(failure);
            else if (getFxLoadFailure() == null) failures.add(failure);
        } finally {
            for (ConfigurationWrite write : shutdownWrites) {
                try {
                    write.write();
                } catch (RuntimeException | Error failure) {
                    failures.add(failure);
                }
            }
            shutdownWrites = List.of();
            if (appPlugins != null) {
                try {
                    appPlugins.close();
                } catch (IOException failure) {
                    failures.add(failure);
                }
            }
        }
        if (!failures.isEmpty()) throw aggregateFailures(failures);
    }

    /**
     * Synchronously dispatches a framework event within a serialized container lifecycle.
     * Handlers run in unspecified order. Ordinary events stop on failure; destruction attempts all handlers
     * and then reports collected failures. The container thread and readiness rules apply.
     *
     * @param event the framework event
     * @throws RuntimeException if dispatch fails or a callback throws
     */
    public void notifyEvent(Event event) {
        context.lifecycle(() -> {
            try {
                dispatchEvent(event);
            } catch (RuntimeException | Error failure) {
                if (event instanceof InitEvent) context.failInitialization(failure);
                throw failure;
            }
            return null;
        });
    }

    private void dispatchEvent(Event event) {
        log.debug("Notifying event: {}", event.getClass().getName());
        boolean destroying = event instanceof DestroyEvent;
        List<Throwable> failures = new ArrayList<>();
        if (destroying && dispatchingDestroy && nodesStateRecorder != null) {
            runEventCallback(true, failures, () -> nodesStateRecorder.close(startupSucceeded));
        }
        if (appPlugins != null && event instanceof InitEvent init && init.getSequence() == 0) {
            appPlugins.createConfigurations(context);
        }
        for (AnnotationCallback callback : callbacksFor(event.getClass())) {
            runEventCallback(destroying, failures, () -> callback.invoke(event, context));
        }
        if (appPlugins != null && event instanceof InitEvent init && init.getSequence() == 1) {
            appPlugins.configure(context);
        }
        if (event instanceof UserEventWrapper wrapper) context.deliverUserEvent(wrapper.getEvent());
        onEventList.forEach(listener -> runEventCallback(destroying, failures, () -> listener.accept(event)));
        if (destroying && dispatchingDestroy) {
            fxDispatcher.finishCleanup().forEach(cleanup -> runEventCallback(true, failures, cleanup));
        }

        if (event instanceof InitEvent init && init.getSequence() == 2) {
            context.assertNoPendingInjections();
            context.completeInitialization();
        }
        if (destroying && !failures.isEmpty()) throw aggregateFailures(failures);
    }

    private synchronized List<AnnotationCallback> callbacksFor(Class<?> eventType) {
        Classes classes = context.getClasses();
        long revision = classes.revision();
        if (indexedRevision != revision) {
            eventCallbacks.clear();
            indexedRevision = revision;
        }
        return eventCallbacks.computeIfAbsent(eventType, this::indexCallbacks);
    }

    @SuppressWarnings("unchecked")
    private List<AnnotationCallback> indexCallbacks(Class<?> eventType) {
        List<AnnotationHandler<?>> handlers = ANNOTATION_HANDLERS.stream()
            .filter(handler -> handler.getEventTypes().stream().anyMatch(type -> type.isAssignableFrom(eventType)))
            .toList();
        List<AnnotationCallback> callbacks = new ArrayList<>();
        context.getClasses().scannedClasses().forEach((clazz, annotations) -> {
            for (Annotation annotation : annotations) {
                for (AnnotationHandler<?> handler : handlers) {
                    if (handler.getType().isAssignableFrom(annotation.annotationType())) {
                        callbacks.add(new AnnotationCallback(clazz, annotation, (AnnotationHandler<Annotation>) handler));
                    }
                }
            }
        });
        return callbacks;
    }

    private void runEventCallback(boolean continueAfterFailure, List<Throwable> failures, Runnable callback) {
        context.checkLifecycleCallback();
        if (!continueAfterFailure) {
            callback.run();
            return;
        }
        try {
            callback.run();
        } catch (RuntimeException | Error failure) {
            failures.add(failure);
        }
    }

    private static RuntimeException aggregateFailures(List<Throwable> failures) {
        Throwable first = failures.getFirst();
        for (int index = 1; index < failures.size(); index++) {
            Throwable failure = failures.get(index);
            if (failure != first) first.addSuppressed(failure);
        }
        if (first instanceof Error error) throw error;
        return new IllegalStateException("One or more application shutdown callbacks failed", first);
    }

    void signalFxLoaded() {
        CwaPlatform.markFxAvailable();
        fxLoadLatch.countDown();
    }

    void signalFxLoadFailure(Throwable throwable) {
        fxLoadFailure.compareAndSet(null, throwable);
        CwaPlatform.markFxUnavailable();
        fxDispatcher.stop();
        fxLoadLatch.countDown();
    }

    Throwable getFxLoadFailure() {
        return fxLoadFailure.get();
    }

    boolean isFxStartupPending() {
        return fxLoadLatch.getCount() != 0;
    }

    void stopApplication() {
        context.shutdown(() -> {
            closeUserEvents();
            CwaPlatform.markFxUnavailable();
            dispatchingDestroy = true;
            collectingWrites = new ArrayList<>();
            try {
                fxDispatcher.stop();
                dispatchEvent(new DestroyEvent());
            } finally {
                dispatchingDestroy = false;
                onEventList.forEach(FrameworkListener::close);
                shutdownWrites = List.copyOf(collectingWrites);
                collectingWrites = null;
            }
        });
    }

    /** Saves a captured JSON document, deferring disk I/O during JavaFX shutdown. */
    public void saveConfiguration(ConfigurationFile file, String json) {
        ConfigurationWrite write = new ConfigurationWrite(Objects.requireNonNull(file), Objects.requireNonNull(json));
        if (Platform.isFxApplicationThread() && collectingWrites != null) collectingWrites.add(write);
        else write.write();
    }

    /**
     * Queues user events in arrival order until the startup queue has drained.
     * Subsequent events are dispatched synchronously.
     * Configuration corruption reports are delivered at most once per normalized absolute file path.
     *
     * @param event the user event
     */
    public void publishUserEvent(org.a8043.cwaFX.userEvent.Event event) {
        Objects.requireNonNull(event, "User event must not be null.");
        String corruptionPath = event instanceof ConfigurationCorruptedEvent corrupted
            ? corrupted.getFile().toPath().toAbsolutePath().normalize().toString()
            : null;
        synchronized (userEventMonitor) {
            if (userEventsClosed) throw new IllegalStateException("User event dispatch is closed.");
            if (corruptionPath != null && !corruptionEvents.add(corruptionPath)) return;
            if (!startupEventsDispatched) {
                pendingUserEvents.addLast(event);
                return;
            }
        }
        notifyEvent(new UserEventWrapper(event));
    }

    void dispatchPendingUserEvents() {
        for (; ; ) {
            org.a8043.cwaFX.userEvent.Event event;
            synchronized (userEventMonitor) {
                if (userEventsClosed) throw new IllegalStateException("User event dispatch is closed.");
                event = pendingUserEvents.pollFirst();
                if (event == null) {
                    startupEventsDispatched = true;
                    return;
                }
            }
            notifyEvent(new UserEventWrapper(event));
        }
    }

    private void closeUserEvents() {
        synchronized (userEventMonitor) {
            userEventsClosed = true;
            pendingUserEvents.clear();
        }
        context.closeEventStreams();
    }

    /**
     * Registers a listener for subsequent framework events. Listeners run synchronously
     * after annotation handlers and are retained for the application lifetime.
     *
     * @param onEvent the event listener
     */
    public void addOnEvent(Consumer<Event> onEvent) {
        subscribeOnEvent(onEvent);
    }

    /** Registers an independent subscription. Closing it prevents later notifications. */
    public EventSubscription subscribeOnEvent(Consumer<Event> onEvent) {
        FrameworkListener listener = new FrameworkListener(Objects.requireNonNull(onEvent));
        onEventList.add(listener);
        if (fxDispatcher.isStopping() && !dispatchingDestroy) listener.close();
        return listener;
    }

    public interface EventSubscription extends AutoCloseable {
        @Override
        void close();
    }

    private final class FrameworkListener implements EventSubscription {
        private volatile Consumer<Event> callback;

        private FrameworkListener(Consumer<Event> callback) {
            this.callback = callback;
        }

        private void accept(Event event) {
            Consumer<Event> current = callback;
            if (current != null) current.accept(event);
        }

        @Override
        public void close() {
            callback = null;
            onEventList.remove(this);
        }
    }

    static {
        // Preserve Hutool File conversion for applications using custom settings parsers.
        String userHome = System.getProperty("user.home");
        ConverterRegistry.getInstance().putCustom(File.class, new AbstractConverter<File>() {
            @Override
            protected File convertInternal(Object value) {
                if (value instanceof String str) {
                    return new File(str.replace("~", userHome));
                }
                return null;
            }
        });
    }
}
