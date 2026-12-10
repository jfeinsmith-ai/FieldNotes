package com.jeff.fieldnotes;

/** Recent loudness, one value per 100 ms chunk from 0 to 1, for the live waveform on the recording screen. */
final class LevelHistory {
    private final float[] levels;
    private int next;
    private int size;

    LevelHistory(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity");
        levels = new float[capacity];
    }

    synchronized void clear() {
        next = 0;
        size = 0;
    }

    /** Adds the loudness of 16-bit samples: their peak, on a square-root scale so quiet speech still shows. */
    void add(short[] samples, int count) {
        int peak = 0;
        for (int i = 0; i < count; i++) peak = Math.max(peak, Math.abs((int) samples[i]));
        add((float) Math.sqrt(Math.min(1.0, peak / 32767.0)));
    }

    synchronized void add(float level) {
        levels[next] = Math.max(0f, Math.min(1f, level));
        next = (next + 1) % levels.length;
        size = Math.min(size + 1, levels.length);
    }

    /** Copies up to {@code into.length} of the newest levels, oldest first; returns how many were copied. */
    synchronized int recent(float[] into) {
        int count = Math.min(size, into.length);
        for (int i = 0; i < count; i++) {
            into[i] = levels[(next - count + i + levels.length) % levels.length];
        }
        return count;
    }
}
