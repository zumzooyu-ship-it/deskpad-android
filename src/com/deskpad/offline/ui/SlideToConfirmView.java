package com.deskpad.offline.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Tactile Slide-to-Confirm safety slider preventing accidental 1-tap settlements/wipes.
 * Features haptic ticks on grab and threshold crossing, smooth fill track, release hint,
 * spring-back on incomplete drag, disabled state, and parent scroll interception blocking.
 */
public final class SlideToConfirmView extends View {
    public interface Listener {
        void onConfirmed();
    }

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF trackRect = new RectF();
    private final RectF fillRect = new RectF();

    private final int padPx;
    private final int thumbSizePx;
    private final int heightPx;

    private String idleLabel = "Slide right to confirm →";
    private String readyLabel = "Release to confirm";
    private boolean useCheckIcon = false;
    private boolean sliderEnabled = true;

    private float progress = 0f; // 0..1
    private boolean dragging = false;
    private boolean crossedThreshold = false;
    private float startTouchX = 0f;
    private ValueAnimator springAnim;
    private Listener listener;

    public SlideToConfirmView(Context context, boolean checkIcon) {
        super(context);
        this.useCheckIcon = checkIcon;
        this.padPx = Theme.dp(context, 4);
        this.thumbSizePx = Theme.dp(context, 46);
        this.heightPx = Theme.dp(context, 54);

        trackPaint.setColor(Theme.CASH_BG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(2f, Theme.dp(context, 1.5f)));
        borderPaint.setColor(Theme.CASH_BORDER);

        fillPaint.setColor(Color.parseColor("#30143B2C"));
        thumbPaint.setColor(Theme.CASH);

        iconPaint.setColor(Color.WHITE);
        iconPaint.setStyle(Paint.Style.STROKE);
        iconPaint.setStrokeWidth(Theme.dp(context, 2.4f));
        iconPaint.setStrokeCap(Paint.Cap.ROUND);
        iconPaint.setStrokeJoin(Paint.Join.ROUND);

        textPaint.setColor(Theme.CASH);
        textPaint.setTextSize(Theme.dp(context, 13.5f));
        textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);

        setContentDescription(idleLabel);
    }

    public void setLabels(String idle, String ready) {
        this.idleLabel = idle;
        this.readyLabel = ready;
        setContentDescription(idle);
        invalidate();
    }

    public void setSliderEnabled(boolean enabled, String disabledText) {
        this.sliderEnabled = enabled;
        if (!enabled) {
            if (disabledText != null) this.idleLabel = disabledText;
            resetImmediate();
        }
        invalidate();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void resetImmediate() {
        if (springAnim != null) { springAnim.cancel(); springAnim = null; }
        dragging = false;
        crossedThreshold = false;
        progress = 0f;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, heightPx);
    }

    private float maxTravel() {
        return Math.max(1f, getWidth() - thumbSizePx - padPx * 2f);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float radius = h / 2f;

        trackRect.set(1f, 1f, w - 1f, h - 1f);
        trackPaint.setColor(sliderEnabled ? Theme.CASH_BG : Theme.SURFACE_2);
        borderPaint.setColor(sliderEnabled ? (crossedThreshold ? Theme.CASH : Theme.CASH_BORDER) : Theme.BORDER);
        c.drawRoundRect(trackRect, radius, radius, trackPaint);

        // Progress fill
        float thumbLeft = padPx + progress * maxTravel();
        float thumbCenterX = thumbLeft + thumbSizePx / 2f;
        if (sliderEnabled && progress > 0.01f) {
            fillRect.set(1f, 1f, Math.min(w - 1f, thumbCenterX + thumbSizePx * 0.35f), h - 1f);
            fillPaint.setColor(crossedThreshold ? Color.parseColor("#48143B2C") : Color.parseColor("#2A143B2C"));
            c.drawRoundRect(fillRect, radius, radius, fillPaint);
        }

        c.drawRoundRect(trackRect, radius, radius, borderPaint);

        // Auto-fit label inside safe non-overlapping bounds so long ₹ strings never clip!
        String label = (!sliderEnabled || !crossedThreshold) ? idleLabel : readyLabel;
        float marginSide = Theme.dp(getContext(), 12);
        float safeLeft;
        float safeRight;
        if (sliderEnabled && crossedThreshold) {
            safeLeft = marginSide;
            safeRight = Math.max(safeLeft + Theme.dp(getContext(), 40), thumbLeft - Theme.dp(getContext(), 8));
        } else {
            safeLeft = padPx + thumbSizePx + Theme.dp(getContext(), 8);
            safeRight = w - marginSide;
        }
        float availW = Math.max(Theme.dp(getContext(), 40), safeRight - safeLeft);
        float maxPx = Theme.dp(getContext(), 13.5f);
        float minPx = Theme.dp(getContext(), 10.0f);
        float stepPx = Theme.dp(getContext(), 0.5f);
        float chosenPx = maxPx;
        textPaint.setTextSize(chosenPx);
        while (chosenPx > minPx && textPaint.measureText(label) > availW) {
            chosenPx = Math.max(minPx, chosenPx - stepPx);
            textPaint.setTextSize(chosenPx);
        }
        String drawLabel = label;
        if (textPaint.measureText(drawLabel) > availW) {
            drawLabel = TextUtils.ellipsize(drawLabel, new TextPaint(textPaint), availW, TextUtils.TruncateAt.END).toString();
        }
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = (h - fm.ascent - fm.descent) / 2f;
        float textCenterX = (safeLeft + safeRight) / 2f;
        if (!sliderEnabled) {
            textPaint.setColor(Theme.TEXT_LIGHT);
            c.drawText(drawLabel, textCenterX, textY, textPaint);
        } else if (crossedThreshold) {
            textPaint.setColor(Theme.PRIMARY);
            c.drawText(drawLabel, textCenterX, textY, textPaint);
        } else {
            textPaint.setColor(Theme.CASH);
            int alpha = Math.max(40, (int) (255 * (1f - progress * 0.7f)));
            textPaint.setAlpha(alpha);
            c.drawText(drawLabel, textCenterX, textY, textPaint);
            textPaint.setAlpha(255);
        }

        // Thumb circle
        thumbPaint.setColor(sliderEnabled ? Theme.CASH : Theme.BORDER_STRONG);
        float cy = h / 2f;
        float tr = thumbSizePx / 2f;
        c.drawCircle(thumbCenterX, cy, tr, thumbPaint);

        // Thumb glyph (arrow or checkmark)
        float s = Theme.dp(getContext(), 8.5f);
        Path p = new Path();
        if (useCheckIcon || crossedThreshold) {
            p.moveTo(thumbCenterX - s * 0.8f, cy + s * 0.05f);
            p.lineTo(thumbCenterX - s * 0.2f, cy + s * 0.65f);
            p.lineTo(thumbCenterX + s * 0.85f, cy - s * 0.55f);
        } else {
            p.moveTo(thumbCenterX - s * 0.75f, cy);
            p.lineTo(thumbCenterX + s * 0.65f, cy);
            p.moveTo(thumbCenterX + s * 0.1f, cy - s * 0.58f);
            p.lineTo(thumbCenterX + s * 0.7f, cy);
            p.lineTo(thumbCenterX + s * 0.1f, cy + s * 0.58f);
        }
        c.drawPath(p, iconPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!sliderEnabled) return false;
        float x = e.getX();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float thumbLeft = padPx + progress * maxTravel();
                // Require starting on or near the thumb so accidental taps on the right never trigger drag
                if (x <= thumbLeft + thumbSizePx + Theme.dp(getContext(), 20)) {
                    if (springAnim != null) { springAnim.cancel(); springAnim = null; }
                    dragging = true;
                    startTouchX = x - progress * maxTravel();
                    crossedThreshold = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    Theme.hapticTap(getContext());
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!dragging) return false;
                float raw = (x - startTouchX) / maxTravel();
                progress = Math.max(0f, Math.min(1f, raw));
                boolean nowCrossed = progress >= 0.82f;
                if (nowCrossed && !crossedThreshold) {
                    crossedThreshold = true;
                    Theme.hapticTap(getContext());
                } else if (!nowCrossed) {
                    crossedThreshold = false;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!dragging) return false;
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (e.getActionMasked() == MotionEvent.ACTION_UP && progress >= 0.82f) {
                    Theme.hapticSuccess(getContext());
                    Listener cb = listener;
                    resetImmediate();
                    if (cb != null) cb.onConfirmed();
                } else {
                    animateBack();
                }
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private void animateBack() {
        final float start = progress;
        if (start <= 0.01f) {
            resetImmediate();
            return;
        }
        springAnim = ValueAnimator.ofFloat(start, 0f);
        springAnim.setDuration(180);
        springAnim.setInterpolator(new DecelerateInterpolator());
        springAnim.addUpdateListener(a -> {
            progress = (Float) a.getAnimatedValue();
            crossedThreshold = false;
            invalidate();
        });
        springAnim.start();
    }
}
