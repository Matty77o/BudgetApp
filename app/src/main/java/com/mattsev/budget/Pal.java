package com.mattsev.budget;

import android.content.Context;
import android.graphics.Color;

import org.json.JSONObject;

/** The app's current colours (sent over with the widget data), so the widget and pop-up always match the app. */
final class Pal {
    int bg = 0xFF14172E, surface = 0xFF1E2244, s2 = 0xFF282D56, s3 = 0xFF323869, line = 0xFF353B6B,
        text = 0xFFF2F0FF, muted = 0xFFA8A6CC, faint = 0xFF8D8BB6, gold = 0xFFFFB547, goldInk = 0xFF2B1B00, goldText = 0xFFFFC56E,
        good = 0xFF6FD3C1, bad = 0xFFFF7A6B;
    boolean light = false;
    String ui = "standard";   // "oneui", "nothing" or "standard" — the app's layout style

    static Pal load(Context c) {
        Pal p = new Pal();
        try {
            String raw = c.getSharedPreferences(BudgetWidget.PREFS, Context.MODE_PRIVATE).getString(BudgetWidget.KEY, null);
            JSONObject o = raw == null ? null : new JSONObject(raw).optJSONObject("pal");
            if (o == null) return p;
            p.bg = col(o, "bg", p.bg); p.surface = col(o, "surface", p.surface); p.s2 = col(o, "s2", p.s2); p.s3 = col(o, "s3", p.s3);
            p.line = col(o, "line", p.line); p.text = col(o, "text", p.text); p.muted = col(o, "muted", p.muted); p.faint = col(o, "faint", p.faint);
            p.gold = col(o, "gold", p.gold); p.goldInk = col(o, "goldInk", p.goldInk); p.goldText = col(o, "goldText", p.goldText);
            p.good = col(o, "good", p.good); p.bad = col(o, "bad", p.bad); p.light = o.optBoolean("light", false); p.ui = o.optString("ui", "standard");
        } catch (Exception ignored) {}
        return p;
    }
    private static int col(JSONObject o, String k, int def) { try { String v = o.optString(k, ""); return v.startsWith("#") ? Color.parseColor(v) : def; } catch (Exception e) { return def; } }

    /** a over b at alpha (0..1) — e.g. a soft gold chip on the card colour */
    static int mix(int b, int a, float t) {
        return Color.rgb(Math.round(Color.red(b) * (1 - t) + Color.red(a) * t), Math.round(Color.green(b) * (1 - t) + Color.green(a) * t), Math.round(Color.blue(b) * (1 - t) + Color.blue(a) * t));
    }
}
