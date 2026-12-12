package com.mattsev.budget;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;

/** Schedules payday reminders sent from the web page as a JSON list of {at, title, text}. */
final class Reminders {
    static final String PREFS = "budget_reminders";
    static final String CHANNEL = "paydays";
    static final String ACTION = "com.mattsev.budget.REMIND";

    private Reminders() {}

    static synchronized void schedule(Context c, String json) {
        Context app = c.getApplicationContext();
        SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        int old = sp.getInt("count", 0);
        for (int i = 0; i < old; i++) am.cancel(pending(app, i, null, null));
        JSONArray arr;
        try { arr = new JSONArray(json == null ? "[]" : json); } catch (Exception e) { arr = new JSONArray(); }
        long now = System.currentTimeMillis();
        int n = 0;
        for (int i = 0; i < arr.length() && n < 64; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            long at = o.optLong("at", 0);
            if (at <= now) continue;
            PendingIntent p = pending(app, n, o.optString("title", "Budget"), o.optString("text", ""));
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
            n++;
        }
        sp.edit().putInt("count", n).putString("json", json == null ? "[]" : json).apply();
    }

    static void reschedule(Context c) {
        schedule(c, c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("json", "[]"));
    }

    private static PendingIntent pending(Context c, int code, String title, String text) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setAction(ACTION);
        if (title != null) { i.putExtra("title", title); i.putExtra("text", text); }
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void show(Context c, String title, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Payday reminders", NotificationManager.IMPORTANCE_DEFAULT));
        }
        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setColor(0xFFFFB547)
            .setAutoCancel(true)
            .setContentIntent(tap);
        try { nm.notify((int) (System.currentTimeMillis() % 1000000), b.build()); } catch (SecurityException ignored) {}
    }
}
