package com.apitap.app.views;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.CookieManager;

import androidx.core.content.res.ResourcesCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.apitap.app.R;
import com.apitap.app.model.ShoppingHomeConfig;
import com.apitap.app.model.chat.AiChatStorage;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import java.util.HashMap;
import java.util.Map;

/** Temporary shopping home. Merchant navigation remains in HomeActivity for marketplace mode. */
public class ShoppingHomeActivity extends Activity {
    public static final String EXTRA_MODE_LOCKED = "shopping_mode_at_launch";
    public static final String EXTRA_FUNCTIONS = "shopping_functions_at_launch";
    private static final int GREEN = Color.rgb(75, 112, 7);
    private static final int DARK = Color.rgb(29, 35, 39);
    private static final String UNREAD_URL = "https://ai.atapai.com/embed/notifications";
    private static final int REQUEST_HOME_MIC = 1107;
    private static final int REQUEST_STARTUP_LOCATION = 1109;
    private boolean startupLocationRequestInFlight;
    private boolean startupLocationComplete;
    private final Map<String, String> labels = new HashMap<>();
    private final ExecutorService notificationExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService homeIconsExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger unreadRequest = new AtomicInteger();
    private final AtomicInteger homeIconsRequest = new AtomicInteger();
    private final AtomicInteger iconRender = new AtomicInteger();
    private TextView unreadBadge;
    private View bell;
    private LinearLayout categoryRows;
    private ScrollView homeScroll;
    private LinearLayout homeContent;
    private LinearLayout firstAfterFindRow;
    private int appliedCategoryGap;
    private int appliedAfterFindGap;
    private boolean gapAdjustmentQueued;
    private String iconLanguage;
    private String displayedCategories;
    private ShoppingHomeIcons.Search searchConfig = ShoppingHomeIcons.defaultSearch();
    private TextView searchHeading;
    private EditText searchInput;
    private Typeface robotoRegular;
    private Typeface robotoMedium;
    private Typeface robotoBold;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!getIntent().getBooleanExtra(EXTRA_MODE_LOCKED, false)
                && !ShoppingHomeConfig.isShoppingThisLaunch(this)) {
            startActivity(new Intent(this, HomeActivity.class));
            finish();
            return;
        }
        if (!getIntent().getBooleanExtra(EXTRA_MODE_LOCKED, false))
            ShoppingHomeConfig.fetchForNextLaunch(this);
        startupLocationRequestInFlight = state != null
                && state.getBoolean("startup_location_request_in_flight", false);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        labels.put("shopping", "Find a Product");
        labels.put("shopping_gifts", "Gifts");
        labels.put("shopping_dinners", "Recipes");
        labels.put("shopping_ads", "Weekly Deals");
        labels.put("shopping_lists", "My Lists");
        labels.put("shopping_stores", "My Stores");
        labels.put("shopping_favorites", "My Favorites");
        labels.put("shopping_carts", "My Carts");
        robotoRegular = ResourcesCompat.getFont(this, R.font.roboto_regular);
        robotoMedium = ResourcesCompat.getFont(this, R.font.roboto_medium);
        robotoBold = ResourcesCompat.getFont(this, R.font.roboto_bold);
        buildHome();
    }

    private void buildHome() {
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            androidx.core.graphics.Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });
        ScrollView scroll = new ScrollView(this);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout content = new LinearLayout(this);
        homeScroll = scroll;
        homeContent = content;
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(8));
        scroll.addView(content);
        android.widget.FrameLayout.LayoutParams scrollParams =
                new android.widget.FrameLayout.LayoutParams(-1, -1);
        root.addView(scroll, scrollParams);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.apitap_header_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_START);
        header.addView(logo, new LinearLayout.LayoutParams(dp(128), dp(48)));
        header.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        ImageView chat = new ImageView(this);
        chat.setImageResource(R.drawable.ic_shopping_chat);
        chat.setColorFilter(GREEN);
        chat.setPadding(dp(10), dp(10), dp(10), dp(10));
        chat.setContentDescription("Open customer service and shopping chat");
        chat.setOnClickListener(v -> openAssistant(null));
        android.widget.FrameLayout bellButton = new android.widget.FrameLayout(this);
        bellButton.setContentDescription("Notifications");
        ImageView bellImage = new ImageView(this);
        bellImage.setImageResource(R.drawable.ic_notification_bell_message);
        bellImage.setPadding(dp(9), dp(9), dp(9), dp(9));
        bellButton.addView(bellImage, new android.widget.FrameLayout.LayoutParams(-1, -1));
        unreadBadge = text("", 11, Color.WHITE, true);
        unreadBadge.setGravity(Gravity.CENTER);
        unreadBadge.setMinWidth(dp(18));
        unreadBadge.setBackground(round(Color.rgb(206, 38, 43), 100, 0));
        unreadBadge.setVisibility(View.GONE);
        android.widget.FrameLayout.LayoutParams badgeParams = new android.widget.FrameLayout.LayoutParams(
                -2, dp(18), Gravity.TOP | Gravity.END);
        bellButton.addView(unreadBadge, badgeParams);
        header.addView(bellButton, new LinearLayout.LayoutParams(dp(46), dp(48)));
        bellButton.setOnClickListener(v -> openAssistant("shopping_notifications"));
        bell = bellButton;
        header.addView(chat, new LinearLayout.LayoutParams(dp(46), dp(48)));
        ImageView account = new ImageView(this);
        account.setImageResource(R.drawable.ic_profile_icon_message);
        account.setPadding(dp(1), dp(1), dp(1), dp(1));
        account.setContentDescription("Account");
        LinearLayout.LayoutParams accountParams = new LinearLayout.LayoutParams(dp(42), dp(42));
        accountParams.leftMargin = dp(12);
        header.addView(account, accountParams);
        account.setOnClickListener(this::showProfileMenu);
        content.addView(header);
        addCategoryRows(content);

        String[] configured = getIntent().getStringExtra(EXTRA_FUNCTIONS) == null
                ? ShoppingHomeConfig.functions(this).split(",")
                : getIntent().getStringExtra(EXTRA_FUNCTIONS).split(",");
        java.util.List<String> ordered = new java.util.ArrayList<>();
        ordered.add("shopping"); // Find a Product is always directly below the category rows.
        for (String raw : configured) {
            if (!"shopping".equals(raw.trim())) ordered.add(raw);
        }
        LinearLayout row = null;
        boolean rowFeatured = false;
        for (String raw : ordered) {
            String screen = raw.trim();
            if (!labels.containsKey(screen)) continue;
            boolean primary = "shopping".equals(screen);
            boolean featured = "shopping_gifts".equals(screen) || "shopping_dinners".equals(screen);
            String title = labels.get(screen);
            String detail = "shopping_gifts".equals(screen) ? "For family and friends" :
                            "shopping_dinners".equals(screen) ? "Best price on each ingredient" : "";
            if (primary) {
                addSearchCard(content);
                row = null;
                continue;
            }
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(featured ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            card.setGravity(featured ? Gravity.TOP : Gravity.CENTER_VERTICAL);
            int horizontalPadding = featured ? 12 : 10;
            int verticalPadding = featured ? 8 : 7;
            card.setPadding(dp(horizontalPadding), dp(verticalPadding),
                    dp(horizontalPadding), dp(verticalPadding));
            int background = featured ?
                    ("shopping_gifts".equals(screen) ? Color.rgb(255, 240, 198) : Color.rgb(237, 245, 224)) : Color.WHITE;
            card.setBackground(round(background, 22, featured ? 0 : Color.rgb(220, 225, 226)));
            if (featured) {
                ImageView icon = new ImageView(this);
                icon.setImageResource("shopping_gifts".equals(screen)
                        ? R.drawable.ic_shopping_gifts : R.drawable.ic_shopping_recipes);
                icon.setScaleType(ImageView.ScaleType.FIT_START);
                card.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));
                card.addView(new View(this), new LinearLayout.LayoutParams(1, dp(10)));
            } else {
                int iconResource = "shopping_ads".equals(screen) ? R.drawable.ic_shopping_weekly_deals
                        : "shopping_lists".equals(screen) ? R.drawable.ic_shopping_my_lists
                        : "shopping_stores".equals(screen) ? R.drawable.ic_shopping_my_stores
                        : "shopping_favorites".equals(screen) ? R.drawable.ic_shopping_my_favorites
                        : R.drawable.ic_icon_cart;
                ImageView icon = new ImageView(this);
                icon.setImageResource(iconResource);
                LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(20), dp(20));
                iconParams.rightMargin = dp(8);
                card.addView(icon, iconParams);
            }
            LinearLayout textColumn = new LinearLayout(this);
            textColumn.setOrientation(LinearLayout.VERTICAL);
            TextView name = text(title, featured ? 17 : 15, DARK, true);
            textColumn.addView(name);
            if (!detail.isEmpty()) textColumn.addView(text(detail, featured ? 13 : 15,
                    DARK, false));
            card.addView(textColumn, featured ? new LinearLayout.LayoutParams(-1, -2)
                    : new LinearLayout.LayoutParams(0, -2, 1));
            if (featured) card.setMinimumHeight(dp(102));
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(0,
                    featured ? LinearLayout.LayoutParams.MATCH_PARENT : dp(44));
            cardParams.topMargin = dp(8);
            cardParams.weight = 1;
            if (row == null || row.getChildCount() == 2 || rowFeatured != featured) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                content.addView(row, new LinearLayout.LayoutParams(-1, -2));
                if (firstAfterFindRow == null) firstAfterFindRow = row;
                rowFeatured = featured;
            }
            if (row.getChildCount() == 0) cardParams.rightMargin = dp(6);
            else cardParams.leftMargin = dp(6);
            row.addView(card, cardParams);
            card.setContentDescription(title + (detail.isEmpty() ? "" : ". " + detail));
            card.setOnClickListener(v -> openAssistant(screen));
        }

        setContentView(root);
        ViewCompat.requestApplyInsets(root);
        content.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> scheduleGapAdjustment());
        scroll.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> scheduleGapAdjustment());
        scheduleGapAdjustment();
    }

    private void addCategoryRows(LinearLayout content) {
        categoryRows = new LinearLayout(this);
        categoryRows.setOrientation(LinearLayout.VERTICAL);
        content.addView(categoryRows, new LinearLayout.LayoutParams(-1, -2));
        iconLanguage = ShoppingHomeIcons.language(this);
        showCategoryRows(ShoppingHomeIcons.cachedOrDefault(this, iconLanguage));
    }

    private void showCategoryRows(ShoppingHomeIcons.Set set) {
        if (categoryRows == null) return;
        searchConfig = set.search;
        ShoppingVoiceInput.configure(set.listen);
        WakeWordManager.get(this).update(set.wake, set.search);
        if (searchHeading != null) searchHeading.setText(searchConfig.title);
        if (searchInput != null) searchInput.setHint(searchConfig.hint);
        StringBuilder signature = new StringBuilder().append(set.rows).append(':').append(set.perRow);
        for (ShoppingHomeIcons.Icon icon : set.icons)
            signature.append('|').append(icon.id).append(':').append(icon.label)
                    .append(':').append(icon.color).append(':').append(icon.imageUrl)
                    .append(':').append(icon.iconUrl)
                    .append(':').append(icon.openUrl);
        String currentCategories = signature.toString();
        if (currentCategories.equals(displayedCategories)) return;
        displayedCategories = currentCategories;
        int generation = iconRender.incrementAndGet();
        appliedCategoryGap = 0;
        categoryRows.removeAllViews();
        for (int rowIndex = 0; rowIndex < set.rows; rowIndex++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.topMargin = dp(rowIndex == 0 ? 6 : 4);
            categoryRows.addView(row, rowParams);
            for (int column = 0; column < set.perRow; column++) {
                int index = rowIndex * set.perRow + column;
                if (index >= set.icons.size()) {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, -2, 1));
                    continue;
                }
                ShoppingHomeIcons.Icon category = set.icons.get(index);
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setContentDescription(category.label);
                ImageView icon = new ImageView(this);
                icon.setImageDrawable(ShoppingCategoryDrawable.placeholder(category.color));
                cell.addView(icon, new LinearLayout.LayoutParams(dp(58), dp(58)));
                showCategoryPicture(category, icon, generation);
                TextView label = text(category.label, 13, Color.rgb(29, 35, 39), false);
                label.setTypeface(robotoMedium);
                label.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-1, -2);
                labelParams.topMargin = dp(6);
                cell.addView(label, labelParams);
                cell.setOnClickListener(v -> openAssistantUrl(category.openUrl));
                row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
            }
        }
        scheduleGapAdjustment();
    }

    private void scheduleGapAdjustment() {
        if (homeScroll == null || gapAdjustmentQueued) return;
        gapAdjustmentQueued = true;
        homeScroll.post(() -> {
            gapAdjustmentQueued = false;
            adjustGapsToAvailableHeight();
        });
    }

    private void adjustGapsToAvailableHeight() {
        if (homeContent == null || homeContent.getHeight() == 0 || homeScroll.getHeight() == 0)
            return;
        int rows = categoryRows.getChildCount();
        if (rows == 0) return;
        int wanted = dp(22) + dp(8) * (rows - 1)
                + (firstAfterFindRow == null ? 0 : dp(6));
        // Spend only the height left after the compact layout, so added gaps cannot cause scrolling.
        int compactHeight = homeContent.getHeight() - appliedCategoryGap - appliedAfterFindGap;
        int budget = Math.min(wanted, Math.max(0, homeScroll.getHeight() - compactHeight));
        int topExtra = budget * dp(22) / wanted;
        int rowExtra = budget * dp(8) / wanted;
        int afterFindExtra = firstAfterFindRow == null ? 0
                : budget - topExtra - rowExtra * (rows - 1);
        int categoryExtra = topExtra + rowExtra * (rows - 1);
        if (categoryExtra == appliedCategoryGap && afterFindExtra == appliedAfterFindGap)
            return;
        appliedCategoryGap = categoryExtra;
        appliedAfterFindGap = afterFindExtra;
        for (int i = 0; i < rows; i++) {
            View row = categoryRows.getChildAt(i);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) row.getLayoutParams();
            params.topMargin = dp(i == 0 ? 6 : 4) + (i == 0 ? topExtra : rowExtra);
            row.setLayoutParams(params);
        }
        if (firstAfterFindRow != null) {
            for (int i = 0; i < firstAfterFindRow.getChildCount(); i++) {
                View card = firstAfterFindRow.getChildAt(i);
                LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) card.getLayoutParams();
                params.topMargin = dp(8) + afterFindExtra;
                card.setLayoutParams(params);
            }
        }
    }

    private void addSearchCard(LinearLayout content) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setBackground(round(GREEN, 22, 0));
        card.setOnClickListener(v -> openAssistant("shopping"));
        searchHeading = text(searchConfig.title, 20, Color.WHITE, true);
        card.addView(searchHeading);

        LinearLayout searchBar = new LinearLayout(this);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(dp(10), 0, dp(3), 0);
        searchBar.setBackground(round(Color.WHITE, 28, 0));
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, dp(52));
        barParams.topMargin = dp(10);
        card.addView(searchBar, barParams);

        searchInput = new EditText(this);
        searchInput.setSingleLine(true);
        searchInput.setTextSize(14);
        searchInput.setTextColor(DARK);
        searchInput.setHintTextColor(Color.GRAY);
        searchInput.setHint(searchConfig.hint);
        searchInput.setBackgroundColor(Color.TRANSPARENT);
        searchInput.setPadding(0, 0, 0, 0);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH
                    && (event == null || event.getKeyCode() != KeyEvent.KEYCODE_ENTER
                    || event.getAction() != KeyEvent.ACTION_UP)) return false;
            openHomeSearch();
            return true;
        });
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(0, -1, 1));
        searchBar.setOnClickListener(v -> {
            searchInput.requestFocus();
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
        });

        ImageView submit = searchAction(R.drawable.ic_shopping_search_dark, "Search products");
        submit.setContentDescription("Search products");
        searchBar.addView(submit, new LinearLayout.LayoutParams(dp(40), dp(48)));
        submit.setOnClickListener(v -> openHomeSearch());
        ImageView camera = searchAction(R.drawable.ic_shopping_camera_search, "Search by photo");
        searchBar.addView(camera, new LinearLayout.LayoutParams(dp(40), dp(48)));
        camera.setOnClickListener(v -> openAssistantUrl(searchConfig.cameraUrl));
        ImageView mic = searchAction(R.drawable.ic_shopping_mic_filled_white, "Search by voice");
        mic.setBackground(round(GREEN, 100, 0));
        mic.setPadding(dp(10), dp(10), dp(10), dp(10));
        searchBar.addView(mic, new LinearLayout.LayoutParams(dp(52), dp(48)));
        mic.setOnClickListener(v -> toggleHomeMicrophone());

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.topMargin = dp(8);
        content.addView(card, cardParams);
    }

    private ImageView searchAction(int drawable, String description) {
        ImageView button = new ImageView(this);
        button.setImageResource(drawable);
        button.setPadding(dp(6), dp(6), dp(6), dp(6));
        button.setContentDescription(description);
        return button;
    }

    private void openHomeSearch() {
        String query = searchInput.getText().toString().trim();
        openAssistantUrl(query.isEmpty()
                ? "https://ai.atapai.com/embed?screen=shopping"
                : searchConfig.openUrl + Uri.encode(query));
    }

    private void toggleHomeMicrophone() {
        if (!startupLocationComplete) {
            requestStartupLocationPermission();
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_HOME_MIC);
            return;
        }
        WakeWordManager.get(this).showListening(this);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                                     int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STARTUP_LOCATION) {
            startupLocationRequestInFlight = false;
            finishStartupLocationPermission();
            return;
        }
        if (requestCode == WakeWordManager.PERMISSION_REQUEST) {
            WakeWordManager.get(this).permissionResult(grantResults);
            return;
        }
        if (requestCode != REQUEST_HOME_MIC) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED)
            toggleHomeMicrophone();
        else {
            if (WakeWordManager.get(this).available())
                WakeWordManager.get(this).setEnabled(false);
            Toast.makeText(this, "Please allow the microphone to search by voice.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showCategoryPicture(ShoppingHomeIcons.Icon category, ImageView target, int generation) {
        String key = "icon_" + category.id;
        String imageKey = "image_" + category.imageUrl;
        String cachedImage = getSharedPreferences("shopping_home_icons", MODE_PRIVATE)
                .getString(imageKey, null);
        if (!category.imageUrl.isEmpty() && cachedImage != null) {
            try {
                byte[] data = android.util.Base64.decode(cachedImage, android.util.Base64.DEFAULT);
                android.graphics.Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (bitmap != null) {
                    target.setImageBitmap(bitmap);
                    return;
                }
            } catch (IllegalArgumentException ignored) { }
        }
        try (InputStream localPng = getAssets().open("shop_icons_png/" + category.id + ".png")) {
            byte[] bytes = readAll(localPng, 1_000_000);
            android.graphics.Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bitmap != null) target.setImageBitmap(bitmap);
        } catch (Exception ignored) { }
        if (category.imageUrl.isEmpty()) {
            try (InputStream local = getAssets().open("shop_icons/" + category.id + ".svg")) {
                target.setImageDrawable(ShoppingCategoryDrawable.fromSvg(local, category.color));
            } catch (Exception ignored) {
                // A future category can arrive from the server before the next app release.
            }
            String cached = getSharedPreferences("shopping_home_icons", MODE_PRIVATE).getString(key, null);
            if (cached != null) {
                try (InputStream saved = new java.io.ByteArrayInputStream(cached.getBytes(StandardCharsets.UTF_8))) {
                    target.setImageDrawable(ShoppingCategoryDrawable.fromSvg(saved, category.color));
                    return;
                } catch (Exception ignored) { /* download a fresh icon */ }
            }
        }
        if (!category.imageUrl.isEmpty()) {
            homeIconsExecutor.execute(() -> {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(category.imageUrl).openConnection();
                    connection.setConnectTimeout(5000);
                    connection.setReadTimeout(5000);
                    if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return;
                    try (InputStream stream = connection.getInputStream();
                         ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                        byte[] chunk = new byte[4096];
                        int count;
                        while ((count = stream.read(chunk)) != -1) {
                            buffer.write(chunk, 0, count);
                            if (buffer.size() > 1_000_000) throw new IOException("Image is too large");
                        }
                        byte[] bytes = buffer.toByteArray();
                        android.graphics.Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (bitmap == null) return;
                        getSharedPreferences("shopping_home_icons", MODE_PRIVATE).edit()
                                .putString(imageKey, android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                                .apply();
                        runOnUiThread(() -> {
                            if (generation == iconRender.get() && !isFinishing() && !isDestroyed())
                                target.setImageBitmap(bitmap);
                        });
                    }
                } catch (Exception ignored) { }
                finally { if (connection != null) connection.disconnect(); }
            });
            return;
        }
        if (category.iconUrl.isEmpty()) return;
        homeIconsExecutor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(category.iconUrl).openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                connection.setInstanceFollowRedirects(false);
                if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return;
                byte[] bytes;
                try (InputStream stream = connection.getInputStream();
                     ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                    byte[] chunk = new byte[4096];
                    int count;
                    while ((count = stream.read(chunk)) != -1) {
                        buffer.write(chunk, 0, count);
                        if (buffer.size() > 65536) throw new IOException("SVG is too large");
                    }
                    bytes = buffer.toByteArray();
                }
                ShoppingCategoryDrawable drawable = ShoppingCategoryDrawable.fromSvg(
                        new java.io.ByteArrayInputStream(bytes), category.color);
                getSharedPreferences("shopping_home_icons", MODE_PRIVATE).edit()
                        .putString(key, new String(bytes, StandardCharsets.UTF_8)).apply();
                runOnUiThread(() -> {
                    if (generation == iconRender.get() && !isFinishing() && !isDestroyed())
                        target.setImageDrawable(drawable);
                });
            } catch (Exception ignored) {
                // Keep the category's colored square if its picture is unavailable.
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    private static byte[] readAll(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int count;
        while ((count = input.read(chunk)) != -1) {
            output.write(chunk, 0, count);
            if (output.size() > maxBytes) throw new IOException("Image is too large");
        }
        return output.toByteArray();
    }

    boolean startupLocationComplete() { return startupLocationComplete; }

    private void requestStartupLocationPermission() {
        if (startupLocationComplete || startupLocationRequestInFlight || isFinishing()) return;
        android.content.SharedPreferences preferences = getSharedPreferences("shopping_location", MODE_PRIVATE);
        boolean asked = preferences.getBoolean("startup_permission_asked", false);
        if (asked || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            preferences.edit().putBoolean("startup_permission_asked", true).apply();
            finishStartupLocationPermission();
            return;
        }
        // This startup flag is separate from the WebView's precision/retry flag.
        // Denying here must not suppress the .092 request when a search page needs location.
        preferences.edit().putBoolean("startup_permission_asked", true).apply();
        startupLocationRequestInFlight = true;
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_STARTUP_LOCATION);
    }

    private void finishStartupLocationPermission() {
        startupLocationComplete = true;
        // Allow or deny both advance to the existing, system-only microphone request.
        WakeWordManager.get(this).onStartupLocationComplete();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("startup_location_request_in_flight", startupLocationRequestInFlight);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onResume() {
        super.onResume();
        requestStartupLocationPermission();
        if (unreadBadge != null) AiChatStorage.whenReady(() -> {
            refreshUnread();
            refreshHomeIcons();
        });
    }

    private void refreshHomeIcons() {
        if (isFinishing() || isDestroyed()) return;
        String language = ShoppingHomeIcons.language(this);
        if (!language.equals(iconLanguage)) {
            iconLanguage = language;
            showCategoryRows(ShoppingHomeIcons.cachedOrDefault(this, language));
        }
        int request = homeIconsRequest.incrementAndGet();
        homeIconsExecutor.execute(() -> {
            try {
                ShoppingHomeIcons.Set icons = ShoppingHomeIcons.fetch(this, language);
                runOnUiThread(() -> {
                    if (request == homeIconsRequest.get() && !isFinishing() && !isDestroyed()
                            && language.equals(iconLanguage)) showCategoryRows(icons);
                });
            } catch (Exception ignored) {
                // The saved answer or built-in three rows remain visible while offline.
            }
        });
    }

    private void refreshUnread() {
        if (isFinishing() || isDestroyed()) return;
        int request = unreadRequest.incrementAndGet();
        unreadBadge.setVisibility(View.GONE);
        bell.setContentDescription("Notifications");
        notificationExecutor.execute(() -> {
            int unread = 0;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(UNREAD_URL).openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                connection.setInstanceFollowRedirects(false);
                String cookies = CookieManager.getInstance().getCookie(UNREAD_URL);
                connection.setRequestProperty("Cookie", cookies == null ? "" : cookies);
                if (connection.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(connection.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                        unread = Math.max(0, new JSONObject(reader.readLine()).optInt("unread", 0));
                    }
                }
            } catch (Exception ignored) {
                // No badge or error when offline or the service does not respond.
            } finally {
                if (connection != null) connection.disconnect();
            }
            int count = unread;
            runOnUiThread(() -> {
                if (request != unreadRequest.get() || isFinishing() || isDestroyed()) return;
                unreadBadge.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
                if (count > 0) {
                    unreadBadge.setText(count > 99 ? "99+" : String.valueOf(count));
                    bell.setContentDescription(count + " unread notifications");
                }
            });
        });
    }

    @Override protected void onDestroy() {
        unreadRequest.incrementAndGet();
        homeIconsRequest.incrementAndGet();
        iconRender.incrementAndGet();
        notificationExecutor.shutdownNow();
        homeIconsExecutor.shutdownNow();
        super.onDestroy();
    }

    private void showProfileMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("My Account");
        menu.getMenu().add("Settings");
        menu.setOnMenuItemClickListener(item -> {
            if ("Settings".contentEquals(item.getTitle())) anchor.post(() -> showSettingsMenu(anchor));
            else openAssistant("shopping_account");
            return true;
        });
        menu.show();
    }

    private void showSettingsMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Account");
        menu.getMenu().add("Report an AI Answer");
        WakeWordManager wake = WakeWordManager.get(this);
        boolean spanish = getResources().getConfiguration().getLocales().get(0)
                .getLanguage().equals("es");
        if (wake.available()) {
            menu.getMenu().add(0, 7001, 2, (spanish ? "Escuchar \"" : "Listen for \"")
                    + wake.phrase() + "\"").setCheckable(true).setChecked(wake.enabled());
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                    && getSharedPreferences("shopping_wake", 0).getBoolean("permission_asked", false))
                menu.getMenu().add(spanish
                        ? "Permite el micrófono en los ajustes del teléfono para usar esto."
                        : "Allow the microphone in your phone's settings to use this.")
                        .setEnabled(false);
        }
        menu.setOnMenuItemClickListener(item -> {
            String title = item.getTitle().toString();
            if (item.getItemId() == 7001) {
                if (!wake.enabled() && ContextCompat.checkSelfPermission(this,
                        Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, spanish
                            ? "Permite el micrófono en los ajustes del teléfono para usar esto."
                            : "Allow the microphone in your phone's settings to use this.",
                            Toast.LENGTH_LONG).show();
                } else wake.setEnabled(!wake.enabled());
            } else if (title.equals("Report an AI Answer")) openAssistant("help");
            else openAssistant("shopping_account");
            return true;
        });
        menu.show();
    }

    private void openAssistant(String screen) {
        openAssistant(screen, null);
    }

    private void openAssistantUrl(String openUrl) {
        openAssistant("shopping", openUrl);
    }

    private void openAssistant(String screen, String openUrl) {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        android.net.Network active = cm.getActiveNetwork();
        android.net.NetworkCapabilities capabilities = active == null ? null : cm.getNetworkCapabilities(active);
        if (capabilities == null || !capabilities.hasCapability(
                android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            Toast.makeText(this, "No connection. Connect to the internet and try again.", Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(this, AiWebViewActivity.class);
        if (screen != null) intent.putExtra(AiWebViewActivity.EXTRA_SCREEN, screen);
        if (openUrl != null) intent.putExtra(AiWebViewActivity.EXTRA_OPEN_URL, openUrl);
        startActivity(intent);
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(bold ? robotoBold : robotoRegular);
        return view;
    }

    private GradientDrawable round(int color, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
