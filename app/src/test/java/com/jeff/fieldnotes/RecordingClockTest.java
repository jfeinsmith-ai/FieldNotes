package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RecordingClockTest {
    @Test public void notStartedReadsZero() {
        RecordingClock clock = new RecordingClock();
        assertFalse(clock.started());
        assertEquals(0, clock.elapsed(50_000));
        assertFalse(clock.pause(50_000));
    }

    @Test public void countsWhileRecording() {
        RecordingClock clock = new RecordingClock();
        clock.start(10_000);
        assertEquals(5_000, clock.elapsed(15_000));
    }

    @Test public void freezesWhilePausedAndSkipsThePauseAfterContinuing() {
        RecordingClock clock = new RecordingClock();
        clock.start(10_000);
        assertTrue(clock.pause(20_000));
        assertTrue(clock.paused());
        assertEquals(10_000, clock.elapsed(20_000));
        assertEquals(10_000, clock.elapsed(90_000));
        assertTrue(clock.resume(90_000));
        assertFalse(clock.paused());
        assertEquals(15_000, clock.elapsed(95_000));
    }

    @Test public void addsUpSeveralPauses() {
        RecordingClock clock = new RecordingClock();
        clock.start(0 + 1);
        clock.pause(1 + 1_000);
        clock.resume(1 + 4_000);
        clock.pause(1 + 6_000);
        clock.resume(1 + 10_000);
        // Recorded 0–1 s and 4–6 s and 10–12 s.
        assertEquals(5_000, clock.elapsed(1 + 12_000));
    }

    @Test public void repeatedPressesDoNothing() {
        RecordingClock clock = new RecordingClock();
        clock.start(1_000);
        assertFalse(clock.resume(2_000));
        assertTrue(clock.pause(3_000));
        assertFalse(clock.pause(4_000));
        assertEquals(2_000, clock.elapsed(9_000));
        assertTrue(clock.resume(9_000));
        assertFalse(clock.resume(10_000));
        assertEquals(3_000, clock.elapsed(10_000));
    }

    @Test public void newRecordingForgetsOldPauses() {
        RecordingClock clock = new RecordingClock();
        clock.start(1_000);
        clock.pause(2_000);
        clock.reset();
        assertFalse(clock.started());
        assertFalse(clock.paused());
        clock.start(100_000);
        assertEquals(3_000, clock.elapsed(103_000));
    }
}
