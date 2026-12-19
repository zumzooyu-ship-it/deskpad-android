package com.deskpad.offline.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.model.Models;

/**
 * Builds and refreshes the Sync & Lock tab cleanly:
 *  - On-Device Vault Status (Parties, Open Bills, Local Size, Photos, Last Export)
 *  - Office -> Home Phone Sync (Export Share Sheet, Save to File, Import Snapshot)
 *  - 24-Hour Mistake Recovery Bin (exact remaining hours/minutes, Restore, Empty Now)
 *  - Privacy & Security (4-digit PIN, Auto-lock, FLAG_SECURE screenshot/Recents block)
 *  - Clean Wipe + Offline Guarantee footer
 */
public final class SyncTabBuilder {
    private SyncTabBuilder() {}

    public interface Callbacks {
        void onExportShare();
        void onExportSaveFile();
        void onImportSnapshot();
        void onRestoreBinItem(Models.BinEntry entry);
        void onEmptyBinNow();
        void onSetOrChangePin();
        void onRemovePin();
        void onLockNow();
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
        col.setOrientation(VERTICAL_ORIENT());
        col.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 12), Theme.dp(ctx, 16), Theme.dp(ctx, 96));

        // 1. Vault status card
        LinearLayout vaultCard = makeSettingsCard(ctx);
        vaultCard.addView(makeSectionTitle(ctx, "On-Device Vault Status"));
        vaultCard.addView(makeSectionDesc(ctx, "Parties, balances, and compressed slip photos stay 100% inside this phone's storage. Zero cloud, zero logins."));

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
                11.5f,
                Theme.TEXT_MUTED,
                false
        );
        Theme.applyTabular(meta);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Theme.dp(ctx, 10);
        vaultCard.addView(meta, mlp);
        col.addView(vaultCard, cardLp(ctx));

        // 2. Office -> Home Phone Sync card
        LinearLayout syncCard = makeSettingsCard(ctx);
        syncCard.addView(makeSectionTitle(ctx, "Office → Home Phone Sync"));
        syncCard.addView(makeSectionDesc(ctx, "Export bundles all open bills and slip photos into one .json snapshot. Share offline via Quick Share or LocalSend in seconds."));

        LinearLayout syncBtns = new LinearLayout(ctx);
        syncBtns.setOrientation(LinearLayout.HORIZONTAL);
        TextView exportBtn = Theme.makeButton(ctx, "Export Snapshot", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 44, 12);
        exportBtn.setOnClickListener(v -> cb.onExportShare());
        syncBtns.addView(exportBtn, weightedLp(ctx, 0, 10));

        TextView importBtn = Theme.makeButton(ctx, "Import Snapshot", Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 44, 12);
        importBtn.setOnClickListener(v -> cb.onImportSnapshot());
        syncBtns.addView(importBtn, weightedLp(ctx, 0, 0));
        syncCard.addView(syncBtns);

        TextView saveFileBtn = Theme.makeText(ctx, "Save snapshot .json to Downloads / Files instead", 12.5f, Theme.GST, true);
        saveFileBtn.setGravity(Gravity.CENTER);
        saveFileBtn.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 12), Theme.dp(ctx, 8), Theme.dp(ctx, 4));
        saveFileBtn.setClickable(true);
        saveFileBtn.setOnClickListener(v -> cb.onExportSaveFile());
        syncCard.addView(saveFileBtn);
        col.addView(syncCard, cardLp(ctx));

        // 3. 24-Hour Mistake Recovery Bin
        LinearLayout binCard = makeSettingsCard(ctx);
        int binCount = state.bin != null ? state.bin.size() : 0;
        binCard.addView(makeSectionTitle(ctx, binCount > 0
                ? "24-Hour Mistake Recovery Bin (" + binCount + ")"
                : "24-Hour Mistake Recovery Bin"));
        binCard.addView(makeSectionDesc(ctx, "Settled/wiped bills stay excluded from all totals and recoverable here for 24 hours, then auto-purge permanently."));

        if (binCount == 0) {
            TextView emptyBin = Theme.makeText(ctx, "Recovery bin is empty.", 12.5f, Theme.TEXT_LIGHT, false);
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
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Theme.roundRect(ctx, Theme.SURFACE_2, Theme.BORDER, 1f, 10f));
                row.setPadding(Theme.dp(ctx, 11), Theme.dp(ctx, 9), Theme.dp(ctx, 10), Theme.dp(ctx, 9));

                LinearLayout info = new LinearLayout(ctx);
                info.setOrientation(LinearLayout.VERTICAL);
                TextView title = Theme.makeText(ctx, "#" + entry.bill.challanNo + " • " + entry.bill.party, 13f, Theme.TEXT, true);
                title.setSingleLine(true);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                info.addView(title);

                double prevRem = Math.max(0, entry.bill.amount - entry.prevPaid);
                TextView sub = Theme.makeText(
                        ctx,
                        (entry.bill.isGst() ? "GST " : "Cash ")
                                + FormatUtils.formatINR(prevRem)
                                + (entry.prevPaid > 0.004 ? " bal" : "")
                                + " • auto-wipes in " + leftTxt,
                        11.5f, Theme.TEXT_MUTED, false
                );
                Theme.applyTabular(sub);
                info.addView(sub);
                row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView restoreBtn = Theme.makeSmallButton(ctx, "Restore", Theme.WARN_BG, Theme.WARN, Theme.WARN_BORDER);
                final Models.BinEntry ref = entry;
                restoreBtn.setOnClickListener(v -> cb.onRestoreBinItem(ref));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.leftMargin = Theme.dp(ctx, 8);
                row.addView(restoreBtn, rlp);

                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = Theme.dp(ctx, 8);
                binCard.addView(row, rowLp);
            }

            TextView emptyBtn = Theme.makeButton(ctx, "Empty Recovery Bin Now", Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 42, 11);
            emptyBtn.setOnClickListener(v -> cb.onEmptyBinNow());
            LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            eblp.topMargin = Theme.dp(ctx, 4);
            binCard.addView(emptyBtn, eblp);
        }
        col.addView(binCard, cardLp(ctx));

        // 4. Privacy & Security (PIN + Auto-Lock + FLAG_SECURE)
        LinearLayout pinCard = makeSettingsCard(ctx);
        pinCard.addView(makeSectionTitle(ctx, "Privacy Lock & Disguise"));
        pinCard.addView(makeSectionDesc(ctx, state.hasPin()
                ? "4-digit Privacy PIN is active (salted SHA-256). App shows as \"DeskPad\" on your home screen and lock screen."
                : "No PIN set yet. Set a 4-digit PIN to protect balances. App appears discreetly as \"DeskPad\" on your home screen."));

        CheckBox chkAuto = new CheckBox(ctx);
        chkAuto.setText("Auto-lock when switching apps");
        chkAuto.setTextColor(Theme.TEXT);
        chkAuto.setTextSize(13.2f);
        chkAuto.setMinimumHeight(Theme.dp(ctx, 44));
        chkAuto.setChecked(state.autoLock);
        chkAuto.setOnCheckedChangeListener((b, checked) -> cb.onToggleAutoLock(checked));
        pinCard.addView(chkAuto);

        CheckBox chkSecure = new CheckBox(ctx);
        chkSecure.setText("Hide preview in Recents & block screenshots");
        chkSecure.setTextColor(Theme.TEXT);
        chkSecure.setTextSize(13.2f);
        chkSecure.setMinimumHeight(Theme.dp(ctx, 44));
        chkSecure.setChecked(state.flagSecure);
        chkSecure.setOnCheckedChangeListener((b, checked) -> cb.onToggleFlagSecure(checked));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.bottomMargin = Theme.dp(ctx, 12);
        pinCard.addView(chkSecure, scLp);

        LinearLayout pinBtns = new LinearLayout(ctx);
        pinBtns.setOrientation(LinearLayout.HORIZONTAL);
        TextView setPinBtn = Theme.makeButton(ctx, state.hasPin() ? "Change PIN" : "Set 4-Digit PIN", Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 44, 12);
        setPinBtn.setOnClickListener(v -> cb.onSetOrChangePin());
        pinBtns.addView(setPinBtn, weightedLp(ctx, 0, 10));

        TextView lockNowBtn = Theme.makeButton(ctx, "Lock Now", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 44, 12);
        lockNowBtn.setOnClickListener(v -> cb.onLockNow());
        pinBtns.addView(lockNowBtn, weightedLp(ctx, 0, 0));
        pinCard.addView(pinBtns);

        if (state.hasPin()) {
            TextView removePin = Theme.makeText(ctx, "Remove Privacy PIN", 12.5f, Theme.DANGER, true);
            removePin.setGravity(Gravity.CENTER);
            removePin.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 12), Theme.dp(ctx, 8), Theme.dp(ctx, 2));
            removePin.setClickable(true);
            removePin.setOnClickListener(v -> cb.onRemovePin());
            pinCard.addView(removePin);
        }
        col.addView(pinCard, cardLp(ctx));

        // 5. Clean Wipe card
        LinearLayout wipeCard = new LinearLayout(ctx);
        wipeCard.setOrientation(LinearLayout.VERTICAL);
        wipeCard.setBackground(Theme.roundRect(ctx, Theme.SURFACE, Theme.DANGER_BORDER, 1f, 16f));
        wipeCard.setPadding(Theme.dp(ctx, 15), Theme.dp(ctx, 14), Theme.dp(ctx, 15), Theme.dp(ctx, 14));

        TextView wt = makeSectionTitle(ctx, "Clean Wipe");
        wt.setTextColor(Theme.DANGER);
        wipeCard.addView(wt);
        wipeCard.addView(makeSectionDesc(ctx, "Permanently erase all open challans, parties, recovery bin, paper checklist, and stored slip photos from this phone."));

        TextView wipeBtn = Theme.makeButton(ctx, "Wipe All Data", Theme.DANGER_BG, Theme.DANGER, Theme.DANGER_BORDER, 44, 12);
        wipeBtn.setOnClickListener(v -> cb.onWipeAll());
        wipeCard.addView(wipeBtn);
        col.addView(wipeCard, cardLp(ctx));

        // 6. Offline Guarantee footer
        TextView footer = Theme.makeText(
                ctx,
                "DeskPad v2.1 • OS-Enforced Offline (Zero Internet Permission)\nNo cloud • No logins • No customer messages",
                11.5f,
                Theme.TEXT_LIGHT,
                false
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

    private static int VERTICAL_ORIENT() {
        return LinearLayout.VERTICAL;
    }

    private static LinearLayout makeSettingsCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.roundRect(ctx, Theme.SURFACE, Theme.BORDER, 1f, 16f));
        card.setElevation(Theme.dp(ctx, 1));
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
        TextView tv = Theme.makeText(ctx, text, 15f, Theme.TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(ctx, 4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static TextView makeSectionDesc(Context ctx, String text) {
        TextView tv = Theme.makeText(ctx, text, 12.8f, Theme.TEXT_MUTED, false);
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

        TextView v = Theme.makeText(ctx, value, 15.5f, Theme.TEXT, true);
        Theme.applyTabular(v);
        v.setSingleLine(true);
        box.addView(v);

        TextView l = Theme.makeText(ctx, label, 11f, Theme.TEXT_MUTED, false);
        l.setSingleLine(true);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Theme.dp(ctx, 2);
        box.addView(l, llp);
        return box;
    }
}
