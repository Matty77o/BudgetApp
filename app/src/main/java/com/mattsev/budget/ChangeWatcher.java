package com.mattsev.budget;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Every ~15 minutes, even with the app closed: fetch the shared budget, unlock it with this phone's code,
 * and turn the other person's budget adjustments into notifications.
 */
public class ChangeWatcher extends JobService {
    static final String PREFS = "budget_secure";              // same store as the sign-in
    private static final String REPO = "Matty77o/BudgetApp-Private", FILE = "budget.json";
    private static final String CLIENT_ID = "Ov23liWdci54bPsm7FjG";
    private static final String CHANNEL = "budget_changes";
    private static final int JOB_ID = 7713;
    static final Object TOKEN_LOCK = new Object();

    static void schedule(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == JOB_ID) return;
            js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, ChangeWatcher.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(15 * 60 * 1000L).setPersisted(true).build());
        } catch (Exception ignored) {}
    }

    @Override public boolean onStartJob(JobParameters params) {
        new Thread(() -> { try { check(getApplicationContext()); } catch (Exception ignored) {} jobFinished(params, false); }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) { return true; }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static void check(Context c) throws Exception {
        String me = prefs(c).getString("owner", "");
        if (me.isEmpty()) return;
        String token = Vault.get(prefs(c), "gh_token");
        if (token.isEmpty()) return;
        long exp = prefs(c).getLong("gh_expires", 0);
        if (exp > 0 && exp < System.currentTimeMillis() + 5 * 60 * 1000L) { String t = refresh(c); if (t != null) token = t; }
        String body = get("https://api.github.com/repos/" + REPO + "/contents/" + FILE, token);
        if (body == null) return;
        JSONObject d = new JSONObject(body);
        if (d.has("encrypted")) {
            byte[] key = keyFor(c);
            if (key == null) return;
            byte[] all = Base64.decode(d.getString("data"), Base64.DEFAULT);
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, all, 0, 12));
            d = new JSONObject(new String(ci.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8));
        }
        JSONArray act = d.optJSONArray("activity");
        if (act != null) post(c, act);
        checkLizInbox(c, d.optJSONArray("reviews"));
    }

    /** Liz drops her review conclusion into the inbox repo — tell both phones as soon as it's there */
    private static void checkLizInbox(Context c, JSONArray revs) {
        if (revs == null) return;
        try {
            String tok = ""; java.util.Set<String> done = new java.util.HashSet<>(); List<String> lids = new ArrayList<>();
            for (int i = 0; i < revs.length(); i++) {
                JSONObject r = revs.getJSONObject(i); String id = r.optString("id");
                if ("lizinbox".equals(id)) tok = r.optString("token");
                else if ("lizreply".equals(r.optString("kind"))) done.add(r.optString("src"));
                else if (id.startsWith("liz_") && !r.optBoolean("removed") && r.optLong("expires") + 7 * 864e5 > System.currentTimeMillis() && !r.optString("lid").isEmpty()) lids.add(r.optString("lid"));
            }
            if (tok.isEmpty() || lids.isEmpty()) return;
            java.util.Set<String> seen = new java.util.HashSet<>(prefs(c).getStringSet("liz_seen", new java.util.HashSet<>()));
            boolean changed = false;
            for (String lid : lids) {
                HttpURLConnection h = (HttpURLConnection) new URL("https://api.github.com/repos/Matty77o/BudgetApp-Inbox/contents/replies/" + lid).openConnection();
                h.setRequestProperty("Authorization", "Bearer " + tok); h.setRequestProperty("Accept", "application/vnd.github+json");
                h.setConnectTimeout(15000); h.setReadTimeout(20000);
                if (h.getResponseCode() != 200) continue;
                JSONArray files = new JSONArray(read(h.getInputStream()));
                for (int i = 0; i < files.length(); i++) {
                    String path = files.getJSONObject(i).optString("path");
                    if (done.contains(path) || seen.contains(path)) continue;
                    seen.add(path); changed = true;
                    NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm == null) continue;
                    if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Budget changes from the other phone", NotificationManager.IMPORTANCE_DEFAULT));
                    Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("open_action", "lizinbox");
                    Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
                    b.setSmallIcon(R.drawable.ic_notify).setContentTitle("Liz has sent her review").setContentText("Tap to read her conclusion and anything she's asked for.")
                     .setAutoCancel(true).setContentIntent(PendingIntent.getActivity(c, 7714, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
                    nm.notify(path.hashCode(), b.build());
                }
            }
            if (changed) prefs(c).edit().putStringSet("liz_seen", seen).apply();
        } catch (Exception ignored) {}
    }

    /** the budget code turned into its key — worked out once and kept (encrypted) so the check is quick */
    private static byte[] keyFor(Context c) throws Exception {
        String code = Vault.get(prefs(c), "budget_code");
        if (code.length() != 24 || Build.VERSION.SDK_INT < 26) return null;
        String tag = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        String cached = Vault.get(prefs(c), "budget_key");
        if (cached.startsWith(tag + ":")) return Base64.decode(cached.substring(tag.length() + 1), Base64.NO_WRAP);
        PBEKeySpec spec = new PBEKeySpec(code.toCharArray(), "BudgetApp-Private/v1".getBytes(StandardCharsets.UTF_8), 310000, 256);
        byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        SharedPreferences.Editor e = prefs(c).edit(); Vault.put(e, "budget_key", tag + ":" + Base64.encodeToString(key, Base64.NO_WRAP)); e.apply();
        return key;
    }

    /** show the other person's adjustments we haven't shown yet (the app calls this straight after a sync, too) */
    static synchronized void post(Context c, JSONArray act) {
        try {
            String me = prefs(c).getString("owner", "");
            long seen = prefs(c).getLong("adj_seen", 0);
            if (seen == 0) { prefs(c).edit().putLong("adj_seen", System.currentTimeMillis()).apply(); return; }   // first run: don't replay the past
            List<JSONObject> fresh = new ArrayList<>();
            long newest = seen;
            for (int i = 0; i < act.length(); i++) {
                JSONObject a = act.getJSONObject(i);
                long at = a.optLong("at");
                String kind = a.optString("kind");
                boolean liz = false;                                  // Liz's reviews are announced by checkLizInbox
                boolean bug = "bug".equals(kind) || "bugdone".equals(kind);
                if (!"adjust".equals(kind) && !bug && !liz) continue;
                if (at <= seen || (!liz && (me.equals(a.optString("who")) || a.optString("who").isEmpty()))) continue;
                fresh.add(a); newest = Math.max(newest, at);
            }
            if (fresh.isEmpty()) return;
            prefs(c).edit().putLong("adj_seen", newest).apply();
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Budget changes from the other phone", NotificationManager.IMPORTANCE_DEFAULT));
            Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("open_action", "centre");
            PendingIntent pi = PendingIntent.getActivity(c, 7713, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            for (JSONObject a : fresh) {
                String text = a.optString("text"), who = a.optString("who");
                Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
                b.setSmallIcon(R.drawable.ic_notify).setContentTitle("liz".equals(a.optString("kind")) ? "Liz has reviewed the budget" : "bug".equals(a.optString("kind")) ? who + " reported an app error" : "bugdone".equals(a.optString("kind")) ? "App error report" : who + " changed the budget").setContentText(text)
                 .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setWhen(a.optLong("at")).setShowWhen(true)
                 .setGroup("budget_changes").setContentIntent(pi);
                nm.notify((int) (a.optLong("at") % 100000000L), b.build());
            }
        } catch (Exception ignored) {}
    }

    private static String get(String u, String token) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setRequestProperty("Authorization", "Bearer " + token);
        h.setRequestProperty("Accept", "application/vnd.github.raw+json");
        h.setConnectTimeout(15000); h.setReadTimeout(30000);
        if (h.getResponseCode() != 200) return null;
        return read(h.getInputStream());
    }
    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n); in.close();
        return o.toString("UTF-8");
    }

    /** refresh the GitHub sign-in (shared with the app, so only one refresh happens at a time) */
    static String refresh(Context c) {
        synchronized (TOKEN_LOCK) {
            String refresh = Vault.get(prefs(c), "gh_refresh");
            if (refresh.isEmpty()) return null;
            long exp = prefs(c).getLong("gh_expires", 0);
            if (exp > System.currentTimeMillis() + 30 * 60 * 1000L) return Vault.get(prefs(c), "gh_token");   // someone just did it
            try {
                HttpURLConnection h = (HttpURLConnection) new URL("https://github.com/login/oauth/access_token").openConnection();
                h.setRequestMethod("POST"); h.setDoOutput(true); h.setRequestProperty("Accept", "application/json");
                h.setConnectTimeout(15000); h.setReadTimeout(20000);
                try (OutputStream os = h.getOutputStream()) {
                    os.write(("client_id=" + URLEncoder.encode(CLIENT_ID, "UTF-8") + "&grant_type=refresh_token&refresh_token=" + URLEncoder.encode(refresh, "UTF-8")).getBytes(StandardCharsets.UTF_8));
                }
                JSONObject r = new JSONObject(read(h.getInputStream()));
                String token = r.optString("access_token", "");
                if (token.isEmpty()) return null;
                SharedPreferences.Editor e = prefs(c).edit();
                Vault.put(e, "gh_token", token); Vault.put(e, "gh_refresh", r.optString("refresh_token", ""));
                long ex = r.optLong("expires_in", 0);
                if (ex > 0) e.putLong("gh_expires", System.currentTimeMillis() + ex * 1000L); else e.remove("gh_expires");
                e.apply();
                return token;
            } catch (Exception ex) { return null; }
        }
    }
}
