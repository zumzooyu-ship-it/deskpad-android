package com.deskpad.offline.ui;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.core.PinSecurity;

/**
 * Full-screen discreet 4-digit PIN overlay ("DeskPad Locked" — never leaks challan/dues wording!).
 * Supports UNLOCK, VERIFY_CURRENT, SET_NEW -> CONFIRM_NEW flows cleanly with zero plaintext inputs.
 */
public final class PinLockView extends LinearLayout {
    public enum Mode { UNLOCK, VERIFY_CURRENT, SET_NEW, CONFIRM_NEW }

    public interface Callbacks {
        boolean verifyCandidatePin(String pin);
        void onUnlocked();
        void onVerifiedForChange(String currentPin);
        void onNewPinConfirmed(String newPin);
        void onCancelSetup();
        void onForgotPinRequested();
    }

    private final TextView titleView;
    private final TextView subView;
    private final LinearLayout dotsRow;
    private final View[] dots = new View[4];
    private final TextView errView;
    private final TextView bottomAction;

    private final Callbacks callbacks;
    private Mode mode = Mode.UNLOCK;
    private String entry = "";
    private String pendingNewPin = "";

    public PinLockView(Context context, Callbacks callbacks) {
        super(context);
        this.callbacks = callbacks;

        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setBackgroundColor(Theme.PRIMARY);
        setElevation(Theme.dp(context, 24));
        setTranslationZ(Theme.dp(context, 24));
        setClickable(true);
        setFocusable(true);
        setPadding(Theme.dp(context, 20), Theme.dp(context, 36), Theme.dp(context, 20), Theme.dp(context, 28));

        // Subtle discreet lock badge
        FrameLayout iconBox = new FrameLayout(context);
        iconBox.setBackground(Theme.roundRect(context, Color.parseColor("#2410B981"), Color.TRANSPARENT, 0, 16));
        ImageView lockIcon = new ImageView(context);
        lockIcon.setImageDrawable(Icons.create(context, Icons.Kind.LOCK, Theme.CASH_BRIGHT, 26, 2.2f));
        FrameLayout.LayoutParams icLp = new FrameLayout.LayoutParams(Theme.dp(context, 26), Theme.dp(context, 26), Gravity.CENTER);
        iconBox.addView(lockIcon, icLp);
        LayoutParams boxLp = new LayoutParams(Theme.dp(context, 56), Theme.dp(context, 56));
        boxLp.bottomMargin = Theme.dp(context, 16);
        addView(iconBox, boxLp);

        titleView = Theme.makeText(context, "DeskPad Locked", 21f, Color.WHITE, true);
        titleView.setGravity(Gravity.CENTER);
        addView(titleView);

        subView = Theme.makeText(context, "Enter your 4-digit PIN to continue", 13.5f, Theme.TEXT_LIGHT, false);
        subView.setGravity(Gravity.CENTER);
        LayoutParams subLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Theme.dp(context, 6);
        addView(subView, subLp);

        dotsRow = new LinearLayout(context);
        dotsRow.setOrientation(HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        LayoutParams dotsLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dotsLp.topMargin = Theme.dp(context, 26);
        dotsLp.bottomMargin = Theme.dp(context, 16);
        for (int i = 0; i < 4; i++) {
            View d = new View(context);
            dots[i] = d;
            LayoutParams dlp = new LayoutParams(Theme.dp(context, 15), Theme.dp(context, 15));
            dlp.leftMargin = Theme.dp(context, 8);
            dlp.rightMargin = Theme.dp(context, 8);
            dotsRow.addView(d, dlp);
        }
        addView(dotsRow, dotsLp);

        errView = Theme.makeText(context, "", 13f, Color.parseColor("#F87171"), false);
        errView.setGravity(Gravity.CENTER);
        errView.setMinHeight(Theme.dp(context, 22));
        LayoutParams errLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        errLp.bottomMargin = Theme.dp(context, 14);
        addView(errView, errLp);

        // 3x4 keypad — WRAP_CONTENT + CENTER_HORIZONTAL fixes left-aligned bug!
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int availW = screenW - Theme.dp(context, 48);
        int gap = Theme.dp(context, 7);
        int maxKeyW = Theme.dp(context, 84);
        int keyW = Math.min(maxKeyW, Math.max(Theme.dp(context, 68), (availW - gap * 6) / 3));
        int keyH = Theme.dp(context, 62);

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
                    isDigit ? 24f : (lbl.equals("Clear") ? 13.5f : 21f),
                    lbl.equals("Clear") ? Theme.TEXT_LIGHT : Color.WHITE,
                    true
            );
            Theme.applyTabular(key);
            key.setGravity(Gravity.CENTER);
            key.setBackground(Theme.ripple(
                    context,
                    Color.parseColor("#16FFFFFF"),
                    Color.parseColor("#28FFFFFF"),
                    1f,
                    18f,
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
        LayoutParams padLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        padLp.gravity = Gravity.CENTER_HORIZONTAL;
        addView(pad, padLp);

        bottomAction = Theme.makeText(context, "Forgot PIN? Emergency Wipe", 12.5f, Theme.TEXT_LIGHT, false);
        bottomAction.setPadding(Theme.dp(context, 14), Theme.dp(context, 10), Theme.dp(context, 14), Theme.dp(context, 10));
        bottomAction.setPaintFlags(bottomAction.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        bottomAction.setClickable(true);
        bottomAction.setOnClickListener(v -> {
            if (mode == Mode.UNLOCK) callbacks.onForgotPinRequested();
            else callbacks.onCancelSetup();
        });
        LayoutParams baLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        baLp.topMargin = Theme.dp(context, 22);
        addView(bottomAction, baLp);

        updateDots();
    }

    public void showMode(Mode newMode) {
        this.mode = newMode;
        this.entry = "";
        if (newMode != Mode.CONFIRM_NEW) this.pendingNewPin = "";
        errView.setText("");
        switch (newMode) {
            case UNLOCK:
                titleView.setText("DeskPad Locked");
                subView.setText("Enter your 4-digit PIN to continue");
                bottomAction.setText("Forgot PIN? Emergency Wipe");
                break;
            case VERIFY_CURRENT:
                titleView.setText("Enter Current PIN");
                subView.setText("Confirm your existing PIN first");
                bottomAction.setText("Cancel");
                break;
            case SET_NEW:
                titleView.setText("Set 4-Digit PIN");
                subView.setText("Choose a PIN to lock DeskPad");
                bottomAction.setText("Cancel");
                break;
            case CONFIRM_NEW:
                titleView.setText("Confirm New PIN");
                subView.setText("Re-enter the same 4 digits");
                bottomAction.setText("Cancel");
                break;
        }
        updateDots();
        setVisibility(View.VISIBLE);
    }

    public Mode getMode() {
        return mode;
    }

    public boolean isShowing() {
        return getVisibility() == View.VISIBLE;
    }

    private void onKey(String k) {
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
                if (callbacks.verifyCandidatePin(code)) {
                    Theme.hapticSuccess(getContext());
                    entry = "";
                    updateDots();
                    setVisibility(View.GONE);
                    callbacks.onUnlocked();
                } else {
                    failShake("Incorrect PIN. Try again.");
                }
                break;
            case VERIFY_CURRENT:
                if (callbacks.verifyCandidatePin(code)) {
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
                    postDelayed(() -> showMode(Mode.SET_NEW), 450);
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
                    ? Theme.circle(Theme.CASH_BRIGHT, Theme.CASH_BRIGHT, stroke)
                    : Theme.circle(Color.TRANSPARENT, Color.parseColor("#64748B"), stroke);
            dots[i].setBackground(gd);
        }
    }
}
