package com.deskpad.offline.ui;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.data.AutoBackupManager;
import com.deskpad.offline.model.Models;

/**
 * Warm Paper Ledger Settings tab:
 *  - On-Device Vault Status (Parties, Open Bills, Local Size, Photos, Last Export)
 *  - Persistent Auto-Backup Folder (survives uninstall & Clear Data via SAF folder!)
 *  - Office -> Home Phone Sync (Export / Import / Save .json)
 *  - 24-Hour Recovery Bin (Mistake Undo + Physical Book Tear-Off check)
 *  - Privacy Lock & Disguise (PIN, Biometric Unlock, Auto-lock, Block screenshots/Recents)
 *  - Optional Sample Data (ONLY visible when blank, or Clear when active)
 *  - Clean Wipe + Offline Guarantee footer
 */
public final class SyncTabBuilder {
    private SyncTabBuilder() {}

    public interface Callbacks {
        void onChooseBackupFolder();
        void onBackupNow();
        void onRestoreFromBackupFolder();
        void onDisableAutoBackup();
        void onExportShare();
        void onExportSaveFile();
        void onImportSnapshot();
        void onRestoreBinItem(Models.BinEntry entry);
        void onMarkBinItemTorn(Models.BinEntry entry);
        void onEmptyBinNow();
        void onLoadSampleData();
        void onClearSampleData();
        void onSetOrChangePin();
        void onRemovePin();
        void onLockNow();
        void onToggleBiometric(boolean enabled);
        void onToggleAutoLock(boolean enabled);
        void onToggleFlagSecure(boolean enabled);
        void onWipeAll();
    }

    public static ScrollView build(
            Context ctx,
            Models.AppState state,
            int partyCount,
            int billCount,
            long vaultBytes,
            int photoCount,
            Callbacks cb
    ) {
        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 8), Theme.dp(ctx, 16), Theme.dp(ctx, 108));

        // 1. Vault status card
        LinearLayout vaultCard = makeSettingsCard(ctx);
        vaultCard.addView(makeSectionTitle(ctx, "Vault Status"));
        vaultCard.addView(makeSectionDesc(ctx,
                "All parties, balances, and compressed slip photos stay 100% on this phone. Zero cloud, zero logins."));

        LinearLayout statsRow = new LinearLayout(ctx);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.addView(makeStatBox(ctx, String.valueOf(partyCount), "Parties"), weightedLp(ctx, 0, 8));
        statsRow.addView(makeStatBox(ctx, String.valueOf(billCount), "Open Bills"), weightedLp(ctx, 0, 8));
        statsRow.addView(makeStatBox(ctx, FormatUtils.formatBytes(vaultBytes), "Local Size"), weightedLp(ctx, 0, 0));
        vaultCard.addView(statsRow);

        TextView meta = Theme.makeText(
                ctx,
                photoCount + (photoCount == 1 ? " slip photo stored" : " slip photos stored")
                        + "  •  Last export: " + FormatUtils.formatLastExport(state.lastExportAt),
                11.5f, Theme.TEXT_MUTED, false
        );
        Theme.applyTabular(meta);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Theme.dp(ctx, 10);
        vaultCard.addView(meta, mlp);
        col.addView(vaultCard, cardLp(ctx));

        // 2. Persistent Auto-Backup Folder (survives uninstall / Clear Data!)
        LinearLayout backupCard = makeSettingsCard(ctx);
        backupCard.addView(makeSectionTitle(ctx, "Auto-Backup Folder"));
        boolean hasBackupUri = state.backupTreeUri != null && !state.backupTreeUri.isEmpty();
        boolean backupPermOk = hasBackupUri && AutoBackupManager.hasPersistedWritePermission(ctx, state.backupTreeUri);

        if (!backupPermOk) {
            backupCard.addView(makeSectionDesc(ctx, hasBackupUri
                    ? "Folder access expired. Re-select your backup folder so DeskPad keeps saving " + AutoBackupManager.BACKUP_FILE_NAME + " outside the app."
                    : "Choose any folder (e.g., Download → DeskPadBackup). DeskPad automatically updates a backup file there after every change — safe even if you uninstall or clear app data."));
            TextView pickBtn = Theme.makeButton(ctx, hasBackupUri ? "Reconnect Backup Folder" : "Choose Backup Folder",
                    Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 44, 12);
            pickBtn.setOnClickListener(v -> cb.onChooseBackupFolder());
            backupCard.addView(pickBtn);
        } else {
            backupCard.addView(makeSectionDesc(ctx,
                    "Auto-saves " + AutoBackupManager.BACKUP_FILE_NAME + " after every real change. Survives app uninstall or Clear Data."));

            LinearLayout folderRow = new LinearLayout(ctx);
            folderRow.setOrientation(LinearLayout.HORIZONTAL);
            folderRow.setGravity(Gravity.CENTER_VERTICAL);
            folderRow.setBackground(Theme.roundRect(ctx, Theme.SAGE_BG, Theme.SAGE_BORDER, 1f, 11f));
            folderRow.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 10), Theme.dp(ctx, 12), Theme.dp(ctx, 10));

            ImageView fIv = new ImageView(ctx);
            fIv.setImageDrawable(Icons.create(ctx, Icons.Kind.FOLDER, Theme.SAGE_TEXT, 18, 2.0f));
            LinearLayout.LayoutParams filp = new LinearLayout.LayoutParams(
                    Theme.dp(ctx, 18), Theme.dp(ctx, 18));
            filp.rightMargin = Theme.dp(ctx, 10);
            folderRow.addView(fIv, filp);

            LinearLayout fInfo = new LinearLayout(ctx);
            fInfo.setOrientation(LinearLayout.VERTICAL);
            String label = (state.backupFolderLabel != null && !state.backupFolderLabel.isEmpty())
                    ? state.backupFolderLabel : "Backup Folder";
            TextView fName = Theme.makeText(ctx, label, 13f, Theme.SAGE_TEXT, true);
            fName.setSingleLine(true);
            fName.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            fInfo.addView(fName);

            TextView fSub = Theme.makeText(ctx,
                    "Last auto-backup: " + FormatUtils.formatLastExport(state.lastAutoBackupAt),
                    11.3f, Theme.SAGE_TEXT, false);
            Theme.applyTabular(fSub);
            fInfo.addView(fSub);
            folderRow.addView(fInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            frLp.bottomMargin = Theme.dp(ctx, 10);
            backupCard.addView(folderRow, frLp);

            LinearLayout bBtns = new LinearLayout(ctx);
            bBtns.setOrientation(LinearLayout.HORIZONTAL);
            TextView nowBtn = Theme.makeButton(ctx, "Backup Now", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 42, 11);
            nowBtn.setOnClickListener(v -> cb.onBackupNow());
            bBtns.addView(nowBtn, weightedLp(ctx, 0, 8));

            TextView restBtn = Theme.makeButton(ctx, "Restore", Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 42, 11);
            restBtn.setOnClickListener(v -> cb.onRestoreFromBackupFolder());
            bBtns.addView(restBtn, weightedLp(ctx, 0, 0));
            backupCard.addView(bBtns);

            LinearLayout subLinks = new LinearLayout(ctx);
            subLinks.setOrientation(LinearLayout.HORIZONTAL);
            subLinks.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slLp.topMargin = Theme.dp(ctx, 6);

            TextView chgBtn = Theme.makeText(ctx, "Change Folder", 12f, Theme.GST, true);
            chgBtn.setGravity(Gravity.CENTER);
            chgBtn.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 8), Theme.dp(ctx, 12), Theme.dp(ctx, 2));
            chgBtn.setClickable(true);
            chgBtn.setOnClickListener(v -> cb.onChooseBackupFolder());
            subLinks.addView(chgBtn);

            TextView sep = Theme.makeText(ctx, "•", 12f, Theme.TEXT_LIGHT, false);
            sep.setPadding(Theme.dp(ctx, 2), Theme.dp(ctx, 8), Theme.dp(ctx, 2), Theme.dp(ctx, 2));
            subLinks.addView(sep);

            TextView offBtn = Theme.makeText(ctx, "Turn Off", 12f, Theme.DANGER, true);
            offBtn.setGravity(Gravity.CENTER);
            offBtn.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 8), Theme.dp(ctx, 12), Theme.dp(ctx, 2));
            offBtn.setClickable(true);
            offBtn.setOnClickListener(v -> cb.onDisableAutoBackup());
            subLinks.addView(offBtn);
            backupCard.addView(subLinks, slLp);
        }
        col.addView(backupCard, cardLp(ctx));

        // 3. Privacy & Security (PIN + Biometric + Auto-Lock + FLAG_SECURE)
        LinearLayout pinCard = makeSettingsCard(ctx);
        pinCard.addView(makeSectionTitle(ctx, "Privacy Lock & Disguise"));
        pinCard.addView(makeSectionDesc(ctx, state.hasPin()
                ? "4-digit PIN is active (salted SHA-256). App appears discreetly as \"DeskPad\" with no wipe button on the lock screen."
                : "Set a 4-digit PIN to lock balances. App appears discreetly as \"DeskPad\" on your home screen."));

        boolean bioReady = BiometricHelper.canAuthenticate(ctx);
        CheckBox chkBio = new CheckBox(ctx);
        chkBio.setText("Unlock with fingerprint / face");
        chkBio.setTextColor(bioReady && state.hasPin() ? Theme.TEXT : Theme.TEXT_LIGHT);
        chkBio.setTextSize(13.2f);
        chkBio.setMinimumHeight(Theme.dp(ctx, 42));
        chkBio.setEnabled(bioReady && state.hasPin());
        chkBio.setChecked(state.biometricEnabled && bioReady && state.hasPin());
        chkBio.setOnCheckedChangeListener((b, checked) -> cb.onToggleBiometric(checked));
        pinCard.addView(chkBio);

        String bioHint = !state.hasPin()
                ? "Set a 4-digit PIN first to enable biometric unlock."
                : BiometricHelper.statusText(ctx);
        TextView bioSub = Theme.makeText(ctx, bioHint, 11.2f, Theme.TEXT_MUTED, false);
        bioSub.setPadding(Theme.dp(ctx, 32), 0, 0, Theme.dp(ctx, 6));
        pinCard.addView(bioSub);

        CheckBox chkAuto = new CheckBox(ctx);
        chkAuto.setText("Auto-lock when switching apps");
        chkAuto.setTextColor(Theme.TEXT);
        chkAuto.setTextSize(13.2f);
        chkAuto.setMinimumHeight(Theme.dp(ctx, 42));
        chkAuto.setChecked(state.autoLock);
        chkAuto.setOnCheckedChangeListener((b, checked) -> cb.onToggleAutoLock(checked));
        pinCard.addView(chkAuto);

        CheckBox chkSecure = new CheckBox(ctx);
        chkSecure.setText("Hide preview in Recents & block screenshots");
        chkSecure.setTextColor(Theme.TEXT);
        chkSecure.setTextSize(13.2f);
        chkSecure.setMinimumHeight(Theme.dp(ctx, 42));
        chkSecure.setChecked(state.flagSecure);
        chkSecure.setOnCheckedChangeListener((b, checked) -> cb.onToggleFlagSecure(checked));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.bottomMargin = Theme.dp(ctx, 12);
        pinCard.addView(chkSecure, scLp);

        LinearLayout pinBtns = new LinearLayout(ctx);
        pinBtns.setOrientation(LinearLayout.HORIZONTAL);
        TextView setPinBtn = Theme.makeButton(ctx, state.hasPin() ? "Change PIN" : "Set 4-Digit PIN",
                Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 44, 12);
        setPinBtn.setOnClickListener(v -> cb.onSetOrChangePin());
        pinBtns.addView(setPinBtn, weightedLp(ctx, 0, 10));

        TextView lockNowBtn = Theme.makeButton(ctx, "Lock Now", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 44, 12);
        lockNowBtn.setOnClickListener(v -> cb.onLockNow());
        pinBtns.addView(lockNowBtn, weightedLp(ctx, 0, 0));
        pinCard.addView(pinBtns);

        if (state.hasPin()) {
            TextView removePin = Theme.makeText(ctx, "Remove Privacy PIN", 12.4f, Theme.DANGER, true);
            removePin.setGravity(Gravity.CENTER);
            removePin.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 12), Theme.dp(ctx, 8), Theme.dp(ctx, 2));
            removePin.setClickable(true);
            removePin.setOnClickListener(v -> cb.onRemovePin());
            pinCard.addView(removePin);
        }
        col.addView(pinCard, cardLp(ctx));

        // 4. Office -> Home Phone Sync card
        LinearLayout syncCard = makeSettingsCard(ctx);
        syncCard.addView(makeSectionTitle(ctx, "Offline Phone-to-Phone Sync"));
        syncCard.addView(makeSectionDesc(ctx,
                "Export bundles all open bills and slip photos into one .json file to share offline via Quick Share or LocalSend."));

        LinearLayout syncBtns = new LinearLayout(ctx);
        syncBtns.setOrientation(LinearLayout.HORIZONTAL);
        TextView exportBtn = Theme.makeButton(ctx, "Export Snapshot", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 44, 12);
        exportBtn.setOnClickListener(v -> cb.onExportShare());
        syncBtns.addView(exportBtn, weightedLp(ctx, 0, 10));

        TextView importBtn = Theme.makeButton(ctx, "Import Snapshot", Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 44, 12);
        importBtn.setOnClickListener(v -> cb.onImportSnapshot());
        syncBtns.addView(importBtn, weightedLp(ctx, 0, 0));
        syncCard.addView(syncBtns);

        TextView saveFileBtn = Theme.makeText(ctx, "Save snapshot .json to Downloads / Files instead", 12.4f, Theme.GST, true);
        saveFileBtn.setGravity(Gravity.CENTER);
        saveFileBtn.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 12), Theme.dp(ctx, 8), Theme.dp(ctx, 4));
        saveFileBtn.setClickable(true);
        saveFileBtn.setOnClickListener(v -> cb.onExportSaveFile());
        syncCard.addView(saveFileBtn);
        col.addView(syncCard, cardLp(ctx));

        // 5. Unified 24-Hour Recovery Bin (Mistake Undo + Physical Book Tear-Off Check)
        LinearLayout binCard = makeSettingsCard(ctx);
        int binCount = state.bin != null ? state.bin.size() : 0;
        binCard.addView(makeSectionTitle(ctx, binCount > 0
                ? "24-Hour Recovery Bin (" + binCount + ")"
                : "24-Hour Recovery Bin"));
        binCard.addView(makeSectionDesc(ctx,
                "Settled or removed bills stay here for 24 hours — use this to undo mistakes or tick off slips once torn from your physical book."));

        if (binCount == 0) {
            TextView emptyBin = Theme.makeText(ctx, "No recently settled bills.", 12.5f, Theme.TEXT_LIGHT, false);
            binCard.addView(emptyBin);
        } else {
            long now = System.currentTimeMillis();
            for (Models.BinEntry entry : state.bin) {
                if (entry == null || entry.bill == null) continue;
                long leftMs = Math.max(0L, Models.BIN_TTL_MS - (now - entry.deletedAt));
                long hrs = leftMs / 3600000L;
                long mins = (leftMs % 3600000L) / 60000L;
                String leftTxt = hrs > 0 ? (hrs + "h " + mins + "m left") : (Math.max(1L, mins) + "m left");

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setBackground(Theme.roundRect(ctx, Theme.SURFACE_2, Theme.BORDER, 1f, 11f));
                row.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 10), Theme.dp(ctx, 12), Theme.dp(ctx, 10));

                TextView title = Theme.makeText(ctx,
                        "#" + entry.bill.challanNo + " • " + entry.bill.party
                                + (entry.bill.city.isEmpty() ? "" : " (" + entry.bill.city + ")"),
                        13.2f, Theme.TEXT, true);
                title.setSingleLine(true);
                title.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(title);

                double prevRem = Math.max(0, entry.bill.amount - entry.prevPaid);
                TextView sub = Theme.makeText(
                        ctx,
                        (entry.bill.isGst() ? "GST " : "Cash ")
                                + FormatUtils.formatINR(prevRem)
                                + (entry.prevPaid > 0.004 ? " bal" : "")
                                + "  •  auto-clears in " + leftTxt,
                        11.6f, Theme.TEXT_MUTED, false
                );
                Theme.applyTabular(sub);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = Theme.dp(ctx, 2);
                row.addView(sub, slp);

                LinearLayout bRow = new LinearLayout(ctx);
                bRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                brLp.topMargin = Theme.dp(ctx, 8);

                final Models.BinEntry ref = entry;
                TextView restoreBtn = Theme.makeSmallButton(ctx, "Restore",
                        Theme.WARN_BG, Theme.WARN_TEXT, Theme.WARN_BORDER);
                restoreBtn.setOnClickListener(v -> cb.onRestoreBinItem(ref));
                bRow.addView(restoreBtn, weightedLp(ctx, 0, 8));

                TextView tornBtn = Theme.makeSmallButton(ctx, "Torn / Clear ✓",
                        Theme.SAGE_BG, Theme.SAGE_TEXT, Theme.SAGE_BORDER);
                tornBtn.setOnClickListener(v -> cb.onMarkBinItemTorn(ref));
                bRow.addView(tornBtn, weightedLp(ctx, 0, 0));

                row.addView(bRow, brLp);

                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = Theme.dp(ctx, 8);
                binCard.addView(row, rowLp);
            }

            TextView emptyBtn = Theme.makeButton(ctx, "Clear Bin Now",
                    Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 42, 11);
            emptyBtn.setOnClickListener(v -> cb.onEmptyBinNow());
            LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            eblp.topMargin = Theme.dp(ctx, 2);
            binCard.addView(emptyBtn, eblp);
        }
        col.addView(binCard, cardLp(ctx));

        // 6. Optional Sample Data card (ONLY visible when blank, or while demo active!)
        boolean completelyBlank = state.bills.isEmpty() && state.bin.isEmpty();
        if (completelyBlank) {
            LinearLayout demoCard = makeSettingsCard(ctx);
            demoCard.addView(makeSectionTitle(ctx, "Try Sample Data"));
            demoCard.addView(makeSectionDesc(ctx,
                    "Load 6 sample parties with mixed Cash/GST bills and slip photos to explore the app. Only available while the app is empty."));
            TextView loadBtn = Theme.makeButton(ctx, "Load Sample Data",
                    Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 42, 12);
            loadBtn.setOnClickListener(v -> cb.onLoadSampleData());
            demoCard.addView(loadBtn);
            col.addView(demoCard, cardLp(ctx));
        } else if (state.isDemo) {
            LinearLayout demoCard = makeSettingsCard(ctx);
            demoCard.addView(makeSectionTitle(ctx, "Sample Data Active"));
            demoCard.addView(makeSectionDesc(ctx,
                    "Clear the preview parties and slips whenever you are ready to enter your real pending challans."));
            TextView clearDemoBtn = Theme.makeButton(ctx, "Clear Sample Data",
                    Theme.INFO_BG, Theme.INFO_TEXT, Theme.INFO_BORDER, 42, 12);
            clearDemoBtn.setOnClickListener(v -> cb.onClearSampleData());
            demoCard.addView(clearDemoBtn);
            col.addView(demoCard, cardLp(ctx));
        }

        // 7. Clean Wipe card
        LinearLayout wipeCard = new LinearLayout(ctx);
        wipeCard.setOrientation(LinearLayout.VERTICAL);
        wipeCard.setBackground(Theme.roundRect(ctx, Theme.SURFACE, Theme.DANGER_BORDER, 1f, 16f));
        wipeCard.setPadding(Theme.dp(ctx, 15), Theme.dp(ctx, 14), Theme.dp(ctx, 15), Theme.dp(ctx, 14));

        TextView wt = makeSectionTitle(ctx, "Clean Wipe");
        wt.setTextColor(Theme.DANGER);
        wipeCard.addView(wt);
        wipeCard.addView(makeSectionDesc(ctx,
                "Erases all data inside this app (parties, challans, recovery bin, photos). Your external Auto-Backup Folder file is left untouched."));

        TextView wipeBtn = Theme.makeButton(ctx, "Wipe App Data",
                Theme.DANGER_BG, Theme.DANGER, Theme.DANGER_BORDER, 44, 12);
        wipeBtn.setOnClickListener(v -> cb.onWipeAll());
        wipeCard.addView(wipeBtn);
        col.addView(wipeCard, cardLp(ctx));

        // 8. Offline Guarantee footer
        TextView footer = Theme.makeText(
                ctx,
                "DeskPad v2.5 • OS-Enforced Offline (Zero Internet Permission)\nNo cloud • No logins • No customer messages",
                11.2f, Theme.TEXT_LIGHT, false
        );
        footer.setGravity(Gravity.CENTER);
        footer.setLineSpacing(Theme.dp(ctx, 3), 1f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Theme.dp(ctx, 6);
        flp.bottomMargin = Theme.dp(ctx, 12);
        col.addView(footer, flp);

        scroll.addView(col, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private static LinearLayout makeSettingsCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.roundRect(ctx, Theme.SURFACE, Theme.BORDER, 1f, 16f));
        card.setPadding(Theme.dp(ctx, 15), Theme.dp(ctx, 14), Theme.dp(ctx, 15), Theme.dp(ctx, 14));
        return card;
    }

    private static LinearLayout.LayoutParams cardLp(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(ctx, 12);
        return lp;
    }

    private static LinearLayout.LayoutParams weightedLp(Context ctx, int leftDp, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Theme.dp(ctx, leftDp);
        lp.rightMargin = Theme.dp(ctx, rightDp);
        return lp;
    }

    private static TextView makeSectionTitle(Context ctx, String text) {
        TextView tv = Theme.makeText(ctx, text, 14.8f, Theme.TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(ctx, 4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static TextView makeSectionDesc(Context ctx, String text) {
        TextView tv = Theme.makeText(ctx, text, 12.6f, Theme.TEXT_MUTED, false);
        tv.setLineSpacing(Theme.dp(ctx, 2.5f), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(ctx, 12);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static LinearLayout makeStatBox(Context ctx, String value, String label) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(Theme.roundRect(ctx, Theme.SURFACE_2, Theme.BORDER, 1f, 11f));
        box.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 11), Theme.dp(ctx, 8), Theme.dp(ctx, 11));

        FitTextView v = new FitTextView(ctx, 15.5f, 11f);
        v.setText(value);
        v.setTextColor(Theme.TEXT);
        v.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        v.setGravity(Gravity.CENTER);
        Theme.applyTabular(v);
        box.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView l = Theme.makeText(ctx, label, 11f, Theme.TEXT_MUTED, false);
        l.setSingleLine(true);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Theme.dp(ctx, 2);
        box.addView(l, llp);
        return box;
    }
}
