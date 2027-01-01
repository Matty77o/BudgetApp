package com.mattsev.budget;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.app.KeyguardManager;
import android.content.pm.PackageManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ImageView;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.ValueCallback;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import org.json.JSONObject;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private WebView webView;
    private FrameLayout root;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean signingIn = false;
    private volatile boolean pollNow = false;
    /* The app is being renamed Kist: its web page moves from /BudgetApp/ to /Kist/ when the repository is renamed.
       It loads whichever address is working and remembers it, so the rename can happen without breaking installed phones. */
    private static final String NEW_URL = "https://matty77o.github.io/Kist/", OLD_URL = "https://matty77o.github.io/BudgetApp/";
    private String appUrl() { return getSharedPreferences("app_url", MODE_PRIVATE).getString("url", OLD_URL); }
    private boolean urlSwitched = false;
    private static final String CLIENT_ID = "Ov23liWdci54bPsm7FjG";
    private static final String PREFS = "budget_secure";
    private static final String TOKEN_KEY = "gh_token";
    private static final int DEFAULT_BAR = Color.rgb(20, 23, 46);
    private static final int FILE_CHOOSER = 4242;
    private ValueCallback<Uri[]> fileCallback;
    private LinearLayout lockView;
    private boolean locked = false;
    private boolean needPrompt = false;
    private boolean authInProgress = false;
    private long stoppedAt = 0;
    private volatile boolean expectReturn = false;  // we opened another screen ourselves (file picker, browser, share…)
    private volatile String pendingSpend = null;
    private volatile String pendingOpen = null;
    private java.io.File pendingInstall = null;
    private volatile boolean downloading = false;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applySecure();
        ChangeWatcher.schedule(this);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        try { applyBars(DEFAULT_BAR, false); } catch (Throwable ignored) {}
        root = new FrameLayout(this);
        root.setBackgroundColor(DEFAULT_BAR);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime() | android.view.WindowInsets.Type.displayCutout());
                left = bars.left; top = bars.top; right = bars.right; bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(left, top, right, bottom);
            return insets;
        });
        webView = new WebView(this);
        webView.setBackgroundColor(DEFAULT_BAR);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setDatabaseEnabled(true);
        webView.getSettings().setAllowFileAccess(false);
        webView.getSettings().setAllowContentAccess(false);
        webView.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.addJavascriptInterface(new BudgetBridge(), "BudgetNative");
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), FILE_CHOOSER);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                BudgetApplication.record(MainActivity.this, "Web page engine stopped (crashed=" + detail.didCrash() + ")", null);
                try { root.removeView(view); view.destroy(); } catch (Throwable ignored) {}
                webView = null;
                recreate();
                return true;
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, android.webkit.WebResourceResponse res) {
                // the page isn't at this address (404): try the other one once, and remember it if it works
                if (request.isForMainFrame() && res != null && res.getStatusCode() == 404 && !urlSwitched) {
                    urlSwitched = true;
                    String other = appUrl().equals(NEW_URL) ? OLD_URL : NEW_URL;
                    getSharedPreferences("app_url", MODE_PRIVATE).edit().putString("url", other).apply();
                    view.post(() -> loadApp());
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("matty77o.github.io".equals(uri.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
                return true;
            }
        });
        root.addView(webView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        buildLockView();
        setContentView(root);
        applyRecentsPrivacy();
        boolean crashedRecently = showLastCrash();
        if (!crashedRecently && isLockEnabled() && lockAvailable()) { locked = true; needPrompt = true; lockView.setVisibility(View.VISIBLE); }
        takeSpendIntent(getIntent());
        if (savedInstanceState != null && !crashedRecently) webView.restoreState(savedInstanceState);
        else loadApp();
    }

    /** Online: always check GitHub for the newest version (a quick "not changed" if it's the same). Offline: use the saved copy. */
    private void loadApp() {
        boolean online = false;
        try { android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            online = nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET); } catch (Exception ignored) {}
        if (online) {
            webView.getSettings().setCacheMode(android.webkit.WebSettings.LOAD_DEFAULT);
            java.util.Map<String, String> h = new java.util.HashMap<>();
            h.put("Cache-Control", "no-cache"); h.put("Pragma", "no-cache");
            webView.loadUrl(appUrl(), h);
        } else {
            webView.getSettings().setCacheMode(android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK);
            webView.loadUrl(appUrl());
        }
    }

    /** If the app crashed last time, show what happened with Copy / Share. Returns true if it was in the last 2 minutes. */
    private boolean showLastCrash() {
        android.content.SharedPreferences cp = getSharedPreferences(BudgetApplication.CRASH_PREFS, Context.MODE_PRIVATE);
        final String report = cp.getString("report", null);
        if (report == null) return false;
        long at = cp.getLong("at", 0);
        cp.edit().remove("report").apply();
        try {
            new AlertDialog.Builder(this)
                .setTitle("Kist crashed last time")
                .setMessage("Copy or share this and send it to Claude so the bug can be fixed:\n\n" + report)
                .setPositiveButton("Copy", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Kist crash", report));
                })
                .setNeutralButton("Share", (d, w) -> {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_TEXT, report);
                    try { startActivity(Intent.createChooser(send, "Share crash report")); } catch (Exception ignored) {}
                })
                .setNegativeButton("Close", null)
                .show();
        } catch (Throwable ignored) {}
        return System.currentTimeMillis() - at < 120_000;
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER) {
            if (fileCallback != null) fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    /** Every startActivity/startActivityForResult goes through here: coming back from these shouldn't re-lock. */
    @Override public void startActivityForResult(Intent intent, int requestCode, Bundle options) {
        expectReturn = true;
        super.startActivityForResult(intent, requestCode, options);
    }

    @Override protected void onResume() {
        super.onResume();
        SpendOverlay.appInFront = true;
        expectReturn = false;
        if (signingIn) pollNow = true;   // check GitHub straight away when coming back from the browser
        if (pendingInstall != null && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) {
            java.io.File f = pendingInstall; pendingInstall = null; installUpdate(f);
        }
        if (webView == null) return;
        if (locked && needPrompt) { needPrompt = false; main.postDelayed(() -> authenticate(false), 150); }
        if (webView != null) webView.evaluateJavascript("window.onAppResume && window.onAppResume()", null);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (takeSpendIntent(intent)) js("window.onQuickSpend && window.onQuickSpend()");
    }

    private boolean takeSpendIntent(Intent intent) {
        if (intent == null) return false;
        String open = intent.getStringExtra("open_action");
        if (open != null) { intent.removeExtra("open_action"); pendingOpen = open; }
        // one-time unlock link sent by text from the other phone
        Uri d = intent.getData();
        if (open == null && d != null && "mattsevbudget".equals(d.getScheme()) && "unlock".equals(d.getHost())) {
            String t = d.getQueryParameter("t");
            intent.setData(null);
            if (t != null && t.matches("[a-z0-9]{6,20}\\.[A-Za-z0-9_-]{20,80}")) { open = "unlock:" + t; pendingOpen = open; }
        }
        // Liz's review conclusion, sent back as a link
        if (open == null && d != null && "mattsevbudget".equals(d.getScheme()) && "review".equals(d.getHost())) {
            String t = d.getQueryParameter("t");
            intent.setData(null);
            if (t != null && t.length() < 60000 && t.matches("[a-z0-9]{6,20}\\.[A-Za-z0-9_-]{20,}")) { open = "lizreply:" + t; pendingOpen = open; }
        }
        String place = intent.getStringExtra("spend_place");
        if (place == null) return open != null;
        int nid = intent.getIntExtra("notif_id", 0);
        if (nid != 0) {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(nid);
        }
        intent.removeExtra("spend_place");
        pendingSpend = place;
        return true;
    }

    private String locationStatus() {
        if (!Shops.hasFine(this)) return "none";
        return Shops.hasBackground(this) ? "background" : "foreground";
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        js("window.onPermsChanged && window.onPermsChanged()");
        if (code == 88 && Shops.hasFine(this) && Build.VERSION.SDK_INT >= 29 && !Shops.hasBackground(this)) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 89);
            return;
        }
        if (code == 88 || code == 89) {
            Shops.reregister(this);
            js("window.onLocationStatus && window.onLocationStatus(" + JSONObject.quote(locationStatus()) + ")");
        }
    }

    @Override protected void onStop() {
        super.onStop();
        SpendOverlay.appInFront = false;
        stoppedAt = System.currentTimeMillis();
        leftForReal = !expectReturn && !authInProgress;
        // with no grace period, lock straight away as before
        if (leftForReal && lockGraceMs() == 0 && isLockEnabled() && lockAvailable()) {
            locked = true; needPrompt = true;
            if (lockView != null) lockView.setVisibility(View.VISIBLE);
        }
    }
    private boolean leftForReal = false;
    /** How long you can be in another app (e.g. Starling) before it asks for your fingerprint again. */
    private long lockGraceMs() { return prefs().getInt("lock_grace_min", 5) * 60_000L; }

    @Override protected void onRestart() {
        super.onRestart();
        if (!locked && leftForReal && isLockEnabled() && lockAvailable() && System.currentTimeMillis() - stoppedAt >= lockGraceMs()) {
            locked = true; if (lockView != null) lockView.setVisibility(View.VISIBLE);
        }
        leftForReal = false;
        if (locked) needPrompt = true;
    }

    /** no screenshots, screen recording or recent-apps preview — unless someone has proved it's them and switched screenshots on */
    private boolean shotsAllowed() { return prefs().getBoolean("allow_shots", false); }
    private void applySecure() {
        int f = android.view.WindowManager.LayoutParams.FLAG_SECURE;
        if (shotsAllowed()) getWindow().clearFlags(f); else getWindow().addFlags(f);
    }
    /** fingerprint, face or PIN — always, whether or not app lock is on */
    private void confirmIdentity(String title, Runnable ok, java.util.function.Consumer<String> fail) {
        if (Build.VERSION.SDK_INT < 29 || !lockAvailable()) { fail.accept("Set up a screen lock (PIN, fingerprint or face) on this phone first"); return; }
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(this).setTitle(title).setSubtitle("Use your fingerprint, face or screen lock");
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(pickAuthenticators()); else b.setDeviceCredentialAllowed(true);
        try {
            b.build().authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { ok.run(); }
                @Override public void onAuthenticationError(int code, CharSequence msg) { fail.accept(String.valueOf(msg)); }
            });
        } catch (Throwable e) { fail.accept("Couldn't ask for your fingerprint or PIN"); }
    }

    private void applyRecentsPrivacy() {
        if (Build.VERSION.SDK_INT >= 33) { try { setRecentsScreenshotEnabled(!isLockEnabled()); } catch (Throwable ignored) {} }
    }

    // ---------- fingerprint / screen-lock ----------
    private boolean isLockEnabled() { return prefs().getBoolean("lock", false); }

    private boolean lockAvailable() {
        if (Build.VERSION.SDK_INT < 29) return false;
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceSecure();
    }

    private void buildLockView() {
        lockView = new LinearLayout(this);
        lockView.setOrientation(LinearLayout.VERTICAL);
        lockView.setGravity(Gravity.CENTER);
        lockView.setBackgroundColor(DEFAULT_BAR);
        lockView.setClickable(true);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.budget_logo);
        int size = (int) (88 * getResources().getDisplayMetrics().density);
        lockView.addView(logo, new LinearLayout.LayoutParams(size, size));
        TextView t = new TextView(this);
        t.setText("Kist is locked\nTap to unlock");
        t.setTextColor(Color.rgb(242, 240, 255));
        t.setTextSize(17);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, size / 3, 0, 0);
        lockView.addView(t);
        lockView.setOnClickListener(v -> authenticate(false));
        lockView.setVisibility(View.GONE);
        root.addView(lockView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    /** enabling=true: confirm identity before turning the lock on. */
    private void authenticate(boolean enabling) {
        if (Build.VERSION.SDK_INT < 29 || authInProgress) return;
        authInProgress = true;
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(this)
            .setTitle(enabling ? "Turn on app lock" : "Unlock Kist")
            .setSubtitle("Use your fingerprint, face or screen lock");
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(pickAuthenticators());
        } else {
            b.setDeviceCredentialAllowed(true);
        }
        try {
            b.build().authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    authInProgress = false;
                    if (enabling) {
                        prefs().edit().putBoolean("lock", true).apply();
                        applyRecentsPrivacy();
                        js("window.onLockChanged && window.onLockChanged(true)");
                    }
                    locked = false;
                    lockView.setVisibility(View.GONE);
                }
                @Override public void onAuthenticationError(int code, CharSequence msg) {
                    authInProgress = false;
                    if (enabling) js("window.onLockChanged && window.onLockChanged(false," + JSONObject.quote("App lock not turned on: " + msg) + ")");
                }
            });
        } catch (Throwable e) {
            authInProgress = false;
            BudgetApplication.record(MainActivity.this, "App lock prompt failed (app kept running)", e);
            if (enabling) js("window.onLockChanged && window.onLockChanged(false," + JSONObject.quote("App lock couldn't start: " + e.getMessage()) + ")");
        }
    }

    @android.annotation.TargetApi(30)
    private int pickAuthenticators() {
        int weak = android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK;
        int strong = android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG;
        int cred = android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        try {
            android.hardware.biometrics.BiometricManager bm = getSystemService(android.hardware.biometrics.BiometricManager.class);
            if (bm != null) {
                if (bm.canAuthenticate(weak | cred) == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS) return weak | cred;
                if (bm.canAuthenticate(strong | cred) == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS) return strong | cred;
            }
        } catch (Throwable ignored) {}
        return cred;
    }

    // ---------- app updates from GitHub Releases ----------
    private void installUpdate(java.io.File f) {
        try {
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                pendingInstall = f;
                js("window.onUpdateNeedsPermission && window.onUpdateNeedsPermission()");
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                return;
            }
            Uri uri = androidx.core.content.FileProvider.getUriForFile(this, "com.mattsev.budget.files", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            BudgetApplication.record(this, "Starting the update install failed (app kept running)", t);
            js("window.onUpdateError && window.onUpdateError(" + JSONObject.quote("Couldn't open the installer") + ")");
        }
    }

    private void js(String code) { main.post(() -> { if (webView != null) webView.evaluateJavascript(code, null); }); }

    private SharedPreferences prefs() { return getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private void applyBars(int color, boolean lightIcons) {
        Window w = getWindow();
        w.setStatusBarColor(color);
        w.setNavigationBarColor(color);
        if (root != null) root.setBackgroundColor(color);
        if (webView != null) webView.setBackgroundColor(color);
        if (Build.VERSION.SDK_INT >= 30 && w.getInsetsController() != null) {
            int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            w.getInsetsController().setSystemBarsAppearance(lightIcons ? mask : 0, mask);
        } else if (Build.VERSION.SDK_INT >= 26) {
            int flags = w.getDecorView().getSystemUiVisibility();
            int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            w.getDecorView().setSystemUiVisibility(lightIcons ? (flags | light) : (flags & ~light));
        }
    }

    public class BudgetBridge {
        @JavascriptInterface public void startGithubSignIn() {
            if (signingIn) return;
            signingIn = true;
            new Thread(() -> runDeviceFlow()).start();
        }

        /** Token is kept in this app's private storage (not backed up, not readable by other apps). */
        @JavascriptInterface public String getSavedToken() {
            return Vault.get(prefs(), TOKEN_KEY);
        }

        @JavascriptInterface public void saveToken(String token) {
            if (token == null || token.isEmpty()) return;
            { android.content.SharedPreferences.Editor ed = prefs().edit(); Vault.put(ed, TOKEN_KEY, token); ed.apply(); }
        }

        @JavascriptInterface public void clearToken() {
            prefs().edit().remove(TOKEN_KEY).remove("gh_refresh").remove("gh_expires").apply();
        }

        /** When the sign-in token runs out (ms since 1970), or 0 if it never does / unknown. */
        @JavascriptInterface public String tokenExpiresAt() { return String.valueOf(prefs().getLong("gh_expires", 0)); }
        @JavascriptInterface public boolean canRefreshToken() { return !Vault.get(prefs(), "gh_refresh").isEmpty(); }

        /** Swap the refresh token for a fresh sign-in token in the background; replies via onGithubRefreshed / onGithubRefreshFailed. */
        @JavascriptInterface public void refreshGithubToken() {
            new Thread(() -> {
                String t = refreshTokenNow();
                if (t != null) { final String q = JSONObject.quote(t); main.post(() -> webView.evaluateJavascript("window.onGithubRefreshed && window.onGithubRefreshed(" + q + ")", null)); }
                else main.post(() -> webView.evaluateJavascript("window.onGithubRefreshFailed && window.onGithubRefreshFailed()", null));
            }).start();
        }

        @JavascriptInterface public void vibrate(int ms) {
            try {
                Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                if (v == null || !v.hasVibrator()) return;
                int len = Math.max(5, Math.min(ms, 60));
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(len, VibrationEffect.DEFAULT_AMPLITUDE));
                else v.vibrate(len);
            } catch (Exception ignored) {}
        }

        @JavascriptInterface public void setSystemBars(String hex, boolean lightIcons) {
            try {
                final int color = Color.parseColor(hex);
                main.post(() -> applyBars(color, lightIcons));
            } catch (Exception ignored) {}
        }

        @JavascriptInterface public void openExternal(String url) {
            main.post(() -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
            });
        }

        /** Saves an export to Downloads (Android 10+), otherwise opens the share sheet. */
        @JavascriptInterface public String saveFile(String name, String mime, String content) {
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) throw new Exception("No Downloads folder");
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new Exception("Cannot write file");
                        out.write(content.getBytes(StandardCharsets.UTF_8));
                    }
                    return "saved";
                }
            } catch (Exception ignored) { }
            main.post(() -> {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_SUBJECT, name);
                send.putExtra(Intent.EXTRA_TEXT, content);
                try { startActivity(Intent.createChooser(send, name)); } catch (Exception ignored) {}
            });
            return "shared";
        }

        @JavascriptInterface public void setReminders(String json) {
            try { Reminders.schedule(MainActivity.this, json); }
            catch (Throwable t) { BudgetApplication.record(MainActivity.this, "setReminders failed (app kept running)", t); }
        }


        @JavascriptInterface public boolean notificationsAllowed() {
            if (Build.VERSION.SDK_INT < 33) return true;
            return checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        }

        @JavascriptInterface public void askNotifications() {
            if (Build.VERSION.SDK_INT < 33) return;
            main.post(() -> {
                if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
                }
            });
        }

        @JavascriptInterface public boolean lockAvailable() { return MainActivity.this.lockAvailable(); }

        @JavascriptInterface public boolean isLockEnabled() { return MainActivity.this.isLockEnabled(); }
        @JavascriptInterface public int getLockGrace() { return prefs().getInt("lock_grace_min", 5); }
        @JavascriptInterface public void setLockGrace(int minutes) { prefs().edit().putInt("lock_grace_min", Math.max(0, minutes)).apply(); }

        @JavascriptInterface public String getBudgetCode() { return Vault.get(prefs(), "budget_code"); }
        @JavascriptInterface public void setBudgetCode(String code) { android.content.SharedPreferences.Editor ed = prefs().edit(); Vault.put(ed, "budget_code", code); ed.apply(); }
        @JavascriptInterface public void verifyUser(String title, String cbId) {
            main.post(() -> confirmIdentity(title, () -> js("window.onVerified && window.onVerified(" + JSONObject.quote(cbId) + ",true)"),
                msg -> js("window.onVerified && window.onVerified(" + JSONObject.quote(cbId) + ",false," + JSONObject.quote(msg) + ")")));
        }
        @JavascriptInterface public void setOwner(String who) { prefs().edit().putString("owner", who == null ? "" : who).apply(); }
        @JavascriptInterface public void notifyChanges(String json) { try { ChangeWatcher.post(MainActivity.this, new org.json.JSONArray(json)); } catch (Exception ignored) {} }
        @JavascriptInterface public boolean screenshotsAllowed() { return shotsAllowed(); }
        @JavascriptInterface public void setScreenshotsAllowed(boolean on) {
            main.post(() -> {
                if (!on) { prefs().edit().putBoolean("allow_shots", false).apply(); applySecure(); js("window.onShotsChanged && window.onShotsChanged(false)"); return; }
                confirmIdentity("Allow screenshots", () -> { prefs().edit().putBoolean("allow_shots", true).apply(); applySecure(); js("window.onShotsChanged && window.onShotsChanged(true)"); },
                    msg -> js("window.onShotsChanged && window.onShotsChanged(false," + JSONObject.quote("Screenshots still blocked: " + msg) + ")"));
            });
        }
        @JavascriptInterface public void setLockEnabled(boolean on) {
            if (on) main.post(() -> authenticate(true));
            else {
                prefs().edit().putBoolean("lock", false).apply();
                main.post(() -> applyRecentsPrivacy());
                js("window.onLockChanged && window.onLockChanged(false)");
            }
        }

        @JavascriptInterface public void setTextZoom(int percent) {
            final int z = Math.max(80, Math.min(160, percent));
            main.post(() -> { if (webView != null) webView.getSettings().setTextZoom(z); });
        }

        @JavascriptInterface public String takePendingSpend() {
            String p = pendingSpend;
            pendingSpend = null;
            return p == null ? "" : p;
        }

        @JavascriptInterface public String takePendingOpen() {
            String p = pendingOpen;
            pendingOpen = null;
            return p == null ? "" : p;
        }

        @JavascriptInterface public String locationStatus() { return MainActivity.this.locationStatus(); }

        @JavascriptInterface public void askLocation() {
            main.post(() -> {
                if (!Shops.hasFine(MainActivity.this)) {
                    requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION}, 88);
                } else if (Build.VERSION.SDK_INT >= 29 && !Shops.hasBackground(MainActivity.this)) {
                    requestPermissions(new String[]{android.Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 89);
                } else {
                    js("window.onLocationStatus && window.onLocationStatus(" + JSONObject.quote(MainActivity.this.locationStatus()) + ")");
                }
            });
        }

        @JavascriptInterface public void openAppSettings() {
            main.post(() -> {
                try {
                    Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface public void setShops(String json, boolean enabled) {
            try { Shops.register(MainActivity.this, json, enabled); }
            catch (Throwable t) { BudgetApplication.record(MainActivity.this, "setShops failed (app kept running)", t); }
        }

        @JavascriptInterface public void getCurrentPlace() {
            main.post(() -> {
                if (!Shops.hasFine(MainActivity.this)) { js("window.onCurrentPlaceError && window.onCurrentPlaceError('Location permission is off')"); return; }
                try {
                    LocationServices.getFusedLocationProviderClient(MainActivity.this)
                        .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, new CancellationTokenSource().getToken())
                        .addOnSuccessListener(loc -> {
                            if (loc == null) js("window.onCurrentPlaceError && window.onCurrentPlaceError('Could not get a location fix. Try again outside or near a window.')");
                            else js("window.onCurrentPlace && window.onCurrentPlace(" + loc.getLatitude() + "," + loc.getLongitude() + "," + loc.getAccuracy() + ")");
                        })
                        .addOnFailureListener(e -> js("window.onCurrentPlaceError && window.onCurrentPlaceError(" + JSONObject.quote(String.valueOf(e.getMessage())) + ")"));
                } catch (SecurityException e) {
                    js("window.onCurrentPlaceError && window.onCurrentPlaceError('Location permission is off')");
                }
            });
        }

        /** Material You colours from the wallpaper (Android 12+), as {"accent1_200":"#aabbcc",...}. Empty if unavailable. */
        @JavascriptInterface public String getSystemColors() {
            if (Build.VERSION.SDK_INT < 31) return "";
            try {
                JSONObject o = new JSONObject();
                String[] groups = {"accent1", "accent2", "accent3", "neutral1", "neutral2"};
                int[] tones = {0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000};
                for (String g : groups) for (int t : tones) {
                    int id = getResources().getIdentifier("system_" + g + "_" + t, "color", "android");
                    if (id != 0) o.put(g + "_" + t, String.format("#%06X", 0xFFFFFF & getColor(id)));
                }
                return o.toString();
            } catch (Throwable t) { return ""; }
        }

        @JavascriptInterface public void setKeepScreenOn(boolean on) {
            main.post(() -> {
                if (on) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        // ---------- texts to the person we borrowed from ----------
        @JavascriptInterface public boolean smsAllowed() {
            return checkSelfPermission(android.Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED;
        }

        @JavascriptInterface public void askSms() {
            main.post(() -> {
                if (checkSelfPermission(android.Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{android.Manifest.permission.SEND_SMS}, 90);
            });
        }

        /** Sends straight away from this phone's own number. Returns "sent", "no-permission" or "error". */
        @JavascriptInterface public String sendSms(String phone, String text) {
            if (checkSelfPermission(android.Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) return "no-permission";
            try {
                android.telephony.SmsManager sms = Build.VERSION.SDK_INT >= 31
                    ? getSystemService(android.telephony.SmsManager.class)
                    : android.telephony.SmsManager.getDefault();
                java.util.ArrayList<String> parts = sms.divideMessage(text);
                sms.sendMultipartTextMessage(phone, null, parts, null, null);
                return "sent";
            } catch (Throwable t) {
                BudgetApplication.record(MainActivity.this, "Text to lender failed (app kept running)", t);
                return "error";
            }
        }

        /** Opens Messages with the text filled in (fallback when sending directly isn't possible). */
        @JavascriptInterface public void composeSms(String phone, String text) {
            main.post(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone)));
                    i.putExtra("sms_body", text);
                    startActivity(i);
                } catch (Exception ignored) {}
            });
        }

        /** Share files straight into one app (e.g. Messenger, com.facebook.orca); falls back to the share menu. */
        @JavascriptInterface public void shareTextTo(String pkg, String text) {
            main.post(() -> {
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
                try { startActivity(new Intent(i).setPackage(pkg)); }
                catch (Exception e) { try { startActivity(Intent.createChooser(i, "Send")); } catch (Exception ignored) {} }
            });
        }
        @JavascriptInterface public void shareFilesTo(String filesJson, String pkg, String text) {
            main.post(() -> {
                try {
                    org.json.JSONArray arr = new org.json.JSONArray(filesJson);
                    java.io.File dir = new java.io.File(getCacheDir(), "shared");
                    dir.mkdirs();
                    java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
                    for (int k = 0; k < arr.length(); k++) {
                        JSONObject o = arr.getJSONObject(k);
                        java.io.File f = new java.io.File(dir, o.optString("name", "file" + k).replaceAll("[^A-Za-z0-9 ._-]", "_"));
                        try (OutputStream out = new java.io.FileOutputStream(f)) { out.write(android.util.Base64.decode(o.optString("base64", ""), android.util.Base64.DEFAULT)); }
                        uris.add(androidx.core.content.FileProvider.getUriForFile(MainActivity.this, "com.mattsev.budget.files", f));
                    }
                    Intent i = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
                    i.setType("*/*");
                    if (uris.size() == 1) i.putExtra(Intent.EXTRA_STREAM, uris.get(0)); else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    expectReturn = true;
                    boolean has = false;
                    try { getPackageManager().getPackageInfo(pkg, 0); has = true; } catch (Exception ignored) {}
                    if (has) { i.setPackage(pkg); try { startActivity(i); return; } catch (Exception ignored) { i.setPackage(null); } }
                    startActivity(Intent.createChooser(i, "Send"));
                } catch (Exception e) {
                    android.widget.Toast.makeText(MainActivity.this, "Couldn't share the files", android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }

        /** Share several files at once: files = [{name,mime,base64}]. */
        @JavascriptInterface public void shareFiles(String filesJson, String email, String subject, String text) {
            main.post(() -> {
                try {
                    org.json.JSONArray arr = new org.json.JSONArray(filesJson);
                    java.io.File dir = new java.io.File(getCacheDir(), "shared");
                    dir.mkdirs();
                    java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
                    for (int k = 0; k < arr.length(); k++) {
                        JSONObject o = arr.getJSONObject(k);
                        java.io.File f = new java.io.File(dir, o.optString("name", "file" + k).replaceAll("[^A-Za-z0-9 ._-]", "_"));
                        try (OutputStream out = new java.io.FileOutputStream(f)) { out.write(android.util.Base64.decode(o.optString("base64", ""), android.util.Base64.DEFAULT)); }
                        uris.add(androidx.core.content.FileProvider.getUriForFile(MainActivity.this, "com.mattsev.budget.files", f));
                    }
                    Intent i = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
                    i.setType("*/*");
                    if (uris.size() == 1) i.putExtra(Intent.EXTRA_STREAM, uris.get(0)); else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                    if (email != null && !email.isEmpty()) i.putExtra(Intent.EXTRA_EMAIL, new String[]{ email });
                    i.putExtra(Intent.EXTRA_SUBJECT, subject);
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    expectReturn = true;
                    startActivity(Intent.createChooser(i, "Send for review"));
                } catch (Exception e) {
                    android.widget.Toast.makeText(MainActivity.this, "Couldn't share the files", android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }

        /** Opens Messages with the PDF attached and the number filled in. */
        @JavascriptInterface public void sharePdf(String phone, String base64, String fileName, String message) {
            main.post(() -> {
                try {
                    java.io.File dir = new java.io.File(getCacheDir(), "shared");
                    dir.mkdirs();
                    java.io.File f = new java.io.File(dir, fileName.replaceAll("[^A-Za-z0-9 ._-]", "_"));
                    try (OutputStream out = new java.io.FileOutputStream(f)) { out.write(android.util.Base64.decode(base64, android.util.Base64.DEFAULT)); }
                    Uri uri = androidx.core.content.FileProvider.getUriForFile(MainActivity.this, "com.mattsev.budget.files", f);
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("application/pdf");
                    i.putExtra(Intent.EXTRA_STREAM, uri);
                    i.putExtra("address", phone);
                    i.putExtra("sms_body", message);
                    i.putExtra(Intent.EXTRA_TEXT, message);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    String smsApp = android.provider.Telephony.Sms.getDefaultSmsPackage(MainActivity.this);
                    if (smsApp != null) i.setPackage(smsApp);
                    try { startActivity(i); }
                    catch (Exception noSmsApp) { i.setPackage(null); startActivity(Intent.createChooser(i, "Send repayment plan")); }
                } catch (Throwable t) {
                    BudgetApplication.record(MainActivity.this, "Sharing the PDF failed (app kept running)", t);
                }
            });
        }

        @JavascriptInterface public String saveFileBase64(String name, String mime, String base64) {
            try {
                byte[] bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri != null) {
                        try (OutputStream out = getContentResolver().openOutputStream(uri)) { if (out != null) out.write(bytes); }
                        return "saved";
                    }
                }
            } catch (Throwable ignored) {}
            return "error";
        }

        @JavascriptInterface public String getAppVersion() {
            try {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                long code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                return new JSONObject().put("name", pi.versionName).put("code", code).toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public void downloadUpdate(String url) {
            if (downloading) return;
            downloading = true;
            new Thread(() -> {
                try {
                    java.io.File dir = new java.io.File(getCacheDir(), "updates");
                    dir.mkdirs();
                    java.io.File f = new java.io.File(dir, "Budget.apk");
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(30000);
                    int status = c.getResponseCode();
                    if (status >= 300 && status < 400) {   // follow a cross-host redirect by hand
                        String loc = c.getHeaderField("Location");
                        c.disconnect();
                        c = (HttpURLConnection) new URL(loc).openConnection();
                        c.setConnectTimeout(20000);
                        c.setReadTimeout(30000);
                    }
                    long total = c.getContentLengthLong();
                    try (InputStream in = c.getInputStream(); OutputStream out = new java.io.FileOutputStream(f)) {
                        byte[] buf = new byte[65536];
                        int n; long got = 0; int last = -1;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n); got += n;
                            if (total > 0) { int pct = (int) (got * 100 / total); if (pct != last) { last = pct; js("window.onUpdateProgress && window.onUpdateProgress(" + pct + ")"); } }
                        }
                    }
                    c.disconnect();
                    js("window.onUpdateReady && window.onUpdateReady()");
                    main.post(() -> installUpdate(f));
                } catch (Throwable t) {
                    js("window.onUpdateError && window.onUpdateError(" + JSONObject.quote(t.getMessage() == null ? "Download failed" : t.getMessage()) + ")");
                } finally {
                    downloading = false;
                }
            }).start();
        }

        // ---------- permission checker ----------
        @JavascriptInterface public String permissionsStatus() {
            try {
                JSONObject o = new JSONObject();
                o.put("notif", Build.VERSION.SDK_INT < 33 || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED);
                if (Build.VERSION.SDK_INT >= 24) {
                    android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null && !nm.areNotificationsEnabled()) o.put("notif", false);
                }
                o.put("sms", checkSelfPermission(android.Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED);
                o.put("loc", MainActivity.this.locationStatus());
                o.put("install", Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls());
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
                o.put("battery", pm == null || pm.isIgnoringBatteryOptimizations(getPackageName()));
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public void openNotificationSettings() {
            main.post(() -> {
                try {
                    Intent i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                    i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
                    startActivity(i);
                } catch (Exception e) {
                    try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface public void openInstallSettings() {
            main.post(() -> {
                try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface public void openBatterySettings() {
            main.post(() -> {
                try { startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) {
                    try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
                }
            });
        }

        // ---------- bank spending alerts (reads Monzo / Starling / Revolut notifications) ----------
        @JavascriptInterface public boolean spendAccessOn() {
            String flat = android.provider.Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return flat != null && flat.contains(getPackageName());
        }
        @JavascriptInterface public void openSpendAccess() {
            main.post(() -> { try { expectReturn = true; startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); } catch (Exception e) { openAppSettings(); } });
        }
        @JavascriptInterface public String takeBankSpends() { return BankNotifyListener.take(MainActivity.this); }
        @JavascriptInterface public void setPremium(boolean on) { getSharedPreferences(BankNotifyListener.PREFS, Context.MODE_PRIVATE).edit().putBoolean("premium", on).apply(); }
        @JavascriptInterface public String getWatchApps() { return getSharedPreferences(BankNotifyListener.PREFS, Context.MODE_PRIVATE).getString("watch", ""); }
        @JavascriptInterface public void setWatchApps(String json) { getSharedPreferences(BankNotifyListener.PREFS, Context.MODE_PRIVATE).edit().putString("watch", json == null ? "" : json).apply(); }
        /** Apps on this phone that have a launcher icon: [{pkg,label}] — for ticking which ones to read */
        @JavascriptInterface public String listApps() {
            org.json.JSONArray out = new org.json.JSONArray();
            try {
                android.content.pm.PackageManager pm = getPackageManager();
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(i, 0)) {
                    String pkg = r.activityInfo.packageName;
                    if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                    JSONObject o = new JSONObject(); o.put("pkg", pkg); o.put("label", String.valueOf(r.loadLabel(pm))); out.put(o);
                }
            } catch (Exception ignored) {}
            return out.toString();
        }
        @JavascriptInterface public void setSpendNag(boolean show) { SpendNag.set(MainActivity.this, show); }
        @JavascriptInterface public boolean overlayAllowed() { return SpendOverlay.allowed(MainActivity.this); }
        @JavascriptInterface public boolean overlayOn() { return SpendOverlay.enabled(MainActivity.this); }
        @JavascriptInterface public void setOverlayOn(boolean on) { getSharedPreferences(BankNotifyListener.PREFS, Context.MODE_PRIVATE).edit().putBoolean("overlay", on).apply(); }
        @JavascriptInterface public void openOverlaySettings() {
            main.post(() -> { try { expectReturn = true; startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); } catch (Exception e) { openAppSettings(); } });
        }

        /** Starling personal access token calls go through here (the bank's API won't talk to a web page directly). */
        @JavascriptInterface public void starlingGet(String token, String path, String cbId) {
            new Thread(() -> {
                int code = 0; String body = "";
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://api.starlingbank.com" + path).openConnection();
                    c.setConnectTimeout(15000); c.setReadTimeout(20000);
                    c.setRequestProperty("Authorization", "Bearer " + token); c.setRequestProperty("Accept", "application/json");
                    code = c.getResponseCode();
                    java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    if (in != null) { java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) bo.write(b, 0, n); body = bo.toString("UTF-8"); }
                } catch (Exception e) { body = String.valueOf(e.getMessage()); }
                final String js = "window.onStarling && window.onStarling(" + JSONObject.quote(cbId) + "," + code + "," + JSONObject.quote(body) + ")";
                main.post(() -> { if (webView != null) webView.evaluateJavascript(js, null); });
            }).start();
        }

        /** Home-screen widget data (bank, today's outgoings, next paydays). */
        @JavascriptInterface public void setWidgetData(String json) { BudgetWidget.save(MainActivity.this, json); }

        /** Close the app completely (used when someone won't sign in). */
        @JavascriptInterface public void closeApp() { main.post(() -> finishAndRemoveTask()); }

        @JavascriptInterface public int bridgeVersion() { return 12; }
    }

    private void runDeviceFlow() {
        try {
            JSONObject start = postForm("https://github.com/login/device/code",
                "client_id=" + enc(CLIENT_ID) + "&scope=" + enc("repo"));
            final String deviceCode = start.getString("device_code");
            final String userCode = start.getString("user_code");
            final String verifyUri = start.getString("verification_uri");
            final int expires = start.optInt("expires_in", 900);
            int interval = Math.max(5, start.optInt("interval", 5));
            main.post(() -> {
                webView.evaluateJavascript("window.onGithubDeviceCode(" + JSONObject.quote(userCode) + "," + JSONObject.quote(verifyUri) + ")", null);
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(verifyUri))); } catch (Exception ignored) {}
            });
            long deadline = System.currentTimeMillis() + expires * 1000L;
            int failures = 0;
            while (System.currentTimeMillis() < deadline) {
                // wait for the poll interval, but wake early when the app comes back to the front
                long until = System.currentTimeMillis() + interval * 1000L;
                while (System.currentTimeMillis() < until && !pollNow) Thread.sleep(250);
                pollNow = false;
                JSONObject result;
                try {
                    result = postForm("https://github.com/login/oauth/access_token",
                        "client_id=" + enc(CLIENT_ID) +
                        "&device_code=" + enc(deviceCode) +
                        "&grant_type=" + enc("urn:ietf:params:oauth:grant-type:device_code"));
                    failures = 0;
                } catch (java.io.IOException netErr) {
                    // the phone often blocks network for apps in the background while you're in the browser —
                    // just try again instead of giving up
                    failures++;
                    if (failures % 6 == 0) main.post(() -> webView.evaluateJavascript("window.onGithubWaiting && window.onGithubWaiting()", null));
                    continue;
                }
                String token = result.optString("access_token", "");
                if (!token.isEmpty()) {
                    storeTokens(result);
                    final String safeToken = JSONObject.quote(token);
                    main.post(() -> webView.evaluateJavascript("window.onGithubAuthSuccess(" + safeToken + ")", null));
                    return;
                }
                String error = result.optString("error", "");
                if ("authorization_pending".equals(error)) continue;
                if ("slow_down".equals(error)) { interval += 5; continue; }
                if ("access_denied".equals(error) || "expired_token".equals(error) || "device_flow_disabled".equals(error)) {
                    throw new Exception(result.optString("error_description", error));
                }
            }
            throw new Exception("The sign-in code expired. Please try again.");
        } catch (Exception e) {
            final String message = e.getMessage() == null ? "GitHub sign-in failed." : e.getMessage();
            main.post(() -> webView.evaluateJavascript("window.onGithubAuthError(" + JSONObject.quote(message) + ")", null));
        } finally {
            signingIn = false;
        }
    }

    /** Save the sign-in token plus, if GitHub gave one, the refresh token (lasts 6 months) and when the token runs out. */
    private void storeTokens(JSONObject r) {
        android.content.SharedPreferences.Editor e = prefs().edit(); Vault.put(e, TOKEN_KEY, r.optString("access_token", ""));
        String refresh = r.optString("refresh_token", "");
        long expiresIn = r.optLong("expires_in", 0);
        Vault.put(e, "gh_refresh", refresh);
        if (expiresIn > 0) e.putLong("gh_expires", System.currentTimeMillis() + expiresIn * 1000L); else e.remove("gh_expires");
        e.apply();
    }

    private static final Object refreshLock = ChangeWatcher.TOKEN_LOCK;
    /** Returns a fresh token, or null if it couldn't refresh (no refresh token, revoked, or offline). */
    String refreshTokenNow() {
        synchronized (refreshLock) {
            String refresh = Vault.get(prefs(), "gh_refresh");
            if (refresh.isEmpty()) return null;
            // another call may have just refreshed it
            long exp = prefs().getLong("gh_expires", 0);
            if (exp > System.currentTimeMillis() + 30 * 60 * 1000L && lastRefreshAt > System.currentTimeMillis() - 60 * 1000L) return Vault.get(prefs(), TOKEN_KEY);
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    JSONObject r = postForm("https://github.com/login/oauth/access_token",
                        "client_id=" + enc(CLIENT_ID) + "&grant_type=refresh_token&refresh_token=" + enc(refresh));
                    String token = r.optString("access_token", "");
                    if (!token.isEmpty()) { storeTokens(r); lastRefreshAt = System.currentTimeMillis(); return token; }
                    return null;   // GitHub said no (e.g. refresh token expired or revoked)
                } catch (Exception netErr) {
                    try { Thread.sleep(1500L * (attempt + 1)); } catch (InterruptedException ignored) {}
                }
            }
            return null;
        }
    }
    private volatile long lastRefreshAt = 0;

    private JSONObject postForm(String endpoint, String form) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(endpoint).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        byte[] bytes = form.getBytes(StandardCharsets.UTF_8);
        try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
        int status = c.getResponseCode();
        InputStream stream = status >= 200 && status < 300 ? c.getInputStream() : c.getErrorStream();
        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line; while ((line = reader.readLine()) != null) body.append(line);
        }
        c.disconnect();
        JSONObject json = new JSONObject(body.toString());
        if (status < 200 || status >= 300) throw new Exception(json.optString("error_description", "GitHub HTTP " + status));
        return json;
    }

    private String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }

    @Override public void onBackPressed() {
        if (webView == null) { super.onBackPressed(); return; }
        // Let the page close open sheets / go back a tab first.
        webView.evaluateJavascript("(window.handleBack && window.handleBack()) ? 'handled' : 'no'", value -> {
            if (value != null && value.contains("handled")) return;
            if (webView.canGoBack()) webView.goBack();
            else MainActivity.super.onBackPressed();
        });
    }
}
