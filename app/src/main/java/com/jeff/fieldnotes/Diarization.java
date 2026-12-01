package com.jeff.fieldnotes;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.os.SystemClock;

import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationSegment;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class Diarization {
    private Diarization() {}

    static OfflineSpeakerDiarizationSegment[] analyze(Context context, File audio) throws IOException {
        File result = File.createTempFile("speaker-intervals-", ".bin", context.getCacheDir());
        Detection connection = new Detection(audio, result);
        boolean bound = false;
        try {
            bound = context.bindService(new Intent(context, SpeakerDetectionService.class), connection,
                Context.BIND_AUTO_CREATE);
            if (!bound) throw new IOException("Could not start speaker detection.");
            connection.await();
            return readIntervals(result);
        } finally {
            connection.closed = true;
            try {
                if (bound) context.unbindService(connection);
            } finally {
                if (!result.delete() && result.exists()) {
                    android.util.Log.w("Fieldnotes", "Could not remove temporary speaker intervals.");
                }
            }
        }
    }

    private static OfflineSpeakerDiarizationSegment[] readIntervals(File file) throws IOException {
        long length = Files.size(file.toPath());
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            int count = input.readInt();
            if (count < 0 || length != 4L + 12L * count) throw new IOException("Incomplete speaker intervals.");
            OfflineSpeakerDiarizationSegment[] intervals = new OfflineSpeakerDiarizationSegment[count];
            for (int index = 0; index < count; index++) {
                if (index % 1024 == 0) Transcription.checkCancelled();
                intervals[index] = new OfflineSpeakerDiarizationSegment(input.readFloat(), input.readFloat(), input.readInt());
            }
            return intervals;
        }
    }

    private static final class Detection implements ServiceConnection {
        private final File audio;
        private final File result;
        private final CountDownLatch done = new CountDownLatch(1);
        private volatile boolean connected;
        private volatile boolean closed;
        private volatile String failure;
        private final Messenger reply = new Messenger(new Handler(Looper.getMainLooper(), this::receive));

        Detection(File audio, File result) {
            this.audio = audio;
            this.result = result;
        }

        private boolean receive(Message message) {
            if (closed || done.getCount() == 0) return true;
            if (message.what == SpeakerDetectionService.STATUS) {
                if (!Transcription.cancelled()) Transcription.message = message.getData().getString("status", "");
            } else if (message.what == SpeakerDetectionService.RESULT) {
                finish(message.getData().getString("error"));
            }
            return true;
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (closed || done.getCount() == 0 || Transcription.cancelled()) return;
            Message request = Message.obtain(null, SpeakerDetectionService.ANALYZE);
            Bundle data = new Bundle();
            data.putString("audio", audio.getAbsolutePath());
            data.putString("result", result.getAbsolutePath());
            request.setData(data);
            request.replyTo = reply;
            try {
                new Messenger(binder).send(request);
                connected = true;
            } catch (RemoteException error) {
                finish("The speaker detection process disconnected.");
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            finish("The speaker detection process stopped unexpectedly.");
        }

        @Override public void onBindingDied(ComponentName name) {
            finish("The speaker detection process stopped unexpectedly.");
        }

        @Override public void onNullBinding(ComponentName name) {
            finish("Speaker detection is unavailable.");
        }

        private void finish(String error) {
            if (done.getCount() == 0) return;
            failure = error;
            done.countDown();
        }

        void await() throws IOException {
            long started = SystemClock.elapsedRealtime();
            try {
                while (!done.await(250, TimeUnit.MILLISECONDS)) {
                    Transcription.checkCancelled();
                    long elapsed = SystemClock.elapsedRealtime() - started;
                    if ((!connected && elapsed > 30_000) || elapsed > 30 * 60_000L) {
                        throw new IOException("Speaker detection timed out.");
                    }
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while detecting speakers.", error);
            }
            Transcription.checkCancelled();
            if (failure != null) throw new IOException(failure);
        }
    }
}
