package com.apitap.app.views;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.GeolocationPermissions;
import android.webkit.CookieManager;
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
import androidx.core.location.LocationManagerCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.apitap.app.R;
import com.google.android.gms.common.api.ResolvableApiException;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.LocationSettingsRequest;
import com.google.android.gms.location.Priority;

public class AiWebViewActivity extends Activity {
    // Native code owns system-bar insets. Scope home fixes to the hosted home so
    // its logo does not inherit the sign-in page's large .logo margins.
    protected static final String SHOPPING_TOP_INSET_SCRIPT = "(function(){"
            + "function apply(){if(document.getElementById('atap-native-top-inset'))return;"
            + "var parent=document.head||document.documentElement;if(!parent)return;"
            + "var style=document.createElement('style');style.id='atap-native-top-inset';"
            + "style.textContent='header#top{padding-top:8px!important}'"
            + "+'body.homepage main{padding-top:8px!important;padding-bottom:8px!important}'"
            + "+'body.homepage .home{min-height:calc(100vh - 16px)!important}'"
            + "+'body.homepage .home>.htop{margin:0!important;padding:0!important;flex:0 0 auto}'"
            + "+'body.homepage .htop .logo{margin:0!important;flex-shrink:0}'"
            + "+'body.homepage .home>.sp.a{flex:0 0 12px!important;max-height:12px!important}';"
            + "parent.appendChild(style);}"
            + "apply();document.addEventListener('DOMContentLoaded',apply,{once:true});})()";
    public static final String EXTRA_SCREEN = "ai_screen";
    public static final String EXTRA_OPEN_URL = "ai_open_url";
    private static final String[] ALLOWED_SCREENS = {"shopping", "shopping_gifts",
            "shopping_dinners", "shopping_ads", "shopping_lists", "shopping_stores",
            "shopping_favorites", "shopping_carts", "shopping_account",
            "shopping_notifications", "help"};

    private static final int REQUEST_AI_PERMISSIONS = 1001;
    private static final int FILE_CHOOSER_REQUEST = 1002;
    private static final int REQUEST_CAMERA_FOR_FILE = 1004;

    private WebView webView;
    private android.window.OnBackInvokedCallback webBackCallback;
    private android.view.View loading;
    private android.widget.TextView loadingText;
    private android.widget.ProgressBar loadingProgress;
    private final android.os.Handler uiHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private PermissionRequest pendingMediaPermission;
    private GeolocationPermissions.Callback pendingLocationCallback;
    private String pendingLocationOrigin;
    private static final int REQUEST_LOCATION_PERMISSION = 1003;
    private static final int REQUEST_LOCATION_SETTINGS = 1005;
    private boolean locationPermissionRequestInFlight;
    private GeolocationPermissions.Callback resolvingLocationCallback;
    private boolean loadFailed;
    private String screen;
    private int widgetChecks;
    private final Runnable loadTimeout = () -> showLoadError();


    private ValueCallback<Uri[]> filePathCallback;
    private Uri cameraPhotoUri;
    private WebChromeClient.FileChooserParams pendingFileChooserParams;

    private static final String AI_URL =
            "https://ai.atapai.com/embed";

    private final java.util.List<WebView> printViews = new java.util.ArrayList<>();

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        WindowCompat.setDecorFitsSystemWindows(window, false);
        WindowCompat.getInsetsController(window, window.getDecorView())
                .setAppearanceLightStatusBars(true);
        setContentView(R.layout.activity_ai_webview);
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        String requested = getIntent().getStringExtra(EXTRA_SCREEN);
        for (String allowed : ALLOWED_SCREENS) {
            if (allowed.equals(requested)) screen = allowed;
        }

        View root = findViewById(R.id.aiWebRoot);
        root.setBackgroundColor(screen == null && !isShoppingHome() ? Color.TRANSPARENT : Color.WHITE);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            androidx.core.graphics.Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });
        ViewCompat.requestApplyInsets(root);

        webView = findViewById(R.id.aiWebView);
        loading = findViewById(R.id.aiLoading);
        loadingText = findViewById(R.id.aiLoadingText);
        loadingProgress = findViewById(R.id.aiLoadingProgress);
        setupWebView();
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            webBackCallback = this::onBackPressed;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, webBackCallback);
        }
        if (isShoppingHome()) {
            loading.setVisibility(View.GONE);
            return;
        }
        if ("shopping_account".equals(screen)
                || getPreferences(MODE_PRIVATE).getBoolean("ai_disclosure_accepted", false)) {
            loadChat();
        } else {
            android.app.AlertDialog disclosure = new android.app.AlertDialog.Builder(this)
                    .setMessage("The Shopping Assistant uses AI from aTap. What you type, and your location if you allow it, is sent to aTap to find products for you.")
                    .setPositiveButton("Continue", (dialog, which) -> {
                        getPreferences(MODE_PRIVATE).edit().putBoolean("ai_disclosure_accepted", true).apply();
                        loadChat();
                    })
                    .setNegativeButton("Not Now", (dialog, which) -> finish())
                    .setCancelable(false).create();
            disclosure.setOnShowListener(dialog -> {
                int buttonColor = Color.rgb(75, 112, 7);
                disclosure.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setTextColor(buttonColor);
                disclosure.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).setTextColor(buttonColor);
            });
            disclosure.show();
        }
    }

    protected boolean isShoppingHome() { return false; }

    protected final WebView embeddedWebView() { return webView; }

    protected void onShoppingHomePageStarted() { }

    protected void onShoppingHomePageFinished() { }

    protected void onShoppingHomeLoadError() { }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {

        WebSettings settings =
                webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setGeolocationEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);

        settings.setAllowFileAccess(false);
        // Android's photo picker and camera return content:// URIs for uploads.
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        settings.setMediaPlaybackRequiresUserGesture(false);

        WebView.setWebContentsDebuggingEnabled(com.apitap.app.BuildConfig.DEBUG);

        webView.setBackgroundColor(Color.TRANSPARENT);
        if (!isShoppingHome()) webView.addJavascriptInterface(new AtapNative(), "AtapNative");

        webView.setWebViewClient(
                new WebViewClient() {

                    @Override
                    public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                        if (isShoppingHome()) onShoppingHomePageStarted();
                        WakeWordManager.get(AiWebViewActivity.this).setWebMic(false);
                        finishLocationRequest(pendingLocationCallback, false);
                        // Also guard navigations (such as POST) that can skip URL overriding.
                        if (!isAtapUrl(Uri.parse(url))) {
                            view.stopLoading();
                            if (isShoppingHome()) {
                                if (view.canGoBack()) view.goBack();
                                return;
                            }
                            view.removeJavascriptInterface("AtapNative");
                            finish();
                        }
                    }

                    @Override
                    public void onPageFinished(WebView view, String url) {
                        if (isAtapUrl(Uri.parse(url))
                                && (isShoppingHome() || (screen != null && screen.startsWith("shopping")))) {
                            // Native insets already place the WebView below the status bar.
                            view.evaluateJavascript(SHOPPING_TOP_INSET_SCRIPT, null);
                        }
                        if (isShoppingHome()) {
                            if (isAtapUrl(Uri.parse(url))) onShoppingHomePageFinished();
                            return;
                        }
                        if (!loadFailed && isAtapUrl(Uri.parse(url))) {
                            if (screen == null) checkWidgetReady();
                            else {
                                loading.setVisibility(android.view.View.GONE);
                                uiHandler.removeCallbacks(loadTimeout);
                            }
                        }
                    }

                    @Override
                    public void onReceivedError(WebView view, WebResourceRequest request,
                                                android.webkit.WebResourceError error) {
                        if (!request.isForMainFrame()) return;
                        if (isShoppingHome()) onShoppingHomeLoadError();
                        else showLoadError();
                    }

                    @Override
                    public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                                    android.webkit.WebResourceResponse response) {
                        if (!request.isForMainFrame()) return;
                        // The server owns online error pages; native home UI is only for no network.
                        if (!isShoppingHome()) showLoadError();
                    }

                    @Override
                    public boolean shouldOverrideUrlLoading(
                            WebView view,
                            WebResourceRequest request) {

                        return handleNavigation(request.getUrl(), request.isForMainFrame());
                    }

                    @Override
                    public boolean shouldOverrideUrlLoading(WebView view, String url) {
                        return handleNavigation(Uri.parse(url), true);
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
                                if (isShoppingHome() && permission == null) {
                                    request.deny();
                                    return;
                                }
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
                        if (!isAtapUrl(Uri.parse(origin)) || pendingLocationCallback != null
                                || locationPermissionRequestInFlight || resolvingLocationCallback != null) {
                            callback.invoke(origin, false, false);
                            return;
                        }
                        pendingLocationCallback = callback;
                        pendingLocationOrigin = origin;
                        requestShoppingLocation(callback);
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
                        if (ContextCompat.checkSelfPermission(AiWebViewActivity.this, Manifest.permission.CAMERA)
                                != PackageManager.PERMISSION_GRANTED) {
                            pendingFileChooserParams = params;
                            ActivityCompat.requestPermissions(AiWebViewActivity.this,
                                    new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA_FOR_FILE);
                        } else {
                            launchFileChooser(params);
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

    private void launchFileChooser(WebChromeClient.FileChooserParams params) {
        try {
            Intent files = params.createIntent();
            Intent chooser = Intent.createChooser(files, "Choose a photo");
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED) {
                Intent camera = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
                if (camera.resolveActivity(getPackageManager()) != null) {
                    java.io.File image = java.io.File.createTempFile("shopping_photo_", ".jpg", getCacheDir());
                    cameraPhotoUri = androidx.core.content.FileProvider.getUriForFile(
                            this, getPackageName() + ".provider", image);
                    camera.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, cameraPhotoUri);
                    camera.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{camera});
                }
            }
            startActivityForResult(chooser, FILE_CHOOSER_REQUEST);
        } catch (Exception e) {
            if (filePathCallback != null) filePathCallback.onReceiveValue(null);
            filePathCallback = null;
            cameraPhotoUri = null;
        }
    }

    private void grantMediaPermissions(PermissionRequest request) {
        for (String resource : request.getResources()) {
            String permission = mediaPermission(resource);
            if (permission != null && ContextCompat.checkSelfPermission(this, permission)
                    != PackageManager.PERMISSION_GRANTED) {
                request.deny();
                return;
            }
        }
        if (request.getResources().length == 0) request.deny();
        else request.grant(request.getResources());
    }

    private boolean hasPreciseLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasLocationPermission() {
        return hasPreciseLocationPermission()
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestShoppingLocation(GeolocationPermissions.Callback callback) {
        // Approximate access from an older build is not a precise-location grant.
        // Offer the system precision choice once, then respect an approximate-only choice.
        boolean precisionRequested = getSharedPreferences("shopping_location", MODE_PRIVATE)
                .getBoolean("precise_permission_requested", false);
        if (!hasPreciseLocationPermission() && (!hasLocationPermission() || !precisionRequested)) {
            getSharedPreferences("shopping_location", MODE_PRIVATE).edit()
                    .putBoolean("precise_permission_requested", true).apply();
            locationPermissionRequestInFlight = true;
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_LOCATION_PERMISSION);
            return;
        }
        checkShoppingLocationSettings(callback, true);
    }

    private boolean deviceLocationEnabled() {
        LocationManager manager = (LocationManager) getSystemService(LOCATION_SERVICE);
        return manager != null && LocationManagerCompat.isLocationEnabled(manager);
    }

    private void checkShoppingLocationSettings(GeolocationPermissions.Callback callback,
                                               boolean offerResolution) {
        if (callback == null || callback != pendingLocationCallback || isFinishing() || isDestroyed()) return;
        if (!hasLocationPermission()) {
            finishLocationRequest(callback, false);
            return;
        }
        // Permission and device location/GPS settings are separate checks. This only
        // validates settings; the hosted page still obtains its coordinates via WebView.
        int priority = hasPreciseLocationPermission() ? Priority.PRIORITY_HIGH_ACCURACY
                : Priority.PRIORITY_BALANCED_POWER_ACCURACY;
        LocationSettingsRequest request = new LocationSettingsRequest.Builder()
                .addLocationRequest(new LocationRequest.Builder(priority, 10000).build())
                .build();
        LocationServices.getSettingsClient(this).checkLocationSettings(request)
                .addOnSuccessListener(result -> finishLocationRequest(callback, deviceLocationEnabled()))
                .addOnFailureListener(error -> {
                    if (callback != pendingLocationCallback || isFinishing() || isDestroyed()) return;
                    if (offerResolution && error instanceof ResolvableApiException) {
                        resolvingLocationCallback = callback;
                        try {
                            ((ResolvableApiException) error).startResolutionForResult(
                                    this, REQUEST_LOCATION_SETTINGS);
                            return;
                        } catch (IntentSender.SendIntentException ignored) {
                            resolvingLocationCallback = null;
                        }
                    }
                    // Devices without Google location settings support can still use
                    // WebView's platform location provider when location is enabled.
                    finishLocationRequest(callback, deviceLocationEnabled());
                });
    }

    private void finishLocationRequest(GeolocationPermissions.Callback callback, boolean allow) {
        if (callback == null || callback != pendingLocationCallback) return;
        String origin = pendingLocationOrigin;
        pendingLocationCallback = null;
        pendingLocationOrigin = null;
        callback.invoke(origin, allow && hasLocationPermission(), false);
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

        if (requestCode == REQUEST_LOCATION_SETTINGS) {
            GeolocationPermissions.Callback callback = resolvingLocationCallback;
            resolvingLocationCallback = null;
            if (resultCode == RESULT_OK) checkShoppingLocationSettings(callback, false);
            else finishLocationRequest(callback, false);
            return;
        }

        if (requestCode == FILE_CHOOSER_REQUEST) {

            if (filePathCallback == null) {
                return;
            }

            Uri[] results = null;

            if (resultCode == RESULT_OK) {
                if (data != null && data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    results = new Uri[count];
                    for (int i = 0; i < count; i++) results[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data != null && data.getData() != null) {
                    results = new Uri[]{data.getData()};
                } else if (cameraPhotoUri != null) {
                    results = new Uri[]{cameraPhotoUri};
                }
            }

            filePathCallback.onReceiveValue(results);

            filePathCallback = null;
            cameraPhotoUri = null;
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
        } else if (requestCode == REQUEST_CAMERA_FOR_FILE && pendingFileChooserParams != null) {
            WebChromeClient.FileChooserParams params = pendingFileChooserParams;
            pendingFileChooserParams = null;
            launchFileChooser(params);
        } else if (requestCode == REQUEST_LOCATION_PERMISSION) {
            locationPermissionRequestInFlight = false;
            checkShoppingLocationSettings(pendingLocationCallback, true);
        }
    }

    private void loadChat() {
        uiHandler.postDelayed(loadTimeout, 20000);
        com.apitap.app.model.chat.AiChatStorage.whenReady(() -> {
            if (!isFinishing() && !isDestroyed()) {
                // The page's session cookie is shared with home icons and notifications.
                String requestedOpen = getIntent().getStringExtra(EXTRA_OPEN_URL);
                Uri requestedUri = requestedOpen == null ? null : Uri.parse(requestedOpen);
                Uri.Builder address;
                if ("shopping".equals(screen) && requestedUri != null
                        && isAtapUrl(requestedUri)) {
                    address = requestedUri.buildUpon();
                } else {
                    address = Uri.parse(AI_URL).buildUpon();
                    if (screen != null) address.appendQueryParameter("screen", screen);
                }
                webView.loadUrl(address.build().toString());
            }
        });
    }

    protected static boolean isAtapUrl(Uri uri) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme())
                && "ai.atapai.com".equalsIgnoreCase(uri.getHost())
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && uri.getUserInfo() == null;
    }

    private boolean handleNavigation(Uri uri, boolean mainFrame) {
        if (isAtapUrl(uri)) return false;
        if (isShoppingHome() && mainFrame) openExternalUrl(uri);
        return true;
    }

    private void openExternalUrl(Uri uri) {
        final String action;
        if ("tel".equalsIgnoreCase(uri.getScheme())) {
            if (uri.getSchemeSpecificPart() == null || uri.getSchemeSpecificPart().isEmpty()) return;
            action = Intent.ACTION_DIAL;
        } else if (("https".equalsIgnoreCase(uri.getScheme())
                || (isShoppingHome() && "http".equalsIgnoreCase(uri.getScheme())))
                && uri.getHost() != null && uri.getUserInfo() == null) {
            action = Intent.ACTION_VIEW;
        } else {
            return;
        }
        if (isFinishing() || isDestroyed()) return;
        try {
            startActivity(new Intent(action, uri));
        } catch (android.content.ActivityNotFoundException | SecurityException ignored) {
            // No external app can handle this link.
        }
    }

    // This interface is installed only on the navigation-restricted aTap WebView.
    public final class AtapNative {
        @android.webkit.JavascriptInterface
        public void mic(String json) {
            try {
                boolean active = new org.json.JSONObject(json).optBoolean("on", false);
                runOnUiThread(() -> WakeWordManager.get(AiWebViewActivity.this)
                        .setWebMic(active));
            } catch (org.json.JSONException ignored) { }
        }

        @android.webkit.JavascriptInterface
        public void close(String json) {
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (isShoppingHome()) {
                    navigateWebBack(false);
                } else {
                    finish();
                }
            });
        }

        @android.webkit.JavascriptInterface
        public void openUrl(String json) {
            try {
                Uri uri = Uri.parse(new org.json.JSONObject(json).optString("url", ""));
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (isShoppingHome() && isAtapUrl(uri)) webView.loadUrl(uri.toString());
                    else openExternalUrl(uri);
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
        if (isFinishing() || isDestroyed()) return;
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(webView);
        if (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) {
            WindowCompat.getInsetsController(getWindow(), webView)
                    .hide(WindowInsetsCompat.Type.ime());
            return;
        }
        navigateWebBack(true);
    }

    protected void navigateWebBack(boolean allowExit) {
        if (webView.canGoBack()) webView.goBack();
        else if (allowExit) finish();
    }

    @Override
    protected void onStop() {
        CookieManager.getInstance().flush();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
                && webBackCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(webBackCallback);
            webBackCallback = null;
        }
        WakeWordManager.get(this).setWebMic(false);
        CookieManager.getInstance().flush();
        uiHandler.removeCallbacksAndMessages(null);
        if (pendingMediaPermission != null) pendingMediaPermission.deny();
        finishLocationRequest(pendingLocationCallback, false);
        resolvingLocationCallback = null;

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
