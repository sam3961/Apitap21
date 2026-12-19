package com.apitap.app.model;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.firebase.remoteconfig.FirebaseRemoteConfig;
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings;

/** Remote values are fetched at launch and take effect on the following launch. */
public final class ShoppingHomeConfig {
    public static final String DEFAULT_FUNCTIONS =
            "shopping,shopping_gifts,shopping_dinners,shopping_ads,shopping_lists,shopping_stores,shopping_favorites";
    private static final String PREFS = "shopping_home_config";
    private static Boolean shoppingThisLaunch;

    private ShoppingHomeConfig() { }

    public static boolean isShopping(Context context) {
        return !"marketplace".equals(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("home_mode", "shopping"));
//        return false;
    }

    public static void beginLaunch(Context context) {
        shoppingThisLaunch = isShopping(context);
    }

    public static boolean isShoppingThisLaunch(Context context) {
        return shoppingThisLaunch != null ? shoppingThisLaunch : isShopping(context);
    }

    public static String functions(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("shopping_functions", DEFAULT_FUNCTIONS);
    }

    public static void fetchForNextLaunch(Context context) {
        FirebaseRemoteConfig remote = FirebaseRemoteConfig.getInstance();
        java.util.Map<String, Object> defaults = new java.util.HashMap<>();
        defaults.put("home_mode", "shopping");
        defaults.put("shopping_functions", DEFAULT_FUNCTIONS);
        Context app = context.getApplicationContext();
        remote.setDefaultsAsync(defaults).addOnCompleteListener(defaultTask ->
                remote.setConfigSettingsAsync(new FirebaseRemoteConfigSettings.Builder()
                        .setMinimumFetchIntervalInSeconds(0).build()).addOnCompleteListener(settingsTask ->
                        remote.fetchAndActivate().addOnSuccessListener(activated -> {
                            String mode = remote.getString("home_mode");
                            String functions = remote.getString("shopping_functions");
                            SharedPreferences.Editor editor = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
                            editor.putString("home_mode", "marketplace".equals(mode) ? "marketplace" : "shopping");
                            editor.putString("shopping_functions", functions.isEmpty() ? DEFAULT_FUNCTIONS : functions);
                            editor.apply();
                        })));
    }
}
