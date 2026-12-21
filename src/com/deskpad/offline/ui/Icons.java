package com.deskpad.offline.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Razor-sharp procedural vector icons (24x24 viewport) — zero font glyph bugs, zero external assets.
 */
public final class Icons {
    private Icons() {}

    public enum Kind {
        DOC, BOOK, CASH_NOTE, LOCK, FINGERPRINT, FOLDER, CHECKLIST, SEARCH, PLUS, USERS, SYNC, EDIT,
        CLOSE, CAMERA, GALLERY, SHARE, DOWNLOAD, UPLOAD, TRASH,
        ROTATE, ZOOM_IN, ZOOM_OUT, CHECK, ARROW_RIGHT, CHEVRON_RIGHT
    }

    public static Drawable create(Context ctx, Kind kind, int color, float sizeDp) {
        return create(ctx, kind, color, sizeDp, 2.0f);
    }

    public static Drawable create(Context ctx, Kind kind, int color, float sizeDp, float strokeWidth) {
        int px = Theme.dp(ctx, sizeDp);
        IconDrawable d = new IconDrawable(kind, color, px, strokeWidth);
        d.setBounds(0, 0, px, px);
        return d;
    }

    private static final class IconDrawable extends Drawable {
        private final Kind kind;
        private final int sizePx;
        private final Paint p;
        private final Paint fill;

        IconDrawable(Kind kind, int color, int sizePx, float strokeWidth) {
            this.kind = kind;
            this.sizePx = sizePx;
            this.p = new Paint(Paint.ANTI_ALIAS_FLAG);
            this.p.setColor(color);
            this.p.setStyle(Paint.Style.STROKE);
            this.p.setStrokeWidth(strokeWidth);
            this.p.setStrokeCap(Paint.Cap.ROUND);
            this.p.setStrokeJoin(Paint.Join.ROUND);

            this.fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            this.fill.setColor(color);
            this.fill.setStyle(Paint.Style.FILL);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            canvas.save();
            canvas.translate(b.left, b.top);
            float sx = b.width() / 24f;
            float sy = b.height() / 24f;
            canvas.scale(sx, sy);

            switch (kind) {
                case DOC: {
                    Path doc = new Path();
                    doc.moveTo(14, 2); doc.lineTo(6, 2);
                    doc.quadTo(4, 2, 4, 4); doc.lineTo(4, 20);
                    doc.quadTo(4, 22, 6, 22); doc.lineTo(18, 22);
                    doc.quadTo(20, 22, 20, 20); doc.lineTo(20, 8); doc.close();
                    canvas.drawPath(doc, p);
                    Path fold = new Path();
                    fold.moveTo(14, 2); fold.lineTo(14, 8); fold.lineTo(20, 8);
                    canvas.drawPath(fold, p);
                    canvas.drawLine(8, 13, 16, 13, p);
                    canvas.drawLine(8, 17, 14, 17, p);
                    break;
                }
                case BOOK: {
                    canvas.drawRoundRect(new RectF(4.5f, 3, 19.5f, 21), 2f, 2f, p);
                    canvas.drawLine(8, 3, 8, 21, p);
                    canvas.drawLine(11.5f, 8.5f, 16.5f, 8.5f, p);
                    canvas.drawLine(11.5f, 12.5f, 16.5f, 12.5f, p);
                    break;
                }
                case CASH_NOTE: {
                    canvas.drawRoundRect(new RectF(2.5f, 6.5f, 21.5f, 17.5f), 2f, 2f, p);
                    canvas.drawCircle(12, 12, 2.6f, p);
                    canvas.drawCircle(6, 12, 0.8f, fill);
                    canvas.drawCircle(18, 12, 0.8f, fill);
                    break;
                }
                case LOCK: {
                    canvas.drawRoundRect(new RectF(4, 11, 20, 21), 2.5f, 2.5f, p);
                    canvas.drawArc(new RectF(7.5f, 3.5f, 16.5f, 12.5f), 180, 180, false, p);
                    canvas.drawLine(7.5f, 8, 7.5f, 11, p);
                    canvas.drawLine(16.5f, 8, 16.5f, 11, p);
                    canvas.drawCircle(12, 16, 1.1f, fill);
                    break;
                }
                case FINGERPRINT: {
                    canvas.drawArc(new RectF(4.5f, 3.5f, 19.5f, 18.5f), 195, 150, false, p);
                    canvas.drawArc(new RectF(6.5f, 6f, 17.5f, 18f), 190, 165, false, p);
                    canvas.drawArc(new RectF(8.8f, 8.6f, 15.2f, 16.8f), 185, 175, false, p);
                    canvas.drawLine(12, 11.5f, 12, 16.8f, p);
                    canvas.drawArc(new RectF(7.2f, 12.5f, 13.8f, 21f), 15, 105, false, p);
                    canvas.drawArc(new RectF(10.5f, 11f, 16.8f, 20.5f), -10, 95, false, p);
                    break;
                }
                case FOLDER: {
                    Path fol = new Path();
                    fol.moveTo(3, 7); fol.quadTo(3, 5, 5, 5);
                    fol.lineTo(9.5f, 5); fol.lineTo(11.5f, 7.5f);
                    fol.lineTo(19, 7.5f); fol.quadTo(21, 7.5f, 21, 9.5f);
                    fol.lineTo(21, 17.5f); fol.quadTo(21, 19.5f, 19, 19.5f);
                    fol.lineTo(5, 19.5f); fol.quadTo(3, 19.5f, 3, 17.5f);
                    fol.close();
                    canvas.drawPath(fol, p);
                    break;
                }
                case CHECKLIST: {
                    Path tick = new Path();
                    tick.moveTo(9, 11); tick.lineTo(12, 14); tick.lineTo(21, 5);
                    canvas.drawPath(tick, p);
                    Path box = new Path();
                    box.moveTo(20, 12); box.lineTo(20, 19);
                    box.quadTo(20, 21, 18, 21); box.lineTo(6, 21);
                    box.quadTo(4, 21, 4, 19); box.lineTo(4, 6);
                    box.quadTo(4, 4, 6, 4); box.lineTo(15, 4);
                    canvas.drawPath(box, p);
                    break;
                }
                case SEARCH: {
                    canvas.drawCircle(11, 11, 7, p);
                    canvas.drawLine(16.2f, 16.2f, 20.5f, 20.5f, p);
                    break;
                }
                case PLUS: {
                    canvas.drawLine(12, 5, 12, 19, p);
                    canvas.drawLine(5, 12, 19, 12, p);
                    break;
                }
                case USERS: {
                    canvas.drawCircle(9.5f, 8, 3.6f, p);
                    canvas.drawArc(new RectF(3, 14.5f, 16, 25), 180, 180, false, p);
                    canvas.drawArc(new RectF(13.5f, 4.8f, 18.8f, 11.2f), -70, 140, false, p);
                    canvas.drawArc(new RectF(16.5f, 14.5f, 23, 25), 210, 130, false, p);
                    break;
                }
                case SYNC: {
                    canvas.drawArc(new RectF(4, 4, 20, 20), 210, 120, false, p);
                    Path a1 = new Path();
                    a1.moveTo(18.5f, 4.5f); a1.lineTo(19, 8.8f); a1.lineTo(14.8f, 8.3f);
                    canvas.drawPath(a1, p);
                    canvas.drawArc(new RectF(4, 4, 20, 20), 30, 120, false, p);
                    Path a2 = new Path();
                    a2.moveTo(5.5f, 19.5f); a2.lineTo(5, 15.2f); a2.lineTo(9.2f, 15.7f);
                    canvas.drawPath(a2, p);
                    break;
                }
                case EDIT: {
                    Path pen = new Path();
                    pen.moveTo(16.5f, 3.5f); pen.lineTo(20.5f, 7.5f);
                    pen.lineTo(9, 19); pen.lineTo(4, 20); pen.lineTo(5, 15); pen.close();
                    canvas.drawPath(pen, p);
                    canvas.drawLine(14, 6, 18, 10, p);
                    break;
                }
                case CLOSE: {
                    canvas.drawLine(6.5f, 6.5f, 17.5f, 17.5f, p);
                    canvas.drawLine(17.5f, 6.5f, 6.5f, 17.5f, p);
                    break;
                }
                case CAMERA: {
                    Path cam = new Path();
                    cam.moveTo(3, 8); cam.quadTo(3, 6.5f, 4.5f, 6.5f);
                    cam.lineTo(7.5f, 6.5f); cam.lineTo(9, 4); cam.lineTo(15, 4); cam.lineTo(16.5f, 6.5f);
                    cam.lineTo(19.5f, 6.5f); cam.quadTo(21, 6.5f, 21, 8);
                    cam.lineTo(21, 18); cam.quadTo(21, 19.5f, 19.5f, 19.5f);
                    cam.lineTo(4.5f, 19.5f); cam.quadTo(3, 19.5f, 3, 18); cam.close();
                    canvas.drawPath(cam, p);
                    canvas.drawCircle(12, 13, 3.5f, p);
                    break;
                }
                case GALLERY: {
                    canvas.drawRoundRect(new RectF(3.5f, 4.5f, 20.5f, 19.5f), 2.5f, 2.5f, p);
                    canvas.drawCircle(8.5f, 9.5f, 1.5f, fill);
                    Path mtn = new Path();
                    mtn.moveTo(4.5f, 18); mtn.lineTo(10, 12.5f); mtn.lineTo(14, 16.5f);
                    mtn.lineTo(16.5f, 14); mtn.lineTo(20, 18);
                    canvas.drawPath(mtn, p);
                    break;
                }
                case SHARE: {
                    canvas.drawCircle(18, 5.5f, 2.5f, p);
                    canvas.drawCircle(6, 12, 2.5f, p);
                    canvas.drawCircle(18, 18.5f, 2.5f, p);
                    canvas.drawLine(8.2f, 10.7f, 15.8f, 6.8f, p);
                    canvas.drawLine(8.2f, 13.3f, 15.8f, 17.2f, p);
                    break;
                }
                case DOWNLOAD: {
                    canvas.drawLine(12, 4, 12, 15, p);
                    Path ch = new Path();
                    ch.moveTo(7.5f, 10.5f); ch.lineTo(12, 15); ch.lineTo(16.5f, 10.5f);
                    canvas.drawPath(ch, p);
                    canvas.drawLine(5, 19.5f, 19, 19.5f, p);
                    break;
                }
                case UPLOAD: {
                    canvas.drawLine(12, 15, 12, 4, p);
                    Path ch = new Path();
                    ch.moveTo(7.5f, 8.5f); ch.lineTo(12, 4); ch.lineTo(16.5f, 8.5f);
                    canvas.drawPath(ch, p);
                    canvas.drawLine(5, 19.5f, 19, 19.5f, p);
                    break;
                }
                case TRASH: {
                    canvas.drawLine(4, 6.5f, 20, 6.5f, p);
                    canvas.drawLine(9, 6.5f, 9, 4.5f, p);
                    canvas.drawLine(9, 4.5f, 15, 4.5f, p);
                    canvas.drawLine(15, 4.5f, 15, 6.5f, p);
                    Path body = new Path();
                    body.moveTo(6.5f, 6.5f); body.lineTo(7.5f, 19.5f);
                    body.quadTo(7.6f, 20.5f, 8.6f, 20.5f); body.lineTo(15.4f, 20.5f);
                    body.quadTo(16.4f, 20.5f, 16.5f, 19.5f); body.lineTo(17.5f, 6.5f);
                    canvas.drawPath(body, p);
                    canvas.drawLine(10, 10.5f, 10, 16.5f, p);
                    canvas.drawLine(14, 10.5f, 14, 16.5f, p);
                    break;
                }
                case ROTATE: {
                    canvas.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), -35, 290, false, p);
                    Path arr = new Path();
                    arr.moveTo(19, 4); arr.lineTo(19.5f, 9.2f); arr.lineTo(14.3f, 8.7f);
                    canvas.drawPath(arr, p);
                    break;
                }
                case ZOOM_IN: {
                    canvas.drawCircle(11, 11, 7, p);
                    canvas.drawLine(16.2f, 16.2f, 20.5f, 20.5f, p);
                    canvas.drawLine(11, 8, 11, 14, p);
                    canvas.drawLine(8, 11, 14, 11, p);
                    break;
                }
                case ZOOM_OUT: {
                    canvas.drawCircle(11, 11, 7, p);
                    canvas.drawLine(16.2f, 16.2f, 20.5f, 20.5f, p);
                    canvas.drawLine(8, 11, 14, 11, p);
                    break;
                }
                case CHECK: {
                    Path ck = new Path();
                    ck.moveTo(5, 12.5f); ck.lineTo(10, 17.5f); ck.lineTo(19, 7);
                    canvas.drawPath(ck, p);
                    break;
                }
                case ARROW_RIGHT: {
                    canvas.drawLine(5, 12, 18.5f, 12, p);
                    Path ar = new Path();
                    ar.moveTo(13, 6.5f); ar.lineTo(18.8f, 12); ar.lineTo(13, 17.5f);
                    canvas.drawPath(ar, p);
                    break;
                }
                case CHEVRON_RIGHT: {
                    Path ar = new Path();
                    ar.moveTo(9, 6); ar.lineTo(15, 12); ar.lineTo(9, 18);
                    canvas.drawPath(ar, p);
                    break;
                }
            }
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }
        @Override public void setAlpha(int alpha) { p.setAlpha(alpha); fill.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { p.setColorFilter(colorFilter); fill.setColorFilter(colorFilter); }
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
