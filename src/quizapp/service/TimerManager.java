package quizapp.service;

import java.util.function.LongSupplier;

/**
 * Countdown timer for one quiz. It stores a fixed deadline and calculates the
 * remaining time from the clock, so nothing the user does can reset it.
 */
public class TimerManager {

    private final long durationMillis;
    private final LongSupplier clock;
    private long deadline;
    private long frozenRemaining;
    private boolean started;
    private boolean stopped;

    /** Uses System.nanoTime(), which is not affected by changes to the system date. */
    public TimerManager(long durationMillis) {
        this(durationMillis, () -> System.nanoTime() / 1_000_000);
    }

    /** The clock can be replaced, which lets the tests move time forward instantly. */
    public TimerManager(long durationMillis, LongSupplier clock) {
        if (durationMillis <= 0) {
            throw new IllegalArgumentException("Duration must be greater than zero");
        }
        this.durationMillis = durationMillis;
        this.clock = clock;
    }

    /** Starts the countdown. Calling it again has no effect. */
    public synchronized void start() {
        if (!started) {
            deadline = clock.getAsLong() + durationMillis;
            started = true;
        }
    }

    /** Freezes the timer, for example when the quiz is submitted. */
    public synchronized void stop() {
        if (!stopped) {
            frozenRemaining = getRemainingMillis();
            stopped = true;
        }
    }

    /** Time left in milliseconds. The value is never negative. */
    public synchronized long getRemainingMillis() {
        if (stopped) {
            return frozenRemaining;
        }
        if (!started) {
            return durationMillis;
        }
        return Math.max(0, deadline - clock.getAsLong());
    }

    public synchronized boolean isExpired() {
        return started && getRemainingMillis() == 0;
    }

    public synchronized long getElapsedMillis() {
        return durationMillis - getRemainingMillis();
    }

    public long getDurationMillis() {
        return durationMillis;
    }
}
