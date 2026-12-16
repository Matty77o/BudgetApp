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
import android.view.animation.PathInterpolator;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.LinearLayout;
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
            // the app only links it by itself when exactly one outgoing has this exact amount, pence and all — otherwise show the card
            if (Math.abs(amount - Math.round(amount)) < 0.005) return false;
            int n = 0;
            for (int i = 0; i < items.length(); i++) { JSONObject it = items.getJSONObject(i); String d = it.optString("d");
                if (d.compareTo(a) >= 0 && d.compareTo(b) <= 0 && Math.abs(it.optDouble("a") - amount) < 0.01) n++; }
            return n == 1;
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
            Pal pal0 = Pal.load(ctx);
            int bankCol = "Monzo".equalsIgnoreCase(bank) ? 0xFFFF6B5E : "Starling".equalsIgnoreCase(bank) ? 0xFF8B6CF0 : "Revolut".equalsIgnoreCase(bank) ? 0xFF4F8CFF : pal0.gold;
            android.text.SpannableStringBuilder sub = new android.text.SpannableStringBuilder("Just spent  ");
            int dotAt = sub.length(); sub.append("● ").append(bank == null || bank.isEmpty() ? "your bank" : bank);
            sub.setSpan(new android.text.style.ForegroundColorSpan(bankCol), dotAt, dotAt + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ((TextView) v.findViewById(R.id.ov_sub)).setText(sub);
            ((TextView) v.findViewById(R.id.ov_title)).setText(money);
            TextView mer = v.findViewById(R.id.ov_merchant);
            if (merchant == null || merchant.trim().isEmpty()) mer.setVisibility(View.GONE); else mer.setText("at " + merchant.trim());
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_SECURE, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP;
            lp.y = (int) (28 * ctx.getResources().getDisplayMetrics().density);
            View card = v.findViewById(R.id.ov_card);
            Pal pal = Pal.load(ctx);
            float dp = ctx.getResources().getDisplayMetrics().density;
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{pal.s2, pal.surface, pal.light ? pal.surface : pal.bg});
            boolean nothing = "nothing".equals(pal.ui);
            bg.setCornerRadius(28 * dp); bg.setStroke(Math.max(1, Math.round(dp)), pal.line);
            if (nothing) { bg.setColors(new int[]{pal.bg, pal.bg}); bg.setCornerRadius(24 * dp); bg.setStroke(Math.max(1, Math.round(dp)), Pal.mix(pal.bg, pal.text, 0.22f)); }   // Nothing OS: flat and outlined
            card.setBackground(bg);
            ((TextView) v.findViewById(R.id.ov_merchant)).setTextColor(pal.text);
            ((TextView) v.findViewById(R.id.ov_title)).setTextColor(pal.text);
            ((TextView) v.findViewById(R.id.ov_sub)).setTextColor(pal.muted);
            ((TextView) v.findViewById(R.id.ov_msg)).setTextColor(pal.muted);
            TextView xb = v.findViewById(R.id.ov_x); xb.setTextColor(pal.muted);
            android.graphics.drawable.GradientDrawable xbg = new android.graphics.drawable.GradientDrawable(); xbg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            if (nothing) xbg.setStroke(Math.max(1, Math.round(dp)), Pal.mix(pal.bg, pal.text, 0.22f)); else xbg.setColor(pal.light ? pal.s2 : pal.s3);
            xb.setBackground(xbg);
            TextView later = v.findViewById(R.id.ov_later), go = v.findViewById(R.id.ov_go);
            android.graphics.drawable.GradientDrawable lb = new android.graphics.drawable.GradientDrawable(); lb.setCornerRadius(23 * dp); if (nothing) lb.setStroke(Math.max(1, Math.round(dp)), Pal.mix(pal.bg, pal.text, 0.28f)); else lb.setColor(pal.light ? pal.s2 : pal.s3); later.setBackground(lb); later.setTextColor(pal.text);
            android.graphics.drawable.GradientDrawable gb = new android.graphics.drawable.GradientDrawable(); gb.setCornerRadius(23 * dp); gb.setColor(pal.gold); go.setBackground(gb); go.setTextColor(pal.goldInk);
            // motion: emphasized curves (same feel as the app's sheets)
            PathInterpolator emph = new PathInterpolator(0.2f, 0f, 0f, 1f), accel = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
            final boolean[] closing = {false};
            Runnable close = () -> { if (closing[0]) return; closing[0] = true;
                card.animate().cancel(); card.animate().translationY(-card.getHeight() - 60 * dp).alpha(0f).scaleX(0.96f).scaleY(0.96f).setDuration(220).setInterpolator(accel).withEndAction(() -> hide(wm)).start(); };
            // a thin bar in the accent colour shows how long until it tucks itself away
            View bar = new View(ctx);
            android.graphics.drawable.GradientDrawable barBg = new android.graphics.drawable.GradientDrawable(); barBg.setCornerRadius(2 * dp); barBg.setColor(pal.gold); bar.setBackground(barBg);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(3 * dp)); blp.topMargin = Math.round(12 * dp);
            ((LinearLayout) card).addView(bar, blp); bar.setPivotX(0f); bar.setAlpha(0.85f);
            // swipe it up (or sideways) to dismiss
            final float[] down = {0, 0};
            card.setOnTouchListener((tv, e) -> {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: down[0] = e.getRawX(); down[1] = e.getRawY(); return false;
                    case MotionEvent.ACTION_MOVE: { float dy = Math.min(0, e.getRawY() - down[1]), dx = e.getRawX() - down[0];
                        if (Math.abs(dy) > 8 * dp || Math.abs(dx) > 8 * dp) { card.setTranslationY(dy); card.setTranslationX(dx * 0.6f); card.setAlpha(1f - Math.min(0.6f, (Math.abs(dy) + Math.abs(dx)) / (300 * dp))); return true; } return false; }
                    case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: { float dy = e.getRawY() - down[1], dx = e.getRawX() - down[0];
                        if (dy < -60 * dp || Math.abs(dx) > 110 * dp) { close.run(); return true; }
                        if (Math.abs(dy) > 8 * dp || Math.abs(dx) > 8 * dp) { card.animate().translationY(0).translationX(0).alpha(1f).setDuration(260).setInterpolator(emph).start(); return true; }
                        return false; }
                }
                return false; });
            v.findViewById(R.id.ov_x).setOnClickListener(x -> close.run());
            v.findViewById(R.id.ov_later).setOnClickListener(x -> close.run());
            View.OnClickListener open = x -> {
                Intent i = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("open_action", "spend:" + spendId);
                ctx.startActivity(i); hide(wm);
            };
            v.findViewById(R.id.ov_go).setOnClickListener(open);
            card.setOnClickListener(open);
            wm.addView(v, lp);
            Sounds.coin(ctx);
            current = v;
            card.setTranslationY(-90 * dp); card.setAlpha(0f); card.setScaleX(0.94f); card.setScaleY(0.94f);
            card.animate().translationY(0f).alpha(1f).scaleX(1f).scaleY(1f).setDuration(460).setInterpolator(emph).start();
            bar.animate().scaleX(0f).setStartDelay(460).setDuration(15000 - 460).setInterpolator(new android.view.animation.LinearInterpolator()).start();
            new Handler(Looper.getMainLooper()).postDelayed(() -> { if (current == v) close.run(); }, 15000);
        } catch (Exception ignored) {}
    }

    private static void hide(WindowManager wm) {
        if (current != null) { try { wm.removeView(current); } catch (Exception ignored) {} current = null; }
    }
}
