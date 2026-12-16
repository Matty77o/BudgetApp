package com.mattsev.budget;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** A quiet, sticky note in the notification shade while spending alerts are switched off. No sound, no pop-up, no status-bar icon. */
final class SpendNag {
    private static final String CH = "bank_off";
    private static final int ID = 4471;

    static void set(Context c, boolean show) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (!show) { nm.cancel(ID); return; }
        try {
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CH, "Spending alerts are off", NotificationManager.IMPORTANCE_MIN);
                ch.setSound(null, null); ch.enableVibration(false); ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
                b = new Notification.Builder(c, CH);
            } else b = new Notification.Builder(c).setPriority(Notification.PRIORITY_MIN);
            Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("open_action", "spendon");
            b.setSmallIcon(R.drawable.ic_notify).setColor(Pal.load(c).gold)
             .setContentTitle("Spending alerts are off")
             .setContentText("Tap to turn them on — spends, transfers and paydays then update the budget by themselves.")
             .setStyle(new Notification.BigTextStyle().bigText("Tap to turn them on — spends, transfers and paydays then update the budget by themselves."))
             .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
             .setContentIntent(PendingIntent.getActivity(c, ID, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            nm.notify(ID, b.build());
        } catch (Exception ignored) {}
    }
}
