package com.apitap.app.views.fragments.checkinTv;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.annotation.Keep;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Locale;

/** Owns only the web player. Owns no repository or native audio-player state. */
final class EmbeddedStreamPlayer {
    interface Listener { void onStatus(String status, String detail); }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private WebView webView;
    private boolean destroyed;
    private boolean paused;
    private boolean started;
    private final Runnable timeout = new Runnable() {
        @Override public void run() {
            if (!destroyed && !paused && !started) {
                listener.onStatus("blocked", "Playback has not started. Check the connection or use the player controls.");
            }
        }
    };

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    EmbeddedStreamPlayer(FrameLayout container, StreamSource source, Listener listener) throws Exception {
        this.listener = listener;
        // YouTube requires HTTPS + the installed app ID for native WebView identity.
        // loadDataWithBaseURL supplies this same origin as the HTTP Referer.
        String origin = "https://" + container.getContext().getPackageName().toLowerCase(Locale.US);
        String html;
        try (InputStream input = container.getContext().getAssets().open("listen_live_player.html");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            html = output.toString("UTF-8");
        }
        JSONObject config = new JSONObject();
        config.put("provider", source.type.name());
        config.put("value", source.value);
        config.put("origin", origin);
        html = html.replace("__STREAM_CONFIG__", config.toString().replace("<", "\\u003c"));
        try {
            webView = new WebView(container.getContext());
            webView.setBackgroundColor(Color.BLACK);
            webView.setKeepScreenOn(true);
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setMediaPlaybackRequiresUserGesture(false);
            settings.setAllowFileAccess(false);
            settings.setAllowContentAccess(false);
            if (Build.VERSION.SDK_INT >= 21) settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            webView.setWebChromeClient(new WebChromeClient());
            webView.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view, String url) {
                    if (paused && !destroyed) {
                        view.evaluateJavascript("window.streamPause && window.streamPause()", null);
                    }
                }
                @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                    // The wrapper never navigates; do not open provider links or external apps.
                    return true;
                }
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    return request.isForMainFrame();
                }
                @Override public void onReceivedError(WebView view, WebResourceRequest request,
                                                       WebResourceError error) {
                    if (request.isForMainFrame()) report("error", "Unable to load the embedded player.");
                }
                @SuppressWarnings("deprecation")
                @Override public void onReceivedError(WebView view, int code, String description, String url) {
                    if (Build.VERSION.SDK_INT < 23) report("error", "Unable to load the embedded player.");
                }
            });
            webView.addJavascriptInterface(new StatusBridge(), "StreamStatus");
            container.addView(webView, new FrameLayout.LayoutParams(-1, -1));
            webView.loadDataWithBaseURL(origin + "/", html, "text/html", "UTF-8", null);
            handler.postDelayed(timeout, 30000);
        } catch (Exception e) {
            destroy();
            throw e;
        }
    }

    @Keep
    private final class StatusBridge {
        @JavascriptInterface public void report(final String status, final String detail) {
            // Bridge exposes status only, never navigation, filesystem, or app actions.
            handler.post(new Runnable() {
                @Override public void run() { EmbeddedStreamPlayer.this.report(status, detail); }
            });
        }
    }

    private void report(String status, String detail) {
        if (destroyed) return;
        if (paused) {
            if ("playing".equals(status) && webView != null) {
                webView.evaluateJavascript("window.streamPause && window.streamPause()", null);
            }
            return;
        }
        if ("playing".equals(status)) started = true;
        if ("playing".equals(status) || "paused".equals(status) || "ended".equals(status)
                || "error".equals(status) || "blocked".equals(status)) {
            handler.removeCallbacks(timeout);
            listener.onStatus(status, detail);
        }
    }

    void pause() {
        paused = true;
        handler.removeCallbacks(timeout);
        if (webView != null) {
            webView.evaluateJavascript("window.streamPause && window.streamPause()", null);
            webView.onPause();
        }
    }

    void resume() {
        paused = false;
        if (webView != null) {
            webView.onResume();
            webView.evaluateJavascript("window.streamResume && window.streamResume()", null);
            if (!started) {
                handler.removeCallbacks(timeout);
                handler.postDelayed(timeout, 30000);
            }
        }
    }

    void destroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (webView != null) {
            webView.stopLoading();
            webView.removeJavascriptInterface("StreamStatus");
            if (webView.getParent() instanceof FrameLayout) ((FrameLayout) webView.getParent()).removeView(webView);
            webView.loadUrl("about:blank");
            webView.setWebChromeClient(null);
            webView.destroy();
            webView = null;
        }
    }
}
