package com.deskpad.offline.data;

import android.content.Context;
import android.util.Base64;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.core.SnapshotCodec;
import com.deskpad.offline.model.Models;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Atomic on-device storage manager.
 *  - state.json: tiny, atomic write (.tmp -> fsync -> renameTo)
 *  - photos/*.jpg: individual compressed slip images (never bloat state.json!)
 *  - Automatic orphaned photo cleanup
 */
public final class StorageManager {
    private static final String STATE_FILE = "challandesk_state.json";
    private static final String PHOTOS_DIR = "photos";

    private final Context appContext;
    private final File stateFile;
    private final File photosDir;

    public StorageManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.stateFile = new File(appContext.getFilesDir(), STATE_FILE);
        this.photosDir = new File(appContext.getFilesDir(), PHOTOS_DIR);
        if (!photosDir.exists()) photosDir.mkdirs();
    }

    public File getPhotoFile(String fileName) {
        if (fileName == null || fileName.isEmpty()) return null;
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) return null;
        return new File(photosDir, fileName);
    }

    public synchronized String savePhotoBytes(byte[] jpegBytes, String hintId) {
        if (jpegBytes == null || jpegBytes.length == 0) return null;
        if (!photosDir.exists()) photosDir.mkdirs();
        String safe = FormatUtils.sanitizeFileName(hintId != null ? hintId : "slip");
        String fileName = safe + "_" + System.currentTimeMillis() + ".jpg";
        File target = new File(photosDir, fileName);
        File tmp = new File(photosDir, fileName + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(jpegBytes);
            fos.getFD().sync();
        } catch (Exception e) {
            tmp.delete();
            return null;
        }
        if (!tmp.renameTo(target)) {
            tmp.delete();
            return null;
        }
        return fileName;
    }

    public synchronized void deletePhoto(String fileName) {
        File f = getPhotoFile(fileName);
        if (f != null && f.exists()) {
            f.delete();
            PhotoProcessor.evictThumb(fileName);
        }
    }

    public synchronized Models.AppState loadState() {
        if (!stateFile.exists()) {
            // Ship 100% blank on fresh installs — sample data is strictly opt-in!
            Models.AppState fresh = new Models.AppState();
            fresh.isDemo = false;
            fresh.flagSecure = true;
            fresh.autoLock = true;
            fresh.defaultDocMode = true;
            saveState(fresh);
            return fresh;
        }
        try (FileInputStream fis = new FileInputStream(stateFile)) {
            byte[] data = PhotoProcessor.readAllBytes(fis);
            String json = new String(data, StandardCharsets.UTF_8);
            Models.AppState state = SnapshotCodec.decodeState(json);
            List<String> expired = LedgerEngine.purgeExpiredBin(state, System.currentTimeMillis());
            if (!expired.isEmpty()) {
                saveState(state);
                gcOrphanedPhotos(state);
            }
            return state;
        } catch (Exception e) {
            // If file was corrupt, preserve backup copy rather than silently overwriting user data
            try {
                File backup = new File(appContext.getFilesDir(), "state_corrupt_" + System.currentTimeMillis() + ".bak");
                stateFile.renameTo(backup);
            } catch (Exception ignored) {}
            Models.AppState empty = new Models.AppState();
            empty.isDemo = false;
            saveState(empty);
            return empty;
        }
    }

    public synchronized void saveState(Models.AppState snapshot) {
        if (snapshot == null) return;
        // Strictly read-only on snapshot: callers pass state.snapshotCopy() after purging on UI thread.
        String json = SnapshotCodec.encodeState(snapshot);
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        File tmp = new File(appContext.getFilesDir(), STATE_FILE + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(bytes);
            fos.getFD().sync();
        } catch (Exception e) {
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(stateFile)) {
            if (stateFile.exists()) stateFile.delete();
            tmp.renameTo(stateFile);
        }
    }

    /** Deletes any photo file not referenced by active bills or 24h recovery bin. */
    public synchronized void gcOrphanedPhotos(Models.AppState state) {
        if (!photosDir.exists()) return;
        Set<String> keep = new HashSet<>();
        if (state != null) {
            for (Models.Bill b : state.bills) {
                if (b.photoFile != null) keep.add(b.photoFile);
            }
            for (Models.BinEntry e : state.bin) {
                if (e.bill != null && e.bill.photoFile != null) keep.add(e.bill.photoFile);
            }
        }
        File[] files = photosDir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!keep.contains(f.getName())) {
                f.delete();
                PhotoProcessor.evictThumb(f.getName());
            }
        }
    }

    public synchronized void wipeAllPhotos() {
        File[] files = photosDir.listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
        PhotoProcessor.clearThumbCache();
    }

    public long computeVaultSizeBytes() {
        long total = stateFile.exists() ? stateFile.length() : 0L;
        File[] files = photosDir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile()) total += f.length();
            }
        }
        return total;
    }

    public int countStoredPhotos() {
        File[] files = photosDir.listFiles();
        if (files == null) return 0;
        int n = 0;
        for (File f : files) if (f.isFile() && f.getName().endsWith(".jpg")) n++;
        return n;
    }

    public SnapshotCodec.PhotoBridge createPhotoBridge() {
        return new SnapshotCodec.PhotoBridge() {
            @Override
            public String readPhotoAsDataUri(String photoFile) {
                File f = getPhotoFile(photoFile);
                if (f == null || !f.exists()) return null;
                try (FileInputStream fis = new FileInputStream(f)) {
                    byte[] bytes = PhotoProcessor.readAllBytes(fis);
                    return "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP);
                } catch (Exception e) {
                    return null;
                }
            }

            @Override
            public String saveDataUriAsPhoto(String dataUri, String billId) {
                PhotoProcessor.ProcessedPhoto pp = PhotoProcessor.processFromDataUri(dataUri);
                if (pp == null) return null;
                return savePhotoBytes(pp.jpegBytes, billId);
            }
        };
    }

    public File writeExportSnapshotToCache(String fileName, String json) throws Exception {
        File dir = new File(appContext.getCacheDir(), "exports");
        if (!dir.exists()) dir.mkdirs();
        // Clean old cached exports
        File[] old = dir.listFiles();
        if (old != null) {
            for (File f : old) {
                if (System.currentTimeMillis() - f.lastModified() > 3600_000L) f.delete();
            }
        }
        File out = new File(dir, FormatUtils.sanitizeFileName(fileName));
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(json.getBytes(StandardCharsets.UTF_8));
            fos.getFD().sync();
        }
        return out;
    }

    public File createCameraTempFile() {
        File dir = new File(appContext.getCacheDir(), "camera");
        if (!dir.exists()) dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null) {
            for (File f : old) {
                if (System.currentTimeMillis() - f.lastModified() > 3600_000L) f.delete();
            }
        }
        return new File(dir, "capture_" + System.currentTimeMillis() + ".jpg");
    }

    /** Realistic Indian wholesale sample parties with dates relative to today! */
    public Models.AppState createDemoState() {
        Models.AppState st = new Models.AppState();
        st.isDemo = true;
        st.autoLock = true;
        st.defaultDocMode = true;
        long now = System.currentTimeMillis();
        long day = 24L * 60L * 60L * 1000L;

        Models.Bill b1 = makeDemoBill("b_1", "Akif Traders", "Panvel", "515", -9, 11300, 0, Models.TYPE_CASH,
                "16-55-100 Blue, 6 bundles", now - 9 * day);
        try {
            b1.photoFile = savePhotoBytes(PhotoProcessor.renderSampleSlipJpeg("515", "Akif Traders", "Panvel",
                    FormatUtils.formatDateShort(b1.date),
                    new String[][]{
                            {"16-55-100 Blue", "3 bg", "5,120"},
                            {"16-50-100 White", "2 bg", "3,410"},
                            {"Poly Twine Roll", "2 bg", "2,770"}
                    }, 11300, 0), "demo_515");
        } catch (Throwable ignored) {}

        Models.Bill b2 = makeDemoBill("b_2", "Akif Traders", "Panvel", "548", -3, 18500, 0, Models.TYPE_GST,
                "GST Inv #G-204", now - 3 * day);

        Models.Bill b3 = makeDemoBill("b_3", "Azam General", "Jaipur", "32", -32, 33730, 26000, Models.TYPE_CASH,
                "Part cash received", now - 32 * day);
        try {
            b3.photoFile = savePhotoBytes(PhotoProcessor.renderSampleSlipJpeg("32", "Azam General", "Jaipur",
                    FormatUtils.formatDateShort(b3.date),
                    new String[][]{
                            {"20-70-75 Blue", "20 kg", "10,200"},
                            {"16-45-100 Blue", "10 kg", "6,360"},
                            {"23-62-100 Mixed", "20 kg", "17,170"}
                    }, 33730, 26000), "demo_32");
        } catch (Throwable ignored) {}

        Models.Bill b4 = makeDemoBill("b_4", "Abhishek Hardware", "Bhavnagar", "005", -44, 69100, 15000, Models.TYPE_CASH,
                "16-114-121 Double Blue", now - 44 * day);
        try {
            b4.photoFile = savePhotoBytes(PhotoProcessor.renderSampleSlipJpeg("005", "Abhishek Hardware", "Bhavnagar",
                    FormatUtils.formatDateShort(b4.date),
                    new String[][]{
                            {"16-114-121 Dbl", "24 kg", "22,400"},
                            {"23-120-123 Blue", "31 kg", "31,310"},
                            {"8-30-100 Packing", "15 kg", "15,390"}
                    }, 69100, 15000), "demo_005");
        } catch (Throwable ignored) {}

        Models.Bill b5 = makeDemoBill("b_5", "Ezzy Traders", "Padra", "851", -9, 28505, 0, Models.TYPE_CASH,
                "Poly twine 35 kg", now - 9 * day);
        try {
            b5.photoFile = savePhotoBytes(PhotoProcessor.renderSampleSlipJpeg("851", "Ezzy Traders", "Padra",
                    FormatUtils.formatDateShort(b5.date),
                    new String[][]{
                            {"22-114-80 Grey", "10 kg", "5,150"},
                            {"11-35-10 Roll", "10 kg", "11,750"},
                            {"Poly Twine 35", "15 kg", "11,605"}
                    }, 28505, 0), "demo_851");
        } catch (Throwable ignored) {}

        Models.Bill b6 = makeDemoBill("b_6", "Patel Agencies", "Jamnagar", "519", -12, 62750, 0, Models.TYPE_GST,
                "Monthly GST dispatch", now - 12 * day);

        Models.Bill b7 = makeDemoBill("b_7", "Kiran Plastics", "Rajkot", "G-204", -36, 41200, 12000, Models.TYPE_GST,
                "Part NEFT received", now - 36 * day);

        st.bills.add(b1);
        st.bills.add(b2);
        st.bills.add(b3);
        st.bills.add(b4);
        st.bills.add(b5);
        st.bills.add(b6);
        st.bills.add(b7);
        for (Models.Bill b : st.bills) {
            LedgerEngine.rememberSerial(st, b);
        }
        return st;
    }

    private Models.Bill makeDemoBill(
            String id, String party, String city, String challanNo,
            int dayOffset, double amount, double paid, String type, String note, long ts
    ) {
        Models.Bill b = new Models.Bill();
        b.id = id;
        b.party = party;
        b.city = city;
        b.challanNo = challanNo;
        b.date = FormatUtils.dateOffsetIso(dayOffset);
        b.amount = amount;
        b.paid = paid;
        b.type = type;
        b.note = note;
        b.createdAt = ts;
        b.updatedAt = ts;
        return b;
    }
}
