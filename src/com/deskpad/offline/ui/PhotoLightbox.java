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
 */
final class PhotoLightbox {
    private PhotoLightbox() {}

    static void show(final Activity activity, final MainActivity host, final Models.Bill bill) {
        if (bill.photoFile == null) return;
        final File f = host.getStorage().getPhotoFile(bill.photoFile);
        if (f == null || !f.exists()) {
            host.showToast("Slip photo not found on device", null);
            return;
        }

        final Models.AppState state = host.getAppState();
        final Dialog d = new Dialog(activity, R.style.FullscreenDarkDialog);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w = d.getWindow();
        if (w != null) {
            if (state.flagSecure) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl != null) {
                    int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(0, mask);
                }
            }
        }

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#020617"));

        final LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Theme.dp(activity, 16), host.getInsetTop() + Theme.dp(activity, 12),
                Theme.dp(activity, 16), Theme.dp(activity, 12));

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = Theme.makeText(activity,
                "Challan #" + bill.challanNo + " • " + FormatUtils.formatINR(bill.remaining()),
                15f, Color.WHITE, true);
        Theme.applyTabular(t);
        titleCol.addView(t);
        titleCol.addView(Theme.makeText(activity,
                bill.party + (bill.city.isEmpty() ? "" : " (" + bill.city + ")")
                        + " • " + FormatUtils.formatDateShort(bill.date),
                12f, Theme.TEXT_LIGHT, false));
        top.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = makeBtn(activity, "Close ✕");
        closeBtn.setOnClickListener(v -> d.dismiss());
        top.addView(closeBtn);
        root.addView(top);

        final ZoomImageView zoomView = new ZoomImageView(activity);
        root.addView(zoomView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable loadCurrent = () -> host.getIoPool().execute(() -> {
            Bitmap bmp = PhotoProcessor.loadFullBitmap(f, bill.photoRotation);
            host.getUiHandler().post(() -> {
                if (bmp != null) zoomView.setImageBitmap(bmp);
            });
        });
        loadCurrent.run();

        final LinearLayout botWrap = new LinearLayout(activity);
        botWrap.setOrientation(LinearLayout.VERTICAL);
        botWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        botWrap.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 6),
                Theme.dp(activity, 12), host.getInsetBottom() + Theme.dp(activity, 14));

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
            host.renderAll();
        });

        LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        g.leftMargin = Theme.dp(activity, 4);
        g.rightMargin = Theme.dp(activity, 4);
        bot.addView(zOut, g);
        bot.addView(zReset, g);
        bot.addView(zIn, g);
        bot.addView(rot, g);
        botWrap.addView(bot);
        root.addView(botWrap);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int tPad, bPad;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                tPad = sys.top;
                bPad = sys.bottom;
            } else {
                tPad = host.getInsetTop();
                bPad = host.getInsetBottom();
            }
            top.setPadding(Theme.dp(activity, 16), tPad + Theme.dp(activity, 12),
                    Theme.dp(activity, 16), Theme.dp(activity, 12));
            botWrap.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 6),
                    Theme.dp(activity, 12), bPad + Theme.dp(activity, 14));
            return insets;
        });

        d.setContentView(root);
        Sheets.trackDialog(d);
        d.show();
    }

    private static TextView makeBtn(Activity activity, String label) {
        TextView b = Theme.makeText(activity, label, 12.5f, Color.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Theme.dp(activity, 38));
        b.setPadding(Theme.dp(activity, 13), Theme.dp(activity, 8),
                Theme.dp(activity, 13), Theme.dp(activity, 8));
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
