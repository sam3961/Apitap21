package com.apitap.app.views;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns the foreground wake detector and the shared voice-search panel. */
public final class WakeWordManager implements Application.ActivityLifecycleCallbacks {
    static final int PERMISSION_REQUEST = 1108;
    private static WakeWordManager instance;
    public static synchronized WakeWordManager get(Context context) {
        if (instance == null) instance = new WakeWordManager((Application) context.getApplicationContext());
        return instance;
    }

    private final Application app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService downloads = Executors.newSingleThreadExecutor();
    private final WakeWordEngine engine = new WakeWordEngine();
    private final ShoppingVoiceInput voice;
    private ShoppingHomeIcons.Wake config = ShoppingHomeIcons.Wake.off();
    private WakeModelStore.Files files;
    private Activity foreground;
    private ShoppingListeningDialog panel;
    private boolean webMic;
    private boolean enabled;
    private int downloadGeneration;
    private long lastWake;
    private final Runnable checkForeground = new Runnable() {
        @Override public void run() {
            if (foreground == null) return;
            refresh();
            main.postDelayed(this, 1000);
        }
    };

    private WakeWordManager(Application app) {
        this.app = app;
        voice = new ShoppingVoiceInput(app);
        enabled = app.getSharedPreferences("shopping_wake", 0).getBoolean("enabled", true);
        app.registerActivityLifecycleCallbacks(this);
    }

    boolean available() { return config.on; }
    boolean enabled() { return enabled; }
    void update(ShoppingHomeIcons.Wake wake) {
        if (!wake.on) {
            config = wake;
            files = null;
            downloadGeneration++;
            engine.stop();
            return;
        }
        boolean changed = !wake.version.equals(config.version)
                || !wake.phrase.equals(config.phrase) || wake.threshold != config.threshold;
        config = wake;
        if (changed || files == null) {
            files = null;
            engine.stop();
            int generation = ++downloadGeneration;
            downloads.execute(() -> {
                WakeModelStore.Files loaded = WakeModelStore.ensure(app, wake);
                main.post(() -> {
                    if (generation != downloadGeneration || !config.on) return;
                    files = loaded;
                    refresh();
                });
            });
        } else refresh();
    }

    void setEnabled(boolean turnOn) {
        enabled = turnOn;
        app.getSharedPreferences("shopping_wake", 0).edit().putBoolean("enabled", enabled).apply();
        if (!enabled) engine.stop();
        else refresh();
    }

    void permissionResult(int[] grants) {
        if (grants.length == 0 || grants[0] != PackageManager.PERMISSION_GRANTED) {
            setEnabled(false);
            if (foreground != null) Toast.makeText(foreground,
                    "Allow the microphone in your phone's settings to use this.", Toast.LENGTH_LONG).show();
        } else refresh();
    }

    void setWebMic(boolean active) { webMic = active; refresh(); }

    void onStartupLocationComplete() { refresh(); }

    private void refresh() {
        boolean startupReady = !(foreground instanceof ShoppingHomeActivity)
                || ((ShoppingHomeActivity) foreground).startupLocationComplete();
        if (foreground != null && startupReady && config.on && enabled && panel == null && !webMic
                && ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            boolean asked = app.getSharedPreferences("shopping_wake", 0)
                    .getBoolean("permission_asked", false);
            if (!asked) {
                app.getSharedPreferences("shopping_wake", 0).edit()
                        .putBoolean("permission_asked", true).apply();
                foreground.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                        PERMISSION_REQUEST);
            }
        }
        if (!readyForWakeDetection() || !startupReady || !config.on || !enabled || files == null || webMic
                || panel != null || inCall()
                || android.os.SystemClock.elapsedRealtime() - lastWake < 2000
                || ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            engine.stop();
            return;
        }
        engine.start(files, this::detected);
    }

    private boolean inCall() {
        AudioManager audio = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        return audio != null && audio.getMode() != AudioManager.MODE_NORMAL;
    }

    private void detected() {
        if (!readyForWakeDetection() || !config.on || !enabled || webMic || panel != null || inCall()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastWake < 2000) return;
        lastWake = now;
        showListening(foreground);
    }

    private boolean readyForWakeDetection() {
        return foreground != null && !foreground.isFinishing() && !foreground.isDestroyed()
                && (!(foreground instanceof ShoppingHomeActivity)
                || ((ShoppingHomeActivity) foreground).readyForWakeDetection());
    }

    void showListening(Activity activity) {
        String language = activity instanceof ShoppingHomeActivity
                ? ((ShoppingHomeActivity) activity).voiceLanguage()
                : activity.getResources().getConfiguration().getLocales().get(0).toLanguageTag();
        showListening(activity, language);
    }

    void showListening(Activity activity, String language) {
        if (panel != null || activity.isFinishing() || activity.isDestroyed()) return;
        engine.stop();
        ShoppingListeningDialog dialog = new ShoppingListeningDialog(activity,
                ShoppingVoiceInput.configuration(), new ShoppingListeningDialog.Actions() {
            @Override public void onDismissed() {
                releasePanel(false);
            }
            @Override public void onSearch() { voice.submit(); }
            @Override public void onRetry() {
                if (panel == null) return;
                panel.showListening();
                startCapture(activity, panel, language);
            }
        });
        panel = dialog;
        dialog.open();
        startCapture(activity, dialog, language);
    }

    private void startCapture(Activity activity, ShoppingListeningDialog dialog, String language) {
        if (!voice.start(language, new ShoppingVoiceInput.Listener() {
            @Override public void onText(String text) {
                if (panel == dialog) dialog.setWords(text);
            }
            @Override public void onLevel(float level) {
                if (panel == dialog) dialog.setLevel(level);
            }
            @Override public void onSearching() {
                if (panel == dialog) dialog.showSearching();
            }
            @Override public void onFinished(String text, boolean submit, boolean failed) {
                if (panel != dialog) return;
                if (!submit || failed || text.isEmpty()) {
                    dialog.showError(failed);
                    return;
                }
                if (activity instanceof ShoppingHomeActivity) {
                    closePanel();
                    ((ShoppingHomeActivity) activity).heard(text);
                    return;
                }
                Intent intent = new Intent(activity, AiWebViewActivity.class);
                intent.putExtra(AiWebViewActivity.EXTRA_SCREEN, "shopping");
                intent.putExtra(AiWebViewActivity.EXTRA_OPEN_URL,
                        "https://ai.atapai.com/embed?screen=shopping&q=" + Uri.encode(text));
                activity.startActivity(intent);
                closePanel();
            }
        })) dialog.showError(true);
    }

    private void closePanel() {
        releasePanel(true);
    }

    private void releasePanel(boolean dismiss) {
        ShoppingListeningDialog dialog = panel;
        if (dialog == null) return;
        panel = null;
        voice.cancel();
        if (dismiss) dialog.dismissSilently();
        lastWake = android.os.SystemClock.elapsedRealtime();
        main.postDelayed(this::refresh, 2000);
    }

    @Override public void onActivityResumed(Activity activity) {
        if (activity instanceof ShoppingHomeActivity || activity instanceof AiWebViewActivity) {
            foreground = activity;
            refresh();
            main.removeCallbacks(checkForeground);
            main.postDelayed(checkForeground, 1000);
        }
    }
    @Override public void onActivityPaused(Activity activity) {
        if (activity == foreground) {
            foreground = null;
            main.removeCallbacks(checkForeground);
            engine.stop();
            closePanel();
        }
    }
    @Override public void onActivityCreated(Activity a, Bundle state) { }
    @Override public void onActivityStarted(Activity a) { }
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle state) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
