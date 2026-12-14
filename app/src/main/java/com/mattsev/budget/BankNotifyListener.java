package com.mattsev.budget;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Optional: reads spending notifications from Monzo, Starling and Revolut (only those apps) so the budget
 * can link each spend to an outgoing. Nothing leaves the phone — spends are queued for the app to pick up.
 */
public class BankNotifyListener extends NotificationListenerService {
    static final String PREFS = "bank_spends";
    private static final Pattern AMOUNT = Pattern.compile("[-−]?\\s?£\\s?([0-9]{1,3}(?:,[0-9]{3})*(?:\\.[0-9]{2})?|[0-9]+(?:\\.[0-9]{2})?)");
    private static final Pattern INCOMING = Pattern.compile("(?i)\\b(received|paid you|sent you|refund|refunded|credited|top ?up|topped up|deposit|money in|you got|incoming|interest|cashback|salary)\\b");
    private static final Pattern NOT_SPEND = Pattern.compile("(?i)\\b(balance is|your balance|declined|failed|limit|reminder|statement|security|log ?in|sign ?in|verify|code|savings goal|round ?up|pot)\\b");

    static String bankOf(String pkg) {
        if (pkg == null) return null;
        if (pkg.startsWith("co.uk.getmondo") || pkg.contains("monzo")) return "Monzo";
        if (pkg.startsWith("com.starlingbank")) return "Starling";
        if (pkg.startsWith("com.revolut")) return "Revolut";
        return null;
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            String bank = bankOf(sbn.getPackageName());
            if (bank == null) return;
            Bundle ex = sbn.getNotification().extras;
            CharSequence t = ex.getCharSequence(Notification.EXTRA_TITLE), x = ex.getCharSequence(Notification.EXTRA_TEXT), big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
            String title = t == null ? "" : t.toString(), text = big != null ? big.toString() : (x == null ? "" : x.toString());
            String all = (title + " " + text).trim();
            if (all.isEmpty() || INCOMING.matcher(all).find() || NOT_SPEND.matcher(all).find()) return;
            Matcher m = AMOUNT.matcher(all);
            if (!m.find()) return;
            double amount = Double.parseDouble(m.group(1).replace(",", ""));
            if (amount <= 0) return;
            // merchant: "at Tesco", "to Greggs", or the other line of the notification
            String merchant = "";
            Matcher at = Pattern.compile("(?i)\\b(?:at|to|from)\\s+([^.£\\n]{2,40})").matcher(all);
            if (at.find()) merchant = at.group(1).trim();
            else { String other = AMOUNT.matcher(title).find() ? text : title; merchant = other.replaceAll("£\\s?[0-9.,]+", "").replaceAll("(?i)you spent|spent|payment|paid", "").trim(); }
            if (merchant.length() > 40) merchant = merchant.substring(0, 40);
            String id = add(this, bank, amount, merchant, all, sbn.getPostTime());
            if (id != null) SpendOverlay.maybeShow(this, id, bank, amount, merchant);
        } catch (Exception ignored) {}
    }

    static synchronized String add(Context c, String bank, double amount, String merchant, String raw, long at) {
        try {
            SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray q = new JSONArray(p.getString("q", "[]"));
            String key = bank + "|" + amount + "|" + merchant + "|" + (at / 60000);   // same spend posted twice within a minute
            for (int i = 0; i < q.length(); i++) if (key.equals(q.getJSONObject(i).optString("key"))) return null;
            JSONObject o = new JSONObject();
            o.put("key", key); o.put("id", "sp_" + at + "_" + Math.abs(key.hashCode() % 100000)); o.put("bank", bank); o.put("amount", amount);
            o.put("merchant", merchant); o.put("raw", raw.length() > 160 ? raw.substring(0, 160) : raw); o.put("at", at);
            q.put(o);
            while (q.length() > 300) q.remove(0);
            p.edit().putString("q", q.toString()).apply();
            return o.optString("id");
        } catch (Exception ignored) { return null; }
    }

    static synchronized String take(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String q = p.getString("q", "[]");
        p.edit().putString("q", "[]").apply();
        return q;
    }
}
