package com.jeff.fieldnotes;

import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Keeps the app alive while a summary is written, so switching apps or locking the screen doesn't lose a long cloud
 * or on-device summary. The work itself is {@link LocalSummaries.Job#run}.
 */
public final class SummaryService extends Service {
    private static final String CHANNEL = "summaries";
    private static final int NOTIFICATION = 203;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LocalSummaries.Job job;
    private String shown = "";

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            LocalSummaries.Job active = job;
            if (active == null) return;
            String status = active.message();
            if (!status.equals(shown)) {
                shown = status;
                getSystemService(NotificationManager.class).notify(NOTIFICATION, notification(status));
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        LocalSummaries.Job pending = LocalSummaries.takePending();
        if (pending == null) {
            if (job == null) stopSelf(startId);
            return START_NOT_STICKY;
        }
        job = pending;
        shown = pending.message();
        try {
            startForeground(NOTIFICATION, notification(shown), foregroundType(pending.engine));
        } catch (RuntimeException error) {
            // Android refused the foreground service; the summary still runs while the app is open.
        }
        handler.post(refresh);
        new Thread(() -> {
            try {
                pending.run(getApplicationContext());
            } finally {
                handler.post(() -> {
                    handler.removeCallbacks(refresh);
                    if (job == pending) job = null;
                    stopSelf(startId);
                });
            }
        }, "summary").start();
        return START_NOT_STICKY;
    }

    /** Cloud summaries are a network transfer; on-device summaries are long local work. */
    static int foregroundType(SummaryEngine engine) {
        if (engine.cloud() || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
        }
        return ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
    }

    private android.app.Notification notification(String status) {
        return Notifications.ongoing(this, CHANNEL, "Summaries", "Fieldnotes", status).build();
    }

    @Override public void onTimeout(int startId, int foregroundServiceType) {
        LocalSummaries.Job active = job;
        if (active != null) active.cancel();
        stopSelf();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
