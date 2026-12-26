package org.a8043.cwaFX.internal.stream;

import javafx.application.Platform;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.userEvent.EventStream;
import org.a8043.cwaFX.userEvent.Subscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Consumer;

final class Stream<T> implements EventStream<T> {
    private static final Logger LOG = LoggerFactory.getLogger(Stream.class);
    private final Source<T> source;
    private final Set<Lifetime> owners;
    private final AppContext context;

    Stream(Source<T> source) {
        this(source, Set.of(), null);
    }

    Stream(Source<T> source, Set<Lifetime> owners, AppContext context) {
        this.source = source;
        this.owners = owners;
        this.context = context;
    }

    <R> Stream<R> derive(Source<R> operation) {
        return new Stream<>(operation, owners, context);
    }

    <R> Stream<R> combine(Stream<?> other, Source<R> operation) {
        Set<Lifetime> combined = Collections.newSetFromMap(new IdentityHashMap<>());
        combined.addAll(owners);
        combined.addAll(other.owners);
        return new Stream<>(operation, combined, context != null ? context : other.context);
    }

    @Override
    public Subscription subscribe(DeliveryThread thread, Consumer<? super T> next,
                                  Consumer<? super Throwable> error, Runnable complete) {
        Objects.requireNonNull(next, "onNext");
        Objects.requireNonNull(error, "onError");
        Objects.requireNonNull(complete, "onComplete");
        Session session = new Session(Objects.requireNonNull(thread, "thread"), context);
        Link<T> link = new Link<>(session, session.root, next, error, complete, true);
        try {
            attach(session, session.root);
            link.connect(this);
            return session;
        } catch (RuntimeException | Error failure) {
            session.close();
            throw failure;
        }
    }

    private void attach(Session session, Scope scope) {
        for (Lifetime owner : owners) owner.attach(session, scope);
    }

    @FunctionalInterface
    interface Source<T> {
        void connect(Link<T> link);
    }

    static final class Lifetime {
        private final Map<Session, Integer> sessions = new IdentityHashMap<>();
        private boolean closed;

        void attach(Session session, Scope scope) {
            synchronized (this) {
                if (closed) throw new IllegalStateException("Event stream source is closed.");
                sessions.merge(session, 1, Integer::sum);
            }
            scope.onClose(() -> detach(session));
        }

        private synchronized void detach(Session session) {
            sessions.computeIfPresent(session, (owner, count) -> count == 1 ? null : count - 1);
        }

        synchronized void closeInto(List<Runnable> cleanup) {
            closed = true;
            for (Session session : sessions.keySet()) {
                Runnable release = session.root.stop();
                if (release != null) cleanup.add(release);
            }
            sessions.clear();
        }
    }

    static final class Scope implements Subscription {
        private final Set<Runnable> cleanup = Collections.newSetFromMap(new IdentityHashMap<>());
        private volatile boolean closed;

        boolean isClosed() {
            return closed;
        }

        void onClose(Runnable action) {
            synchronized (this) {
                if (!closed) {
                    cleanup.add(action);
                    return;
                }
            }
            runCleanup(action);
        }

        Scope child() {
            Scope child = new Scope();
            Runnable release = child::close;
            onClose(release);
            child.onClose(() -> remove(release));
            return child;
        }

        private synchronized void remove(Runnable action) {
            cleanup.remove(action);
        }

        synchronized Runnable stop() {
            if (closed) return null;
            closed = true;
            if (cleanup.isEmpty()) return () -> {
            };
            List<Runnable> actions = new ArrayList<>(cleanup);
            cleanup.clear();
            return () -> actions.forEach(Stream::runCleanup);
        }

        @Override
        public void close() {
            Runnable release = stop();
            if (release != null) release.run();
        }
    }

    private static void runCleanup(Runnable cleanup) {
        try {
            cleanup.run();
        } catch (RuntimeException | Error failure) {
            LOG.error("Unable to release an event stream subscription", failure);
        }
    }

    private static final class Session implements Subscription {
        private final Scope root = new Scope();
        private final DeliveryThread thread;
        private final AppContext context;
        private final ArrayDeque<Runnable> pending = new ArrayDeque<>();
        private Thread delivering;

        private Session(DeliveryThread thread, AppContext context) {
            this.thread = thread;
            this.context = context;
            root.onClose(() -> {
                synchronized (pending) {
                    pending.clear();
                }
            });
        }

        private void dispatch(Runnable action, boolean asynchronous) {
            if (root.isClosed()) return;
            try {
                if (thread == DeliveryThread.FX && !Platform.isFxApplicationThread()) {
                    CwaFX application = CwaFX.getInstance();
                    AppContext dispatcher = context == null && application != null ? application.getContext() : context;
                    if (dispatcher == null) {
                        Platform.runLater(() -> dispatch(action, true));
                        return;
                    }
                    dispatcher.runOnFxThread(() -> {
                        drain(action);
                        return null;
                    });
                } else {
                    drain(action);
                }
            } catch (RuntimeException | Error failure) {
                close();
                if (!asynchronous) throw failure;
                LOG.error("Asynchronous event stream callback failed", failure);
            }
        }

        private void drain(Runnable action) {
            boolean nested;
            synchronized (pending) {
                if (root.isClosed()) return;
                nested = delivering == Thread.currentThread();
                if (!nested && delivering != null) {
                    pending.addLast(action);
                    return;
                }
                delivering = Thread.currentThread();
            }
            if (nested) {
                action.run();
                return;
            }
            try {
                action.run();
                while (true) {
                    synchronized (pending) {
                        action = pending.pollFirst();
                        if (action == null) {
                            delivering = null;
                            return;
                        }
                    }
                    if (!root.isClosed()) {
                        try {
                            action.run();
                        } catch (RuntimeException | Error failure) {
                            close();
                            LOG.error("Concurrent event stream callback failed", failure);
                        }
                    }
                }
            } catch (RuntimeException | Error failure) {
                close();
                synchronized (pending) {
                    pending.clear();
                    delivering = null;
                }
                throw failure;
            }
        }

        @Override
        public void close() {
            root.close();
        }
    }

    static final class Link<T> {
        private final Session session;
        private final Scope scope;
        private final Consumer<? super T> next;
        private final Consumer<? super Throwable> error;
        private final Runnable complete;
        private final boolean terminal;

        private Link(Session session, Scope scope, Consumer<? super T> next,
                     Consumer<? super Throwable> error, Runnable complete, boolean terminal) {
            this.session = session;
            this.scope = scope;
            this.next = next;
            this.error = error;
            this.complete = complete;
            this.terminal = terminal;
        }

        AppContext context() {
            return session.context;
        }

        boolean isClosed() {
            return scope.isClosed() || session.root.isClosed();
        }

        Scope child() {
            return scope.child();
        }

        void onClose(Runnable cleanup) {
            scope.onClose(cleanup);
        }

        void cancelPipeline() {
            session.close();
        }

        <U> Link<U> input(Scope child, Consumer<? super U> onNext, Consumer<? super Throwable> onError, Runnable onComplete) {
            return new Link<>(session, child, onNext, onError, onComplete, false);
        }

        <U> void listen(Stream<? extends U> upstream, Consumer<? super U> onNext,
                        Consumer<? super Throwable> onError, Runnable onComplete) {
            this.<U>input(child(), onNext, onError, onComplete).connect(upstream);
        }

        @SuppressWarnings("unchecked")
            // A stream only sends values of its declared type to the link.
        void connect(Stream<? extends T> upstream) {
            if (!isClosed()) ((Stream<T>) upstream).source.connect(this);
        }

        void connectOwned(Stream<? extends T> upstream) {
            if (isClosed()) return;
            try {
                upstream.attach(session, scope);
            } catch (IllegalStateException unavailable) {
                fail(unavailable);
                return;
            }
            connect(upstream);
        }

        void dispatch(Runnable action, boolean asynchronous) {
            if (!isClosed()) session.dispatch(() -> {
                if (!isClosed()) action.run();
            }, asynchronous);
        }

        void next(T value) {
            if (isClosed()) return;
            if (!terminal) {
                next.accept(value);
                return;
            }
            try {
                next.accept(value);
            } catch (Throwable failure) {
                fail(failure);
            }
        }

        void fail(Throwable failure) {
            if (isClosed()) return;
            Runnable release = scope.stop();
            if (release == null) return;
            release.run();
            if (terminal || !session.root.isClosed()) error.accept(failure);
        }

        void complete() {
            if (isClosed()) return;
            Runnable release = scope.stop();
            if (release == null) return;
            release.run();
            if (terminal || !session.root.isClosed()) complete.run();
        }
    }
}
