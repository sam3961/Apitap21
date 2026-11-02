package com.apitap.app.model.chat;

import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebStorage;

import java.util.ArrayList;
import java.util.List;

/** Keeps chat storage for ordinary closes, but isolates account changes. */
public final class AiChatStorage {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Runnable> WAITING = new ArrayList<>();
    private static int pendingClears;

    private AiChatStorage() { }

    public static void clearForAccountChange() {
        synchronized (WAITING) {
            pendingClears++;
        }
        MAIN.post(() -> {
            WebStorage.getInstance().deleteAllData();
            CookieManager.getInstance().removeAllCookies(removed -> {
                CookieManager.getInstance().flush();
                List<Runnable> ready = new ArrayList<>();
                synchronized (WAITING) {
                    pendingClears--;
                    if (pendingClears == 0) {
                        ready.addAll(WAITING);
                        WAITING.clear();
                    }
                }
                for (Runnable action : ready) action.run();
            });
        });
    }

    public static void whenReady(Runnable action) {
        MAIN.post(() -> {
            synchronized (WAITING) {
                if (pendingClears > 0) {
                    WAITING.add(action);
                    return;
                }
            }
            action.run();
        });
    }
}
