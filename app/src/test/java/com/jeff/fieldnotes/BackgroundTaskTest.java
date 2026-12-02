package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.concurrent.CancellationException;

/** The shared status, cancel and finish rules for summaries and model imports. */
public class BackgroundTaskTest {
    @Test
    public void onlyOneRunAtATime() {
        BackgroundTask task = new BackgroundTask();
        assertTrue(task.begin("Importing…"));
        assertFalse(task.begin("Importing again…"));
        assertEquals("Importing…", task.message());
        task.finish("Ready.");
        assertFalse(task.running());
        assertEquals("Ready.", task.message());
        assertTrue(task.begin("Importing…"));
    }

    @Test
    public void cancelKeepsItsMessageAndStopsTheWorker() {
        BackgroundTask task = new BackgroundTask();
        task.begin("Working…");
        assertTrue(task.cancel("Stopping…"));
        assertFalse(task.cancel("Stopping again…"));
        task.update("Step 2…");
        assertEquals("Stopping…", task.message());
        try {
            task.checkCancelled();
            fail();
        } catch (CancellationException expected) {
            // Stopped.
        }
        task.finish("Cancelled.");
        assertEquals("Cancelled.", task.message());
    }

    @Test
    public void aFinishedTaskCannotBeCancelled() {
        BackgroundTask task = new BackgroundTask();
        assertFalse(task.cancel("Stopping…"));
        task.begin("Working…");
        task.finish("Done.");
        assertFalse(task.cancel("Stopping…"));
        assertFalse(task.cancelled());
    }

    @Test
    public void aNewRunClearsAnOldCancel() {
        BackgroundTask task = new BackgroundTask();
        task.begin("Working…");
        task.cancel("Stopping…");
        task.finish("Cancelled.");
        task.begin("Working…");
        assertFalse(task.cancelled());
        task.checkCancelled();
    }
}
