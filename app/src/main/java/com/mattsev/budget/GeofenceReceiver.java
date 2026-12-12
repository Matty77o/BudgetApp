package com.mattsev.budget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingEvent;
import java.util.List;

public class GeofenceReceiver extends BroadcastReceiver {
    private static final long DWELL_VALID_MS = 4L * 60 * 60 * 1000;   // stayed inside within the last 4 hours
    private static final long COOLDOWN_MS = 45L * 60 * 1000;          // at most one prompt per shop every 45 min

    @Override public void onReceive(Context c, Intent intent) {
        try { handle(c, intent); } catch (Throwable t) { BudgetApplication.record(c, "Shop alert failed", t); }
    }

    private void handle(Context c, Intent intent) {
        GeofencingEvent ev = GeofencingEvent.fromIntent(intent);
        if (ev == null || ev.hasError()) return;
        List<Geofence> fences = ev.getTriggeringGeofences();
        if (fences == null) return;
        int t = ev.getGeofenceTransition();
        SharedPreferences sp = c.getSharedPreferences(Shops.PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        for (Geofence g : fences) {
            String id = g.getRequestId();
            if (t == Geofence.GEOFENCE_TRANSITION_DWELL) {
                sp.edit().putLong("dwell_" + id, now).apply();
            } else if (t == Geofence.GEOFENCE_TRANSITION_EXIT) {
                long dwelt = sp.getLong("dwell_" + id, 0);
                long last = sp.getLong("notified_" + id, 0);
                SharedPreferences.Editor e = sp.edit().remove("dwell_" + id);
                if (dwelt > 0 && now - dwelt < DWELL_VALID_MS && now - last > COOLDOWN_MS) {
                    Reminders.showShop(c, Shops.nameFor(c, id));
                    e.putLong("notified_" + id, now);
                }
                e.apply();
            }
        }
    }
}
