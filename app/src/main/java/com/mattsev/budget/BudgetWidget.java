package com.mattsev.budget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** 4x2 home-screen widget: money in the bank, what's to pay today, and the next payday. Data comes from the app. */
public class BudgetWidget extends AppWidgetProvider {
    static final String PREFS = "budget_widget", KEY = "data";

    @Override public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) { for (int id : ids) mgr.updateAppWidget(id, build(ctx)); }

    /** Called by the app whenever the budget changes. */
    static void save(Context ctx, String json) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json).apply();
        refresh(ctx);
    }
    static void refresh(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, BudgetWidget.class));
        for (int id : ids) mgr.updateAppWidget(id, build(ctx));
    }

    private static String money(double v) {
        NumberFormat f = NumberFormat.getCurrencyInstance(Locale.UK);
        if (Math.abs(v - Math.rint(v)) < 0.005) f.setMaximumFractionDigits(0);   // £115 not £115.00 — more room for names
        return f.format(v);
    }
    private static String money2(double v) { return NumberFormat.getCurrencyInstance(Locale.UK).format(v); }
    private static String iso(Calendar c) { return new SimpleDateFormat("yyyy-MM-dd", Locale.UK).format(c.getTime()); }

    private static void tint(RemoteViews v, int id, int c) {
        if (Build.VERSION.SDK_INT >= 31) v.setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(c));
    }
    /** colour everything to match the app */
    private static void paint(RemoteViews v, Pal p) {
        tint(v, R.id.w_root, p.surface);
        tint(v, R.id.w_leftbox, p.s2);
        tint(v, R.id.w_next, Pal.mix(p.surface, p.gold, p.light ? 0.16f : 0.2f));
        v.setTextColor(R.id.w_next, p.light ? p.goldText : p.gold);
        for (int id : new int[]{R.id.w_day0, R.id.w_day1, R.id.w_day2, R.id.w_day3}) tint(v, id, p.s3);
        v.setInt(R.id.w_div, "setBackgroundColor", p.line);
        if (Build.VERSION.SDK_INT >= 31) {
            v.setColorStateList(R.id.w_bar, "setProgressTintList", ColorStateList.valueOf(p.good));
            v.setColorStateList(R.id.w_bar, "setProgressBackgroundTintList", ColorStateList.valueOf(p.s3));
        }
        v.setTextColor(R.id.w_title, p.text); v.setTextColor(R.id.w_bank, p.text);
        for (int id : new int[]{R.id.w_lbl_bank, R.id.w_today_t, R.id.w_more}) v.setTextColor(id, p.faint);
        for (int id : new int[]{R.id.w_accn0, R.id.w_accn1, R.id.w_accn2, R.id.w_lbl_after, R.id.w_today_total}) v.setTextColor(id, p.muted);
        for (int id : new int[]{R.id.w_accv0, R.id.w_accv1, R.id.w_accv2, R.id.w_l0, R.id.w_l1, R.id.w_l2, R.id.w_l3, R.id.w_a0, R.id.w_a1, R.id.w_a2, R.id.w_a3}) v.setTextColor(id, p.text);
        v.setTextColor(R.id.w_clear, p.good);
    }

    static RemoteViews build(Context ctx) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_budget);
        Intent open = new Intent(ctx, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null);
        Pal pal = Pal.load(ctx);
        paint(v, pal);
        int[] rows = {R.id.w_row0, R.id.w_row1, R.id.w_row2, R.id.w_row3}, labels = {R.id.w_l0, R.id.w_l1, R.id.w_l2, R.id.w_l3}, amts = {R.id.w_a0, R.id.w_a1, R.id.w_a2, R.id.w_a3}, dots = {R.id.w_dot0, R.id.w_dot1, R.id.w_dot2, R.id.w_dot3}, daysV = {R.id.w_day0, R.id.w_day1, R.id.w_day2, R.id.w_day3};
        if (raw == null) {
            v.setTextViewText(R.id.w_bank, "—");
            v.setTextViewText(R.id.w_title, "Open Budget once");
            v.setTextViewText(R.id.w_next, "—");
            for (int r : new int[]{R.id.w_accrow0, R.id.w_accrow1, R.id.w_accrow2}) v.setViewVisibility(r, View.GONE);
            for (int r : rows) v.setViewVisibility(r, View.GONE);
            v.setTextViewText(R.id.w_today_total, "");
            return v;
        }
        try {
            JSONObject d = new JSONObject(raw);
            Calendar now = Calendar.getInstance();
            String today = iso(now);

            // bank: this phone's own accounts (+ joint), no savings, none at £0
            JSONObject bank = d.optJSONObject("bank");
            v.setTextViewText(R.id.w_title, d.optString("title", "In the bank"));
            int[] accRows = {R.id.w_accrow0, R.id.w_accrow1, R.id.w_accrow2}, accN = {R.id.w_accn0, R.id.w_accn1, R.id.w_accn2}, accV = {R.id.w_accv0, R.id.w_accv1, R.id.w_accv2}, accD = {R.id.w_accdot0, R.id.w_accdot1, R.id.w_accdot2};
            JSONArray accs = bank != null ? bank.optJSONArray("accs") : null;
            if (bank != null && accs != null && accs.length() > 0) {
                v.setTextViewText(R.id.w_bank, money2(bank.optDouble("total")));
                for (int i = 0; i < accRows.length; i++) {
                    if (i < accs.length()) { JSONObject a = accs.getJSONObject(i);
                        v.setViewVisibility(accRows[i], View.VISIBLE); v.setTextViewText(accN[i], a.optString("n")); v.setTextViewText(accV[i], money2(a.optDouble("v")));
                        v.setInt(accD[i], "setColorFilter", android.graphics.Color.parseColor(a.optString("c", "#FFFFFF")));
                    } else v.setViewVisibility(accRows[i], View.GONE);
                }
            } else { v.setTextViewText(R.id.w_bank, "—"); for (int r : accRows) v.setViewVisibility(r, View.GONE); }

            // next payday (first one after today)
            JSONArray pays = d.optJSONArray("pays");
            JSONObject next = null;
            if (pays != null) for (int i = 0; i < pays.length(); i++) { JSONObject p = pays.getJSONObject(i); if (p.optString("d").compareTo(today) > 0) { next = p; break; } }
            if (next != null) {
                Date nd = new SimpleDateFormat("yyyy-MM-dd", Locale.UK).parse(next.optString("d"));
                Calendar t0 = Calendar.getInstance(); t0.set(Calendar.HOUR_OF_DAY, 0); t0.set(Calendar.MINUTE, 0); t0.set(Calendar.SECOND, 0); t0.set(Calendar.MILLISECOND, 0);
                long days = Math.round((nd.getTime() - t0.getTimeInMillis()) / 86400000.0);
                String when = days == 1 ? "Tomorrow" : new SimpleDateFormat("EEE d", Locale.UK).format(nd);
                v.setTextViewText(R.id.w_next, when + " · " + money(next.optDouble("a")));
            } else v.setTextViewText(R.id.w_next, "No payday planned");

            // upcoming outgoings: unpaid, from today on, soonest first
            JSONArray items = d.optJSONArray("items");
            ArrayList<JSONObject> up = new ArrayList<>();
            Calendar wk = Calendar.getInstance(); wk.add(Calendar.DAY_OF_YEAR, 7); String week = iso(wk);
            double total = 0;
            if (items != null) for (int i = 0; i < items.length(); i++) { JSONObject it = items.getJSONObject(i); String dd = it.optString("d");
                // unticked ones from earlier paydays stay in the list (shown with a "?") until they're ticked
                up.add(it); if (dd.compareTo(week) <= 0) total += it.optDouble("a"); }
            v.setTextViewText(R.id.w_today_t, "Upcoming");
            double bankTotal = (bank != null && accs != null && accs.length() > 0) ? bank.optDouble("total") : Double.NaN;
            if (!Double.isNaN(bankTotal)) {
                double incoming = 0;   // paydays landing in the next 7 days pay for this week's outgoings too
                if (pays != null) for (int i = 0; i < pays.length(); i++) { JSONObject p = pays.getJSONObject(i); String pd = p.optString("d"); if (pd.compareTo(today) > 0 && pd.compareTo(week) <= 0) incoming += p.optDouble("a"); }
                double leftAfter = bankTotal + incoming - total;
                double pot = bankTotal + incoming;
                v.setViewVisibility(R.id.w_leftbox, View.VISIBLE);
                v.setTextViewText(R.id.w_left, money(leftAfter));
                v.setTextColor(R.id.w_left, leftAfter < 0 ? pal.bad : pal.good);
                int prog = pot <= 0 ? 0 : (int) Math.max(0, Math.min(1000, Math.round(leftAfter / pot * 1000)));
                v.setProgressBar(R.id.w_bar, 1000, prog, false);
            } else v.setViewVisibility(R.id.w_leftbox, View.GONE);
            if (up.isEmpty()) {
                for (int r : rows) v.setViewVisibility(r, View.GONE);
                v.setViewVisibility(R.id.w_more, View.GONE);
                v.setViewVisibility(R.id.w_clear, View.VISIBLE);
                v.setTextViewText(R.id.w_today_total, "");
            } else {
                v.setViewVisibility(R.id.w_clear, View.GONE);
                v.setTextViewText(R.id.w_today_total, total > 0 ? money(total) + " this week" : "");
                SimpleDateFormat inF = new SimpleDateFormat("yyyy-MM-dd", Locale.UK), dayF = new SimpleDateFormat("EEE", Locale.UK);
                for (int i = 0; i < rows.length; i++) {
                    if (i < up.size()) {
                        JSONObject it = up.get(i); String dd = it.optString("d");
                        boolean late = dd.compareTo(today) < 0;
                        String when = late ? "?" : dd.equals(today) ? "TODAY" : dayF.format(inF.parse(dd)).toUpperCase(Locale.UK);
                        v.setViewVisibility(rows[i], View.VISIBLE);
                        v.setTextViewText(daysV[i], when);
                        v.setTextColor(daysV[i], late ? pal.bad : dd.equals(today) ? pal.goldText : pal.muted);
                        v.setTextViewText(labels[i], it.optString("l"));
                        v.setTextViewText(amts[i], money(it.optDouble("a")));
                        v.setInt(dots[i], "setColorFilter", late ? pal.bad : android.graphics.Color.parseColor(it.optString("c", "#FFB547")));
                    } else v.setViewVisibility(rows[i], View.GONE);
                }
                int moreWeek = 0; for (int i = rows.length; i < up.size(); i++) if (up.get(i).optString("d").compareTo(week) <= 0) moreWeek++;
                if (up.size() > rows.length) { v.setViewVisibility(R.id.w_more, View.VISIBLE); v.setTextViewText(R.id.w_more, moreWeek > 0 ? "+" + moreWeek + " more this week" : "Tap to see what's next"); }
                else v.setViewVisibility(R.id.w_more, View.GONE);
            }
        } catch (Exception e) {
            v.setTextViewText(R.id.w_title, "Open the app to refresh");
        }
        return v;
    }
}
