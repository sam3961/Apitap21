package com.apitap.app.views;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

/** The shared listening, searching and retry sheet for both voice entry points. */
final class ShoppingListeningDialog extends Dialog {
    interface Actions {
        void onDismissed();
        void onSearch();
        void onRetry();
    }

    private static final int GREEN = 0xFF4B7508;
    private static final int DARK = 0xFF1D2327;
    private static final int GRAY = 0xFF6B7A70;
    private final Activity activity;
    private final ShoppingVoiceInput.Settings config;
    private final Actions actions;
    private final TextView title;
    private final TextView words;
    private final View dot;
    private final View outerRing;
    private final View innerRing;
    private final FrameLayout microphone;
    private final ProgressBar spinner;
    private final Button secondary;
    private final Button primary;
    private float downX;
    private float downY;
    private boolean searching;
    private boolean error;
    private boolean dismissed;

    ShoppingListeningDialog(Activity activity, ShoppingVoiceInput.Settings config, Actions actions) {
        super(activity);
        this.activity = activity;
        this.config = config;
        this.actions = actions;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);

        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(22), dp(14), dp(22), dp(24));
        GradientDrawable background = shape(Color.WHITE, 28, false);
        float corner = dp(28);
        background.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
        panel.setBackground(background);

        View handle = new View(activity);
        handle.setBackground(shape(0xFFD2D8CF, 3, false));
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(40), dp(5));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        panel.addView(handle, handleParams);

        LinearLayout heading = new LinearLayout(activity);
        heading.setGravity(Gravity.CENTER);
        dot = new View(activity);
        dot.setBackground(shape(0xFFE8A23B, 6, false));
        dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(10), dp(10));
        dotParams.setMarginEnd(dp(8));
        heading.addView(dot, dotParams);
        title = text(18, GREEN);
        title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        heading.addView(title);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, dp(48));
        headingParams.topMargin = dp(8);
        panel.addView(heading, headingParams);

        FrameLayout visual = new FrameLayout(activity);
        visual.setClipChildren(false);
        visual.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        outerRing = new View(activity);
        outerRing.setBackground(shape(0xFFE8EEDF, 100, false));
        visual.addView(outerRing, centered(116));
        innerRing = new View(activity);
        innerRing.setBackground(shape(0xFFC8D6B4, 100, false));
        visual.addView(innerRing, centered(100));
        microphone = new FrameLayout(activity);
        microphone.setBackground(shape(GREEN, 42, false));
        ImageView mic = new ImageView(activity);
        mic.setImageResource(com.apitap.app.R.drawable.ic_shopping_mic_filled_white);
        microphone.addView(mic, centered(36));
        visual.addView(microphone, centered(84));
        spinner = new ProgressBar(activity);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(GREEN));
        spinner.setVisibility(View.GONE);
        visual.addView(spinner, centered(84));
        panel.addView(visual, new LinearLayout.LayoutParams(-1, 0, 1));

        ScrollView wordScroll = new ScrollView(activity);
        wordScroll.setFillViewport(true);
        words = text(24, GRAY);
        words.setGravity(Gravity.CENTER);
        words.setPadding(0, dp(8), 0, dp(12));
        wordScroll.addView(words, new ScrollView.LayoutParams(-1, -1));
        panel.addView(wordScroll, new LinearLayout.LayoutParams(-1, 0, 0.8f));

        LinearLayout buttons = new LinearLayout(activity);
        secondary = button(false);
        primary = button(true);
        buttons.addView(secondary, new LinearLayout.LayoutParams(0, dp(52), 1));
        LinearLayout.LayoutParams primaryParams = new LinearLayout.LayoutParams(0, dp(52), 1);
        primaryParams.setMarginStart(dp(12));
        buttons.addView(primary, primaryParams);
        secondary.setOnClickListener(view -> dismiss());
        primary.setOnClickListener(view -> {
            if (error) actions.onRetry();
            else if (!searching) {
                showSearching();
                actions.onSearch();
            }
        });
        panel.addView(buttons, new LinearLayout.LayoutParams(-1, dp(52)));
        setContentView(panel);
        showListening();
    }

    void open() {
        View focus = activity.getCurrentFocus();
        if (focus != null) {
            InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(
                    Activity.INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
        show();
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.55f;
            params.gravity = Gravity.BOTTOM;
            params.width = WindowManager.LayoutParams.MATCH_PARENT;
            int available = activity.getWindow().getDecorView().getHeight();
            if (available <= 0) available = activity.getResources().getDisplayMetrics().heightPixels;
            params.height = Math.min(available, Math.max(available / 2, dp(400)));
            window.setAttributes(params);
        }
        View content = findViewById(android.R.id.content);
        if (content != null) {
            content.setTranslationY(dp(48));
            content.animate().translationY(0).setDuration(220).start();
        }
        title.post(() -> title.announceForAccessibility(title.getText()));
        Vibrator vibrator = (Vibrator) activity.getSystemService(Activity.VIBRATOR_SERVICE);
        if (vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                vibrator.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE));
            else vibrator.vibrate(40);
        }
    }

    void showListening() {
        searching = false;
        error = false;
        title.setText(config.word("Listening"));
        dot.setVisibility(View.VISIBLE);
        microphone.setVisibility(View.VISIBLE);
        spinner.setVisibility(View.GONE);
        outerRing.setVisibility(View.VISIBLE);
        innerRing.setVisibility(View.VISIBLE);
        setLevel(0);
        words.setText(config.word("What would you like to buy?"));
        words.setTextColor(GRAY);
        secondary.setText(config.word("Cancel"));
        primary.setText(config.word("Search Now"));
        primary.setVisibility(View.GONE);
    }

    void setWords(String value) {
        if (error) return;
        words.setText(value.isEmpty() ? config.word("What would you like to buy?") : value);
        words.setTextColor(value.isEmpty() ? GRAY : DARK);
        if (!searching) primary.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    void setLevel(float level) {
        if (searching || error) return;
        outerRing.animate().scaleX(1 + level * 0.35f).scaleY(1 + level * 0.35f)
                .setDuration(150).start();
        innerRing.animate().scaleX(1 + level * 0.2f).scaleY(1 + level * 0.2f)
                .setDuration(150).start();
    }

    void showSearching() {
        searching = true;
        title.setText(config.word("Searching"));
        dot.setVisibility(View.GONE);
        hideRings();
        microphone.setVisibility(View.GONE);
        spinner.setVisibility(View.VISIBLE);
        primary.setVisibility(View.GONE);
    }

    void showError(boolean failed) {
        searching = false;
        error = true;
        title.setText("Apitap");
        dot.setVisibility(View.GONE);
        hideRings();
        microphone.setVisibility(View.VISIBLE);
        spinner.setVisibility(View.GONE);
        words.setText(config.word(failed ? "That did not work. Please try again."
                : "Sorry, I did not hear anything."));
        words.setTextColor(GRAY);
        secondary.setText(config.word("Close"));
        primary.setText(config.word("Try Again"));
        primary.setVisibility(View.VISIBLE);
    }

    private void hideRings() {
        outerRing.animate().cancel();
        innerRing.animate().cancel();
        outerRing.setVisibility(View.GONE);
        innerRing.setVisibility(View.GONE);
    }

    @Override public void dismiss() {
        if (!dismissed) {
            dismissed = true;
            // Invalidate capture now, before a queued server response can open results.
            actions.onDismissed();
        }
        super.dismiss();
    }

    void dismissSilently() {
        dismissed = true;
        super.dismiss();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX();
            downY = event.getRawY();
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            float dy = event.getRawY() - downY;
            if (dy > dp(64) && dy > Math.abs(event.getRawX() - downX) * 1.5f) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                dismiss();
                return true;
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private TextView text(int size, int color) {
        TextView view = new TextView(activity);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(boolean filled) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(filled ? Color.WHITE : GREEN);
        button.setBackgroundTintList(null);
        button.setBackground(shape(filled ? GREEN : Color.WHITE, 26, !filled));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(8), 0, dp(8), 0);
        return button;
    }

    private GradientDrawable shape(int color, int radius, boolean outline) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (outline) drawable.setStroke(dp(1), GREEN);
        return drawable;
    }

    private FrameLayout.LayoutParams centered(int size) {
        return new FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
