package com.mattsev.budget;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** A small card that slides down over whatever app you're in when a spend isn't in the budget yet. */
public class SpendOverlay {
    static volatile boolean appInFront = false;
    private static View current;

    static boolean enabled(Context c) { return c.getSharedPreferences(BankNotifyListener.PREFS, Context.MODE_PRIVATE).getBoolean("overlay", true); }
    static boolean allowed(Context c) { return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c); }

    /** True if an unpaid outgoing in the budget has exactly this amount around now — then the app links it itself, no need to interrupt. */
    static boolean matchesBudget(Context c, double amount) {
        try {
            String raw = c.getSharedPreferences(BudgetWidget.PREFS, Context.MODE_PRIVATE).getString(BudgetWidget.KEY, null);
            if (raw == null) return false;
            JSONArray items = new JSONObject(raw).optJSONArray("items");
            if (items == null) return false;
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.UK);
            Calendar lo = Calendar.getInstance(); lo.add(Calendar.DAY_OF_YEAR, -21);
            Calendar hi = Calendar.getInstance(); hi.add(Calendar.DAY_OF_YEAR, 7);
            String a = f.format(lo.getTime()), b = f.format(hi.getTime());
            for (int i = 0; i < items.length(); i++) { JSONObject it = items.getJSONObject(i); String d = it.optString("d");
                if (d.compareTo(a) >= 0 && d.compareTo(b) <= 0 && Math.abs(it.optDouble("a") - amount) < 0.01) return true; }
        } catch (Exception ignored) {}
        return false;
    }

    static void maybeShow(Context ctx, String spendId, String bank, double amount, String merchant) {
        if (appInFront || !enabled(ctx) || !allowed(ctx) || matchesBudget(ctx, amount)) return;
        new Handler(Looper.getMainLooper()).post(() -> show(ctx.getApplicationContext(), spendId, bank, amount, merchant));
    }

    private static void show(Context ctx, String spendId, String bank, double amount, String merchant) {
        try {
            final WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            hide(wm);
            View v = LayoutInflater.from(ctx).inflate(R.layout.overlay_spend, null);
            String money = NumberFormat.getCurrencyInstance(Locale.UK).format(amount);
            ((TextView) v.findViewById(R.id.ov_sub)).setText("Budget · just spent on " + bank);
            ((TextView) v.findViewById(R.id.ov_title)).setText(merchant == null || merchant.isEmpty() ? money : money + " at " + merchant);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP;
            lp.y = (int) (28 * ctx.getResources().getDisplayMetrics().density);
            View card = v.findViewById(R.id.ov_card);
            Runnable close = () -> { card.animate().translationY(-card.getHeight() - 200).alpha(0f).setDuration(220).withEndAction(() -> hide(wm)).start(); };
            v.findViewById(R.id.ov_x).setOnClickListener(x -> close.run());
            v.findViewById(R.id.ov_later).setOnClickListener(x -> close.run());
            View.OnClickListener open = x -> {
                Intent i = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("open_action", "spend:" + spendId);
                ctx.startActivity(i); hide(wm);
            };
            v.findViewById(R.id.ov_go).setOnClickListener(open);
            card.setOnClickListener(open);
            wm.addView(v, lp);
            current = v;
            card.setTranslationY(-400f); card.setAlpha(0f);
            card.animate().translationY(0f).alpha(1f).setDuration(320).setInterpolator(new DecelerateInterpolator(1.6f)).start();
            new Handler(Looper.getMainLooper()).postDelayed(() -> { if (current == v) close.run(); }, 15000);
        } catch (Exception ignored) {}
    }

    private static void hide(WindowManager wm) {
        if (current != null) { try { wm.removeView(current); } catch (Exception ignored) {} current = null; }
    }
}
