package com.mattsev.budget;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingClient;
import com.google.android.gms.location.GeofencingRequest;
import com.google.android.gms.location.LocationServices;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Geofences around saved shops. Spend 4+ minutes inside, then leave → "did you spend anything?" */
final class Shops {
    static final String PREFS = "budget_shops";
    static final int LOITER_MS = 4 * 60 * 1000;

    private Shops() {}

    static boolean hasFine(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasBackground(Context c) {
        if (Build.VERSION.SDK_INT < 29) return hasFine(c);
        return c.checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static void register(Context c, String json, boolean enabled) {
        final Context app = c.getApplicationContext();
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("json", json == null ? "[]" : json).putBoolean("on", enabled).apply();
        final GeofencingClient gc = LocationServices.getGeofencingClient(app);
        final PendingIntent pi = pending(app);
        gc.removeGeofences(pi).addOnCompleteListener(done -> { try {
            if (!enabled || !hasFine(app)) return;
            List<Geofence> list = new ArrayList<>();
            try {
                JSONArray arr = new JSONArray(json == null ? "[]" : json);
                for (int i = 0; i < arr.length() && list.size() < 90; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null || !o.has("lat") || !o.has("lng")) continue;
                    list.add(new Geofence.Builder()
                        .setRequestId(o.optString("id"))
                        .setCircularRegion(o.getDouble("lat"), o.getDouble("lng"), (float) o.optDouble("radius", 100))
                        .setExpirationDuration(Geofence.NEVER_EXPIRE)
                        .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_DWELL | Geofence.GEOFENCE_TRANSITION_EXIT)
                        .setLoiteringDelay(LOITER_MS)
                        .build());
                }
            } catch (Exception ignored) {}
            if (list.isEmpty()) return;
            GeofencingRequest req = new GeofencingRequest.Builder()
                .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_DWELL)
                .addGeofences(list)
                .build();
            gc.addGeofences(req, pi);
        } catch (Throwable t) { BudgetApplication.record(app, "Shop alerts could not start (app kept running)", t); } });
    }

    static void reregister(Context c) {
        SharedPreferences sp = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        register(c, sp.getString("json", "[]"), sp.getBoolean("on", false));
    }

    static String nameFor(Context c, String id) {
        try {
            JSONArray arr = new JSONArray(c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("json", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && id.equals(o.optString("id"))) return o.optString("name", "the shop");
            }
        } catch (Exception ignored) {}
        return "the shop";
    }

    private static PendingIntent pending(Context c) {
        Intent i = new Intent(c, GeofenceReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        return PendingIntent.getBroadcast(c, 1, i, flags);
    }
}
