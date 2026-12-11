package com.mattsev.budget;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.webkit.WebViewClient;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Color;
import org.json.JSONObject;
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
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean signingIn = false;
    private static final String APP_URL = "https://matty77o.github.io/BudgetApp/";
    private static final String CLIENT_ID = "Ov23liWdci54bPsm7FjG";

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (android.os.Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.rgb(16,20,24));
        getWindow().setNavigationBarColor(Color.rgb(16,20,24));
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(16,20,24));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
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
        webView.setBackgroundColor(Color.rgb(16,20,24));
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setDatabaseEnabled(true);
        webView.getSettings().setAllowFileAccess(false);
        webView.getSettings().setAllowContentAccess(false);
        webView.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        webView.addJavascriptInterface(new BudgetBridge(), "BudgetNative");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("matty77o.github.io".equals(uri.getHost())) return false;
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
                return true;
            }
        });
        root.addView(webView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        webView.loadUrl(APP_URL);
    }

    private class BudgetBridge {
        @JavascriptInterface public void startGithubSignIn() {
            if (signingIn) return;
            signingIn = true;
            new Thread(() -> runDeviceFlow()).start();
        }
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
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(verifyUri)));
            });
            long deadline = System.currentTimeMillis() + expires * 1000L;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(interval * 1000L);
                JSONObject result = postForm("https://github.com/login/oauth/access_token",
                    "client_id=" + enc(CLIENT_ID) +
                    "&device_code=" + enc(deviceCode) +
                    "&grant_type=" + enc("urn:ietf:params:oauth:grant-type:device_code"));
                String token = result.optString("access_token", "");
                if (!token.isEmpty()) {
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
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }
}
