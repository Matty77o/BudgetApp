package com.mattsev.budget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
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
    private static String iso(Calendar c) { return new SimpleDateFormat("yyyy-MM-dd", Locale.UK).format(c.getTime()); }

    static RemoteViews build(Context ctx) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_budget);
        Intent open = new Intent(ctx, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null);
        int[] rows = {R.id.w_row0, R.id.w_row1}, labels = {R.id.w_l0, R.id.w_l1}, amts = {R.id.w_a0, R.id.w_a1}, dots = {R.id.w_dot0, R.id.w_dot1};
        if (raw == null) {
            v.setTextViewText(R.id.w_bank, "—");
            v.setTextViewText(R.id.w_bank_sub, "Open the app once to fill this in");
            v.setTextViewText(R.id.w_next_when, "NEXT PAYDAY");
            v.setTextViewText(R.id.w_next, "—");
            for (int r : rows) v.setViewVisibility(r, View.GONE);
            v.setTextViewText(R.id.w_today_total, "");
            return v;
        }
        try {
            JSONObject d = new JSONObject(raw);
            Calendar now = Calendar.getInstance();
            String today = iso(now);

            // bank
            JSONObject bank = d.optJSONObject("bank");
            if (bank != null && bank.has("total")) {
                v.setTextViewText(R.id.w_bank, money(bank.optDouble("total")));
                v.setTextViewText(R.id.w_bank_sub, bank.optString("sub", ""));
            } else { v.setTextViewText(R.id.w_bank, "—"); v.setTextViewText(R.id.w_bank_sub, "No balances yet"); }

            // next payday (first one after today)
            JSONArray pays = d.optJSONArray("pays");
            JSONObject next = null;
            if (pays != null) for (int i = 0; i < pays.length(); i++) { JSONObject p = pays.getJSONObject(i); if (p.optString("d").compareTo(today) > 0) { next = p; break; } }
            if (next != null) {
                Date nd = new SimpleDateFormat("yyyy-MM-dd", Locale.UK).parse(next.optString("d"));
                Calendar t0 = Calendar.getInstance(); t0.set(Calendar.HOUR_OF_DAY, 0); t0.set(Calendar.MINUTE, 0); t0.set(Calendar.SECOND, 0); t0.set(Calendar.MILLISECOND, 0);
                long days = Math.round((nd.getTime() - t0.getTimeInMillis()) / 86400000.0);
                String when = days == 1 ? "TOMORROW" : "IN " + days + " DAYS";
                v.setTextViewText(R.id.w_next_when, new SimpleDateFormat("EEE d MMM", Locale.UK).format(nd).toUpperCase(Locale.UK) + " · " + when);
                v.setTextViewText(R.id.w_next, next.optString("n") + " · " + money(next.optDouble("a")));
            } else { v.setTextViewText(R.id.w_next_when, "NEXT PAYDAY"); v.setTextViewText(R.id.w_next, "None planned"); }

            // to pay today: unpaid outgoings on paydays up to today
            JSONArray items = d.optJSONArray("items");
            ArrayList<JSONObject> due = new ArrayList<>();
            double total = 0;
            if (items != null) for (int i = 0; i < items.length(); i++) { JSONObject it = items.getJSONObject(i); if (it.optString("d").compareTo(today) <= 0) { due.add(it); total += it.optDouble("a"); } }
            boolean late = false; for (JSONObject it : due) if (it.optString("d").compareTo(today) < 0) late = true;
            v.setTextViewText(R.id.w_today_t, late ? "To pay now" : "Today");
            if (due.isEmpty()) {
                for (int r : rows) v.setViewVisibility(r, View.GONE);
                v.setViewVisibility(R.id.w_more, View.GONE);
                v.setViewVisibility(R.id.w_clear, View.VISIBLE);
                v.setTextViewText(R.id.w_today_total, "£0");
            } else {
                v.setViewVisibility(R.id.w_clear, View.GONE);
                v.setTextViewText(R.id.w_today_total, money(total));
                for (int i = 0; i < rows.length; i++) {
                    if (i < due.size()) {
                        JSONObject it = due.get(i);
                        v.setViewVisibility(rows[i], View.VISIBLE);
                        v.setTextViewText(labels[i], it.optString("l"));
                        v.setTextViewText(amts[i], money(it.optDouble("a")));
                        int col = it.optString("d").compareTo(today) < 0 ? 0xFFFF7A6B : android.graphics.Color.parseColor(it.optString("c", "#FFB547"));
                        v.setInt(dots[i], "setColorFilter", col);
                    } else v.setViewVisibility(rows[i], View.GONE);
                }
                if (due.size() > rows.length) { v.setViewVisibility(R.id.w_more, View.VISIBLE); v.setTextViewText(R.id.w_more, "+" + (due.size() - rows.length) + " more · tap to see"); }
                else v.setViewVisibility(R.id.w_more, View.GONE);
            }
        } catch (Exception e) {
            v.setTextViewText(R.id.w_bank_sub, "Open the app to refresh");
        }
        return v;
    }
}
