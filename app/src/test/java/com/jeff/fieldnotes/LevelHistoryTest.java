package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LevelHistoryTest {
    @Test public void returnsNewestLevelsOldestFirst() {
        LevelHistory history = new LevelHistory(4);
        for (int i = 1; i <= 6; i++) history.add(i / 10f);
        float[] out = new float[3];
        assertEquals(3, history.recent(out));
        assertEquals(0.4f, out[0], 1e-6);
        assertEquals(0.6f, out[2], 1e-6);
    }

    @Test public void shortHistoryCopiesWhatItHas() {
        LevelHistory history = new LevelHistory(8);
        history.add(0.5f);
        float[] out = new float[5];
        assertEquals(1, history.recent(out));
        assertEquals(0.5f, out[0], 1e-6);
        history.clear();
        assertEquals(0, history.recent(out));
    }

    @Test public void loudnessIsPeakOnSquareRootScale() {
        LevelHistory history = new LevelHistory(2);
        history.add(new short[]{0, -8192, 100}, 3);
        history.add(new short[]{Short.MIN_VALUE}, 1);
        float[] out = new float[2];
        history.recent(out);
        assertEquals(Math.sqrt(8192 / 32767.0), out[0], 1e-4);
        assertEquals(1f, out[1], 1e-6);
    }
}
