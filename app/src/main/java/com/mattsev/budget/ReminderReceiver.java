package com.mattsev.budget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String title = i.getStringExtra("title");
        if (title == null) return;
        String text = i.getStringExtra("text");
        Reminders.show(c, title, text == null ? "" : text);
    }
}
