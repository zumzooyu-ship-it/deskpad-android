package com.deskpad.offline.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/**
 * Full-screen slip photo viewer supporting pinch-to-zoom (1x..5x),
 * double-tap zoom toggle, bounded drag pan, and button-driven zoom controls.
 */
public final class ZoomImageView extends ImageView {
    private static final float MIN_SCALE = 1.0f;
    private static final float MAX_SCALE = 5.0f;

    private final Matrix drawMatrix = new Matrix();
    private final float[] vals = new float[9];

    private float baseScale = 1f;
    private float userScale = 1f;
    private int bmpW = 0;
    private int bmpH = 0;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private final PointF lastDrag = new PointF();
    private boolean isDragging = false;

    public ZoomImageView(Context context) {
        super(context);
        setScaleType(ScaleType.MATRIX);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float factor = d.getScaleFactor();
                applyScaleFactor(factor, d.getFocusX(), d.getFocusY());
                return true;
            }
        });

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (userScale > 1.4f) {
                    resetZoom();
                } else {
                    applyScaleFactor(2.5f / userScale, e.getX(), e.getY());
                }
                return true;
            }
        });
    }

    @Override
    public void setImageBitmap(Bitmap bm) {
        super.setImageBitmap(bm);
        if (bm != null) {
            bmpW = bm.getWidth();
            bmpH = bm.getHeight();
        } else {
            bmpW = 0;
            bmpH = 0;
        }
        post(this::fitToView);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (bmpW > 0 && bmpH > 0) fitToView();
    }

    public void fitToView() {
        int vw = getWidth();
        int vh = getHeight();
        if (vw <= 0 || vh <= 0 || bmpW <= 0 || bmpH <= 0) return;

        float sx = (float) vw / bmpW;
        float sy = (float) vh / bmpH;
        baseScale = Math.min(sx, sy);
        userScale = 1f;

        drawMatrix.reset();
        drawMatrix.postScale(baseScale, baseScale);
        float dx = (vw - bmpW * baseScale) / 2f;
        float dy = (vh - bmpH * baseScale) / 2f;
        drawMatrix.postTranslate(dx, dy);
        setImageMatrix(drawMatrix);
    }

    public void resetZoom() {
        fitToView();
    }

    public void zoomBy(float factor) {
        applyScaleFactor(factor, getWidth() / 2f, getHeight() / 2f);
    }

    private void applyScaleFactor(float factor, float pivotX, float pivotY) {
        if (bmpW <= 0 || bmpH <= 0 || Float.isNaN(factor) || Float.isInfinite(factor) || factor <= 0f) return;
        float target = Math.max(MIN_SCALE, Math.min(MAX_SCALE, userScale * factor));
        float actualFactor = target / userScale;
        userScale = target;
        drawMatrix.postScale(actualFactor, actualFactor, pivotX, pivotY);
        clampTranslation();
        setImageMatrix(drawMatrix);
    }

    private void clampTranslation() {
        int vw = getWidth();
        int vh = getHeight();
        RectF r = new RectF(0, 0, bmpW, bmpH);
        drawMatrix.mapRect(r);

        float dx = 0f;
        float dy = 0f;
        if (r.width() <= vw) {
            dx = (vw - r.width()) / 2f - r.left;
        } else {
            if (r.left > 0) dx = -r.left;
            else if (r.right < vw) dx = vw - r.right;
        }
        if (r.height() <= vh) {
            dy = (vh - r.height()) / 2f - r.top;
        } else {
            if (r.top > 0) dy = -r.top;
            else if (r.bottom < vh) dy = vh - r.bottom;
        }
        drawMatrix.postTranslate(dx, dy);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastDrag.set(event.getX(), event.getY());
                isDragging = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (isDragging && !scaleDetector.isInProgress() && userScale > 1.02f) {
                    float dx = event.getX() - lastDrag.x;
                    float dy = event.getY() - lastDrag.y;
                    drawMatrix.postTranslate(dx, dy);
                    clampTranslation();
                    setImageMatrix(drawMatrix);
                }
                lastDrag.set(event.getX(), event.getY());
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_UP:
                isDragging = false;
                break;
        }
        return true;
    }

    public int getZoomPercent() {
        return Math.round(userScale * 100f);
    }
}
