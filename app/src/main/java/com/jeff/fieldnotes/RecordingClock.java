package com.jeff.fieldnotes;

/**
 * Recorded time for a recording that can be paused. All times are SystemClock.elapsedRealtime() milliseconds,
 * so the clock keeps counting correctly while the phone sleeps. Paused stretches never count.
 */
final class RecordingClock {
    private long startedAt;
    private long pausedAt;
    private long pausedTotal;

    /** Starts counting from {@code now}, forgetting any earlier recording. */
    synchronized void start(long now) {
        startedAt = now;
        pausedAt = 0;
        pausedTotal = 0;
    }

    synchronized void reset() {
        start(0);
    }

    synchronized boolean started() {
        return startedAt != 0;
    }

    synchronized boolean paused() {
        return pausedAt != 0;
    }

    /** Returns false when the clock was not running, so a second press does nothing. */
    synchronized boolean pause(long now) {
        if (startedAt == 0 || pausedAt != 0) return false;
        pausedAt = Math.max(now, startedAt);
        return true;
    }

    /** Returns false when the clock was not paused. */
    synchronized boolean resume(long now) {
        if (pausedAt == 0) return false;
        pausedTotal += Math.max(0, now - pausedAt);
        pausedAt = 0;
        return true;
    }

    /** Milliseconds recorded so far, frozen while paused. */
    synchronized long elapsed(long now) {
        if (startedAt == 0) return 0;
        long end = pausedAt != 0 ? pausedAt : now;
        return Math.max(0, end - startedAt - pausedTotal);
    }
}
