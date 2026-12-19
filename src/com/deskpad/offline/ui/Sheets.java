package com.deskpad.offline.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.deskpad.offline.R;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Clean native bottom-sheet and centered modal builders matching the design system.
 * Properly applies Android 15 edge-to-edge system bar & IME keyboard insets,
 * clamps sheet inner ScrollView heights so headers never scroll off-screen,
 * and tracks open dialogs so Privacy Auto-Lock dismisses them cleanly.
 */
public final class Sheets {
    private Sheets() {}

    private static final List<WeakReference<Dialog>> OPEN_DIALOGS = new ArrayList<>();

    public static void trackDialog(Dialog d) {
        if (d == null) return;
        pruneClosed();
        OPEN_DIALOGS.add(new WeakReference<>(d));
    }

    public static void dismissAllDialogs() {
        List<Dialog> toDismiss = new ArrayList<>();
        for (WeakReference<Dialog> ref : OPEN_DIALOGS) {
            Dialog d = ref.get();
            if (d != null && d.isShowing()) toDismiss.add(d);
        }
        OPEN_DIALOGS.clear();
        for (Dialog d : toDismiss) {
            try { d.dismiss(); } catch (Throwable ignored) {}
        }
    }

    private static void pruneClosed() {
        Iterator<WeakReference<Dialog>> it = OPEN_DIALOGS.iterator();
        while (it.hasNext()) {
            Dialog d = it.next().get();
            if (d == null || !d.isShowing()) it.remove();
        }
    }

    /** ScrollView that wraps tightly when content is short and caps at maxHeightPx when tall. */
    public static final class MaxHeightScrollView extends ScrollView {
        private final int maxHeightPx;

        public MaxHeightScrollView(Context ctx, int maxHeightPx) {
            super(ctx);
            this.maxHeightPx = maxHeightPx;
            setVerticalScrollBarEnabled(false);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int parentMode = MeasureSpec.getMode(heightMeasureSpec);
            int parentSize = MeasureSpec.getSize(heightMeasureSpec);
            int limit = (parentMode == MeasureSpec.UNSPECIFIED)
                    ? maxHeightPx
                    : Math.min(parentSize, maxHeightPx);
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
        }
    }

    @SuppressWarnings("deprecation")
    public static Dialog createBottomSheet(Context ctx, View content, boolean secureFlag) {
        Dialog d = new Dialog(ctx, R.style.BottomSheetDialog);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        d.setCanceledOnTouchOutside(true);

        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            if (Build.VERSION.SDK_INT < 30) {
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
            } else {
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
            }
            if (secureFlag) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        // Apply navigation bar & IME keyboard insets cleanly so Save/Slider stay above keyboard!
        final int origL = content.getPaddingLeft();
        final int origT = content.getPaddingTop();
        final int origR = content.getPaddingRight();
        final int origB = content.getPaddingBottom();
        content.setOnApplyWindowInsetsListener((v, insets) -> {
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                bottom = sys.bottom;
            } else {
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(origL, origT, origR, origB + bottom);
            return insets;
        });
        content.requestApplyInsets();
        trackDialog(d);
        return d;
    }

    @SuppressWarnings("deprecation")
    public static Dialog createCenterModal(Context ctx, View content, boolean secureFlag) {
        Dialog d = new Dialog(ctx, R.style.CenterModalDialog);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        d.setCanceledOnTouchOutside(true);

        Window w = d.getWindow();
        if (w != null) {
            int maxW = Math.min(
                    ctx.getResources().getDisplayMetrics().widthPixels - Theme.dp(ctx, 28),
                    Theme.dp(ctx, 430)
            );
            w.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            if (Build.VERSION.SDK_INT < 30) {
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            if (secureFlag) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        trackDialog(d);
        return d;
    }

    public static LinearLayout makeSheetContainer(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Theme.topRoundRect(ctx, Theme.SURFACE, 24));
        return root;
    }

    public static LinearLayout makeCenterContainer(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Theme.roundRect(ctx, Theme.SURFACE, Theme.BORDER, 1f, 22));
        return root;
    }

    public static LinearLayout makeHeader(
            Context ctx,
            String title,
            String subtitle,
            View.OnClickListener onClose,
            View extraAction
    ) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        View handle = new View(ctx);
        handle.setBackground(Theme.roundRect(ctx, Theme.BORDER_STRONG, Color.TRANSPARENT, 0, 2));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Theme.dp(ctx, 36), Theme.dp(ctx, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.topMargin = Theme.dp(ctx, 8);
        wrap.addView(handle, hlp);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 10), Theme.dp(ctx, 14), Theme.dp(ctx, 12));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = Theme.makeText(ctx, title, 17f, Theme.TEXT, true);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        textCol.addView(tvTitle);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = Theme.makeText(ctx, subtitle, 12.5f, Theme.TEXT_MUTED, false);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Theme.dp(ctx, 2);
            textCol.addView(tvSub, slp);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (extraAction != null) {
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(Theme.dp(ctx, 38), Theme.dp(ctx, 38));
            elp.rightMargin = Theme.dp(ctx, 8);
            row.addView(extraAction, elp);
        }

        FrameLayout closeBtn = makeIconButton(ctx, Icons.Kind.CLOSE, Theme.TEXT, 18f);
        closeBtn.setContentDescription("Close");
        closeBtn.setOnClickListener(onClose);
        row.addView(closeBtn, new LinearLayout.LayoutParams(Theme.dp(ctx, 38), Theme.dp(ctx, 38)));

        wrap.addView(row);
        wrap.addView(Theme.makeDivider(ctx), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Theme.dp(ctx, 1))));
        return wrap;
    }

    public static FrameLayout makeIconButton(Context ctx, Icons.Kind kind, int iconColor, float iconSizeDp) {
        FrameLayout box = new FrameLayout(ctx);
        box.setBackground(Theme.ripple(ctx, Theme.SURFACE, Theme.BORDER, 1f, 10f, Color.parseColor("#180F172A")));
        box.setClickable(true);
        box.setFocusable(true);
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(Icons.create(ctx, kind, iconColor, iconSizeDp, 2.1f));
        box.addView(iv, new FrameLayout.LayoutParams(Theme.dp(ctx, iconSizeDp), Theme.dp(ctx, iconSizeDp), Gravity.CENTER));
        return box;
    }

    public static TextView makeFieldLabel(Context ctx, String label) {
        TextView tv = Theme.makeText(ctx, label, 12.5f, Theme.TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(ctx, 6);
        tv.setLayoutParams(lp);
        return tv;
    }

    public static EditText makeInput(Context ctx, String hint, int inputType) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(Theme.TEXT_LIGHT);
        et.setTextColor(Theme.TEXT);
        et.setTextSize(15f);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setMinimumHeight(Theme.dp(ctx, 46));
        et.setPadding(Theme.dp(ctx, 13), Theme.dp(ctx, 10), Theme.dp(ctx, 13), Theme.dp(ctx, 10));
        et.setBackground(Theme.roundRect(ctx, Theme.SURFACE, Theme.BORDER_STRONG, 1.1f, 11f));
        return et;
    }

    public static void showConfirmModal(
            Context ctx,
            boolean secureFlag,
            String title,
            String message,
            String confirmLabel,
            int confirmBgColor,
            Runnable onConfirm,
            Runnable onCancel
    ) {
        LinearLayout root = makeCenterContainer(ctx);
        final Dialog[] holder = new Dialog[1];
        final boolean[] confirmed = {false};

        root.addView(makeHeader(ctx, title, null, v -> {
            if (holder[0] != null) holder[0].dismiss();
        }, null));

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 16), Theme.dp(ctx, 18), Theme.dp(ctx, 18));

        TextView msg = Theme.makeText(ctx, message, 14f, Theme.TEXT_MUTED, false);
        msg.setLineSpacing(Theme.dp(ctx, 3), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.bottomMargin = Theme.dp(ctx, 18);
        body.addView(msg, mlp);

        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(LinearLayout.HORIZONTAL);

        TextView cancelBtn = Theme.makeButton(ctx, "Cancel", Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 44, 12);
        cancelBtn.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.rightMargin = Theme.dp(ctx, 10);
        btns.addView(cancelBtn, clp);

        TextView okBtn = Theme.makeButton(ctx, confirmLabel, confirmBgColor, Color.WHITE, Color.TRANSPARENT, 44, 12);
        okBtn.setOnClickListener(v -> {
            confirmed[0] = true;
            if (holder[0] != null) holder[0].dismiss();
            if (onConfirm != null) onConfirm.run();
        });
        btns.addView(okBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        body.addView(btns);
        root.addView(body);

        Dialog d = createCenterModal(ctx, root, secureFlag);
        holder[0] = d;
        d.setOnDismissListener(dialog -> {
            if (!confirmed[0] && onCancel != null) onCancel.run();
        });
        d.show();
    }
}
