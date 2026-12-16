package com.mattsev.budget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Reminders.ACTION_DISMISS.equals(i.getAction())) {
            android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(i.getIntExtra("notif_id", 0));
            return;
        }
        String title = i.getStringExtra("title");
        if (title == null) return;
        String text = i.getStringExtra("text");
        Reminders.show(c, title, text == null ? "" : text, i.getStringExtra("open"), i.getStringExtra("sound"));
    }
}
