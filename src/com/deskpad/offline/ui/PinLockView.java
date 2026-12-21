package com.deskpad.offline.ui;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.deskpad.offline.core.PinSecurity;

/**
 * Full-screen discreet 4-digit PIN overlay ("DeskPad Locked" — zero sensitive wording!).
 * Features:
 *  - Centered 3x4 keypad wrapped in ScrollView so short screens / landscape never clip
 *  - Persistent brute-force cooldown (5 wrong tries -> 30s, 10+ -> 60s)
 *  - UNLOCK, VERIFY_CURRENT, SET_NEW -> CONFIRM_NEW flows
 */
public final class PinLockView extends FrameLayout {
    public enum Mode { UNLOCK, VERIFY_CURRENT, SET_NEW, CONFIRM_NEW }

    public interface Callbacks {
        boolean verifyCandidatePin(String pin);
        boolean canUseBiometricUnlock();
        void onBiometricUnlockRequested();
        long getLockoutRemainingMs();
        void recordFailedUnlockAttempt();
        void clearFailedUnlockAttempts();
        void onUnlocked();
        void onVerifiedForChange(String currentPin);
        void onNewPinConfirmed(String newPin);
        void onCancelSetup();
    }

    private final LinearLayout inner;
    private final TextView titleView;
    private final TextView subView;
    private final LinearLayout dotsRow;
    private final View[] dots = new View[4];
    private final TextView errView;
    private final LinearLayout bioBtn;
    private final TextView bottomAction;

    private final Callbacks callbacks;
    private Mode mode = Mode.UNLOCK;
    private String entry = "";
    private String pendingNewPin = "";

    private final Runnable cooldownTicker = new Runnable() {
        @Override
        public void run() {
            if (!isShowing() || mode != Mode.UNLOCK) return;
            long rem = callbacks.getLockoutRemainingMs();
            if (rem > 0L) {
                long secs = (rem + 999L) / 1000L;
                errView.setText("Too many attempts. Wait " + secs + "s.");
                postDelayed(this, 500L);
            } else {
                errView.setText("");
            }
        }
    };

    public PinLockView(Context context, Callbacks callbacks) {
        super(context);
        this.callbacks = callbacks;

        setBackgroundColor(Theme.PRIMARY);
        setElevation(Theme.dp(context, 24));
        setTranslationZ(Theme.dp(context, 24));
        setClickable(true);
        setFocusable(true);

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);

        inner = new LinearLayout(context);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);
        inner.setPadding(Theme.dp(context, 20), Theme.dp(context, 28),
                Theme.dp(context, 20), Theme.dp(context, 24));

        int screenHdp = Math.round(context.getResources().getDisplayMetrics().heightPixels
                / context.getResources().getDisplayMetrics().density);
        boolean shortScreen = screenHdp < 660;

        FrameLayout iconBox = new FrameLayout(context);
        iconBox.setBackground(Theme.roundRect(context, Color.parseColor("#2A5CA886"), Color.TRANSPARENT, 0, 16));
        ImageView lockIcon = new ImageView(context);
        lockIcon.setImageDrawable(Icons.create(context, Icons.Kind.LOCK, Color.parseColor("#9BD1B6"), 25, 2.2f));
        iconBox.addView(lockIcon, new LayoutParams(Theme.dp(context, 25), Theme.dp(context, 25), Gravity.CENTER));
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                Theme.dp(context, shortScreen ? 48 : 54), Theme.dp(context, shortScreen ? 48 : 54));
        boxLp.bottomMargin = Theme.dp(context, shortScreen ? 10 : 14);
        inner.addView(iconBox, boxLp);

        titleView = Theme.makeText(context, "DeskPad Locked", shortScreen ? 19f : 21f, Color.WHITE, true);
        titleView.setGravity(Gravity.CENTER);
        inner.addView(titleView);

        subView = Theme.makeText(context, "Enter your 4-digit PIN to continue", 13f, Color.parseColor("#C2D2C9"), false);
        subView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Theme.dp(context, 5);
        inner.addView(subView, subLp);

        dotsRow = new LinearLayout(context);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dotsLp.topMargin = Theme.dp(context, shortScreen ? 16 : 24);
        dotsLp.bottomMargin = Theme.dp(context, shortScreen ? 10 : 14);
        for (int i = 0; i < 4; i++) {
            View d = new View(context);
            dots[i] = d;
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    Theme.dp(context, 15), Theme.dp(context, 15));
            dlp.leftMargin = Theme.dp(context, 8);
            dlp.rightMargin = Theme.dp(context, 8);
            dotsRow.addView(d, dlp);
        }
        inner.addView(dotsRow, dotsLp);

        errView = Theme.makeText(context, "", 12.8f, Color.parseColor("#F87171"), false);
        errView.setGravity(Gravity.CENTER);
        errView.setMinHeight(Theme.dp(context, 22));
        LinearLayout.LayoutParams errLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        errLp.bottomMargin = Theme.dp(context, shortScreen ? 8 : 12);
        inner.addView(errView, errLp);

        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int availW = screenW - Theme.dp(context, 48);
        int gap = Theme.dp(context, 7);
        int maxKeyW = Theme.dp(context, 84);
        int keyW = Math.min(maxKeyW, Math.max(Theme.dp(context, 66), (availW - gap * 6) / 3));
        int keyH = Theme.dp(context, shortScreen ? 52 : 60);

        GridLayout pad = new GridLayout(context);
        pad.setColumnCount(3);
        pad.setRowCount(4);
        pad.setUseDefaultMargins(false);
        String[] labels = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "Clear", "0", "⌫"};

        for (int i = 0; i < labels.length; i++) {
            final String lbl = labels[i];
            boolean isDigit = lbl.length() == 1 && Character.isDigit(lbl.charAt(0));
            TextView key = Theme.makeText(
                    context,
                    lbl,
                    isDigit ? (shortScreen ? 21f : 24f) : (lbl.equals("Clear") ? 13f : 20f),
                    lbl.equals("Clear") ? Color.parseColor("#C2D2C9") : Color.WHITE,
                    true
            );
            Theme.applyTabular(key);
            key.setGravity(Gravity.CENTER);
            key.setBackground(Theme.ripple(
                    context,
                    Color.parseColor("#16FFFFFF"),
                    Color.parseColor("#28FFFFFF"),
                    1f,
                    16f,
                    Color.parseColor("#38FFFFFF")
            ));
            key.setClickable(true);
            key.setFocusable(true);
            key.setOnClickListener(v -> onKey(lbl));

            GridLayout.LayoutParams klp = new GridLayout.LayoutParams(
                    GridLayout.spec(i / 3),
                    GridLayout.spec(i % 3)
            );
            klp.width = keyW;
            klp.height = keyH;
            klp.setMargins(gap, gap, gap, gap);
            pad.addView(key, klp);
        }
        LinearLayout.LayoutParams padLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        padLp.gravity = Gravity.CENTER_HORIZONTAL;
        inner.addView(pad, padLp);

        bioBtn = new LinearLayout(context);
        bioBtn.setOrientation(LinearLayout.HORIZONTAL);
        bioBtn.setGravity(Gravity.CENTER);
        bioBtn.setMinimumHeight(Theme.dp(context, 42));
        bioBtn.setPadding(Theme.dp(context, 18), Theme.dp(context, 9),
                Theme.dp(context, 20), Theme.dp(context, 9));
        bioBtn.setBackground(Theme.ripple(
                context,
                Color.parseColor("#245CA886"),
                Color.parseColor("#559BD1B6"),
                1f,
                99f,
                Color.parseColor("#38FFFFFF")
        ));
        bioBtn.setClickable(true);
        bioBtn.setFocusable(true);
        bioBtn.setOnClickListener(v -> {
            Theme.hapticTap(context);
            callbacks.onBiometricUnlockRequested();
        });
        ImageView bioIv = new ImageView(context);
        bioIv.setImageDrawable(Icons.create(context, Icons.Kind.FINGERPRINT, Color.parseColor("#BBE6CF"), 18, 2.0f));
        LinearLayout.LayoutParams biLp = new LinearLayout.LayoutParams(
                Theme.dp(context, 18), Theme.dp(context, 18));
        biLp.rightMargin = Theme.dp(context, 8);
        bioBtn.addView(bioIv, biLp);
        bioBtn.addView(Theme.makeText(context, "Use Fingerprint / Face", 12.8f, Color.WHITE, true));
        bioBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams bioLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bioLp.topMargin = Theme.dp(context, shortScreen ? 12 : 18);
        inner.addView(bioBtn, bioLp);

        bottomAction = Theme.makeText(context, "Cancel", 12.5f, Color.parseColor("#C2D2C9"), false);
        bottomAction.setPadding(Theme.dp(context, 14), Theme.dp(context, 10),
                Theme.dp(context, 14), Theme.dp(context, 10));
        bottomAction.setPaintFlags(bottomAction.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        bottomAction.setClickable(true);
        bottomAction.setOnClickListener(v -> {
            if (mode != Mode.UNLOCK) callbacks.onCancelSetup();
        });
        bottomAction.setVisibility(View.GONE);
        LinearLayout.LayoutParams baLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        baLp.topMargin = Theme.dp(context, shortScreen ? 12 : 18);
        inner.addView(bottomAction, baLp);

        scroll.addView(inner, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(scroll, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        updateDots();
    }

    public void applyInsets(int left, int top, int right, int bottom) {
        inner.setPadding(
                left + Theme.dp(getContext(), 20),
                top + Theme.dp(getContext(), 24),
                right + Theme.dp(getContext(), 20),
                bottom + Theme.dp(getContext(), 20)
        );
    }

    public void showMode(Mode newMode) {
        removeCallbacks(cooldownTicker);
        this.mode = newMode;
        this.entry = "";
        if (newMode != Mode.CONFIRM_NEW) this.pendingNewPin = "";
        errView.setText("");
        switch (newMode) {
            case UNLOCK:
                titleView.setText("DeskPad Locked");
                subView.setText(callbacks.canUseBiometricUnlock()
                        ? "Enter PIN or use fingerprint / face"
                        : "Enter your 4-digit PIN to continue");
                // No wipe/reset button on lock screen — data cannot be erased from outside!
                bottomAction.setVisibility(View.GONE);
                bioBtn.setVisibility(callbacks.canUseBiometricUnlock() ? View.VISIBLE : View.GONE);
                break;
            case VERIFY_CURRENT:
                titleView.setText("Enter Current PIN");
                subView.setText("Confirm your existing PIN first");
                bottomAction.setText("Cancel");
                bottomAction.setVisibility(View.VISIBLE);
                bioBtn.setVisibility(View.GONE);
                break;
            case SET_NEW:
                titleView.setText("Set 4-Digit PIN");
                subView.setText("Choose a PIN to lock DeskPad");
                bottomAction.setText("Cancel");
                bottomAction.setVisibility(View.VISIBLE);
                bioBtn.setVisibility(View.GONE);
                break;
            case CONFIRM_NEW:
                titleView.setText("Confirm New PIN");
                subView.setText("Re-enter the same 4 digits");
                bottomAction.setText("Cancel");
                bottomAction.setVisibility(View.VISIBLE);
                bioBtn.setVisibility(View.GONE);
                break;
        }
        updateDots();
        setVisibility(View.VISIBLE);
        if (newMode == Mode.UNLOCK && callbacks.getLockoutRemainingMs() > 0L) {
            post(cooldownTicker);
        }
    }

    public void cancelTimers() {
        removeCallbacks(cooldownTicker);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelTimers();
        super.onDetachedFromWindow();
    }

    public Mode getMode() {
        return mode;
    }

    public boolean isShowing() {
        return getVisibility() == View.VISIBLE;
    }

    private void onKey(String k) {
        if (mode == Mode.UNLOCK && callbacks.getLockoutRemainingMs() > 0L) {
            Theme.hapticError(getContext());
            removeCallbacks(cooldownTicker);
            post(cooldownTicker);
            return;
        }
        Theme.hapticTap(getContext());
        errView.setText("");
        if ("Clear".equals(k)) {
            entry = "";
            updateDots();
            return;
        } else if ("⌫".equals(k)) {
            if (!entry.isEmpty()) entry = entry.substring(0, entry.length() - 1);
            updateDots();
            return;
        }
        if (entry.length() < 4) {
            entry += k;
            updateDots();
        }
        if (entry.length() == 4) {
            final String code = entry;
            postDelayed(() -> evaluateCode(code), 90);
        }
    }

    private void evaluateCode(String code) {
        if (!PinSecurity.isValidPin(code)) return;
        switch (mode) {
            case UNLOCK:
                if (callbacks.getLockoutRemainingMs() > 0L) {
                    entry = "";
                    updateDots();
                    removeCallbacks(cooldownTicker);
                    post(cooldownTicker);
                    return;
                }
                if (callbacks.verifyCandidatePin(code)) {
                    callbacks.clearFailedUnlockAttempts();
                    Theme.hapticSuccess(getContext());
                    entry = "";
                    updateDots();
                    setVisibility(View.GONE);
                    callbacks.onUnlocked();
                } else {
                    callbacks.recordFailedUnlockAttempt();
                    long rem = callbacks.getLockoutRemainingMs();
                    if (rem > 0L) {
                        failShake("Too many attempts. Wait " + ((rem + 999L) / 1000L) + "s.");
                        removeCallbacks(cooldownTicker);
                        postDelayed(cooldownTicker, 500L);
                    } else {
                        failShake("Incorrect PIN. Try again.");
                    }
                }
                break;
            case VERIFY_CURRENT:
                if (callbacks.verifyCandidatePin(code)) {
                    callbacks.clearFailedUnlockAttempts();
                    Theme.hapticSuccess(getContext());
                    entry = "";
                    updateDots();
                    callbacks.onVerifiedForChange(code);
                } else {
                    failShake("Incorrect current PIN.");
                }
                break;
            case SET_NEW:
                pendingNewPin = code;
                showMode(Mode.CONFIRM_NEW);
                break;
            case CONFIRM_NEW:
                if (code.equals(pendingNewPin)) {
                    Theme.hapticSuccess(getContext());
                    entry = "";
                    pendingNewPin = "";
                    updateDots();
                    setVisibility(View.GONE);
                    callbacks.onNewPinConfirmed(code);
                } else {
                    failShake("PINs didn't match. Try again.");
                    pendingNewPin = "";
                    postDelayed(() -> {
                        if (isShowing() && mode == Mode.CONFIRM_NEW) showMode(Mode.SET_NEW);
                    }, 450);
                }
                break;
        }
    }

    private void failShake(String msg) {
        Theme.hapticError(getContext());
        errView.setText(msg);
        entry = "";
        updateDots();
        float d = Theme.dp(getContext(), 10);
        ObjectAnimator anim = ObjectAnimator.ofFloat(dotsRow, "translationX", 0f, -d, d, -d * 0.7f, d * 0.7f, 0f);
        anim.setDuration(280);
        anim.start();
    }

    private void updateDots() {
        int stroke = Math.max(2, Theme.dp(getContext(), 2));
        for (int i = 0; i < 4; i++) {
            GradientDrawable gd = (i < entry.length())
                    ? Theme.circle(Color.parseColor("#9BD1B6"), Color.parseColor("#9BD1B6"), stroke)
                    : Theme.circle(Color.TRANSPARENT, Color.parseColor("#89A898"), stroke);
            dots[i].setBackground(gd);
        }
    }
}
