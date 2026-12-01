package com.jeff.fieldnotes;

import android.app.Application;
import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import com.k2fsa.sherpa.onnx.FastClusteringConfig;
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization;
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationConfig;
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationSegment;
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationModelConfig;
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationPyannoteModelConfig;
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class SpeakerDetectionService extends Service {
    static final int ANALYZE = 1;
    static final int STATUS = 2;
    static final int RESULT = 3;
    private volatile boolean running;
    private boolean destroyed;

    @Override public IBinder onBind(Intent intent) {
        if (!Application.getProcessName().equals(getPackageName() + ":speakers")) return null;
        return new Messenger(new Handler(Looper.getMainLooper(), this::receive)).getBinder();
    }

    private boolean receive(Message message) {
        if (destroyed || message.what != ANALYZE || message.replyTo == null) return false;
        Messenger reply = message.replyTo;
        if (running) {
            report(reply, RESULT, "error", "Speaker detection is already running.");
            return true;
        }
        String audio = message.getData().getString("audio");
        String result = message.getData().getString("result");
        if (audio == null || result == null) {
            report(reply, RESULT, "error", "Speaker detection did not receive an audio file.");
            return true;
        }
        running = true;
        new Thread(() -> analyze(new File(audio), new File(result), reply), "speaker-detection").start();
        return true;
    }

    @Override public boolean onUnbind(Intent intent) {
        // The client cancelled or went away while native code was still running.
        if (running && Application.getProcessName().equals(getPackageName() + ":speakers")) {
            Process.killProcess(Process.myPid());
        }
        return false;
    }

    @Override public void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    private void analyze(File audio, File result, Messenger reply) {
        String failure = null;
        try {
            writeIntervals(result, detect(audio, reply));
        } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError error) {
            Log.w("Fieldnotes", "Speaker detection failed in the worker process", error);
            failure = "The speaker engine could not finish.";
        } finally {
            running = false;
        }
        report(reply, RESULT, "error", failure);
    }

    private OfflineSpeakerDiarizationSegment[] detect(File audio, Messenger reply) throws IOException {
        long sampleCount = (audio.length() - Wave.HEADER_BYTES) / 2;
        if (sampleCount < Wave.SAMPLE_RATE / 5) return new OfflineSpeakerDiarizationSegment[0];
        if (sampleCount > Integer.MAX_VALUE - 8 || sampleCount * Float.BYTES > Runtime.getRuntime().maxMemory() * 3 / 4) {
            throw new IOException("This recording is too long for the speaker engine's audio buffer.");
        }
        report(reply, STATUS, "status", "Reading audio for speaker detection…");
        float[] samples = new float[(int) sampleCount];
        byte[] buffer = new byte[65536];
        ByteBuffer pcm = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN);
        try (RandomAccessFile input = new RandomAccessFile(audio, "r")) {
            input.seek(Wave.HEADER_BYTES);
            for (int offset = 0; offset < samples.length;) {
                int count = Math.min(buffer.length / 2, samples.length - offset);
                input.readFully(buffer, 0, count * 2);
                pcm.rewind();
                for (int i = 0; i < count; i++) samples[offset++] = pcm.getShort() / 32768f;
            }
        }
        report(reply, STATUS, "status", "Loading speaker models…");
        OfflineSpeakerDiarizationConfig configuration = new OfflineSpeakerDiarizationConfig(
            new OfflineSpeakerSegmentationModelConfig(
                new OfflineSpeakerSegmentationPyannoteModelConfig("speaker-segmentation.onnx"), 2, false, "cpu"),
            new SpeakerEmbeddingExtractorConfig("speaker-embedding.onnx", 2, false, "cpu"),
            new FastClusteringConfig(-1, 0.85f), 0.2f, 0.3f);
        OfflineSpeakerDiarization engine = new OfflineSpeakerDiarization(getAssets(), configuration);
        try {
            report(reply, STATUS, "status", "Finding speakers…");
            // This sherpa version looks up a primitive JNI signature that a Java Function3 lambda lacks.
            OfflineSpeakerDiarizationSegment[] segments = engine.process(samples);
            if (segments == null) throw new IOException("Speaker detection returned no result.");
            return segments;
        } finally {
            engine.release();
        }
    }

    private static void writeIntervals(File result, OfflineSpeakerDiarizationSegment[] segments) throws IOException {
        try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(result)))) {
            output.writeInt(segments.length);
            for (OfflineSpeakerDiarizationSegment segment : segments) {
                output.writeFloat(segment.getStart());
                output.writeFloat(segment.getEnd());
                output.writeInt(segment.getSpeaker());
            }
        }
    }

    private static void report(Messenger reply, int type, String key, String value) {
        Message message = Message.obtain(null, type);
        Bundle data = new Bundle();
        data.putString(key, value);
        message.setData(data);
        try {
            reply.send(message);
        } catch (RemoteException error) {
            Log.d("Fieldnotes", "The transcription client disconnected.");
        }
    }
}
