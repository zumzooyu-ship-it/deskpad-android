package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.DeskPadFileProvider;
import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.core.SnapshotCodec;
import com.deskpad.offline.model.Models;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Handles offline snapshot Export (Share Sheet for Quick Share / LocalSend, or SAF Save),
 * Import (.json file picker or incoming VIEW/SEND intent with 50 MB guard),
 * and Smart Merge / Replace All confirmation dialogs.
 */
final class SyncController {
    private static final int MAX_IMPORT_BYTES = 50 * 1024 * 1024;

    private final Activity activity;
    private final MainActivity host;
    private String pendingExportJson = null;
    private Uri pendingIncomingJsonUri = null;

    SyncController(Activity activity, MainActivity host) {
        this.activity = activity;
        this.host = host;
    }

    void exportSnapshot(final boolean saveToFile) {
        host.showToast("Preparing snapshot...", null);
        // Deep-copy state on UI thread so background serialization never hits ConcurrentModificationException!
        final Models.AppState snapCopy = host.getAppState().snapshotCopy();
        host.runIo(() -> {
            try {
                final long now = System.currentTimeMillis();
                String json = SnapshotCodec.encodeSnapshot(snapCopy, now, host.getStorage().createPhotoBridge());
                String fileName = "ChallanDesk_" + FormatUtils.todayLocalIso() + ".json";
                if (saveToFile) {
                    host.getUiHandler().post(() -> {
                        if (!host.isAlive()) return;
                        pendingExportJson = json;
                        try {
                            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                            intent.addCategory(Intent.CATEGORY_OPENABLE);
                            intent.setType("application/json");
                            intent.putExtra(Intent.EXTRA_TITLE, fileName);
                            host.setIgnoreNextAutoLock(true);
                            activity.startActivityForResult(intent, MainActivity.REQ_EXPORT_SAF);
                        } catch (Exception e) {
                            host.setIgnoreNextAutoLock(false);
                            host.showToast("Could not open file saver", null);
                        }
                    });
                } else {
                    File out = host.getStorage().writeExportSnapshotToCache(fileName, json);
                    Uri shareUri = DeskPadFileProvider.uriForCacheSubfile("exports", out.getName());
                    host.getUiHandler().post(() -> {
                        if (!host.isAlive()) return;
                        host.getAppState().lastExportAt = now;
                        host.saveStateAsync();
                        try {
                            Intent share = new Intent(Intent.ACTION_SEND);
                            share.setType("application/json");
                            share.putExtra(Intent.EXTRA_STREAM, shareUri);
                            share.putExtra(Intent.EXTRA_SUBJECT, "ChallanDesk Offline Snapshot");
                            share.setClipData(ClipData.newRawUri("snapshot", shareUri));
                            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            host.setIgnoreNextAutoLock(true);
                            activity.startActivity(Intent.createChooser(
                                    share, "Share Snapshot via Quick Share / LocalSend"));
                            host.renderAll();
                        } catch (Exception e) {
                            host.setIgnoreNextAutoLock(false);
                            host.showToast("Share sheet unavailable — try Save to File", null);
                        }
                    });
                }
            } catch (Throwable e) {
                host.getUiHandler().post(() -> {
                    if (host.isAlive()) host.showToast("Export failed", null);
                });
            }
        });
    }

    void launchImportPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES,
                    new String[]{"application/json", "text/plain", "application/octet-stream"});
            host.setIgnoreNextAutoLock(true);
            activity.startActivityForResult(
                    Intent.createChooser(intent, "Select Snapshot (.json)"),
                    MainActivity.REQ_IMPORT_JSON);
        } catch (Exception e) {
            host.setIgnoreNextAutoLock(false);
            host.showToast("Could not open file picker", null);
        }
    }

    @SuppressWarnings("deprecation")
    void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        Uri uri = null;
        if (Intent.ACTION_VIEW.equals(action)) {
            uri = intent.getData();
        } else if (Intent.ACTION_SEND.equals(action)) {
            if (Build.VERSION.SDK_INT >= 33) {
                uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            } else {
                uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            }
        }
        if (uri != null) {
            pendingIncomingJsonUri = uri;
        }
    }

    void maybeProcessPendingIncomingIntent() {
        if (pendingIncomingJsonUri == null) return;
        Uri u = pendingIncomingJsonUri;
        pendingIncomingJsonUri = null;
        importFromUri(u);
    }

    void importFromUri(final Uri uri) {
        host.showToast("Reading snapshot...", null);
        host.runIo(() -> {
            try (InputStream is = activity.getContentResolver().openInputStream(uri)) {
                byte[] bytes = MainActivity.readLimitedBytes(is, MAX_IMPORT_BYTES);
                String json = new String(bytes, StandardCharsets.UTF_8);
                if (json.startsWith("\uFEFF")) json = json.substring(1);
                final SnapshotCodec.ParsedSnapshot parsed =
                        SnapshotCodec.decodeSnapshot(json, host.getStorage().createPhotoBridge());
                host.getUiHandler().post(() -> {
                    if (host.isAlive()) openImportModeDialog(parsed);
                });
            } catch (Throwable e) {
                host.getUiHandler().post(() -> {
                    if (!host.isAlive()) return;
                    Theme.hapticError(activity);
                    host.showToast("Invalid or unreadable snapshot file", null);
                });
            }
        });
    }

    void finishSafExport(final Uri outUri) {
        if (pendingExportJson == null || outUri == null) return;
        final String json = pendingExportJson;
        pendingExportJson = null;
        host.runIo(() -> {
            try (OutputStream os = activity.getContentResolver().openOutputStream(outUri)) {
                if (os == null) throw new IllegalStateException("Cannot write file");
                os.write(json.getBytes(StandardCharsets.UTF_8));
                os.flush();
                final long now = System.currentTimeMillis();
                host.getUiHandler().post(() -> {
                    if (!host.isAlive()) return;
                    host.getAppState().lastExportAt = now;
                    host.saveStateAsync();
                    host.renderAll();
                    Theme.hapticSuccess(activity);
                    host.showToast("Snapshot saved cleanly", null);
                });
            } catch (Throwable e) {
                host.getUiHandler().post(() -> {
                    if (host.isAlive()) host.showToast("Could not save snapshot", null);
                });
            }
        });
    }

    void openImportModeDialog(final SnapshotCodec.ParsedSnapshot parsed) {
        final Models.AppState state = host.getAppState();
        LinearLayout root = Sheets.makeCenterContainer(activity);
        final Dialog d = Sheets.createCenterModal(activity, root, state.flagSecure);
        d.setCanceledOnTouchOutside(false);
        final boolean[] committed = {false};

        root.addView(Sheets.makeHeader(
                activity,
                "Import " + parsed.bills.size() + " Challans",
                parsed.partyCount + " parties • " + parsed.photoCount + " slip photos",
                v -> Sheets.safeDismiss(d),
                null
        ));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(activity, 18), Theme.dp(activity, 14),
                Theme.dp(activity, 18), Theme.dp(activity, 18));

        String expInfo = (parsed.exportedAt != null && !parsed.exportedAt.isEmpty())
                ? "Snapshot date: " + parsed.exportedAt.replace('T', ' ') + "\n\n"
                : "";
        TextView desc = Theme.makeText(
                activity,
                expInfo + "Choose \"Smart Merge\" to combine bills from both phones (keeps newer edits), "
                        + "or \"Replace All\" to mirror the Office Phone exactly.",
                13.5f, Theme.TEXT_MUTED, false
        );
        desc.setLineSpacing(Theme.dp(activity, 3), 1f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.bottomMargin = Theme.dp(activity, 16);
        body.addView(desc, dlp);

        LinearLayout btns = new LinearLayout(activity);
        btns.setOrientation(LinearLayout.HORIZONTAL);

        TextView mergeBtn = Theme.makeButton(activity, "Smart Merge",
                Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 44, 12);
        mergeBtn.setOnClickListener(v -> {
            committed[0] = true;
            Models.MergeStats stats = LedgerEngine.mergeImportedBills(
                    state, parsed.bills, false, System.currentTimeMillis());
            host.saveStateAsync();
            host.gcPhotosAsync();
            host.resetFiltersAfterImport();
            Sheets.safeDismiss(d);
            host.renderAll();
            Theme.hapticSuccess(activity);
            host.showToast("Merged: +" + stats.added + " new, "
                    + stats.updated + " updated, " + stats.keptLocal + " kept", null);
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mlp.rightMargin = Theme.dp(activity, 10);
        btns.addView(mergeBtn, mlp);

        TextView repBtn = Theme.makeButton(activity, "Replace All",
                Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 44, 12);
        repBtn.setOnClickListener(v -> {
            committed[0] = true;
            Sheets.safeDismiss(d);
            if (!state.isDemo && !state.bills.isEmpty()) {
                Sheets.showConfirmModal(
                        activity, state.flagSecure,
                        "Replace All Local Bills?",
                        "Replace your " + state.bills.size() + " local open bills with "
                                + parsed.bills.size() + " imported bills?",
                        "Replace All",
                        Theme.DANGER,
                        () -> executeReplaceAll(parsed),
                        host::gcPhotosAsync
                );
            } else {
                executeReplaceAll(parsed);
            }
        });
        btns.addView(repBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        body.addView(btns);
        root.addView(body);
        d.setOnDismissListener(dialog -> {
            if (!committed[0]) host.gcPhotosAsync();
        });
        Sheets.safeShow(activity, d);
    }

    String getPendingIncomingUri() {
        return pendingIncomingJsonUri != null ? pendingIncomingJsonUri.toString() : null;
    }

    void restorePendingIncomingUri(String s) {
        if (s != null && !s.isEmpty()) pendingIncomingJsonUri = Uri.parse(s);
    }

    private void executeReplaceAll(SnapshotCodec.ParsedSnapshot parsed) {
        Models.AppState state = host.getAppState();
        LedgerEngine.mergeImportedBills(state, parsed.bills, true, System.currentTimeMillis());
        host.saveStateAsync();
        host.gcPhotosAsync();
        host.resetFiltersAfterImport();
        host.renderAll();
        Theme.hapticSuccess(activity);
        host.showToast("Snapshot replaced (" + parsed.bills.size() + " bills)", null);
    }
}
