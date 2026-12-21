package com.deskpad.offline.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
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

    public static void safeShow(Context ctx, Dialog d) {
        if (d == null) return;
        if (ctx instanceof android.app.Activity) {
            android.app.Activity a = (android.app.Activity) ctx;
            if (a.isFinishing() || a.isDestroyed()) return;
        }
        try {
            d.show();
        } catch (Throwable ignored) {}
    }

    public static void safeDismiss(Dialog d) {
        if (d == null) return;
        try {
            if (d.isShowing()) d.dismiss();
        } catch (Throwable ignored) {}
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

        // Apply left/right/bottom safe-area & IME keyboard insets so Save/Slider stay visible!
        final int origL = content.getPaddingLeft();
        final int origT = content.getPaddingTop();
        final int origR = content.getPaddingRight();
        final int origB = content.getPaddingBottom();
        content.setOnApplyWindowInsetsListener((v, insets) -> {
            int left = 0, right = 0, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                left = sys.left;
                right = sys.right;
                bottom = sys.bottom;
            } else {
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(origL + left, origT, origR + right, origB + bottom);
            return insets;
        });
        content.requestApplyInsets();
        if (content instanceof SwipeDismissLayout) {
            ((SwipeDismissLayout) content).bindDialog(d);
        }
        trackDialog(d);
        return d;
    }

    /**
     * Bottom-sheet root container supporting smooth native swipe-down-to-dismiss gesture.
     * Drags smoothly from the top header/handle anytime, or from the body when the inner
     * ScrollView is scrolled to top (scrollY <= 0). Respects child disallowIntercept (e.g. sliders).
     */
    public static final class SwipeDismissLayout extends LinearLayout {
        private Dialog boundDialog;
        private View headerView;
        private ScrollView bodyScroll;
        private final int touchSlop;
        private final float dismissVelocityPx;

        private float downX = 0f;
        private float downY = 0f;
        private boolean tracking = false;
        private boolean dragging = false;
        private boolean dismissing = false;
        private VelocityTracker velocityTracker;

        public SwipeDismissLayout(Context ctx) {
            super(ctx);
            this.touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
            this.dismissVelocityPx = Theme.dp(ctx, 900);
        }

        public void bindDialog(Dialog d) {
            this.boundDialog = d;
        }

        public void setSwipeTargets(View header, ScrollView scroll) {
            this.headerView = header;
            this.bodyScroll = scroll;
        }

        private boolean canStartDragAt(float y) {
            if (headerView != null && y <= headerView.getBottom() + Theme.dp(getContext(), 12)) {
                return true;
            }
            if (bodyScroll != null) {
                return bodyScroll.getScrollY() <= 0;
            }
            return true;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (dismissing || boundDialog == null) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getRawX();
                    downY = ev.getRawY();
                    dragging = false;
                    tracking = canStartDragAt(ev.getY());
                    if (velocityTracker != null) { velocityTracker.recycle(); velocityTracker = null; }
                    if (tracking) {
                        velocityTracker = VelocityTracker.obtain();
                        velocityTracker.addMovement(ev);
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!tracking) return false;
                    if (velocityTracker != null) velocityTracker.addMovement(ev);
                    float dx = ev.getRawX() - downX;
                    float dy = ev.getRawY() - downY;
                    if (dy > touchSlop && dy > Math.abs(dx) * 1.4f && canStartDragAt(ev.getY())) {
                        dragging = true;
                        downY = ev.getRawY();
                        return true;
                    }
                    if (dy < -touchSlop || Math.abs(dx) > touchSlop * 1.5f) {
                        tracking = false;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    tracking = false;
                    dragging = false;
                    if (velocityTracker != null) { velocityTracker.recycle(); velocityTracker = null; }
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (dismissing || boundDialog == null) return false;
            if (!dragging && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = ev.getRawX();
                downY = ev.getRawY();
                tracking = canStartDragAt(ev.getY());
                if (tracking) {
                    if (velocityTracker != null) velocityTracker.recycle();
                    velocityTracker = VelocityTracker.obtain();
                    velocityTracker.addMovement(ev);
                }
                return true;
            }
            if (!tracking && !dragging) return super.onTouchEvent(ev);
            if (velocityTracker != null) velocityTracker.addMovement(ev);

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE: {
                    float dy = ev.getRawY() - downY;
                    if (!dragging && dy > touchSlop) {
                        dragging = true;
                        downY = ev.getRawY();
                        dy = 0f;
                    }
                    if (dragging) {
                        float clamped = Math.max(0f, dy);
                        setTranslationY(clamped);
                        setDimFraction(clamped);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float dy = Math.max(0f, ev.getRawY() - downY);
                    float vy = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        vy = velocityTracker.getYVelocity();
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    tracking = false;
                    boolean wasDragging = dragging;
                    dragging = false;
                    float threshold = Math.min(Theme.dp(getContext(), 110), Math.max(Theme.dp(getContext(), 80), getHeight() * 0.24f));
                    if (wasDragging && ev.getActionMasked() == MotionEvent.ACTION_UP
                            && (dy > threshold || (dy > Theme.dp(getContext(), 28) && vy > dismissVelocityPx))) {
                        dismissing = true;
                        animate()
                                .translationY(Math.max(getHeight(), Theme.dp(getContext(), 420)))
                                .setDuration(175)
                                .setInterpolator(new AccelerateInterpolator())
                                .withEndAction(() -> safeDismiss(boundDialog))
                                .start();
                    } else {
                        animate()
                                .translationY(0f)
                                .setDuration(190)
                                .setInterpolator(new DecelerateInterpolator())
                                .setUpdateListener(a -> setDimFraction(getTranslationY()))
                                .start();
                    }
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }

        private void setDimFraction(float transY) {
            if (boundDialog == null || boundDialog.getWindow() == null || getHeight() <= 0) return;
            float frac = Math.max(0f, Math.min(1f, transY / getHeight()));
            try {
                boundDialog.getWindow().setDimAmount(0.45f * (1f - frac));
            } catch (Throwable ignored) {}
        }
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

    public static SwipeDismissLayout makeSheetContainer(Context ctx) {
        SwipeDismissLayout root = new SwipeDismissLayout(ctx);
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
        safeShow(ctx, d);
    }
}
