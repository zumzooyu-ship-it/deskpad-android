package com.deskpad.offline.ui;

import android.content.Context;
import android.text.TextPaint;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * Single-line TextView that cleanly shrinks its font size down to minSp whenever
 * text would exceed available width — works reliably on ALL API levels (24–35)
 * so rupee totals never clip or show "...".
 */
public final class FitTextView extends TextView {
    private float maxTextSizePx;
    private float minTextSizePx;
    private boolean fitting = false;

    public FitTextView(Context context, float maxSp, float minSp) {
        super(context);
        this.maxTextSizePx = spToPx(context, maxSp);
        this.minTextSizePx = spToPx(context, minSp);
        setSingleLine(true);
        setMaxLines(1);
        setEllipsize(null);
        setTextSize(TypedValue.COMPLEX_UNIT_PX, maxTextSizePx);
    }

    public void setFitRangeSp(float maxSp, float minSp) {
        this.maxTextSizePx = spToPx(getContext(), maxSp);
        this.minTextSizePx = spToPx(getContext(), minSp);
        refit(getWidth());
    }

    private static float spToPx(Context context, float sp) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, sp, context.getResources().getDisplayMetrics());
    }

    private void refit(int totalWidth) {
        if (fitting || totalWidth <= 0) return;
        CharSequence cs = getText();
        if (cs == null || cs.length() == 0) return;
        int avail = totalWidth - getPaddingLeft() - getPaddingRight() - 2;
        if (avail <= 0) return;

        fitting = true;
        try {
            String text = cs.toString();
            TextPaint tp = new TextPaint(getPaint());
            tp.setTextSize(maxTextSizePx);
            if (tp.measureText(text) <= avail) {
                if (Math.abs(getTextSize() - maxTextSizePx) > 0.5f) {
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, maxTextSizePx);
                }
                return;
            }
            float lo = minTextSizePx;
            float hi = maxTextSizePx;
            for (int i = 0; i < 8 && (hi - lo) > 0.5f; i++) {
                float mid = (lo + hi) * 0.5f;
                tp.setTextSize(mid);
                if (tp.measureText(text) <= avail) lo = mid;
                else hi = mid;
            }
            if (Math.abs(getTextSize() - lo) > 0.5f) {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, lo);
            }
        } finally {
            fitting = false;
        }
    }

    @Override
    protected void onTextChanged(CharSequence text, int start, int lengthBefore, int lengthAfter) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter);
        if (!fitting && getWidth() > 0) {
            refit(getWidth());
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw) refit(w);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int mode = MeasureSpec.getMode(widthMeasureSpec);
        int size = MeasureSpec.getSize(widthMeasureSpec);
        if ((mode == MeasureSpec.EXACTLY || mode == MeasureSpec.AT_MOST) && size > 0) {
            refit(size);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
