package com.apitap.app.model;

import android.content.Context;

import com.apitap.app.BuildConfig;
import com.google.firebase.remoteconfig.FirebaseRemoteConfig;
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings;

/** Remote values are fetched at launch and take effect on the following launch. */
public final class ShoppingHomeConfig {
    // Change this value and run a debug build again to choose its launch screen.
    private static final LaunchUi LAUNCH_UI = LaunchUi.REMOTE_CONFIG;

    private enum LaunchUi {
        REMOTE_CONFIG,
        CONSUMER_DRAWER,
        SHOPPING_HOME
    }

    private static final String PREFS = "shopping_home_config";
    private static Boolean shoppingThisLaunch;

    private ShoppingHomeConfig() { }

    public static boolean isShopping(Context context) {
        if (BuildConfig.DEBUG) {
            if (LAUNCH_UI == LaunchUi.CONSUMER_DRAWER) return false;
            if (LAUNCH_UI == LaunchUi.SHOPPING_HOME) return true;
        }
        return !"marketplace".equals(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("home_mode", "shopping"));
    }

    public static void beginLaunch(Context context) {
        shoppingThisLaunch = isShopping(context);
    }

    public static boolean isShoppingThisLaunch(Context context) {
        return shoppingThisLaunch != null ? shoppingThisLaunch : isShopping(context);
    }

    public static void fetchForNextLaunch(Context context) {
        FirebaseRemoteConfig remote = FirebaseRemoteConfig.getInstance();
        java.util.Map<String, Object> defaults = new java.util.HashMap<>();
        defaults.put("home_mode", "shopping");
        Context app = context.getApplicationContext();
        remote.setDefaultsAsync(defaults).addOnCompleteListener(defaultTask ->
                remote.setConfigSettingsAsync(new FirebaseRemoteConfigSettings.Builder()
                        .setMinimumFetchIntervalInSeconds(0).build()).addOnCompleteListener(settingsTask ->
                        remote.fetchAndActivate().addOnSuccessListener(activated -> {
                            String mode = remote.getString("home_mode");
                            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                    .putString("home_mode", "marketplace".equals(mode) ? "marketplace" : "shopping")
                                    .apply();
                        })));
    }
}
