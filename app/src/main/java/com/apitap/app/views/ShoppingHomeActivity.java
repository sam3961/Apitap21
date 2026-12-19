package com.apitap.app.views;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebMessage;
import android.webkit.WebMessagePort;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import com.apitap.app.R;
import com.apitap.app.model.ShoppingHomeConfig;
import com.apitap.app.model.chat.AiChatStorage;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The Marketplace home and its destinations share a single hosted WebView. */
public class ShoppingHomeActivity extends AiWebViewActivity {
    public static final String EXTRA_MODE_LOCKED = "shopping_mode_at_launch";
    private static final int REQUEST_HOME_MIC = 1107;
    private static final int REQUEST_STARTUP_LOCATION = 1109;
    private static final String ORIGIN = "https://ai.atapai.com";
    private static final Set<String> BRIDGE_ORIGINS = Collections.singleton(ORIGIN);
    private static final String BRIDGE_METHODS = "var bridge={};"
                    + "['mic','close','openUrl','print','listen','wake'].forEach(function(action){"
                    + "bridge[action]=function(payload){"
                    + "port.postMessage(JSON.stringify([action,payload]));};"
                    + "});window.AtapNative=bridge;";

    private final ExecutorService voiceConfigRequests = Executors.newSingleThreadExecutor();
    private final AtapNative bridge = new AtapNative();
    private View offlinePanel;
    private View launchSplash;
    private final android.os.Handler launchHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable launchTimeout = this::onShoppingHomeLoadError;
    private boolean homeLoadFailed;
    private boolean backRequestInFlight;
    private long launchCheckDeadline;
    private String language;
    private String lastHomeAddress;
    private String pendingListenLanguage;
    private boolean documentStartBridge;
    private WebMessagePort pagePort;
    private int pageBridgeGeneration;
    private boolean foreground;
    private boolean startupLocationComplete;
    private boolean startupLocationRequestInFlight;
    private boolean voiceRequestInFlight;

    @Override protected boolean isShoppingHome() { return true; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        boolean modeLocked = getIntent().getBooleanExtra(EXTRA_MODE_LOCKED, false);
        if (!modeLocked && !ShoppingHomeConfig.isShoppingThisLaunch(this)) {
            startActivity(new Intent(this, HomeActivity.class));
            finish();
            return;
        }
        if (!modeLocked) ShoppingHomeConfig.fetchForNextLaunch(this);

        getWindow().setStatusBarColor(Color.WHITE);
        FrameLayout root = findViewById(R.id.aiWebRoot);
        launchSplash = getLayoutInflater().inflate(R.layout.activity_splash, root, false);
        launchSplash.setClickable(true);
        root.addView(launchSplash);
        matchSystemSplash();
        offlinePanel = getLayoutInflater().inflate(R.layout.view_shopping_home_offline, root, false);
        root.addView(offlinePanel);
        offlinePanel.findViewById(R.id.shopping_home_retry).setOnClickListener(view -> loadHome(true));
        startupLocationRequestInFlight = state != null
                && state.getBoolean("startup_location_request_in_flight", false);
        if (state != null) pendingListenLanguage = state.getString("pending_listen_language");
        language = ShoppingHomeIcons.language(this);
        applyVoiceConfig(ShoppingHomeIcons.cachedOrDefault(this, language));
        installHomeBridge();
    }

    private void matchSystemSplash() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return;
        getSplashScreen().setOnExitAnimationListener(systemSplash -> {
            View icon = systemSplash.getIconView();
            if (icon == null || icon.getWidth() == 0 || icon.getHeight() == 0
                    || isFinishing() || isDestroyed() || launchSplash.getVisibility() != View.VISIBLE) {
                systemSplash.remove();
                return;
            }
            // Device splash renderers scale and mask icons differently. Retain the
            // actual rendered artwork instead of guessing its size for the handoff.
            android.graphics.Bitmap artwork = android.graphics.Bitmap.createBitmap(
                    icon.getWidth(), icon.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
            icon.draw(new android.graphics.Canvas(artwork));
            int[] systemPosition = new int[2];
            icon.getLocationOnScreen(systemPosition);
            android.widget.ImageView logo = launchSplash.findViewById(R.id.splashLogo);
            android.view.ViewGroup.LayoutParams params = logo.getLayoutParams();
            params.width = icon.getWidth();
            params.height = icon.getHeight();
            logo.setLayoutParams(params);
            logo.setImageBitmap(artwork);
            logo.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    logo.getViewTreeObserver().removeOnPreDrawListener(this);
                    if (!isFinishing() && !isDestroyed()) {
                        int[] appPosition = new int[2];
                        logo.getLocationOnScreen(appPosition);
                        logo.setTranslationX(systemPosition[0] - appPosition[0]);
                        logo.setTranslationY(systemPosition[1] - appPosition[1]);
                    }
                    systemSplash.remove();
                    return true;
                }
            });
        });
    }

    private void installHomeBridge() {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(embeddedWebView(),
                    SHOPPING_TOP_INSET_SCRIPT, BRIDGE_ORIGINS);
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
                || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return;
        WebView web = embeddedWebView();
        WebViewCompat.addWebMessageListener(web, "AtapHomeNative", BRIDGE_ORIGINS,
                (view, message, sourceOrigin, mainFrame, reply) -> {
                    if (!mainFrame || !isAtapUrl(sourceOrigin) || !canHandleHomeMessage()
                            || message.getType() != WebMessageCompat.TYPE_STRING) return;
                    handleHomeMessage(message.getData());
                });
        WebViewCompat.addDocumentStartJavaScript(web,
                "(function(){if(window!==window.top)return;var port=window.AtapHomeNative;"
                        + BRIDGE_METHODS + "})()", BRIDGE_ORIGINS);
        documentStartBridge = true;
    }

    @Override protected void onShoppingHomePageStarted() {
        closePagePort();
        homeLoadFailed = false;
    }

    @Override protected void onShoppingHomePageFinished() {
        if (!documentStartBridge && isAtapUrl(currentPage()) && !isFinishing() && !isDestroyed()) {
            closePagePort();
        }
        if (!homeLoadFailed && launchSplash != null && launchSplash.getVisibility() == View.VISIBLE) {
            launchCheckDeadline = android.os.SystemClock.uptimeMillis() + 5000;
            revealHomeWhenReady(pageBridgeGeneration);
        }
        if (documentStartBridge || !isAtapUrl(currentPage()) || isFinishing() || isDestroyed()) return;
        // Older Android WebViews can transfer a private port to an exact origin after load.
        // The per-page token lets the main document reject messages injected by a frame.
        int generation = pageBridgeGeneration;
        String token = UUID.randomUUID().toString();
        String register = "(function(){if(window!==window.top)return false;"
                + "window.addEventListener('message',function connect(event){"
                + "if(event.data!==" + JSONObject.quote(token) + "||event.ports.length!==1)return;"
                + "window.removeEventListener('message',connect);var port=event.ports[0];"
                + BRIDGE_METHODS + "});return true;})()";
        WebView web = embeddedWebView();
        web.evaluateJavascript(register, ready -> {
            if (!"true".equals(ready) || generation != pageBridgeGeneration
                    || isFinishing() || isDestroyed() || !isAtapUrl(currentPage())) return;
            WebMessagePort[] ports = web.createWebMessageChannel();
            pagePort = ports[0];
            pagePort.setWebMessageCallback(new WebMessagePort.WebMessageCallback() {
                @Override public void onMessage(WebMessagePort port, WebMessage message) {
                    if (port == pagePort && canHandleHomeMessage()) handleHomeMessage(message.getData());
                }
            });
            web.postWebMessage(new WebMessage(token, new WebMessagePort[]{ports[1]}), Uri.parse(ORIGIN));
        });
    }

    private void closePagePort() {
        pageBridgeGeneration++;
        backRequestInFlight = false;
        if (pagePort != null) {
            pagePort.close();
            pagePort = null;
        }
    }

    @Override protected void navigateWebBack(boolean allowExit) {
        if (backRequestInFlight || isFinishing() || isDestroyed()) return;
        WebView web = embeddedWebView();
        Uri page = currentPage();
        if (!isAtapUrl(page) || (offlinePanel != null && offlinePanel.getVisibility() == View.VISIBLE)) {
            super.navigateWebBack(allowExit);
            return;
        }
        backRequestInFlight = true;
        int generation = pageBridgeGeneration;
        // The hosted Return button also handles inner steps that do not add a
        // browser history entry. Only use it in the home document, where Return
        // is guaranteed to stop at home instead of calling native close again.
        web.evaluateJavascript("(function(){"
                + "var sheet=document.getElementById('sheet');"
                + "if(sheet&&!sheet.hidden&&sheet.getClientRects().length){sheet.click();return 'handled';}"
                + "var home=document.querySelector('body.homepage .home>.htop');"
                + "if(home&&home.getClientRects().length)return 'home';"
                + "var back=document.querySelector('.pagehead .return');"
                + "if(window.SHOP&&window.SHOP.screen==='shopping_home'"
                + "&&back&&!back.disabled&&back.getClientRects().length){back.click();return 'handled';}"
                + "return 'history';})()", result -> {
            if (generation != pageBridgeGeneration || isFinishing() || isDestroyed()) return;
            backRequestInFlight = false;
            if ("\"handled\"".equals(result)) return;
            if ("\"home\"".equals(result)) {
                if (allowExit) finish();
            } else if (web.canGoBack()) {
                web.goBack();
            } else {
                // A redirect or location.replace can discard browser history.
                // Recover home instead of exiting from a web destination.
                loadHome(true);
            }
        });
    }

    private boolean canHandleHomeMessage() {
        return foreground && !isFinishing() && !isDestroyed() && isAtapUrl(currentPage());
    }

    private void handleHomeMessage(String message) {
        if (message == null) return;
        try {
            org.json.JSONArray data = new org.json.JSONArray(message);
            String payload = data.optString(1, "{}");
            switch (data.getString(0)) {
                case "mic": bridge.mic(payload); break;
                case "close": bridge.close(payload); break;
                case "openUrl": bridge.openUrl(payload); break;
                case "print": bridge.print(payload); break;
                case "listen":
                    requestListening(new JSONObject(payload).optString("lang", language));
                    break;
                case "wake":
                    Object enabled = new JSONObject(payload).opt("on");
                    if (supportsWake() && enabled instanceof Boolean)
                        WakeWordManager.get(this).setEnabled((Boolean) enabled);
                    break;
                default: break;
            }
        } catch (JSONException ignored) {
            // Ignore malformed bridge requests.
        }
    }

    private Uri currentPage() {
        String url = embeddedWebView().getUrl();
        return url == null ? null : Uri.parse(url);
    }

    private void requestListening(String requestedLanguage) {
        if (!startupLocationComplete || pendingListenLanguage != null) return;
        if (requestedLanguage == null || !requestedLanguage.matches("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8}){0,3}"))
            requestedLanguage = language;
        if (hasMicrophonePermission()) {
            WakeWordManager.get(this).showListening(this, requestedLanguage);
        } else {
            pendingListenLanguage = requestedLanguage;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_HOME_MIC);
        }
    }

    void heard(String words) {
        if (words == null || words.trim().isEmpty() || !foreground || !isAtapUrl(currentPage())) return;
        String script = "(function(t){"
                + "if(typeof window.atapHeard==='function')window.atapHeard(t);"
                + "else location.assign('/embed?screen=shopping&q='+encodeURIComponent(t));"
                + "})(" + JSONObject.quote(words.trim()) + ")";
        embeddedWebView().evaluateJavascript(script, null);
    }

    String voiceLanguage() {
        Uri page = currentPage();
        if (isAtapUrl(page)) {
            String pageLanguage = page.getQueryParameter("lang");
            if (pageLanguage != null && pageLanguage.matches("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8}){0,3}"))
                return pageLanguage;
        }
        return language;
    }

    private boolean supportsWake() {
        return getPackageManager().hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
                && WakeWordManager.get(this).available();
    }

    private boolean hasMicrophonePermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private String homeAddress() {
        Uri.Builder address = Uri.parse(ORIGIN + "/embed").buildUpon()
                .appendQueryParameter("screen", "shopping_home")
                .appendQueryParameter("lang", language);
        if (supportsWake()) {
            String wake = !hasMicrophonePermission() ? "blocked"
                    : (WakeWordManager.get(this).enabled() ? "on" : "off");
            address.appendQueryParameter("wake", wake).appendQueryParameter("can", "listen,wake");
        } else {
            address.appendQueryParameter("can", "listen");
        }
        return address.build().toString();
    }

    private void loadHome(boolean retry) {
        if (!foreground || !startupLocationComplete || isFinishing() || isDestroyed()) return;
        String address = homeAddress();
        // Returning to the app keeps the current web destination unless capabilities changed.
        if (!retry && address.equals(lastHomeAddress) && offlinePanel.getVisibility() != View.VISIBLE) return;
        if (!hasNetwork()) {
            onShoppingHomeLoadError();
            return;
        }
        offlinePanel.setVisibility(View.GONE);
        homeLoadFailed = false;
        if (launchSplash.getVisibility() == View.VISIBLE) {
            launchHandler.removeCallbacks(launchTimeout);
            launchHandler.postDelayed(launchTimeout, 20000);
        }
        lastHomeAddress = address;
        embeddedWebView().loadUrl(address);
    }

    private boolean hasNetwork() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        Network network = manager == null ? null : manager.getActiveNetwork();
        NetworkCapabilities info = network == null ? null : manager.getNetworkCapabilities(network);
        return info != null && info.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    @Override protected void onShoppingHomeLoadError() {
        homeLoadFailed = true;
        launchHandler.removeCallbacksAndMessages(null);
        boolean connected = hasNetwork();
        if (offlinePanel != null)
            offlinePanel.setVisibility(connected ? View.GONE : View.VISIBLE);
        // Keep the server/WebView's own error visible when a connection exists.
        // Offline retries retain the splash underneath the native no-connection panel.
        if (connected && launchSplash != null) launchSplash.setVisibility(View.GONE);
    }

    private void revealHomeWhenReady(int generation) {
        if (homeLoadFailed || generation != pageBridgeGeneration || isFinishing() || isDestroyed()) return;
        WebView web = embeddedWebView();
        web.evaluateJavascript("(function(){var main=document.getElementById('main');"
                + "if(!main)return true;"
                + "var home=document.querySelector('body.homepage .home>.htop');"
                + "var top=home||document.querySelector('header#top:not([hidden])');"
                + "return !!top&&top.getBoundingClientRect().height>0&&main.children.length>0"
                + "&&Array.from(main.querySelectorAll('img')).every(function(image){return image.complete;});})()", ready -> {
            if (homeLoadFailed || generation != pageBridgeGeneration || isFinishing() || isDestroyed()) return;
            if (!"true".equals(ready)
                    && android.os.SystemClock.uptimeMillis() < launchCheckDeadline) {
                launchHandler.postDelayed(() -> revealHomeWhenReady(generation), 100);
                return;
            }
            // Wait for the corrected page layout to reach the next rendered frame.
            web.postVisualStateCallback(generation, new WebView.VisualStateCallback() {
                @Override public void onComplete(long requestId) {
                    if (homeLoadFailed || generation != pageBridgeGeneration
                            || isFinishing() || isDestroyed()) return;
                    launchHandler.removeCallbacks(launchTimeout);
                    launchSplash.setVisibility(View.GONE);
                }
            });
        });
    }

    private void applyVoiceConfig(ShoppingHomeIcons.Voice config) {
        ShoppingVoiceInput.configure(config.listen);
        WakeWordManager.get(this).update(config.wake);
    }

    private void refreshVoiceConfig() {
        if (voiceRequestInFlight) return;
        voiceRequestInFlight = true;
        voiceConfigRequests.execute(() -> {
            ShoppingHomeIcons.Voice result;
            try {
                result = ShoppingHomeIcons.fetch(this, language);
            } catch (Exception ignored) {
                runOnUiThread(() -> voiceRequestInFlight = false);
                return; // Retain the last valid listening and wake settings.
            }
            runOnUiThread(() -> {
                voiceRequestInFlight = false;
                if (isFinishing() || isDestroyed()) return;
                boolean previouslySupported = supportsWake();
                applyVoiceConfig(result);
                if (previouslySupported != supportsWake()) loadHome(false);
            });
        });
    }

    boolean startupLocationComplete() { return startupLocationComplete; }

    boolean readyForWakeDetection() {
        return foreground && startupLocationComplete && launchSplash != null
                && launchSplash.getVisibility() != View.VISIBLE
                && offlinePanel != null && offlinePanel.getVisibility() != View.VISIBLE;
    }

    private void requestStartupLocationPermission() {
        if (startupLocationComplete || startupLocationRequestInFlight || isFinishing()) return;
        SharedPreferences preferences = getSharedPreferences("shopping_location", MODE_PRIVATE);
        boolean asked = preferences.getBoolean("startup_permission_asked", false);
        if (asked || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            preferences.edit().putBoolean("startup_permission_asked", true).apply();
            finishStartupLocationPermission();
            return;
        }
        // This startup flag is separate from the WebView's geo-permission flag.
        preferences.edit().putBoolean("startup_permission_asked", true).apply();
        startupLocationRequestInFlight = true;
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_STARTUP_LOCATION);
    }

    private void finishStartupLocationPermission() {
        startupLocationComplete = true;
        WakeWordManager.get(this).onStartupLocationComplete();
        AiChatStorage.whenReady(() -> loadHome(false));
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                                     int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STARTUP_LOCATION) {
            startupLocationRequestInFlight = false;
            finishStartupLocationPermission();
        } else if (requestCode == WakeWordManager.PERMISSION_REQUEST) {
            WakeWordManager.get(this).permissionResult(grantResults);
            AiChatStorage.whenReady(() -> loadHome(false));
        } else if (requestCode == REQUEST_HOME_MIC) {
            String requestedLanguage = pendingListenLanguage;
            pendingListenLanguage = null;
            if (hasMicrophonePermission()) {
                if (requestedLanguage != null)
                    WakeWordManager.get(this).showListening(this, requestedLanguage);
            } else {
                if (WakeWordManager.get(this).available()) WakeWordManager.get(this).setEnabled(false);
                Toast.makeText(this, R.string.shopping_home_mic_permission, Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("startup_location_request_in_flight", startupLocationRequestInFlight);
        state.putString("pending_listen_language", pendingListenLanguage);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        foreground = true;
        requestStartupLocationPermission();
        AiChatStorage.whenReady(() -> {
            if (!foreground || isFinishing() || isDestroyed()) return;
            loadHome(false);
            refreshVoiceConfig();
        });
    }

    @Override protected void onPause() {
        foreground = false;
        super.onPause();
    }

    @Override protected void onDestroy() {
        launchHandler.removeCallbacksAndMessages(null);
        closePagePort();
        voiceConfigRequests.shutdownNow();
        super.onDestroy();
    }
}
