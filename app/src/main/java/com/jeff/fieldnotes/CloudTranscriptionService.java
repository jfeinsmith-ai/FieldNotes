package com.jeff.fieldnotes;

import android.app.Notification;
import android.app.NotificationManager;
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
            startForeground(NOTIFICATION, notification(pending.engine.provider, "Uploading to " + pending.engine.provider + "…"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } catch (RuntimeException error) {
            Transcription.finishCloud(pending, "Android could not start the " + pending.engine.provider + " upload.");
            job = null;
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        Runnable timeout = () -> Transcription.stopCloud(pending);
        handler.postDelayed(timeout, JOB_TIMEOUT_MS);
        new Thread(() -> {
            try {
                pending.run(getApplicationContext(), status -> {
                    if (!status.contains("%")) notifications.notify(NOTIFICATION, notification(pending.engine.provider, status));
                });
            } finally {
                handler.removeCallbacks(timeout);
                stopSelf(startId);
            }
        }, "cloud-transcription").start();
        return START_NOT_STICKY;
    }

    private Notification notification(String provider, String status) {
        return Notifications.ongoing(this, CHANNEL, "Cloud transcription", provider + " transcription", status).build();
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
