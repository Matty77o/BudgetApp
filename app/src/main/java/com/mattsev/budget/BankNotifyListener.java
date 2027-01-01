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
    private static final Pattern INCOMING = Pattern.compile("(?i)\\b(received|paid you|sent you|transferred you|refund|refunded|credited|top ?up|topped up|deposit|money in|you got|you.ve got|incoming|interest|cashback|salary|has arrived|arrived)\\b");
    private static final Pattern NOT_SPEND = Pattern.compile("(?i)\\b(balance is|your balance|declined|failed|limit|reminder|statement|security (alert|check|update)|log ?in|sign ?in|verify|code|savings goal|round ?up|pots?|requested|request|owe|budget|halfway|on track|over your|left to spend|spent (today|this week|this month|so far)|spent .{0,15}\\b(today|this week|this month|so far)|summary|deposited|withdrew|withdrawn|moved .{0,40}\\b(into|out of|from)|added .{0,40}\\bto (your )?(savings|pot)|salary sorter|instant access|will (be|go)|going out|due (today|tomorrow)|tomorrow|upcoming|coming up|scheduled|standing order set|direct debit set|bill reminder)\\b");

    /** Which apps to read: the ones ticked in Bank connections (pkg → name). Nothing ticked yet = Monzo, Starling and Revolut. */
    static String bankOf(Context c, String pkg) {
        if (pkg == null) return null;
        try {
            String w = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("watch", "");
            if (!w.isEmpty()) { JSONObject m = new JSONObject(w); return m.has(pkg) ? m.optString(pkg, pkg) : null; }
        } catch (Exception ignored) {}
        return bankOf(pkg);
    }
    static String bankOf(String pkg) {
        if (pkg == null) return null;
        if (pkg.startsWith("co.uk.getmondo") || pkg.contains("monzo")) return "Monzo";
        if (pkg.startsWith("com.starlingbank")) return "Starling";
        if (pkg.startsWith("com.revolut")) return "Revolut";
        return null;
    }

    private static final Pattern ACCT = Pattern.compile("^\\s*([A-Za-z][A-Za-z' ]{1,24}?)\\s*[•·|]\\s+");          // Starling: "Joint • You sent …"
    private static final Pattern REVERSAL = Pattern.compile("(?i)\\b(reversed|refunded|refund|cancell?ed|declined|voided|returned)\\b");
    /** taxis are added to the budget by the app itself — no card, no receipt */
    private static final Pattern TAXI = Pattern.compile("(?i)\\b(taxi|taxis|cab|cabs|minicab|private hire|uber(?!\\s*eats)|bolt(?!\\s*food)|free\\s?now|comcab|rainbow city)\\b");
    private static final Pattern OWN = Pattern.compile("(?i)matthew\\s+wood|matt\\s+wood|sevgi|hudaverdi");
    private static final Pattern IN_FROM = Pattern.compile("(?i)\\bfrom\\s+([^£\\n]{2,60}?)\\s*(?:[.!]|$)");
    private static final Pattern X_SENT_YOU = Pattern.compile("(?i)^\\W*([^£\\n]{2,60}?)\\s+(?:sent|paid|transferred)\\s+you\\b");
    private static final Pattern OUT_TO = Pattern.compile("(?i)\\b(?:to|into|at)\\s+([^£\\n]{2,60}?)\\s*(?:[.!]|$)");

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("premium", false)) return;   // bank connections are Premium
            String bank = bankOf(this, sbn.getPackageName());
            if (bank == null) return;
            Bundle ex = sbn.getNotification().extras;
            CharSequence t = ex.getCharSequence(Notification.EXTRA_TITLE), x = ex.getCharSequence(Notification.EXTRA_TEXT), big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
            String title = t == null ? "" : t.toString().trim(), text = (big != null ? big.toString() : (x == null ? "" : x.toString())).trim();
            if (title.equalsIgnoreCase(bank)) title = "";                       // Starling's title is just "Starling"
            String acct = "";
            Matcher am = ACCT.matcher(text);
            if (am.find()) { acct = am.group(1).trim(); text = text.substring(am.end()); }
            else { am = ACCT.matcher(title); if (am.find()) { acct = am.group(1).trim(); title = title.substring(am.end()); } }
            if (acct.isEmpty() && Pattern.compile("(?i)\\bjoint\\b").matcher(title).find()) acct = "Joint";
            String all = (title + " " + text).trim();
            if (all.isEmpty() || NOT_SPEND.matcher(all).find()) return;
            Matcher m = AMOUNT.matcher(all);
            if (!m.find()) return;
            double amount = Double.parseDouble(m.group(1).replace(",", ""));
            if (amount <= 0) return;
            boolean in = INCOMING.matcher(all).find();
            String party = "";
            if (in) {
                Matcher f = IN_FROM.matcher(all); Matcher sy = X_SENT_YOU.matcher(text); Matcher sy2 = X_SENT_YOU.matcher(title);
                if (f.find()) party = f.group(1); else if (sy.find()) party = sy.group(1); else if (sy2.find()) party = sy2.group(1);
                else party = AMOUNT.matcher(title).find() ? text : title;
            } else {
                Matcher to = OUT_TO.matcher(all);
                if (to.find()) party = to.group(1);
                else { String other = AMOUNT.matcher(title).find() ? text : title; party = other; }
            }
            party = party.replaceAll("£\\s?[0-9.,]+", "").replaceAll("(?i)\\b(you('ve)? (spent|sent|received|paid)|spent|payment|paid|received)\\b", "").replaceAll("[\\p{So}\\p{Cn}]", "").trim();
            // drop the payment reference: Monzo "Carl Owen: rent", Starling "Carl Owen (rent)"
            party = party.replaceAll("\\s*:.*$", "").replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim();
            if (party.length() > 60) party = party.substring(0, 60);
            Matcher rv = REVERSAL.matcher(all);
            boolean rev = rv.find();
            if (rev) party = party.replaceAll("(?i)\\s*\\b(was|has been|been)?\\s*(reversed|refunded|cancell?ed|declined|voided|returned)\\b.*$", "").trim();
            String kind = rev ? (rv.group(1).toLowerCase().startsWith("declin") ? "declined" : "rev") : in ? "in" : "out";
            String id = add(this, bank, amount, party, all, sbn.getPostTime(), kind, acct);
            if (id != null && !in && !rev && !OWN.matcher(party).find() && !TAXI.matcher(party).find()) SpendOverlay.maybeShow(this, id, bank, amount, party);
        } catch (Exception ignored) {}
    }

    static synchronized String add(Context c, String bank, double amount, String merchant, String raw, long at, String kind, String acct) {
        try {
            SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray q = new JSONArray(p.getString("q", "[]"));
            String key = bank + "|" + kind + "|" + acct + "|" + amount + "|" + merchant + "|" + (at / 60000);   // same spend posted twice within a minute
            for (int i = 0; i < q.length(); i++) if (key.equals(q.getJSONObject(i).optString("key"))) return null;
            JSONObject o = new JSONObject();
            o.put("key", key); o.put("id", "sp_" + at + "_" + Math.abs(key.hashCode() % 100000)); o.put("bank", bank); o.put("amount", amount);
            o.put("merchant", merchant); o.put("kind", kind); o.put("acct", acct); o.put("at", at);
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
