package com.jeff.fieldnotes;

/**
 * Mixes the microphone with captured phone audio. The microphone sets the pace: each microphone chunk is mixed
 * with whatever phone audio has arrived, so a slow or silent playback stream never stalls the recording. Phone audio
 * that runs ahead waits in a bounded queue; past the bound the oldest samples are dropped to keep the two in sync.
 */
final class AudioMixer {
    private final short[] queue;
    private int head;
    private int size;

    AudioMixer(int capacitySamples) {
        if (capacitySamples < 1) throw new IllegalArgumentException("capacity");
        queue = new short[capacitySamples];
    }

    /** Queues phone audio. When the queue is full, the oldest samples make room. */
    void offerPhoneAudio(short[] samples, int count) {
        int start = 0;
        if (count > queue.length) {
            start = count - queue.length;
            count = queue.length;
        }
        int overflow = size + count - queue.length;
        if (overflow > 0) {
            head = (head + overflow) % queue.length;
            size -= overflow;
        }
        for (int i = 0; i < count; i++) queue[(head + size + i) % queue.length] = samples[start + i];
        size += count;
    }

    int queued() {
        return size;
    }

    /** Mixes {@code count} microphone samples with queued phone audio into {@code out}; missing phone audio is silence. */
    void mix(short[] microphone, int count, short[] out) {
        int available = Math.min(count, size);
        for (int i = 0; i < count; i++) {
            int phone = i < available ? queue[(head + i) % queue.length] : 0;
            out[i] = add(microphone[i], phone);
        }
        head = (head + available) % queue.length;
        size -= available;
    }

    /** Sums two 16-bit samples, clipping instead of wrapping around. */
    static short add(int a, int b) {
        int sum = a + b;
        if (sum > Short.MAX_VALUE) return Short.MAX_VALUE;
        if (sum < Short.MIN_VALUE) return Short.MIN_VALUE;
        return (short) sum;
    }

    /** Writes 16-bit samples as little-endian bytes, the WAV byte order. */
    static void toLittleEndian(short[] samples, int count, byte[] out) {
        for (int i = 0; i < count; i++) {
            out[2 * i] = (byte) samples[i];
            out[2 * i + 1] = (byte) (samples[i] >> 8);
        }
    }

    /** True when any sample rises above the noise floor; captured calls and blocked apps arrive as exact zeros. */
    static boolean audible(short[] samples, int count) {
        for (int i = 0; i < count; i++) if (Math.abs(samples[i]) > 16) return true;
        return false;
    }
}
