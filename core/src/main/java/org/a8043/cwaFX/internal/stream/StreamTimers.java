package org.a8043.cwaFX.internal.stream;

import org.a8043.cwaFX.internal.stream.Stream.Link;
import org.a8043.cwaFX.internal.stream.Stream.Scope;
import org.a8043.cwaFX.userEvent.EventStream;
import org.a8043.cwaFX.userEvent.Scheduler;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class StreamTimers {
    private static final ScheduledThreadPoolExecutor EXECUTOR = new ScheduledThreadPoolExecutor(
        2, Thread.ofPlatform().daemon().name("CwaFX event timer-", 0).factory());

    static {
        EXECUTOR.setRemoveOnCancelPolicy(true);
    }

    static final Scheduler DEFAULT = (delay, action) -> {
        var future = EXECUTOR.schedule(action, delay.toNanos(), TimeUnit.NANOSECONDS);
        return () -> future.cancel(false);
    };

    enum Mode {
        DEBOUNCE, LEADING, TRAILING
    }

    private StreamTimers() {
    }

    static <T> EventStream<T> window(EventStream<T> source, Duration duration, Scheduler scheduler, Mode mode) {
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(scheduler, "scheduler");
        if (duration.isNegative()) throw new IllegalArgumentException("Event stream duration must not be negative.");
        try {
            duration.toNanos();
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("Event stream duration is too large.", overflow);
        }
        if (duration.isZero()) return source;
        Stream<T> upstream = Streams.stream(source);
        return upstream.derive(link -> new Window<>(link, duration, scheduler, mode).start(upstream));
    }

    private static final class Window<T> {
        private final Link<T> output;
        private final Duration duration;
        private final Scheduler scheduler;
        private final Mode mode;
        private Scope timer;
        private T latest;

        private Window(Link<T> output, Duration duration, Scheduler scheduler, Mode mode) {
            this.output = output;
            this.duration = duration;
            this.scheduler = scheduler;
            this.mode = mode;
        }

        void start(Stream<T> upstream) {
            output.listen(upstream, this::next, output::fail, this::complete);
        }

        private void next(T value) {
            if (mode != Mode.LEADING) latest = value;
            if (timer != null) {
                if (mode != Mode.DEBOUNCE) return;
                timer.close();
            }
            Scope scheduled = output.child();
            timer = scheduled;
            Streams.evaluate(output, () -> Objects.requireNonNull(scheduler.schedule(duration,
                () -> output.dispatch(() -> elapsed(scheduled), true)), "Scheduler returned no subscription"), handle -> {
                scheduled.onClose(handle::close);
                if (mode == Mode.LEADING) output.next(value);
            });
        }

        private void elapsed(Scope scheduled) {
            if (timer != scheduled || scheduled.isClosed()) return;
            T value = clearWindow();
            if (mode != Mode.LEADING) output.next(value);
        }

        private T clearWindow() {
            Scope previous = timer;
            T value = latest;
            timer = null;
            latest = null;
            previous.close();
            return value;
        }

        private void complete() {
            if (timer != null) {
                T value = clearWindow();
                if (mode != Mode.LEADING) output.next(value);
            }
            output.complete();
        }
    }
}
