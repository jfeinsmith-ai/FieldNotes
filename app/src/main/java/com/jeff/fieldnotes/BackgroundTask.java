package com.jeff.fieldnotes;

import java.util.concurrent.CancellationException;

/**
 * The state every long background job shows on screen: whether it is running, a status line the UI polls, and a
 * cancel request the worker checks. Used by summaries and by model imports and removals.
 */
class BackgroundTask {
    private volatile boolean running;
    private volatile boolean cancelled;
    private volatile String message = "";

    /** Marks the task running with a first status line; false when it is already running. */
    synchronized boolean begin(String status) {
        if (running) return false;
        running = true;
        cancelled = false;
        message = status;
        return true;
    }

    boolean running() {
        return running;
    }

    boolean cancelled() {
        return cancelled;
    }

    String message() {
        return message;
    }

    /** A progress line; ignored after a cancel request so "Stopping…" stays visible. */
    void update(String status) {
        if (!cancelled) message = status;
    }

    /** Asks the worker to stop. Returns false when the task can no longer be cancelled. */
    synchronized boolean cancel(String status) {
        if (!running || cancelled) return false;
        cancelled = true;
        message = status;
        return true;
    }

    void checkCancelled() {
        if (cancelled) throw new CancellationException();
    }

    /** The final status line, shown after the task ends. */
    synchronized void finish(String status) {
        message = status;
        running = false;
    }
}
