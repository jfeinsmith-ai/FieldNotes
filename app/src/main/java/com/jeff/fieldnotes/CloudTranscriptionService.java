package com.jeff.fieldnotes;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

public final class CloudTranscriptionService extends Service {
    private static final String CHANNEL = "elevenlabs-transcription";
    private static final int NOTIFICATION = 202;
    private static final long JOB_TIMEOUT_MS = 45 * 60_000L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Transcription.CloudJob job;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Transcription.CloudJob pending = Transcription.takeCloudJob();
        if (pending == null) {
            if (job == null) stopSelf(startId);
            return START_NOT_STICKY;
        }
        job = pending;
        NotificationManager notifications = getSystemService(NotificationManager.class);
        try {
            notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
                "ElevenLabs transcription", NotificationManager.IMPORTANCE_LOW));
            startForeground(NOTIFICATION, notification("Uploading to ElevenLabs…"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } catch (RuntimeException error) {
            Transcription.finishCloud(pending, "Android could not start the ElevenLabs upload.");
            job = null;
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        Runnable timeout = () -> Transcription.stopCloud(pending);
        handler.postDelayed(timeout, JOB_TIMEOUT_MS);
        new Thread(() -> {
            try {
                pending.run(getApplicationContext(), status -> {
                    if (!status.contains("%")) notifications.notify(NOTIFICATION, notification(status));
                });
            } finally {
                handler.removeCallbacks(timeout);
                stopSelf(startId);
            }
        }, "elevenlabs-transcription").start();
        return START_NOT_STICKY;
    }

    private Notification notification(String status) {
        Intent open = new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent destination = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Fieldnotes")
            .setContentText(status)
            .setContentIntent(destination)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build();
    }

    @Override public void onTimeout(int startId, int foregroundServiceType) {
        if (job != null) Transcription.stopCloud(job);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (job != null) job.cancelRequest();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
