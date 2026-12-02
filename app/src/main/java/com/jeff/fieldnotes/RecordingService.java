package com.jeff.fieldnotes;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.IBinder;
import android.os.SystemClock;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public final class RecordingService extends Service {
    static final String STOP = "com.jeff.fieldnotes.STOP_RECORDING";
    private static final String CHANNEL = "recordings";
    private static final int NOTIFICATION_ID = 10;

    static volatile boolean running;
    static volatile long startedAt;
    static volatile File active;
    static volatile File lastSaved;
    static volatile String error;
    private volatile boolean stopRequested;

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || STOP.equals(intent.getAction())) {
            requestStop();
            if (!running) stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        startedAt = 0;
        error = null;
        stopRequested = false;
        try {
            startForeground(NOTIFICATION_ID, notification());
        } catch (RuntimeException e) {
            error = "Could not start microphone recording. Check the microphone permission.";
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        new Thread(this::record, "microphone").start();
        return START_NOT_STICKY;
    }

    void requestStop() {
        stopRequested = true;
    }

    @Override public void onDestroy() {
        requestStop();
        super.onDestroy();
    }

    private Notification notification() {
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, RecordingService.class)
            .setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Fieldnotes is recording")
            .setContentText("Tap to return to the recorder.")
            .setContentIntent(open)
            .setOngoing(true)
            .setUsesChronometer(true)
            .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
            .build();
    }

    private void record() {
        AudioRecord microphone = null;
        File note = null;
        File file = null;
        try {
            int buffer = AudioRecord.getMinBufferSize(Wave.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
            if (buffer <= 0) throw new IOException("This microphone cannot record at 16 kHz.");
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                throw new IOException("Could not record audio. Check microphone access.");
            }
            microphone = new AudioRecord(MediaRecorder.AudioSource.MIC, Wave.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(buffer, 6400));
            if (microphone.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IOException("Could not open the microphone.");
            }

            note = new NoteStore(this).newRecording(false);
            active = note;
            new File(note, "unfinished").createNewFile();
            file = NoteStore.audio(note);
            try (BufferedOutputStream audio = new BufferedOutputStream(new FileOutputStream(file))) {
                audio.write(Wave.header(0));
                microphone.startRecording();
                if (microphone.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    throw new IOException("Android did not start the microphone.");
                }
                startedAt = SystemClock.elapsedRealtime();
                byte[] frames = new byte[3200];
                long written = 0;
                while (!stopRequested && written + frames.length <= Wave.MAX_DATA_BYTES) {
                    int count = microphone.read(frames, 0, frames.length);
                    if (count < 0) throw new IOException("The microphone stopped responding.");
                    audio.write(frames, 0, count);
                    written += count;
                }
            }
        } catch (IOException | RuntimeException e) {
            error = e instanceof IOException ? e.getMessage() : "Could not record audio. Check microphone access.";
        } finally {
            if (microphone != null) microphone.release();
            if (file != null && file.length() > Wave.HEADER_BYTES) {
                try {
                    Wave.finish(file);
                    new File(note, "unfinished").delete();
                    lastSaved = note;
                } catch (IOException e) {
                    error = "Could not finish the WAV file.";
                }
            } else if (note != null) {
                try {
                    NoteStore.deleteRecording(note);
                } catch (IOException ignored) {}
            }
            new android.os.Handler(getMainLooper()).post(() -> {
                active = null;
                running = false;
                startedAt = 0;
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            });
        }
    }
}
