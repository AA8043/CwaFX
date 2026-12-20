package org.a8043.cwaFX;

import javafx.application.Platform;
import org.a8043.cwaFX.annotations.bean.*;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class AppContextConcurrencyTest {
    @Test
    void shutdownWakesStartupReadersAndStillLetsDestructionAccessTheBean() throws Exception {
        CwaFX app = application(false, PublishingBean.class);
        AppContext context = app.getContext();
        PublishingBean bean = context.getBean(PublishingBean.class, "");
        AtomicInteger destroys = new AtomicInteger();
        try (ExecutorService background = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<PublishingBean> reader = background.submit(() -> context.findBean(PublishingBean.class, ""));
            try {
                assertBlocked(reader);
                app.addOnEvent(event -> {
                    if (!(event instanceof DestroyEvent)) return;
                    assertSame(bean, context.findBean(PublishingBean.class, ""));
                    assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class,
                        () -> reader.get(2, TimeUnit.SECONDS)).getCause());
                    destroys.incrementAndGet();
                });
                onFx(() -> {
                    app.stopApplication();
                    app.stopApplication();
                    return null;
                }).get(5, TimeUnit.SECONDS);
                assertInstanceOf(IllegalStateException.class,
                    assertThrows(ExecutionException.class, () -> reader.get(5, TimeUnit.SECONDS)).getCause());
            } finally {
                reader.cancel(true);
            }
        }
        assertEquals(1, destroys.get());
    }

    @Test
    void synchronouslyPublishesNestedEventsFromFxCallbacks() throws Exception {
        CwaFX app = application(true, PublishingBean.class);
        CwaPlatform.markFxAvailable();
        PublishingBean bean = app.getContext().getBean(PublishingBean.class, "");
        app.dispatchPendingUserEvents();
        try (ExecutorService background = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?> publish = background.submit(() -> app.publishUserEvent(new PublishedEvent(app, "outer")));
            try {
                publish.get(5, TimeUnit.SECONDS);
            } finally {
                publish.cancel(true);
            }
        }
        assertEquals(List.of("outer", "nested", "outer finished"), bean.events);
    }

    @Test
    void drainsStartupEventsInArrivalOrderIncludingEventsAddedDuringDrain() throws Exception {
        CwaFX app = application(true, PublishingBean.class);
        CwaPlatform.markFxAvailable();
        PublishingBean bean = app.getContext().getBean(PublishingBean.class, "");
        app.publishUserEvent(new PublishedEvent(app, "startup"));
        app.publishUserEvent(new PublishedEvent(app, "already queued"));
        try (ExecutorService background = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?> drain = background.submit(app::dispatchPendingUserEvents);
            try {
                assertTrue(bean.startupEntered.await(5, TimeUnit.SECONDS));
                app.publishUserEvent(new PublishedEvent(app, "concurrent"));
                bean.resumeStartup.countDown();
                drain.get(5, TimeUnit.SECONDS);
            } finally {
                bean.resumeStartup.countDown();
                drain.cancel(true);
            }
        }
        app.publishUserEvent(new PublishedEvent(app, "live"));
        assertEquals(List.of("startup", "already queued", "nested startup", "concurrent", "live"), bean.events);
    }

    static final class PublishedEvent extends org.a8043.cwaFX.userEvent.Event {
        final CwaFX app;
        final String message;

        PublishedEvent(CwaFX app, String message) {
            this.app = app;
            this.message = message;
        }
    }

    @Bean
    public static class PublishingBean {
        final List<String> events = new CopyOnWriteArrayList<>();
        final CountDownLatch startupEntered = new CountDownLatch(1);
        final CountDownLatch resumeStartup = new CountDownLatch(1);

        @OnEvent(PublishedEvent.class)
        @OnFXThread
        void receive(PublishedEvent event) throws InterruptedException {
            assertTrue(Platform.isFxApplicationThread());
            events.add(event.message);
            if (event.message.equals("outer")) {
                event.app.publishUserEvent(new PublishedEvent(event.app, "nested"));
                events.add("outer finished");
            } else if (event.message.equals("startup")) {
                event.app.publishUserEvent(new PublishedEvent(event.app, "nested startup"));
                startupEntered.countDown();
                assertTrue(resumeStartup.await(5, TimeUnit.SECONDS));
            }
        }
    }

    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
            assertTrue(started.await(5, TimeUnit.SECONDS));
        } catch (IllegalStateException alreadyStarted) {
            // Other JavaFX tests may have initialized the toolkit.
        }
        onFx(() -> { Platform.setImplicitExit(false); return null; }).get(5, TimeUnit.SECONDS);
    }

    @Test
    void everyLookupWaitsUntilInitializationCompletes() throws Exception {
        CwaFX app = application(true, BlockingBean.class);
        AppContext context = app.getContext();
        Gates gates = new Gates();
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<BlockingBean> creator = pool.submit(() -> context.getBean(BlockingBean.class, "", gates));
            gates.awaitEntered();
            List<Supplier<?>> lookups = List.of(
                () -> context.getBean(BlockingBean.class, "other"),
                () -> context.findBean(BlockingBean.class, ""),
                () -> context.findBeanExact(BlockingBean.class, "BlockingBean"),
                () -> context.getBeans(BlockingBean.class),
                () -> context.getBeansByKeyClass(BlockingBean.class),
                context::getBeans,
                context::getInitializedBeans);
            List<Future<?>> readers = new ArrayList<>();
            CountDownLatch started = new CountDownLatch(lookups.size());
            for (Supplier<?> lookup : lookups) {
                readers.add(pool.submit(() -> { started.countDown(); return lookup.get(); }));
            }
            assertTrue(started.await(5, TimeUnit.SECONDS));
            for (Future<?> reader : readers) assertBlocked(reader);
            gates.release.countDown();
            BlockingBean bean = creator.get(5, TimeUnit.SECONDS);
            assertTrue(bean.ready);
            for (Future<?> reader : readers) assertNotNull(reader.get(5, TimeUnit.SECONDS));
            assertSame(bean, readers.getFirst().get());
            assertEquals(1, gates.constructions.get());
            assertEquals(1, gates.initializations.get());
            assertThrows(UnsupportedOperationException.class, () -> context.getBeans().clear());
            assertThrows(UnsupportedOperationException.class, () -> context.getInitializedBeans().clear());
            assertThrows(UnsupportedOperationException.class, () -> context.getInjectionFailures().clear());
        } finally {
            gates.release.countDown();
            stop(pool);
        }
    }

    @Test
    void concurrentRequestsReserveSingletonBeforeConstructorRuns() throws Exception {
        CwaFX app = application(true, ConstructorBean.class);
        AppContext context = app.getContext();
        AtomicInteger events = new AtomicInteger();
        app.addOnEvent(event -> { if (event instanceof NewBeanEvent) events.incrementAndGet(); });
        Gates gates = new Gates();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<ConstructorBean>> calls = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                String name = "request" + i;
                calls.add(pool.submit(() -> context.getBean(ConstructorBean.class, name, gates)));
            }
            gates.awaitEntered();
            assertEquals(1, gates.constructions.get());
            gates.release.countDown();
            ConstructorBean expected = calls.getFirst().get(5, TimeUnit.SECONDS);
            for (Future<ConstructorBean> call : calls) assertSame(expected, call.get(5, TimeUnit.SECONDS));
            assertEquals(1, gates.constructions.get());
            assertEquals(1, events.get());
        } finally {
            gates.release.countDown();
            stop(pool);
        }
    }

    @Test
    void backgroundCreatorAlsoWaitsForStartupInitialization() throws Exception {
        CwaFX app = application(false, ConstructorBean.class);
        Gates gates = new Gates();
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> creator = pool.submit(() -> app.getContext().getBean(ConstructorBean.class, "", gates));
            gates.awaitEntered();
            gates.release.countDown();
            assertBlocked(creator);
            app.notifyEvent(new InitEvent(2));
            assertNotNull(creator.get(5, TimeUnit.SECONDS));
        } finally {
            gates.release.countDown();
            stop(pool);
        }
    }

    @Test
    void replacingDeferredBeanReleasesExistingReadersAfterStartup() throws Exception {
        CwaFX app = application(false, BlockingBean.class);
        AppContext context = app.getContext();
        Gates firstGates = new Gates();
        context.getBean(BlockingBean.class, "", firstGates);
        Gates replacementGates = new Gates();
        replacementGates.release.countDown();
        BlockingBean replacement = new BlockingBean(replacementGates);
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> reader = pool.submit(() -> context.getBean(BlockingBean.class, ""));
            assertBlocked(reader);
            context.addBean(new BeanKey(BlockingBean.class, "BlockingBean"), replacement);
            assertBlocked(reader);
            app.notifyEvent(new InitEvent(2));
            assertSame(replacement, reader.get(5, TimeUnit.SECONDS));
            assertTrue(replacement.ready);
        } finally {
            stop(pool);
        }
    }

    @Test
    void initializationFailureReachesAllWaitersAndIsNotRetried() throws Exception {
        AppContext context = application(true, BlockingBean.class).getContext();
        Gates gates = new Gates();
        gates.fail = true;
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> creator = pool.submit(() -> context.getBean(BlockingBean.class, "", gates));
            gates.awaitEntered();
            Future<?> reader = pool.submit(() -> context.getBean(BlockingBean.class, ""));
            assertBlocked(reader);
            gates.release.countDown();
            assertSame(gates.failure, assertThrows(ExecutionException.class,
                () -> creator.get(5, TimeUnit.SECONDS)).getCause());
            assertSame(gates.failure, assertThrows(ExecutionException.class,
                () -> reader.get(5, TimeUnit.SECONDS)).getCause());
            assertSame(gates.failure, assertThrows(IllegalStateException.class,
                () -> context.getBean(BlockingBean.class, "", gates)));
            assertEquals(1, gates.constructions.get());
        } finally {
            gates.release.countDown();
            stop(pool);
        }
    }

    @Test
    void constructorFailureIsSharedAndConstructorCycleFailsPromptly() throws Exception {
        AppContext context = application(true, FailingConstructor.class, RecursiveBean.class).getContext();
        Gates gates = new Gates();
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> creator = pool.submit(() -> context.getBean(FailingConstructor.class, "", gates));
            gates.awaitEntered();
            Future<?> reader = pool.submit(() -> context.findBean(FailingConstructor.class, ""));
            assertBlocked(reader);
            gates.release.countDown();
            Throwable failure = assertThrows(ExecutionException.class,
                () -> creator.get(5, TimeUnit.SECONDS)).getCause();
            assertSame(gates.failure, failure.getCause());
            assertSame(failure, assertThrows(ExecutionException.class,
                () -> reader.get(5, TimeUnit.SECONDS)).getCause());
            assertEquals(1, gates.constructions.get());
            IllegalStateException recursive = assertThrows(IllegalStateException.class,
                () -> context.getBean(RecursiveBean.class, "", context));
            assertTrue(recursive.getCause().getMessage().contains("Circular bean construction"));
            assertTrue(recursive.getCause().getMessage().contains("RecursiveBean"));
        } finally {
            gates.release.countDown();
            stop(pool);
        }
    }

    @Test
    void startupBeansRemainPrivateUntilAllInitializationCallbacksFinish() throws Exception {
        CwaFX app = application(false, BlockingBean.class);
        AppContext context = app.getContext();
        Gates gates = new Gates();
        BlockingBean configured = context.getBean(BlockingBean.class, "", gates);
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> reader = pool.submit(() -> context.getBean(BlockingBean.class, ""));
            assertBlocked(reader);
            Future<?> startup = pool.submit(() -> app.notifyEvent(new InitEvent(2)));
            gates.awaitEntered();
            assertBlocked(reader);
            gates.release.countDown();
            startup.get(5, TimeUnit.SECONDS);
            assertSame(configured, reader.get(5, TimeUnit.SECONDS));
            assertTrue(configured.ready);
        } finally {
            gates.release.countDown();
            stop(pool);
        }
    }

    @Test
    void startupFailureWakesReadersOfPreviouslyRegisteredBeans() throws Exception {
        CwaFX app = application(false, BlockingBean.class);
        Gates gates = new Gates();
        gates.fail = true;
        app.getContext().getBean(BlockingBean.class, "", gates);
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> reader = pool.submit(() -> app.getContext().getBean(BlockingBean.class, ""));
            assertBlocked(reader);
            Future<?> startup = pool.submit(() -> app.notifyEvent(new InitEvent(2)));
            gates.awaitEntered();
            gates.release.countDown();
            assertSame(gates.failure, assertThrows(ExecutionException.class,
                () -> startup.get(5, TimeUnit.SECONDS)).getCause());
            assertSame(gates.failure, assertThrows(ExecutionException.class,
                () -> reader.get(5, TimeUnit.SECONDS)).getCause());
        } finally {
            gates.release.countDown();
            stop(pool);
        }
    }

    @Test
    void frameworkFxCallbacksMayReenterButUnrelatedFxReadsFailImmediately() throws Exception {
        CwaFX app = application(true, BlockingBean.class, FxBean.class);
        AppContext context = app.getContext();
        CwaPlatform.markFxAvailable();
        Gates gates = new Gates();
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> creator = pool.submit(() -> context.getBean(BlockingBean.class, "", gates));
            gates.awaitEntered();
            Future<?> fxRead = onFx(() -> context.getBean(BlockingBean.class, ""));
            assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class,
                () -> fxRead.get(5, TimeUnit.SECONDS)).getCause());
            Future<?> fxWrite = onFx(() -> {
                context.addBean(new BeanKey(String.class, "value"), "value");
                return null;
            });
            assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class,
                () -> fxWrite.get(5, TimeUnit.SECONDS)).getCause());
            gates.release.countDown();
            creator.get(5, TimeUnit.SECONDS);
            FxBean bean = pool.submit(() -> context.getBean(FxBean.class, "", context))
                .get(5, TimeUnit.SECONDS);
            assertTrue(bean.onFxThread);
            assertSame(bean, bean.observed);
            assertSame(bean, onFx(() -> context.getBean(FxBean.class, "")).get(5, TimeUnit.SECONDS));
        } finally {
            gates.release.countDown();
            CwaPlatform.markFxUnavailable();
            stop(pool);
        }
    }

    @Test
    void interruptedReaderKeepsInterruptFlagWithoutCancellingCreation() throws Exception {
        AppContext context = application(true, BlockingBean.class).getContext();
        Gates gates = new Gates();
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> creator = pool.submit(() -> context.getBean(BlockingBean.class, "", gates));
            gates.awaitEntered();
            CountDownLatch started = new CountDownLatch(1);
            AtomicReference<Thread> waitingThread = new AtomicReference<>();
            Future<Boolean> reader = pool.submit(() -> {
                waitingThread.set(Thread.currentThread());
                started.countDown();
                assertThrows(IllegalStateException.class, () -> context.getBean(BlockingBean.class, ""));
                return Thread.currentThread().isInterrupted();
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertBlocked(reader);
            waitingThread.get().interrupt();
            assertTrue(reader.get(5, TimeUnit.SECONDS));
            gates.release.countDown();
            assertNotNull(creator.get(5, TimeUnit.SECONDS));
        } finally {
            gates.release.countDown();
            stop(pool);
        }
    }

    @Test
    void failedReplacementKeepsPreviouslyReadyRegistration() throws Exception {
        CwaFX app = application(true, BlockingBean.class);
        AppContext context = app.getContext();
        Gates originalGates = new Gates();
        originalGates.release.countDown();
        BlockingBean original = context.getBean(BlockingBean.class, "", originalGates);
        Gates replacementGates = new Gates();
        replacementGates.fail = true;
        BlockingBean replacement = new BlockingBean(replacementGates);
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> writer = pool.submit(() -> context.addBean(new BeanKey(BlockingBean.class, "BlockingBean"), replacement));
            replacementGates.awaitEntered();
            Future<?> reader = pool.submit(() -> context.getBean(BlockingBean.class, ""));
            assertBlocked(reader);
            replacementGates.release.countDown();
            assertThrows(ExecutionException.class, () -> writer.get(5, TimeUnit.SECONDS));
            assertThrows(ExecutionException.class, () -> reader.get(5, TimeUnit.SECONDS));
            assertSame(original, context.getBean(BlockingBean.class, ""));
            assertTrue(context.getInitializedBeans().contains(original));
        } finally {
            replacementGates.release.countDown();
            stop(pool);
        }
    }

    @Test
    void fieldCyclesAndNewBeanEventReentryRemainSupported() {
        CwaFX app = application(false, Left.class, Right.class);
        AppContext context = app.getContext();
        AtomicInteger events = new AtomicInteger();
        app.addOnEvent(event -> {
            if (event instanceof NewBeanEvent bean) {
                assertSame(bean.getObject(), context.getBean(bean.getKey().getClazz(), ""));
                events.incrementAndGet();
            }
        });
        app.notifyEvent(new InitEvent(0));
        app.notifyEvent(new InitEvent(1));
        app.notifyEvent(new InitEvent(2));
        Left left = context.getBean(Left.class, "");
        Right right = context.getBean(Right.class, "");
        assertSame(left, right.left);
        assertSame(right, left.right);
        assertEquals(2, events.get());
    }

    @Test
    void beansCreatedDuringStartupInitializationAreInitializedBeforePublication() {
        CwaFX app = application(false, SpawningBean.class);
        AppContext context = app.getContext();
        SpawningBean root = context.getBean(SpawningBean.class, "root", context, true);
        app.notifyEvent(new InitEvent(2));
        assertTrue(root.ready);
        assertTrue(context.getBean(SpawningBean.class, "child").ready);
    }

    @Test
    void registeringAnotherInstanceDoesNotReinjectPublishedInstances() {
        AppContext context = application(true, NamedConsumer.class).getContext();
        context.addBean(new BeanKey(String.class, "configured"), "first");
        NamedConsumer first = context.getBean(NamedConsumer.class, "first");
        context.addBean(new BeanKey(String.class, "configured"), "second");
        NamedConsumer second = context.getBean(NamedConsumer.class, "second");
        NamedConsumer unnamed = context.getBean(NamedConsumer.class, "");
        assertEquals("first", first.configured);
        assertEquals("second", second.configured);
        assertSame(unnamed, context.getBean(NamedConsumer.class, ""));
    }

    @Test
    void runtimeBeanWithMissingInjectionIsNeitherInitializedNorPublished() {
        AppContext context = application(true, MissingDependency.class).getContext();
        MissingDependency bean = new MissingDependency();
        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> context.addBean(new BeanKey(MissingDependency.class, "MissingDependency"), bean));
        assertFalse(bean.initialized);
        assertSame(failure, assertThrows(IllegalStateException.class,
            () -> context.getBean(MissingDependency.class, "")));
    }

    @Test
    void startupFailureAlsoReleasesReadersOfReplacedDeferredRegistrations() throws Exception {
        CwaFX app = application(false, BlockingBean.class);
        AppContext context = app.getContext();
        context.getBean(BlockingBean.class, "", new Gates());
        Gates replacementGates = new Gates();
        replacementGates.fail = true;
        replacementGates.release.countDown();
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Future<?> reader = pool.submit(() -> context.getBean(BlockingBean.class, ""));
            assertBlocked(reader);
            context.addBean(new BeanKey(BlockingBean.class, "BlockingBean"), new BlockingBean(replacementGates));
            assertSame(replacementGates.failure, assertThrows(IllegalStateException.class,
                () -> app.notifyEvent(new InitEvent(2))));
            assertSame(replacementGates.failure, assertThrows(ExecutionException.class,
                () -> reader.get(5, TimeUnit.SECONDS)).getCause());
        } finally {
            stop(pool);
        }
    }

    private static CwaFX application(boolean ready, Class<?>... types) {
        CwaFX app = new CwaFX(AppContextConcurrencyTest.class, new String[0]);
        for (Class<?> type : types) {
            app.getContext().getClasses().register(type, Arrays.asList(type.getAnnotations()));
        }
        if (ready) app.notifyEvent(new InitEvent(2));
        return app;
    }

    private static void assertBlocked(Future<?> future) {
        assertThrows(TimeoutException.class, () -> future.get(100, TimeUnit.MILLISECONDS));
    }

    private static <T> Future<T> onFx(Callable<T> action) {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task;
    }

    private static void stop(ExecutorService pool) throws InterruptedException {
        pool.shutdownNow();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
    }

    public static final class Gates {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger constructions = new AtomicInteger();
        final AtomicInteger initializations = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("expected lifecycle failure");
        boolean fail;

        void block() {
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test gate timed out");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
        }

        void awaitEntered() throws InterruptedException {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
        }
    }

    @Bean
    public static class BlockingBean {
        final Gates gates;
        boolean ready;
        public BlockingBean(Gates gates) { this.gates = gates; gates.constructions.incrementAndGet(); }
        @Initialize
        void initialize() {
            gates.initializations.incrementAndGet();
            gates.block();
            if (gates.fail) throw gates.failure;
            ready = true;
        }
    }

    @Bean
    public static class ConstructorBean {
        public ConstructorBean(Gates gates) { gates.constructions.incrementAndGet(); gates.block(); }
    }

    @Bean
    public static class FailingConstructor {
        public FailingConstructor(Gates gates) {
            gates.constructions.incrementAndGet();
            gates.block();
            throw gates.failure;
        }
    }

    @Bean
    public static class RecursiveBean {
        public RecursiveBean(AppContext context) { context.getBean(RecursiveBean.class, "", context); }
    }

    @Bean
    public static class FxBean {
        final AppContext context;
        boolean onFxThread;
        FxBean observed;
        public FxBean(AppContext context) { this.context = context; }
        @Initialize @OnFXThread
        void initialize() {
            onFxThread = Platform.isFxApplicationThread();
            observed = context.getBean(FxBean.class, "");
        }
    }

    @Bean
    public static class Left { @Autowired Right right; }
    @Bean
    public static class Right { @Autowired Left left; }

    @Bean(single = false)
    public static class SpawningBean {
        final AppContext context;
        final boolean spawn;
        boolean ready;
        public SpawningBean(AppContext context, boolean spawn) { this.context = context; this.spawn = spawn; }
        @Initialize
        void initialize() {
            if (spawn) context.getBean(SpawningBean.class, "child", context, false);
            ready = true;
        }
    }

    @Bean(single = false)
    public static class NamedConsumer { @Autowired String configured; }

    @Bean
    public static class MissingDependency {
        @Autowired Runnable missing;
        boolean initialized;
        @Initialize
        void initialize() { initialized = true; }
    }
}
