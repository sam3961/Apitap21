package com.apitap.app.views;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.apitap.app.R;

public class AiWebViewActivity extends Activity {

    private static final int REQUEST_AI_PERMISSIONS = 1001;
    private static final int FILE_CHOOSER_REQUEST = 1002;

    private WebView webView;
    private android.view.View loading;
    private android.widget.TextView loadingText;
    private android.widget.ProgressBar loadingProgress;
    private final android.os.Handler uiHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private PermissionRequest pendingMediaPermission;
    private GeolocationPermissions.Callback pendingLocationCallback;
    private String pendingLocationOrigin;
    private static final int REQUEST_LOCATION_PERMISSION = 1003;
    private boolean loadFailed;
    private int widgetChecks;
    private final Runnable loadTimeout = () -> showLoadError();


    private ValueCallback<Uri[]> filePathCallback;

    private static final String AI_URL =
            "https://ai.atapai.com/embed";

    private final java.util.List<WebView> printViews = new java.util.ArrayList<>();

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );

        Window window = getWindow();

        window.setBackgroundDrawableResource(
                android.R.color.transparent
        );

        window.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
        );
        setContentView(R.layout.activity_ai_webview);

        webView = findViewById(R.id.aiWebView);
        loading = findViewById(R.id.aiLoading);
        loadingText = findViewById(R.id.aiLoadingText);
        loadingProgress = findViewById(R.id.aiLoadingProgress);
        setupWebView();
        uiHandler.postDelayed(loadTimeout, 20000);
        loadChat();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {

        WebSettings settings =
                webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);

        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        settings.setMediaPlaybackRequiresUserGesture(false);

        WebView.setWebContentsDebuggingEnabled(com.apitap.app.BuildConfig.DEBUG);

        webView.setBackgroundColor(Color.TRANSPARENT);
        webView.addJavascriptInterface(new AtapNative(), "AtapNative");

        webView.setWebViewClient(
                new WebViewClient() {

                    @Override
                    public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                        // Also guard navigations (such as POST) that can skip URL overriding.
                        if (!isAtapUrl(Uri.parse(url))) {
                            view.stopLoading();
                            view.removeJavascriptInterface("AtapNative");
                            finish();
                        }
                    }

                    @Override
                    public void onPageFinished(WebView view, String url) {
                        if (!loadFailed && isAtapUrl(Uri.parse(url))) checkWidgetReady();
                    }

                    @Override
                    public void onReceivedError(WebView view, WebResourceRequest request,
                                                android.webkit.WebResourceError error) {
                        if (request.isForMainFrame()) showLoadError();
                    }

                    @Override
                    public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                                    android.webkit.WebResourceResponse response) {
                        if (request.isForMainFrame()) showLoadError();
                    }

                    @Override
                    public boolean shouldOverrideUrlLoading(
                            WebView view,
                            WebResourceRequest request) {

                        return !isAtapUrl(request.getUrl());
                    }

                    @Override
                    public boolean shouldOverrideUrlLoading(WebView view, String url) {
                        return !isAtapUrl(Uri.parse(url));
                    }
                }
        );

        webView.setWebChromeClient(
                new WebChromeClient() {

                    @Override
                    public void onPermissionRequest(
                            final PermissionRequest request) {

                        runOnUiThread(() -> {
                            if (!isAtapUrl(request.getOrigin()) || pendingMediaPermission != null) {
                                request.deny();
                                return;
                            }
                            java.util.List<String> missing = new java.util.ArrayList<>();
                            for (String resource : request.getResources()) {
                                String permission = mediaPermission(resource);
                                if (permission != null && ContextCompat.checkSelfPermission(
                                        AiWebViewActivity.this, permission) != PackageManager.PERMISSION_GRANTED) {
                                    missing.add(permission);
                                }
                            }
                            if (missing.isEmpty()) {
                                grantMediaPermissions(request);
                            } else {
                                pendingMediaPermission = request;
                                ActivityCompat.requestPermissions(AiWebViewActivity.this,
                                        missing.toArray(new String[0]), REQUEST_AI_PERMISSIONS);
                            }
                        });
                    }

                    @Override
                    public void onPermissionRequestCanceled(PermissionRequest request) {
                        if (pendingMediaPermission == request) pendingMediaPermission = null;
                    }

                    @Override
                    public void onGeolocationPermissionsShowPrompt(String origin,
                            GeolocationPermissions.Callback callback) {
                        if (!isAtapUrl(Uri.parse(origin)) || pendingLocationCallback != null) {
                            callback.invoke(origin, false, false);
                        } else if (hasLocationPermission()) {
                            callback.invoke(origin, true, false);
                        } else {
                            pendingLocationCallback = callback;
                            pendingLocationOrigin = origin;
                            ActivityCompat.requestPermissions(AiWebViewActivity.this,
                                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION},
                                    REQUEST_LOCATION_PERMISSION);
                        }
                    }

                    @Override
                    public void onGeolocationPermissionsHidePrompt() {
                        pendingLocationCallback = null;
                        pendingLocationOrigin = null;
                    }

                    @Override
                    public boolean onShowFileChooser(
                            WebView webView,
                            ValueCallback<Uri[]> callback,
                            FileChooserParams params) {

                        if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                        filePathCallback = callback;

                        Intent intent =
                                params.createIntent();

                        try {

                            startActivityForResult(
                                    intent,
                                    FILE_CHOOSER_REQUEST
                            );

                        } catch (Exception e) {

                            filePathCallback = null;
                            return false;
                        }

                        return true;
                    }
                }
        );
    }

    private String mediaPermission(String resource) {
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) return Manifest.permission.RECORD_AUDIO;
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) return Manifest.permission.CAMERA;
        return null;
    }

    private void grantMediaPermissions(PermissionRequest request) {
        java.util.List<String> granted = new java.util.ArrayList<>();
        for (String resource : request.getResources()) {
            String permission = mediaPermission(resource);
            if (permission != null && ContextCompat.checkSelfPermission(this, permission)
                    == PackageManager.PERMISSION_GRANTED) granted.add(resource);
        }
        if (granted.isEmpty()) request.deny();
        else request.grant(granted.toArray(new String[0]));
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void checkWidgetReady() {
        if (isFinishing() || isDestroyed() || loadFailed) return;
        // A small presentation override for the hosted widget, not a bundled widget copy.
        // The verified widget uses an open shadow root; ordinary page CSS cannot reach it.
        webView.evaluateJavascript("(function(){"
                + "var host=document.getElementById('atap-widget-host');"
                + "var root=host&&host.shadowRoot;if(!root)return false;"
                + "var input=root.getElementById('atap-widget-input');"
                + "var send=root.getElementById('atap-widget-send');"
                + "if(!input||!send)return false;"
                + "if(!root.getElementById('atap-android-spacing')){"
                + "var style=document.createElement('style');style.id='atap-android-spacing';"
                + "style.textContent='#atap-widget-inputrow{column-gap:0!important;padding-inline:12px!important;}'"
                + "+'#atap-widget-input{min-width:0!important;flex:1 1 0%!important;}'"
                + "+'#atap-widget-send{margin-inline-start:12px!important;flex-shrink:0!important;}';"
                + "root.appendChild(style);}"
                + "return input.getBoundingClientRect().width>0;})()", result -> {
            if (isFinishing() || isDestroyed() || loadFailed) return;
            if ("true".equals(result)) {
                loading.setVisibility(android.view.View.GONE);
                uiHandler.removeCallbacks(loadTimeout);
            } else if (++widgetChecks < 150) {
                uiHandler.postDelayed(this::checkWidgetReady, 100);
            }
        });
    }

    private void showLoadError() {
        if (isFinishing() || isDestroyed()) return;
        loadFailed = true;
        uiHandler.removeCallbacks(loadTimeout);
        webView.stopLoading();
        webView.setVisibility(android.view.View.INVISIBLE);
        loading.setVisibility(android.view.View.VISIBLE);
        loadingProgress.setVisibility(android.view.View.GONE);
        loadingText.setText(R.string.ai_chat_load_error);
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data) {

        super.onActivityResult(
                requestCode,
                resultCode,
                data
        );

        if (requestCode == FILE_CHOOSER_REQUEST) {

            if (filePathCallback == null) {
                return;
            }

            Uri[] results = null;

            if (resultCode == RESULT_OK
                    && data != null
                    && data.getData() != null) {

                results = new Uri[]{
                        data.getData()
                };
            }

            filePathCallback.onReceiveValue(results);

            filePathCallback = null;
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults) {

        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode == REQUEST_AI_PERMISSIONS && pendingMediaPermission != null) {
            grantMediaPermissions(pendingMediaPermission);
            pendingMediaPermission = null;
        } else if (requestCode == REQUEST_LOCATION_PERMISSION && pendingLocationCallback != null) {
            pendingLocationCallback.invoke(pendingLocationOrigin, hasLocationPermission(), false);
            pendingLocationCallback = null;
            pendingLocationOrigin = null;
        }
    }

    private void loadChat() {
        com.apitap.app.model.chat.AiChatStorage.whenReady(() -> {
            if (!isFinishing() && !isDestroyed()) {
                // Guest URL until the backend's single-use aTap token contract is supplied.
                // Do not substitute the app's login token or restore a consumed URL.
                webView.loadUrl(AI_URL);
            }
        });
    }

    private static boolean isAtapUrl(Uri uri) {
        return "https".equalsIgnoreCase(uri.getScheme())
                && "ai.atapai.com".equalsIgnoreCase(uri.getHost())
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && uri.getUserInfo() == null;
    }

    // This interface is installed only on the navigation-restricted aTap WebView.
    public final class AtapNative {
        @android.webkit.JavascriptInterface
        public void close(String json) {
            runOnUiThread(() -> finish());
        }

        @android.webkit.JavascriptInterface
        public void openUrl(String json) {
            try {
                Uri uri = Uri.parse(new org.json.JSONObject(json).optString("url", ""));
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                        || uri.getUserInfo() != null) return;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (android.content.ActivityNotFoundException ignored) {
                        // No external app is installed to handle this link.
                    }
                });
            } catch (org.json.JSONException | IllegalArgumentException ignored) {
                // Ignore malformed bridge payloads.
            }
        }

        @android.webkit.JavascriptInterface
        public void print(String json) {
            try {
                org.json.JSONObject payload = new org.json.JSONObject(json);
                String title = payload.optString("title", "Steps");
                String html = payload.optString("html", "");
                if (html.isEmpty()) return;
                runOnUiThread(() -> printHtml(title, html));
            } catch (org.json.JSONException ignored) {
                // Ignore malformed bridge payloads.
            }
        }
    }

    private void printHtml(String title, String html) {
        if (isFinishing() || isDestroyed()) return;
        WebView printView = new WebView(this);
        // No scripts, local files, or native bridge in the supplied print document.
        printView.getSettings().setJavaScriptEnabled(false);
        printView.getSettings().setAllowFileAccess(false);
        printView.getSettings().setAllowContentAccess(false);
        printViews.add(printView);
        printView.setWebViewClient(new WebViewClient() {
            private boolean printed;

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (printed || isFinishing() || isDestroyed()) return;
                printed = true;
                android.print.PrintManager manager =
                        (android.print.PrintManager) getSystemService(PRINT_SERVICE);
                if (manager != null) {
                    manager.print(title, view.createPrintDocumentAdapter(title),
                            new android.print.PrintAttributes.Builder().build());
                }
            }
        });
        printView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    @Override
    public void onBackPressed() {

        finish();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        if (pendingMediaPermission != null) pendingMediaPermission.deny();
        if (pendingLocationCallback != null) {
            pendingLocationCallback.invoke(pendingLocationOrigin, false, false);
        }

        if (webView != null) {

            webView.stopLoading();
            webView.removeJavascriptInterface("AtapNative");
            ((ViewGroup) webView.getParent()).removeView(webView);
            webView.destroy();
        }

        if (filePathCallback != null) filePathCallback.onReceiveValue(null);
        for (WebView printView : printViews) printView.destroy();
        printViews.clear();
        super.onDestroy();
    }
}