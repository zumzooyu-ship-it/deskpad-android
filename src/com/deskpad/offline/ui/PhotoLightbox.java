package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.R;
import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.data.PhotoProcessor;
import com.deskpad.offline.model.Models;

import java.io.File;

/**
 * Full-screen dark slip photo viewer with pinch-to-zoom, double-tap zoom, pan,
 * 90° rotate (persisted to bill), and Android 15 safe-area insets.
 * IMPORTANT: setContentView(root) MUST happen BEFORE Window.getInsetsController()
 * (fixes Android 11–15 NullPointerException crash when tapping a slip photo!).
 */
final class PhotoLightbox {
    private PhotoLightbox() {}

    static void show(final Activity activity, final MainActivity host, final Models.Bill bill) {
        show(activity, host, bill, null);
    }

    static void show(final Activity activity, final MainActivity host, final Models.Bill bill, final Runnable onRotated) {
        if (!host.isAlive() || bill == null || bill.photoFile == null) return;
        final File f = host.getStorage().getPhotoFile(bill.photoFile);
        if (f == null || !f.exists()) {
            host.showToast("Slip photo not found on device", null);
            return;
        }

        final Models.AppState state = host.getAppState();
        final Dialog d = new Dialog(activity, R.style.FullscreenDarkDialog);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#020617"));

        final LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(
                host.getInsetLeft() + Theme.dp(activity, 16),
                host.getInsetTop() + Theme.dp(activity, 12),
                host.getInsetRight() + Theme.dp(activity, 16),
                Theme.dp(activity, 12)
        );

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        FitTextView t = new FitTextView(activity, 15f, 11.5f);
        t.setText("Challan #" + bill.challanNo + " • " + FormatUtils.formatINR(bill.remaining()));
        t.setTextColor(Color.WHITE);
        t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        Theme.applyTabular(t);
        titleCol.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        titleCol.addView(Theme.makeText(activity,
                bill.party + (bill.city.isEmpty() ? "" : " (" + bill.city + ")")
                        + " • " + FormatUtils.formatDateShort(bill.date),
                12f, Theme.TEXT_LIGHT, false));
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.rightMargin = Theme.dp(activity, 10);
        top.addView(titleCol, tcLp);

        TextView closeBtn = makeBtn(activity, "Close ✕");
        closeBtn.setOnClickListener(v -> Sheets.safeDismiss(d));
        top.addView(closeBtn);
        root.addView(top);

        final ZoomImageView zoomView = new ZoomImageView(activity);
        root.addView(zoomView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final boolean[] alive = {true};
        final Runnable loadCurrent = () -> host.runIo(() -> {
            final Bitmap bmp = PhotoProcessor.loadFullBitmap(f, bill.photoRotation);
            host.getUiHandler().post(() -> {
                if (!alive[0] || !host.isAlive() || !d.isShowing()) {
                    if (bmp != null && !bmp.isRecycled()) bmp.recycle();
                    return;
                }
                if (bmp != null) {
                    zoomView.setImageBitmap(bmp);
                } else {
                    host.showToast("Could not load slip photo", null);
                }
            });
        });

        final LinearLayout botWrap = new LinearLayout(activity);
        botWrap.setOrientation(LinearLayout.VERTICAL);
        botWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        botWrap.setPadding(
                host.getInsetLeft() + Theme.dp(activity, 12),
                Theme.dp(activity, 6),
                host.getInsetRight() + Theme.dp(activity, 12),
                host.getInsetBottom() + Theme.dp(activity, 14)
        );

        TextView hint = Theme.makeText(activity, "Pinch or double-tap to zoom", 11f, Theme.TEXT_LIGHT, false);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = Theme.dp(activity, 8);
        botWrap.addView(hint, hlp);

        LinearLayout bot = new LinearLayout(activity);
        bot.setOrientation(LinearLayout.HORIZONTAL);
        bot.setGravity(Gravity.CENTER);

        TextView zOut = makeBtn(activity, "Zoom −");
        zOut.setOnClickListener(v -> zoomView.zoomBy(0.75f));
        TextView zReset = makeBtn(activity, "100%");
        zReset.setOnClickListener(v -> zoomView.resetZoom());
        TextView zIn = makeBtn(activity, "Zoom +");
        zIn.setOnClickListener(v -> zoomView.zoomBy(1.35f));
        TextView rot = makeBtn(activity, "Rotate 90°");
        rot.setOnClickListener(v -> {
            bill.photoRotation = (bill.photoRotation + 90) % 360;
            bill.updatedAt = System.currentTimeMillis();
            host.saveStateAsync();
            loadCurrent.run();
            if (onRotated != null) onRotated.run();
            host.renderAll();
        });

        LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        g.leftMargin = Theme.dp(activity, 3);
        g.rightMargin = Theme.dp(activity, 3);
        bot.addView(zOut, g);
        bot.addView(zReset, g);
        bot.addView(zIn, g);
        bot.addView(rot, g);
        botWrap.addView(bot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(botWrap);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int lPad, rPad, tPad, bPad;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                lPad = sys.left;
                rPad = sys.right;
                tPad = sys.top;
                bPad = sys.bottom;
            } else {
                lPad = host.getInsetLeft();
                rPad = host.getInsetRight();
                tPad = host.getInsetTop();
                bPad = host.getInsetBottom();
            }
            top.setPadding(lPad + Theme.dp(activity, 16), tPad + Theme.dp(activity, 12),
                    rPad + Theme.dp(activity, 16), Theme.dp(activity, 12));
            botWrap.setPadding(lPad + Theme.dp(activity, 12), Theme.dp(activity, 6),
                    rPad + Theme.dp(activity, 12), bPad + Theme.dp(activity, 14));
            return insets;
        });

        // Install content view FIRST so DecorView exists before touching WindowInsetsController!
        d.setContentView(root);
        if (state.flagSecure && d.getWindow() != null) {
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        d.setOnDismissListener(dialog -> {
            alive[0] = false;
            zoomView.setImageBitmap(null);
        });
        d.setOnShowListener(dialog -> {
            applyDarkWindowChrome(d.getWindow(), state.flagSecure);
            loadCurrent.run();
        });
        Sheets.trackDialog(d);
        Sheets.safeShow(activity, d);
    }

    @SuppressWarnings("deprecation")
    private static void applyDarkWindowChrome(Window w, boolean flagSecure) {
        if (w == null) return;
        try {
            if (flagSecure) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            if (Build.VERSION.SDK_INT >= 30) {
                if (w.peekDecorView() != null) {
                    android.view.WindowInsetsController ctrl = w.getInsetsController();
                    if (ctrl != null) {
                        int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                        ctrl.setSystemBarsAppearance(0, mask);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static FitTextView makeBtn(Activity activity, String label) {
        FitTextView b = new FitTextView(activity, 12.2f, 9.2f);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Theme.dp(activity, 38));
        b.setPadding(Theme.dp(activity, 8), Theme.dp(activity, 8),
                Theme.dp(activity, 8), Theme.dp(activity, 8));
        b.setBackground(Theme.ripple(
                activity,
                Color.parseColor("#24FFFFFF"),
                Color.parseColor("#38FFFFFF"),
                1f,
                10f,
                Color.parseColor("#44FFFFFF")
        ));
        b.setClickable(true);
        return b;
    }
}
