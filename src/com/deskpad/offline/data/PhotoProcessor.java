package com.deskpad.offline.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.Base64;
import android.util.LruCache;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * On-device slip photo processor:
 *  - Memory-safe downsampling (handles 48MP+ camera photos cleanly)
 *  - EXIF orientation auto-fix
 *  - Adaptive High-Contrast B&W Document Mode (sharpens blue/grey carbon copy ink)
 *  - Adaptive JPEG quality loop targeting ~80-120 KB per slip
 *  - Thumbnail LRU cache so scrolling 100+ bills stays 60-120fps
 *  - Sample slip canvas generator (purely local, crisp handwritten-style backup slip)
 */
public final class PhotoProcessor {
    private PhotoProcessor() {}

    public static final int MAX_DIM_DEFAULT = 1200;
    public static final int TARGET_MAX_BYTES = 125 * 1024; // ~125 KB ceiling for crisp 80-120 KB slips
    private static final int THUMB_PX = 160;

    private static final LruCache<String, Bitmap> THUMB_CACHE = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    public static final class ProcessedPhoto {
        public final byte[] jpegBytes;
        public final int width;
        public final int height;

        public ProcessedPhoto(byte[] jpegBytes, int width, int height) {
            this.jpegBytes = jpegBytes;
            this.width = width;
            this.height = height;
        }
    }

    public static void clearThumbCache() {
        THUMB_CACHE.evictAll();
    }

    public static void evictThumb(String fileName) {
        if (fileName == null) return;
        for (int rot = 0; rot < 360; rot += 90) {
            THUMB_CACHE.remove(fileName + "@" + rot);
        }
    }

    public static Bitmap loadThumbnail(File photoFile, int rotationDeg) {
        if (photoFile == null || !photoFile.exists()) return null;
        try {
            int rot = normalizeRot(rotationDeg);
            String key = photoFile.getName() + "@" + rot;
            Bitmap cached = THUMB_CACHE.get(key);
            if (cached != null && !cached.isRecycled()) return cached;

            Bitmap raw = decodeBounded(photoFile, THUMB_PX * 2);
            if (raw == null) return null;
            Bitmap rotated = rotateIfNeeded(raw, rot);
            if (rotated != raw) raw.recycle();

            int w = rotated.getWidth();
            int h = rotated.getHeight();
            int size = Math.min(w, h);
            if (size <= 0) { rotated.recycle(); return null; }
            int x = (w - size) / 2;
            int y = (h - size) / 2;
            Bitmap cropped = Bitmap.createBitmap(rotated, x, y, size, size);
            if (cropped != rotated) rotated.recycle();
            Bitmap scaled = Bitmap.createScaledBitmap(cropped, THUMB_PX, THUMB_PX, true);
            if (scaled != cropped) cropped.recycle();

            THUMB_CACHE.put(key, scaled);
            return scaled;
        } catch (Throwable t) {
            return null;
        }
    }

    public static Bitmap loadFullBitmap(File photoFile, int rotationDeg) {
        if (photoFile == null || !photoFile.exists()) return null;
        try {
            Bitmap raw = decodeBounded(photoFile, 1600);
            if (raw == null) return null;
            int rot = normalizeRot(rotationDeg);
            Bitmap out = rotateIfNeeded(raw, rot);
            if (out != raw) raw.recycle();
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    public static ProcessedPhoto processFromUri(Context ctx, Uri uri, boolean docMode, int extraRotation) throws Exception {
        byte[] rawBytes = readAllBytes(ctx.getContentResolver().openInputStream(uri));
        if (rawBytes == null || rawBytes.length == 0) {
            throw new IllegalArgumentException("Empty image file");
        }
        return processFromBytes(rawBytes, docMode, extraRotation);
    }

    public static ProcessedPhoto processFromBytes(byte[] rawBytes, boolean docMode, int extraRotation) throws Exception {
        int exifRot = readExifRotation(rawBytes);
        Bitmap decoded = decodeBoundedBytes(rawBytes, MAX_DIM_DEFAULT);
        if (decoded == null) throw new IllegalArgumentException("Could not decode image");

        Bitmap oriented = rotateIfNeeded(decoded, normalizeRot(exifRot + extraRotation));
        if (oriented != decoded) decoded.recycle();

        return encodeOptimized(oriented, docMode);
    }

    public static ProcessedPhoto processFromDataUri(String dataUri) {
        if (dataUri == null || dataUri.isEmpty()) return null;
        String lower = dataUri.trim().toLowerCase(Locale.ROOT);
        try {
            if (lower.startsWith("data:image/svg+xml")) {
                // Convert SVG slip exported from HTML prototype into a crisp neutral slip JPEG
                int comma = dataUri.indexOf(',');
                if (comma < 0) return null;
                String meta = dataUri.substring(0, comma).toLowerCase(Locale.ROOT);
                String payload = dataUri.substring(comma + 1);
                String svgText = meta.contains(";base64")
                        ? new String(Base64.decode(payload, Base64.DEFAULT), StandardCharsets.UTF_8)
                        : URLDecoder.decode(payload, "UTF-8");
                return renderFallbackTextSlip(svgText);
            }
            int comma = dataUri.indexOf(',');
            if (comma < 0) return null;
            byte[] bytes = Base64.decode(dataUri.substring(comma + 1), Base64.DEFAULT);
            return processFromBytes(bytes, false, 0);
        } catch (Exception e) {
            return null;
        }
    }

    public static ProcessedPhoto encodeOptimized(Bitmap source, boolean docMode) {
        Bitmap working = scaleMaxDim(source, MAX_DIM_DEFAULT);
        if (working != source) source.recycle();

        if (docMode) {
            Bitmap enhanced = applyAdaptiveDocMode(working);
            working.recycle();
            working = enhanced;
        }

        int quality = docMode ? 70 : 74;
        byte[] best = compressJpeg(working, quality);

        while (best.length > TARGET_MAX_BYTES && quality > 38) {
            quality -= 8;
            best = compressJpeg(working, quality);
        }
        if (best.length > TARGET_MAX_BYTES && Math.max(working.getWidth(), working.getHeight()) > 920) {
            Bitmap smaller = scaleMaxDim(working, 920);
            if (smaller != working) {
                working.recycle();
                working = smaller;
            }
            best = compressJpeg(working, Math.max(38, quality));
        }

        int w = working.getWidth();
        int h = working.getHeight();
        working.recycle();
        return new ProcessedPhoto(best, w, h);
    }

    /**
     * Adaptive high-contrast grayscale document enhancement:
     * computes luminance histogram and stretches 2nd..94th percentile so faint blue
     * carbon-copy writing becomes crisp dark ink while yellowed paper & shadows turn white.
     */
    private static Bitmap applyAdaptiveDocMode(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int total = w * h;
        int[] pixels = new int[total];
        src.getPixels(pixels, 0, w, 0, 0, w, h);

        int[] hist = new int[256];
        int step = total > 300000 ? 4 : 1;
        int sampled = 0;
        for (int i = 0; i < total; i += step) {
            int p = pixels[i];
            int r = (p >> 16) & 0xFF;
            int g = (p >> 8) & 0xFF;
            int b = p & 0xFF;
            // Weight blue slightly less so blue ballpoint/carbon ink darkens cleanly!
            int lum = (int) (0.35f * r + 0.55f * g + 0.10f * b);
            hist[lum]++;
            sampled++;
        }

        int lowTarget = Math.max(1, (int) (sampled * 0.02f));
        int highTarget = Math.max(1, (int) (sampled * 0.90f));
        int cum = 0;
        int low = 0;
        int high = 240;
        for (int v = 0; v < 256; v++) {
            cum += hist[v];
            if (cum >= lowTarget && low == 0) low = v;
            if (cum >= highTarget) { high = v; break; }
        }
        if (high - low < 40) { low = 30; high = 220; }
        float scale = 255.0f / (high - low);

        for (int i = 0; i < total; i++) {
            int p = pixels[i];
            int r = (p >> 16) & 0xFF;
            int g = (p >> 8) & 0xFF;
            int b = p & 0xFF;
            float lum = 0.35f * r + 0.55f * g + 0.10f * b;
            int stretched = (int) ((lum - low) * scale);
            // Slight S-curve boost for sharp handwriting
            int boosted = (int) ((stretched - 128) * 1.18f + 136);
            if (boosted < 0) boosted = 0;
            else if (boosted > 255) boosted = 255;
            pixels[i] = 0xFF000000 | (boosted << 16) | (boosted << 8) | boosted;
        }

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(pixels, 0, w, 0, 0, w, h);
        return out;
    }

    private static byte[] compressJpeg(Bitmap bmp, int quality) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(64 * 1024);
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos);
        return baos.toByteArray();
    }

    private static Bitmap scaleMaxDim(Bitmap src, int maxDim) {
        int w = src.getWidth();
        int h = src.getHeight();
        int longest = Math.max(w, h);
        if (longest <= maxDim) return src;
        float ratio = (float) maxDim / longest;
        int nw = Math.max(1, Math.round(w * ratio));
        int nh = Math.max(1, Math.round(h * ratio));
        return Bitmap.createScaledBitmap(src, nw, nh, true);
    }

    private static Bitmap rotateIfNeeded(Bitmap src, int deg) {
        deg = normalizeRot(deg);
        if (deg == 0) return src;
        Matrix m = new Matrix();
        m.postRotate(deg);
        return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
    }

    public static int normalizeRot(int deg) {
        int r = ((deg % 360) + 360) % 360;
        return (r / 90) * 90;
    }

    private static int readExifRotation(byte[] bytes) {
        try {
            ExifInterface exif = new ExifInterface(new ByteArrayInputStream(bytes));
            int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90: return 90;
                case ExifInterface.ORIENTATION_ROTATE_180: return 180;
                case ExifInterface.ORIENTATION_ROTATE_270: return 270;
                default: return 0;
            }
        } catch (Exception e) {
            return 0;
        }
    }

    private static Bitmap decodeBounded(File file, int maxDim) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap decodeBoundedBytes(byte[] bytes, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        int sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    private static int computeInSampleSize(int w, int h, int maxDim) {
        int sample = 1;
        int longest = Math.max(w, h);
        while (longest / (sample * 2) >= maxDim) {
            sample *= 2;
        }
        return sample;
    }

    public static byte[] readAllBytes(InputStream is) throws Exception {
        if (is == null) return new byte[0];
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
            return baos.toByteArray();
        } finally {
            try { is.close(); } catch (Exception ignored) {}
        }
    }

    /** Generate crisp sample duplicate carbon-copy slip JPEG for demo data. */
    public static byte[] renderSampleSlipJpeg(
            String challanNo,
            String party,
            String city,
            String dateLabel,
            String[][] items,
            int total,
            int paid
    ) {
        int W = 720;
        int H = paid > 0 ? 640 : 540;
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);

        // Soft paper background
        c.drawColor(Color.parseColor("#EEF2F6"));
        Paint paper = new Paint(Paint.ANTI_ALIAS_FLAG);
        paper.setColor(Color.parseColor("#FFFEFA"));
        RectF sheet = new RectF(18, 18, W - 18, H - 18);
        c.drawRoundRect(sheet, 16, 16, paper);

        Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(3f);
        border.setColor(Color.parseColor("#CBD5E1"));
        c.drawRoundRect(sheet, 16, 16, border);

        // Binder punch holes
        Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
        hole.setColor(Color.parseColor("#E2E8F0"));
        c.drawCircle(42, H * 0.36f, 11, hole);
        c.drawCircle(42, H * 0.66f, 11, hole);

        // Perforated left stub line
        Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        rule.setColor(Color.parseColor("#BFDBFE"));
        rule.setStrokeWidth(2f);
        c.drawLine(68, 22, 68, H - 22, rule);

        // Ink paints (classic blue carbon ink)
        Paint inkBold = new Paint(Paint.ANTI_ALIAS_FLAG);
        inkBold.setColor(Color.parseColor("#1E3A8A"));
        inkBold.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        inkBold.setTextSize(30f);

        Paint inkMono = new Paint(Paint.ANTI_ALIAS_FLAG);
        inkMono.setColor(Color.parseColor("#1E3A8A"));
        inkMono.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL));
        inkMono.setTextSize(25f);

        Paint inkTitle = new Paint(Paint.ANTI_ALIAS_FLAG);
        inkTitle.setColor(Color.parseColor("#1E3A8A"));
        inkTitle.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        inkTitle.setTextSize(34f);
        inkTitle.setTextAlign(Paint.Align.CENTER);

        Paint inkSub = new Paint(Paint.ANTI_ALIAS_FLAG);
        inkSub.setColor(Color.parseColor("#475569"));
        inkSub.setTextSize(24f);
        inkSub.setTextAlign(Paint.Align.CENTER);

        // Header
        c.drawText("#" + challanNo, 88, 78, inkBold);
        inkMono.setTextAlign(Paint.Align.RIGHT);
        c.drawText(dateLabel, W - 46, 78, inkMono);
        inkMono.setTextAlign(Paint.Align.LEFT);

        float centerX = (68 + W - 18) / 2f;
        c.drawText(party, centerX, 134, inkTitle);
        c.drawText(city, centerX, 168, inkSub);

        rule.setStrokeWidth(2.5f);
        c.drawLine(86, 192, W - 42, 192, rule);

        // Items + faint notebook lines
        Paint faint = new Paint();
        faint.setColor(Color.parseColor("#E0E7FF"));
        faint.setStrokeWidth(1.5f);
        float y = 248;
        for (String[] row : items) {
            c.drawText(row[0], 90, y, inkMono);
            inkMono.setTextAlign(Paint.Align.RIGHT);
            c.drawText(row[1], W - 208, y, inkMono);
            c.drawText(row[2], W - 46, y, inkMono);
            inkMono.setTextAlign(Paint.Align.LEFT);
            c.drawLine(86, y + 16, W - 42, y + 16, faint);
            y += 56;
        }

        float totalY = Math.max(y + 24, 434);
        c.drawLine(86, totalY - 40, W - 42, totalY - 40, rule);
        c.drawText("TOTAL", 90, totalY, inkBold);
        inkBold.setTextAlign(Paint.Align.RIGHT);
        c.drawText("Rs. " + String.format(Locale.US, "%,d", total) + "/-", W - 46, totalY, inkBold);
        inkBold.setTextAlign(Paint.Align.LEFT);

        if (paid > 0) {
            Paint amber = new Paint(inkBold);
            amber.setColor(Color.parseColor("#B45309"));
            amber.setTextSize(26f);
            c.drawText("PAID PART", 90, totalY + 52, amber);
            amber.setTextAlign(Paint.Align.RIGHT);
            c.drawText("- " + String.format(Locale.US, "%,d", paid), W - 46, totalY + 52, amber);

            c.drawLine(86, totalY + 74, W - 42, totalY + 74, rule);

            Paint dark = new Paint(inkBold);
            dark.setColor(Color.parseColor("#0F172A"));
            dark.setTextSize(32f);
            c.drawText("BALANCE", 90, totalY + 120, dark);
            dark.setTextAlign(Paint.Align.RIGHT);
            c.drawText("Rs. " + String.format(Locale.US, "%,d", total - paid) + "/-", W - 46, totalY + 120, dark);
        }

        // Subtle watermark label
        Paint wm = new Paint(Paint.ANTI_ALIAS_FLAG);
        wm.setColor(Color.parseColor("#94A3B8"));
        wm.setTextSize(18f);
        c.drawText("CARBON COPY BACKUP • SAMPLE SLIP", 90, H - 36, wm);

        byte[] out = compressJpeg(bmp, 78);
        bmp.recycle();
        return out;
    }

    private static ProcessedPhoto renderFallbackTextSlip(String svgText) {
        // Extract visible <text> lines safely when importing HTML prototype SVG slips
        java.util.List<String> lines = new java.util.ArrayList<>();
        int idx = 0;
        while ((idx = svgText.indexOf("<text", idx)) >= 0) {
            int gt = svgText.indexOf('>', idx);
            if (gt < 0) break;
            int end = svgText.indexOf("</text>", gt);
            if (end <= gt) break;
            String txt = svgText.substring(gt + 1, end).trim()
                    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">");
            if (!txt.isEmpty()) lines.add(txt);
            idx = end + 7;
        }
        Bitmap bmp = Bitmap.createBitmap(640, Math.max(420, 120 + lines.size() * 40), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.WHITE);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.parseColor("#1E3A8A"));
        p.setTypeface(Typeface.MONOSPACE);
        p.setTextSize(26f);
        float y = 64f;
        for (String l : lines) {
            c.drawText(l, 36f, y, p);
            y += 40f;
        }
        byte[] bytes = compressJpeg(bmp, 76);
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        bmp.recycle();
        return new ProcessedPhoto(bytes, w, h);
    }
}
