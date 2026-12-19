package com.apitap.app.views;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.webkit.CookieManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Native voice settings retained from the hosted home configuration. */
final class ShoppingHomeIcons {
    private static final String ENDPOINT = "https://ai.atapai.com/embed/home_icons";
    private static final String PREFS = "shopping_home_icons";

    static final class Voice {
        final Wake wake;
        final ShoppingVoiceInput.Settings listen;

        Voice(Wake wake, ShoppingVoiceInput.Settings listen) {
            this.wake = wake;
            this.listen = listen;
        }
    }

    static final class Wake {
        final boolean on;
        final String phrase;
        final float threshold;
        final String version;
        final String[] urls;
        final String[] hashes;

        Wake(boolean on, String phrase, float threshold, String version,
             String[] urls, String[] hashes) {
            this.on = on;
            this.phrase = phrase;
            this.threshold = threshold;
            this.version = version;
            this.urls = urls;
            this.hashes = hashes;
        }

        static Wake off() { return new Wake(false, "", 0.5f, "", null, null); }
    }

    private ShoppingHomeIcons() { }

    static String language(Context context) {
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        String language = locale.getLanguage();
        if ("zh".equals(language)) {
            return "Hant".equals(locale.getScript()) || "TW".equals(locale.getCountry())
                    || "HK".equals(locale.getCountry()) ? "zh-Hant" : "zh-Hans";
        }
        switch (language) {
            case "es": case "fr": case "de": case "pt": case "vi": case "ko":
            case "ar": case "hi": case "ht": case "ru": case "tl":
                return language;
            default:
                return "en";
        }
    }

    static Voice cachedOrDefault(Context context, String language) {
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String cached = preferences.getString("voice_" + language, null);
        if (cached == null) cached = preferences.getString("icons_" + language, null);
        if (cached != null) {
            try { return parse(new JSONObject(cached)); }
            catch (JSONException | IllegalArgumentException ignored) { /* use default voice settings */ }
        }
        return defaults();
    }

    static Voice fetch(Context context, String language) throws IOException, JSONException {
        String address = Uri.parse(ENDPOINT).buildUpon()
                .appendQueryParameter("lang", language).build().toString();
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setInstanceFollowRedirects(false);
        String cookies = CookieManager.getInstance().getCookie(ENDPOINT);
        if (cookies != null) connection.setRequestProperty("Cookie", cookies);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK)
                throw new IOException("Home icons HTTP " + connection.getResponseCode());
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    body.append(line);
                    if (body.length() > 65536) throw new IOException("Home icon list is too large");
                }
            }
            JSONObject response = new JSONObject(body.toString());
            JSONObject voice = new JSONObject();
            voice.put("wake", response.optJSONObject("wake"));
            voice.put("listen", response.optJSONObject("listen"));
            Voice settings = parse(voice);
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("voice_" + language, voice.toString())
                    .remove("icons_" + language)
                    .apply();
            return settings;
        } finally {
            connection.disconnect();
        }
    }

    private static Voice parse(JSONObject response) {
        Wake wake = Wake.off();
        JSONObject wakeEntry = response.optJSONObject("wake");
        if (wakeEntry != null && wakeEntry.optBoolean("on", false)) {
            JSONObject files = wakeEntry.optJSONObject("files");
            String phrase = wakeEntry.optString("phrase", "").trim();
            String version = wakeEntry.optString("version", "");
            if (files != null && !phrase.isEmpty() && version.matches("[a-zA-Z0-9_.-]{1,40}")) {
                String[] names = {"mel", "embed", "word"};
                String[] urls = new String[3];
                String[] hashes = new String[3];
                boolean valid = true;
                for (int i = 0; i < names.length; i++) {
                    JSONObject file = files.optJSONObject(names[i]);
                    urls[i] = file == null ? "" : file.optString("url", "");
                    hashes[i] = file == null ? "" : file.optString("sha256", "");
                    valid &= isAtapUrl(urls[i]) && hashes[i].matches("[a-fA-F0-9]{64}");
                }
                if (valid) wake = new Wake(true, phrase,
                        (float) Math.max(0.01, Math.min(0.99, wakeEntry.optDouble("threshold", 0.5))),
                        version, urls, hashes);
            }
        }
        ShoppingVoiceInput.Settings listen = new ShoppingVoiceInput.Settings(
                "https://ai.atapai.com/embed/hear", 5, 12, 60);
        JSONObject listenEntry = response.optJSONObject("listen");
        if (listenEntry != null) {
            String hear = listenEntry.optString("url", "");
            listen = new ShoppingVoiceInput.Settings(isAtapUrl(hear) ? hear : listen.hearUrl,
                    listenEntry.optInt("pause_seconds", 5),
                    listenEntry.optInt("nothing_seconds", 12),
                    listenEntry.optInt("longest_seconds", 60),
                    listenEntry.optJSONObject("words"));
        }
        return new Voice(wake, listen);
    }

    private static boolean isAtapUrl(String address) {
        Uri uri = Uri.parse(address);
        return "https".equalsIgnoreCase(uri.getScheme())
                && "ai.atapai.com".equalsIgnoreCase(uri.getHost())
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && uri.getUserInfo() == null;
    }

    private static Voice defaults() {
        return new Voice(Wake.off(),
                new ShoppingVoiceInput.Settings("https://ai.atapai.com/embed/hear", 5, 12, 60));
    }
}
