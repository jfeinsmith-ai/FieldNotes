package com.jeff.fieldnotes;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Streams decoded PCM of any sample rate and channel count into the app's recording format: 16 kHz, mono,
 * 16-bit little-endian. Channels are averaged. Higher rates are reduced by averaging every input frame that falls
 * into each output sample (a box filter, which also keeps aliasing down); lower rates are linearly interpolated.
 */
final class PcmResampler {
    private final int rate;
    private final int channels;
    private final OutputStream output;
    private final byte[] pair = new byte[2];
    private long inputFrames;
    private long outputFrames;
    private double sum;
    private int count;
    private double previous;
    private long dataBytes;

    PcmResampler(int rate, int channels, OutputStream output) throws IOException {
        if (rate < 1000 || rate > 768_000) throw new IOException("Unsupported audio sample rate: " + rate + " Hz.");
        if (channels < 1 || channels > 32) throw new IOException("Unsupported audio channel count: " + channels + ".");
        this.rate = rate;
        this.channels = channels;
        this.output = output;
    }

    /** Interleaved signed 16-bit samples; {@code samples} counts every channel's sample. */
    void write(short[] interleaved, int samples) throws IOException {
        int frames = samples / channels;
        for (int frame = 0; frame < frames; frame++) {
            int total = 0;
            int base = frame * channels;
            for (int channel = 0; channel < channels; channel++) total += interleaved[base + channel];
            accept((double) total / channels);
        }
    }

    /** Interleaved float samples in -1..1. */
    void write(float[] interleaved, int samples) throws IOException {
        int frames = samples / channels;
        for (int frame = 0; frame < frames; frame++) {
            double total = 0;
            int base = frame * channels;
            for (int channel = 0; channel < channels; channel++) total += interleaved[base + channel];
            accept(total / channels * 32767.0);
        }
    }

    private void accept(double value) throws IOException {
        if (rate >= Wave.SAMPLE_RATE) {
            long target = inputFrames * Wave.SAMPLE_RATE / rate;
            if (count > 0 && target != outputFrames) emitAverage();
            sum += value;
            count++;
        } else {
            // Output k sits at input position k * rate / 16000; emit every k that falls in [i - 1, i).
            if (inputFrames == 0) {
                emit(value);
            } else {
                while (outputFrames * rate < inputFrames * (long) Wave.SAMPLE_RATE) {
                    double position = (double) outputFrames * rate / Wave.SAMPLE_RATE - (inputFrames - 1);
                    emit(previous + (value - previous) * position);
                }
            }
            previous = value;
        }
        inputFrames++;
    }

    private void emitAverage() throws IOException {
        emit(sum / count);
        sum = 0;
        count = 0;
    }

    private void emit(double value) throws IOException {
        long rounded = Math.round(value);
        short sample = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, rounded));
        pair[0] = (byte) sample;
        pair[1] = (byte) (sample >> 8);
        if (dataBytes + 2 > Wave.MAX_DATA_BYTES) throw new IOException("The audio file is too long to import.");
        output.write(pair);
        dataBytes += 2;
        outputFrames++;
    }

    /** Writes any partly filled output sample. */
    void finish() throws IOException {
        if (rate >= Wave.SAMPLE_RATE) {
            if (count > 0) emitAverage();
        } else if (inputFrames > 0) {
            while (outputFrames * rate < inputFrames * (long) Wave.SAMPLE_RATE) emit(previous);
        }
    }

    long dataBytes() {
        return dataBytes;
    }
}
