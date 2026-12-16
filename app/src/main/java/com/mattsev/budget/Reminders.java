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
        for (int i = 0; i < old; i++) am.cancel(pending(app, i, null, null, null, null));
        JSONArray arr;
        try { arr = new JSONArray(json == null ? "[]" : json); } catch (Exception e) { arr = new JSONArray(); }
        long now = System.currentTimeMillis();
        int n = 0;
        for (int i = 0; i < arr.length() && n < 64; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            long at = o.optLong("at", 0);
            if (at <= now) continue;
            PendingIntent p = pending(app, n, o.optString("title", "Budget"), o.optString("text", ""), o.optString("open", ""), o.optString("sound", ""));
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
            n++;
        }
        sp.edit().putInt("count", n).putString("json", json == null ? "[]" : json).apply();
    }

    static void reschedule(Context c) {
        schedule(c, c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("json", "[]"));
    }

    private static PendingIntent pending(Context c, int code, String title, String text, String open, String sound) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setAction(ACTION);
        if (title != null) { i.putExtra("title", title); i.putExtra("text", text); }
        if (open != null && !open.isEmpty()) i.putExtra("open", open);
        if (sound != null && !sound.isEmpty()) i.putExtra("sound", sound);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static final String ACTION_DISMISS = "com.mattsev.budget.DISMISS";

    static void ensureChannels(Context c, NotificationManager nm) {
        Sounds.ensure(c);
        if (Build.VERSION.SDK_INT >= 26) {

        }
    }

    static void showShop(Context c, String place) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        ensureChannels(c, nm);
        int id = 500000 + (int) (System.currentTimeMillis() % 100000);
        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra("spend_place", place);
        open.putExtra("notif_id", id);
        PendingIntent tap = PendingIntent.getActivity(c, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent no = new Intent(c, ReminderReceiver.class);
        no.setAction(ACTION_DISMISS);
        no.putExtra("notif_id", id);
        PendingIntent nothing = PendingIntent.getBroadcast(c, id, no, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = "Did you spend anything? Add it to your latest payday so the budget stays right.";
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, Sounds.CH_SHOP) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notify).setColor(Pal.load(c).gold)
            .setContentTitle("Just left " + place + "?")
            .setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(tap)
            .addAction(new Notification.Action.Builder(null, "Add what I spent", tap).build())
            .addAction(new Notification.Action.Builder(null, "Nothing spent", nothing).build());
        try { nm.notify(id, b.build()); } catch (SecurityException ignored) {}
    }

    static void show(Context c, String title, String text) { show(c, title, text, null, null); }
    static void show(Context c, String title, String text, String openAction) { show(c, title, text, openAction, null); }

    static void show(Context c, String title, String text, String openAction, String sound) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        ensureChannels(c, nm);
        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (openAction != null && !openAction.isEmpty()) open.putExtra("open_action", openAction);
        int code = (openAction == null ? "" : openAction).hashCode() & 0xffff;
        PendingIntent tap = PendingIntent.getActivity(c, code, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "money".equals(sound) ? Sounds.CH_MONEY : Sounds.CH_REMIND) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notify).setColor(Pal.load(c).gold)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(tap);
        try { nm.notify((int) (System.currentTimeMillis() % 1000000), b.build()); } catch (SecurityException ignored) {}
    }
}
