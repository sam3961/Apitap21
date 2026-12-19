package com.apitap.app.views;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Server-owned home categories with an offline cache and a first-launch fallback. */
final class ShoppingHomeIcons {
    private static final String ENDPOINT = "https://ai.atapai.com/embed/home_icons";
    private static final String PREFS = "shopping_home_icons";

    static final class Icon {
        final String id;
        final String label;
        final int color;
        final String imageUrl;
        final String iconUrl;
        final String openUrl;

        Icon(String id, String label, int color, String imageUrl, String iconUrl, String openUrl) {
            this.id = id;
            this.label = label;
            this.color = color;
            this.imageUrl = imageUrl;
            this.iconUrl = iconUrl;
            this.openUrl = openUrl;
        }
    }

    static final class Set {
        final int rows;
        final int perRow;
        final List<Icon> icons;
        final Search search;
        final Wake wake;
        final ShoppingVoiceInput.Settings listen;

        Set(int rows, int perRow, List<Icon> icons, Search search, Wake wake,
            ShoppingVoiceInput.Settings listen) {
            this.rows = rows;
            this.perRow = perRow;
            this.icons = Collections.unmodifiableList(icons);
            this.search = search;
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

    static final class Search {
        final String title;
        final String hint;
        final String openUrl;
        final String micUrl;
        final String cameraUrl;

        Search(String title, String hint, String openUrl, String micUrl, String cameraUrl) {
            this.title = title;
            this.hint = hint;
            this.openUrl = openUrl;
            this.micUrl = micUrl;
            this.cameraUrl = cameraUrl;
        }
    }

    static Search defaultSearch() {
        return new Search("Find a Product", "What do you want to buy?",
                "https://ai.atapai.com/embed?screen=shopping&q=",
                "https://ai.atapai.com/embed?screen=shopping&start=mic",
                "https://ai.atapai.com/embed?screen=shopping&start=photo");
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

    static Set cachedOrDefault(Context context, String language) {
        String cached = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("icons_" + language, null);
        if (cached != null) {
            try { return parse(new JSONObject(cached)); }
            catch (JSONException | IllegalArgumentException ignored) { /* use first-launch icons */ }
        }
        return defaults();
    }

    static Set fetch(Context context, String language) throws IOException, JSONException {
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
            Set icons = parse(new JSONObject(body.toString()));
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("icons_" + language, body.toString()).apply();
            return icons;
        } finally {
            connection.disconnect();
        }
    }

    private static Set parse(JSONObject response) throws JSONException {
        int rows = response.getInt("rows");
        int perRow = response.getInt("per_row");
        JSONArray entries = response.getJSONArray("icons");
        if (rows < 1 || rows > 6 || perRow != 4 || entries.length() < 1
                || entries.length() > rows * perRow)
            throw new JSONException("Invalid home icon grid");
        List<Icon> icons = new ArrayList<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            String id = entry.getString("id");
            String label = entry.getString("label");
            String open = entry.getString("open");
            String imageUrl = entry.optString("image", "");
            String iconUrl = entry.optString("icon", "");
            if (!id.matches("[a-z0-9_]+") || label.trim().isEmpty() || !isAtapUrl(open)
                    || (!imageUrl.isEmpty() && !isAtapUrl(imageUrl))
                    || (!iconUrl.isEmpty() && !isAtapUrl(iconUrl)))
                throw new JSONException("Invalid home icon entry");
            int color;
            try { color = Color.parseColor(entry.getString("color")); }
            catch (IllegalArgumentException error) { throw new JSONException("Invalid icon color"); }
            icons.add(new Icon(id, label, color, imageUrl, iconUrl, open));
        }
        Search search = defaultSearch();
        JSONObject searchEntry = response.optJSONObject("search");
        if (searchEntry != null) {
            String title = searchEntry.optString("title", "").trim();
            String hint = searchEntry.optString("hint", "").trim();
            String open = searchEntry.optString("open", "");
            String mic = searchEntry.optString("mic", "");
            String camera = searchEntry.optString("camera", "");
            search = new Search(title.isEmpty() ? search.title : title,
                    hint.isEmpty() ? search.hint : hint,
                    isAtapUrl(open) ? open : search.openUrl,
                    isAtapUrl(mic) ? mic : search.micUrl,
                    isAtapUrl(camera) ? camera : search.cameraUrl);
        }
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
        return new Set(rows, perRow, icons, search, wake, listen);
    }

    private static boolean isAtapUrl(String address) {
        Uri uri = Uri.parse(address);
        return "https".equalsIgnoreCase(uri.getScheme())
                && "ai.atapai.com".equalsIgnoreCase(uri.getHost())
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && uri.getUserInfo() == null;
    }

    static Set defaults() {
        String[] names = {"Restaurants", "Groceries", "Pharmacy", "Housewares",
                "Services", "Clothing", "Beauty", "Pets",
                "Electronics", "Baby", "Kitchen", "More"};
        int[] colors = {0xFFEF6C00, 0xFF2E7D32, 0xFFC62828, 0xFF6D4C41,
                0xFFA65F00, 0xFFAD1457, 0xFF8E24AA, 0xFF00838F,
                0xFF1565C0, 0xFF0277BD, 0xFFD84315, 0xFF546E7A};
        List<Icon> icons = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            String id = names[i].toLowerCase(Locale.ROOT);
            Uri.Builder open = Uri.parse("https://ai.atapai.com/embed").buildUpon()
                    .appendQueryParameter("screen", "shopping");
            if (!"More".equals(names[i])) open.appendQueryParameter("cat", names[i]);
            icons.add(new Icon(id, names[i], colors[i], "",
                    "https://ai.atapai.com/static/shop/icons/" + id + ".svg",
                    open.build().toString()));
        }
        return new Set(3, 4, icons, defaultSearch(), Wake.off(),
                new ShoppingVoiceInput.Settings("https://ai.atapai.com/embed/hear", 5, 12, 60));
    }
}
