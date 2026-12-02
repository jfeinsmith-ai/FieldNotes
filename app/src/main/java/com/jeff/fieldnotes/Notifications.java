package com.jeff.fieldnotes;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/** The ongoing notification every Fieldnotes foreground service shows, opening the app when tapped. */
final class Notifications {
    private Notifications() {}

    static Notification.Builder ongoing(Context context, String channel, String channelName, String title,
                                        String text) {
        context.getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(context, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return new Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .setOnlyAlertOnce(true)
            .setOngoing(true);
    }
}
