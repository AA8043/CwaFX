package org.a8043.cwaFX;

import javafx.application.Platform;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Initialize;
import org.a8043.cwaFX.annotations.bean.OnEvent;
import org.a8043.cwaFX.annotations.bean.OnEventStream;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.a8043.cwaFX.userEvent.Event;
import org.a8043.cwaFX.userEvent.EventPublisher;
import org.a8043.cwaFX.userEvent.EventStream;
import org.a8043.cwaFX.userEvent.UserEventWrapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class EventStreamTest {
    @Test
    void injectsDuringStartupAndMatchesConcreteEventsFromBothPublishers() {
        CwaFX app = new CwaFX(EventStreamTest.class, new String[0]);
        AppContext context = app.getContext();
        Listener bean = new Listener();
        context.addBean(new BeanKey(Listener.class, "startup"), bean);
        assertNull(bean.events);

        EventPublisher publisher = new EventPublisher(app);
        publisher.publish(new Message("before subscription"));
        app.publishUserEvent(new Message("queued"));
        registerType(app, Listener.class);
        app.notifyEvent(new InitEvent(1));
        assertNotNull(bean.events);
        assertNull(bean.subscription);
        app.notifyEvent(new InitEvent(2));

        app.addOnEvent(event -> {
            if (event instanceof UserEventWrapper wrapper && wrapper.getEvent().getClass() == Message.class) {
                bean.received.add("framework " + ((Message) wrapper.getEvent()).text);
            }
        });
        app.dispatchPendingUserEvents();
        publisher.publish(new Message("direct"));
        app.publishUserEvent(new Message("live"));
        publisher.publish(new DerivedMessage("subclass"));
        bean.subscription.close();
        bean.subscription.close();
        publisher.publish(new Message("closed"));

        assertEquals(List.of("handler queued", "stream queued", "framework queued",
            "handler direct", "stream direct", "framework direct", "handler live", "stream live", "framework live",
            "handler closed", "framework closed"), bean.received);
    }

    @Test
    void closesStreamsAfterLastAliasRemovalAndSuccessfulReplacement() {
        CwaFX app = readyApplication();
        AppContext context = app.getContext();
        Listener original = new Listener();
        BeanKey key = new BeanKey(Listener.class, "primary");
        BeanKey alias = new BeanKey(Object.class, "alias");
        context.addBean(key, original);
        EventStream<Event> originalStream = original.events;
        context.addBean(alias, original);
        assertSame(originalStream, original.events);

        Listener failed = new Listener();
        failed.initializationFailure = new IllegalStateException("initializer failed");
        assertSame(failed.initializationFailure,
            assertThrows(IllegalStateException.class, () -> context.addBean(key, failed)));
        assertSame(original, context.findBeanExact(Listener.class, "primary"));
        assertThrows(IllegalStateException.class, () -> failed.events.subscribe(event -> fail("closed stream")));

        BeanKey rejected = new BeanKey(Listener.class, "rejected");
        try (var rejectAlias = app.subscribeOnEvent(event -> {
            if (event instanceof NewBeanEvent added && added.getKey().equals(rejected)) {
                throw new IllegalStateException("alias rejected");
            }
        })) {
            assertThrows(IllegalStateException.class, () -> context.addBean(rejected, original));
        }
        assertTrue(context.removeBean(rejected, original));
        BeanKey accepted = new BeanKey(Listener.class, "accepted");
        context.addBean(accepted, original);
        assertTrue(context.removeBean(accepted, original));

        Listener replacement = new Listener();
        context.addBean(key, replacement);
        EventPublisher publisher = new EventPublisher(app);
        publisher.publish(new Message("aliased"));
        assertEquals(List.of("handler aliased", "stream aliased"), original.received);

        assertTrue(context.removeBean(alias, original));
        assertThrows(IllegalStateException.class, () -> originalStream.subscribe(event -> fail("closed stream")));
        Listener newer = new Listener();
        context.addBean(key, newer);
        assertThrows(IllegalStateException.class, () -> replacement.events.subscribe(event -> fail("closed stream")));
        publisher.publish(new Message("replacement"));
        assertEquals(List.of("handler aliased", "stream aliased"), original.received);
        assertEquals(List.of("handler replacement", "stream replacement"), newer.received);
    }

    @Test
    void fxDeliveryIsSynchronousAndCanPublishNestedEvents() throws Exception {
        CommandTestSupport.startToolkit();
        CwaFX app = readyApplication();
        Listener bean = new Listener();
        app.getContext().addBean(new BeanKey(Listener.class, "live"), bean);
        EventPublisher publisher = new EventPublisher(app);
        Thread publishingThread = Thread.currentThread();
        List<String> trace = new ArrayList<>();
        bean.messages.subscribe(event -> {
            assertEquals(event.text.equals("nested"), Platform.isFxApplicationThread());
            if (event.text.equals("outer")) assertSame(publishingThread, Thread.currentThread());
            trace.add("publisher " + event.text);
        });
        IllegalStateException failure = new IllegalStateException("FX callback failed");
        bean.messages.subscribe(EventStream.DeliveryThread.FX, event -> {
            assertTrue(Platform.isFxApplicationThread());
            trace.add("FX " + event.text);
            if (event.text.equals("outer")) {
                publisher.publish(new Message("nested"));
                trace.add("outer finished");
            }
            if (event.text.equals("failure")) throw failure;
        });

        publisher.publish(new Message("outer"));
        assertEquals(List.of("publisher outer", "FX outer", "publisher nested", "FX nested", "outer finished"), trace);
        assertSame(failure, assertThrows(IllegalStateException.class, () -> publisher.publish(new Message("failure"))));

        CommandTestSupport.onFx(() -> {
            app.stopApplication();
            return null;
        });
        assertThrows(IllegalStateException.class, () -> bean.messages.subscribe(event -> fail("closed stream")));
    }

    @Test
    void rejectsInvalidFieldsAtRuntimeWithoutTheAnnotationProcessor() {
        CwaFX app = new CwaFX(EventStreamTest.class, new String[0]);
        registerType(app, InvalidListener.class);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> app.getContext()
            .addBean(new BeanKey(InvalidListener.class, "invalid"), new InvalidListener()));
        assertTrue(failure.getMessage().contains("Invalid @OnEventStream field"));
    }

    @Test
    void beanRemovalSilentlyCancelsTimersAndInnersEvenAfterTheOuterCompletes() {
        CwaFX app = readyApplication();
        Listener bean = new Listener();
        BeanKey key = new BeanKey(Listener.class, "managed");
        app.getContext().addBean(key, bean);
        var future = new CompletableFuture<String>();
        AtomicReference<Runnable> timer = new AtomicReference<>();
        AtomicBoolean timerCancelled = new AtomicBoolean();
        bean.messages.take(1).flatMap(message -> EventStream.fromCompletableFuture(future))
            .subscribe(value -> fail("Cancelled inner stream emitted"),
                failure -> fail("Bean disposal signalled an error"), () -> fail("Bean disposal signalled completion"));
        bean.messages.debounce(Duration.ofMillis(10), (delay, action) -> {
            timer.set(action);
            return () -> timerCancelled.set(true);
        }).subscribe(value -> fail("Cancelled timer emitted"));

        new EventPublisher(app).publish(new Message("start"));
        assertNotNull(timer.get());
        assertFalse(future.isDone());
        assertTrue(app.getContext().removeBean(key, bean));
        assertTrue(future.isCancelled());
        assertTrue(timerCancelled.get());
        timer.get().run();
    }

    private static CwaFX readyApplication() {
        CwaFX app = new CwaFX(EventStreamTest.class, new String[0]);
        registerType(app, Listener.class);
        app.notifyEvent(new InitEvent(2));
        return app;
    }

    private static void registerType(CwaFX app, Class<?> type) {
        app.getContext().getClasses().register(type, Arrays.asList(type.getAnnotations()));
    }

    private static class Message extends Event {
        private final String text;

        private Message(String text) {
            this.text = text;
        }
    }

    private static final class DerivedMessage extends Message {
        private DerivedMessage(String text) {
            super(text);
        }
    }

    @Bean(single = false)
    private static final class Listener {
        @OnEventStream(Message.class)
        private EventStream<Event> events;
        @OnEventStream(Message.class)
        private EventStream<Message> messages;
        private final List<String> received = new ArrayList<>();
        private CwaFX.EventSubscription subscription;
        private RuntimeException initializationFailure;

        @Initialize
        private void initialize() {
            subscription = events.subscribe(event -> received.add("stream " + ((Message) event).text));
            if (initializationFailure != null) throw initializationFailure;
        }

        @OnEvent(Message.class)
        private void receive(Message event) {
            received.add("handler " + event.text);
        }
    }

    @Bean
    private static final class InvalidListener {
        @OnEventStream(Message.class)
        private EventStream<Object> events;
    }
}
