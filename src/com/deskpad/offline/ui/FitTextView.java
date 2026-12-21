package com.deskpad.offline.ui;

import android.content.Context;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * Single-line auto-shrinking TextView (API 24+ safe, zero AndroidX).
 * Guarantees ₹ totals, hero balances, and pill labels NEVER wrap awkwardly
 * or clip on narrow screens (e.g., 360dp width or large font scales).
 * Gracefully ellipsizes if text still exceeds width at minTextSizeSp.
 */
public final class FitTextView extends TextView {
    private float maxTextSizePx;
    private float minTextSizePx;
    private int lastMeasuredWidth = -1;

    public FitTextView(Context context, float maxSp, float minSp) {
        super(context);
        this.maxTextSizePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, maxSp, getResources().getDisplayMetrics());
        this.minTextSizePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, minSp, getResources().getDisplayMetrics());
        setSingleLine(true);
        setMaxLines(1);
        setEllipsize(TextUtils.TruncateAt.END);
        setTextSize(TypedValue.COMPLEX_UNIT_PX, maxTextSizePx);
    }

    public void setMaxMinSp(float maxSp, float minSp) {
        this.maxTextSizePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, maxSp, getResources().getDisplayMetrics());
        this.minTextSizePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, minSp, getResources().getDisplayMetrics());
        lastMeasuredWidth = -1;
        requestLayout();
    }

    @Override
    protected void onTextChanged(CharSequence text, int start, int lengthBefore, int lengthAfter) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter);
        lastMeasuredWidth = -1;
        if (getWidth() > 0) {
            fitNow(getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight());
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int mode = MeasureSpec.getMode(widthMeasureSpec);
        int size = MeasureSpec.getSize(widthMeasureSpec);
        if (mode != MeasureSpec.UNSPECIFIED && size > 0) {
            int maxW = getMaxWidth();
            int effectiveW = (maxW > 0 && maxW < Integer.MAX_VALUE) ? Math.min(size, maxW) : size;
            int avail = effectiveW - getCompoundPaddingLeft() - getCompoundPaddingRight();
            if (avail > 0) {
                fitNow(avail);
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw && w > 0) {
            fitNow(w - getCompoundPaddingLeft() - getCompoundPaddingRight());
        }
    }

    private void fitNow(int availPx) {
        if (availPx <= 0) return;
        CharSequence cs = getText();
        if (cs == null || cs.length() == 0) return;
        String text = cs.toString();

        TextPaint tp = new TextPaint(getPaint());
        float hi = maxTextSizePx;
        float lo = minTextSizePx;

        tp.setTextSize(hi);
        if (tp.measureText(text) <= availPx) {
            if (Math.abs(getTextSize() - hi) > 0.5f) {
                super.setTextSize(TypedValue.COMPLEX_UNIT_PX, hi);
            }
            lastMeasuredWidth = availPx;
            return;
        }

        // Binary search the largest font size that fits cleanly inside availPx
        float best = lo;
        for (int i = 0; i < 8; i++) {
            float mid = (lo + hi) * 0.5f;
            tp.setTextSize(mid);
            if (tp.measureText(text) <= availPx) {
                best = mid;
                lo = mid;
            } else {
                hi = mid;
            }
        }
        if (Math.abs(getTextSize() - best) > 0.5f) {
            super.setTextSize(TypedValue.COMPLEX_UNIT_PX, best);
        }
        lastMeasuredWidth = availPx;
    }
}
