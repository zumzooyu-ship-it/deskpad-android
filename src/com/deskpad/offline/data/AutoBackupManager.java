package com.deskpad.offline.data;

import android.content.ContentResolver;
import android.content.Context;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Persistent Storage Access Framework (SAF) auto-backup helper.
 * Saves DeskPad_AutoBackup.json directly into a user-chosen phone folder
 * (e.g., Download/DeskPadBackup or Documents/DeskPadBackup) so backups survive
 * app uninstall or Clear Data — ZERO storage permissions required (Android 7–15).
 */
public final class AutoBackupManager {
    public static final String BACKUP_FILE_NAME = "DeskPad_AutoBackup.json";
    private static final String MIME_JSON = "application/json";

    private AutoBackupManager() {}

    public static boolean hasPersistedWritePermission(Context ctx, String treeUriStr) {
        if (ctx == null || treeUriStr == null || treeUriStr.trim().isEmpty()) return false;
        try {
            Uri target = Uri.parse(treeUriStr);
            List<UriPermission> perms = ctx.getContentResolver().getPersistedUriPermissions();
            for (UriPermission p : perms) {
                if (p != null && p.isWritePermission() && p.isReadPermission()
                        && target.equals(p.getUri())) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static String extractFolderLabel(Uri treeUri) {
        if (treeUri == null) return "Selected Folder";
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId != null && !docId.isEmpty()) {
                int colon = docId.indexOf(':');
                if (colon >= 0 && colon + 1 < docId.length()) {
                    String vol = docId.substring(0, colon);
                    String rel = docId.substring(colon + 1);
                    if ("primary".equalsIgnoreCase(vol)) return rel;
                    return vol + "/" + rel;
                }
                return docId;
            }
        } catch (Throwable ignored) {}
        String seg = treeUri.getLastPathSegment();
        return (seg != null && !seg.isEmpty()) ? seg : "Selected Folder";
    }

    public static Uri findBackupFile(Context ctx, Uri treeUri) {
        if (ctx == null || treeUri == null) return null;
        Cursor cursor = null;
        try {
            ContentResolver cr = ctx.getContentResolver();
            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId);
            cursor = cr.query(
                    childrenUri,
                    new String[]{
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME
                    },
                    null, null, null
            );
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String docId = cursor.getString(0);
                    String name = cursor.getString(1);
                    if (BACKUP_FILE_NAME.equalsIgnoreCase(name) && docId != null) {
                        return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (cursor != null) {
                try { cursor.close(); } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    /** Overwrites existing DeskPad_AutoBackup.json in place, or creates it once if absent. */
    public static long writeBackup(Context ctx, String treeUriStr, String json) throws IOException {
        if (ctx == null || treeUriStr == null || treeUriStr.isEmpty()) {
            throw new IOException("No backup folder configured");
        }
        if (json == null) json = "";
        Uri treeUri = Uri.parse(treeUriStr);
        ContentResolver cr = ctx.getContentResolver();

        Uri docUri = findBackupFile(ctx, treeUri);
        if (docUri == null) {
            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId);
            docUri = DocumentsContract.createDocument(cr, parentDocUri, MIME_JSON, BACKUP_FILE_NAME);
        }
        if (docUri == null) {
            throw new IOException("Could not create backup file in chosen folder");
        }

        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        OutputStream os = null;
        try {
            try {
                os = cr.openOutputStream(docUri, "wt");
            } catch (Exception e) {
                os = cr.openOutputStream(docUri, "w");
            }
            if (os == null) throw new IOException("Could not open backup file for writing");
            os.write(bytes);
            os.flush();
        } finally {
            if (os != null) {
                try { os.close(); } catch (Throwable ignored) {}
            }
        }
        return System.currentTimeMillis();
    }

    public static byte[] readBackup(Context ctx, String treeUriStr, int maxBytes) throws IOException {
        if (ctx == null || treeUriStr == null || treeUriStr.isEmpty()) {
            throw new IOException("No backup folder configured");
        }
        Uri treeUri = Uri.parse(treeUriStr);
        Uri docUri = findBackupFile(ctx, treeUri);
        if (docUri == null) {
            throw new IOException("No " + BACKUP_FILE_NAME + " found in folder");
        }
        try (InputStream is = ctx.getContentResolver().openInputStream(docUri)) {
            if (is == null) throw new IOException("Cannot read backup file");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = is.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) throw new IOException("Backup file exceeds maximum size");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
