package com.deskpad.offline.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

/**
 * Warm Paper Ledger design system inspired by traditional duplicate challan books.
 * Forest green + ink charcoal + cream paper + terracotta/sand/sage aging pills.
 */
public final class Theme {
    private Theme() {}

    public static final int BG = Color.parseColor("#F7F5EE");
    public static final int SURFACE = Color.parseColor("#FCFBF7");
    public static final int SURFACE_2 = Color.parseColor("#EFECE3");
    public static final int BORDER = Color.parseColor("#DFDDD3");
    public static final int BORDER_STRONG = Color.parseColor("#C9C5B7");

    public static final int TEXT = Color.parseColor("#1E2421");
    public static final int TEXT_MUTED = Color.parseColor("#646A64");
    public static final int TEXT_LIGHT = Color.parseColor("#8E928A");

    public static final int PRIMARY = Color.parseColor("#143B2C");
    public static final int PRIMARY_2 = Color.parseColor("#1D4F3C");
    public static final int INK_DARK = Color.parseColor("#1E2421");

    public static final int CASH = Color.parseColor("#143B2C");
    public static final int CASH_BRIGHT = Color.parseColor("#5CA886");
    public static final int CASH_BG = Color.parseColor("#E4EDE8");
    public static final int CASH_BORDER = Color.parseColor("#BED2C6");

    public static final int GST = Color.parseColor("#243B53");
    public static final int GST_BRIGHT = Color.parseColor("#627D98");
    public static final int GST_BG = Color.parseColor("#E5ECF2");
    public static final int GST_BORDER = Color.parseColor("#C0CFD9");

    public static final int WARN = Color.parseColor("#7A5410");
    public static final int WARN_TEXT = Color.parseColor("#5C4312");
    public static final int WARN_BG = Color.parseColor("#EBDAB6");
    public static final int WARN_BORDER = Color.parseColor("#DEC798");

    public static final int SAGE_TEXT = Color.parseColor("#2B4B2F");
    public static final int SAGE_BG = Color.parseColor("#DAE6D9");
    public static final int SAGE_BORDER = Color.parseColor("#C2D5C0");

    public static final int DANGER = Color.parseColor("#C44D36");
    public static final int DANGER_BG = Color.parseColor("#F9E9E5");
    public static final int DANGER_BORDER = Color.parseColor("#E5BDB3");

    public static final int INFO_TEXT = Color.parseColor("#5C4312");
    public static final int INFO_BG = Color.parseColor("#F4ECE0");
    public static final int INFO_BORDER = Color.parseColor("#E1D3BD");

    public static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    public static void applyTabular(TextView tv) {
        tv.setFontFeatureSettings("tnum");
    }

    public static GradientDrawable roundRect(Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0) {
            gd.setStroke(Math.max(1, dp(ctx, strokeDp)), strokeColor);
        }
        return gd;
    }

    public static GradientDrawable topRoundRect(Context ctx, int fillColor, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        float r = dp(ctx, radiusDp);
        gd.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return gd;
    }

    public static GradientDrawable heroGradient(Context ctx, float radiusDp) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{PRIMARY, PRIMARY_2}
        );
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(dp(ctx, radiusDp));
        return gd;
    }

    public static GradientDrawable circle(int fillColor, int strokeColor, int strokePx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(fillColor);
        if (strokePx > 0) gd.setStroke(strokePx, strokeColor);
        return gd;
    }

    public static Drawable ripple(Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp, int rippleColor) {
        GradientDrawable content = roundRect(ctx, fillColor, strokeColor, strokeDp, radiusDp);
        GradientDrawable mask = roundRect(ctx, Color.WHITE, Color.TRANSPARENT, 0, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public static Drawable cardRipple(Context ctx) {
        return ripple(ctx, SURFACE, BORDER, 1f, 14f, Color.parseColor("#141E2421"));
    }

    public static TextView makeText(Context ctx, String text, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.BOLD) : Typeface.create("sans-serif", Typeface.NORMAL));
        return tv;
    }

    public static TextView makeBadge(Context ctx, String text, int textColor, int bgColor, int borderColor, boolean tabular) {
        TextView tv = makeText(ctx, text, 11f, textColor, true);
        if (tabular) applyTabular(tv);
        tv.setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3));
        tv.setBackground(roundRect(ctx, bgColor, borderColor, borderColor == Color.TRANSPARENT ? 0f : 1f, 7f));
        tv.setSingleLine(true);
        return tv;
    }

    public static TextView makeButton(Context ctx, String label, int bgColor, int textColor, int strokeColor, float heightDp, float radiusDp) {
        TextView btn = makeText(ctx, label, 13.5f, textColor, true);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(ctx, heightDp));
        btn.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));
        int rip = (Color.luminance(bgColor) < 0.45f)
                ? Color.parseColor("#33FFFFFF")
                : Color.parseColor("#180F172A");
        btn.setBackground(ripple(ctx, bgColor, strokeColor, strokeColor == Color.TRANSPARENT ? 0f : 1f, radiusDp, rip));
        btn.setClickable(true);
        btn.setFocusable(true);
        return btn;
    }

    public static TextView makeSmallButton(Context ctx, String label, int bgColor, int textColor, int strokeColor) {
        TextView btn = makeText(ctx, label, 12f, textColor, true);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(ctx, 36));
        btn.setPadding(dp(ctx, 9), dp(ctx, 6), dp(ctx, 9), dp(ctx, 6));
        int rip = (Color.luminance(bgColor) < 0.45f)
                ? Color.parseColor("#33FFFFFF")
                : Color.parseColor("#180F172A");
        btn.setBackground(ripple(ctx, bgColor, strokeColor, strokeColor == Color.TRANSPARENT ? 0f : 1f, 9f, rip));
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setSingleLine(true);
        return btn;
    }

    public static View makeDivider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(BORDER);
        return v;
    }

    public static void hapticTap(Context ctx) {
        vibrate(ctx, 14, 70);
    }

    public static void hapticSuccess(Context ctx) {
        vibrate(ctx, 28, 160);
    }

    @SuppressWarnings("deprecation")
    public static void hapticError(Context ctx) {
        try {
            Vibrator vib = getVibrator(ctx);
            if (vib == null || !vib.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) {
                vib.vibrate(VibrationEffect.createWaveform(new long[]{0, 35, 45, 35}, -1));
            } else {
                vib.vibrate(new long[]{0, 35, 45, 35}, -1);
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private static void vibrate(Context ctx, long ms, int amplitude) {
        try {
            Vibrator vib = getVibrator(ctx);
            if (vib == null || !vib.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) {
                vib.vibrate(VibrationEffect.createOneShot(ms, amplitude));
            } else {
                vib.vibrate(ms);
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private static Vibrator getVibrator(Context ctx) {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager vm = (VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                return vm != null ? vm.getDefaultVibrator() : null;
            }
            return (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        } catch (Throwable t) {
            return null;
        }
    }
}
