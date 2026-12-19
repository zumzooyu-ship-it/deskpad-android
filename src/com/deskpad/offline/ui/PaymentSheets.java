package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.model.Models;

import java.util.ArrayList;
import java.util.List;

/**
 * Payment & Settlement modals (both require Slide-to-Confirm to prevent accidental wipes):
 *  - Receive Payment / Part Pay (FIFO allocation preview + 25%/50%/Full chips + excess guard)
 *  - Single-Bill Settle & Wipe
 */
final class PaymentSheets {
    private PaymentSheets() {}

    static void showPayment(
            final Activity activity,
            final MainActivity host,
            final String partyKey,
            final String singleBillId
    ) {
        final Models.AppState state = host.getAppState();
        List<Models.Bill> scopeBillsAll = singleBillId != null
                ? singletonIfFound(LedgerEngine.findBill(state, singleBillId))
                : LedgerEngine.getPartyBillsFifo(state, partyKey, null);
        if (scopeBillsAll.isEmpty()) return;

        boolean hasCash = false;
        double cashPend = 0, gstPend = 0;
        for (Models.Bill b : scopeBillsAll) {
            if (b.isGst()) gstPend += b.remaining();
            else { hasCash = true; cashPend += b.remaining(); }
        }
        final String[] scopeType = {
                singleBillId != null ? scopeBillsAll.get(0).type : (hasCash ? Models.TYPE_CASH : Models.TYPE_GST)
        };
        final double cashPendingTotal = cashPend;
        final double gstPendingTotal = gstPend;

        LinearLayout root = Sheets.makeSheetContainer(activity);
        final Dialog d = Sheets.createBottomSheet(activity, root, state.flagSecure);
        d.setCanceledOnTouchOutside(false);

        String title = singleBillId != null
                ? "Part Pay Challan #" + scopeBillsAll.get(0).challanNo
                : "Receive Payment — " + scopeBillsAll.get(0).party;
        String sub = singleBillId != null
                ? scopeBillsAll.get(0).party + (scopeBillsAll.get(0).city.isEmpty() ? "" : " • " + scopeBillsAll.get(0).city)
                : "Auto-allocates oldest open challans first (FIFO)";
        root.addView(Sheets.makeHeader(activity, title, sub, v -> d.dismiss(), null));

        int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.78f);
        Sheets.MaxHeightScrollView scroll = new Sheets.MaxHeightScrollView(activity, maxH);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(activity, 18), Theme.dp(activity, 14),
                Theme.dp(activity, 18), Theme.dp(activity, 24));

        final TextView segCash = Theme.makeButton(activity, "Cash " + FormatUtils.formatINR(cashPendingTotal),
                Theme.CASH, Color.WHITE, Color.TRANSPARENT, 38, 9);
        final TextView segGst = Theme.makeButton(activity, "GST " + FormatUtils.formatINR(gstPendingTotal),
                Color.TRANSPARENT, Theme.TEXT_MUTED, Color.TRANSPARENT, 38, 9);
        Theme.applyTabular(segCash);
        Theme.applyTabular(segGst);

        if (singleBillId == null) {
            body.addView(Sheets.makeFieldLabel(activity, "Apply Payment Against"));
            LinearLayout seg = new LinearLayout(activity);
            seg.setOrientation(LinearLayout.HORIZONTAL);
            seg.setBackground(Theme.roundRect(activity, Theme.BG, Theme.BORDER, 1f, 12f));
            seg.setPadding(Theme.dp(activity, 4), Theme.dp(activity, 4), Theme.dp(activity, 4), Theme.dp(activity, 4));
            seg.addView(segCash, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams sgLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            sgLp.leftMargin = Theme.dp(activity, 6);
            seg.addView(segGst, sgLp);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.bottomMargin = Theme.dp(activity, 14);
            body.addView(seg, slp);
        }

        body.addView(Sheets.makeFieldLabel(activity, "Amount Received (₹)"));
        final EditText inAmt = Sheets.makeInput(activity, "Enter amount received",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        Theme.applyTabular(inAmt);
        body.addView(inAmt);

        LinearLayout maxRow = new LinearLayout(activity);
        maxRow.setOrientation(LinearLayout.HORIZONTAL);
        maxRow.setGravity(Gravity.CENTER_VERTICAL);
        maxRow.setPadding(0, Theme.dp(activity, 6), 0, Theme.dp(activity, 6));
        final TextView maxLbl = Theme.makeText(activity, "Pending: ₹0", 12f, Theme.TEXT_MUTED, false);
        Theme.applyTabular(maxLbl);
        maxRow.addView(maxLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(maxRow);

        // Quick 25% / 50% / Full amount preset chips
        LinearLayout presetsRow = new LinearLayout(activity);
        presetsRow.setOrientation(LinearLayout.HORIZONTAL);
        final String[] pLabels = {"25%", "50%", "Full Amount"};
        final double[] pFracs = {0.25, 0.50, 1.0};
        for (int i = 0; i < 3; i++) {
            final double frac = pFracs[i];
            TextView pChip = Theme.makeSmallButton(activity, pLabels[i],
                    i == 2 ? Theme.CASH_BG : Theme.SURFACE_2,
                    i == 2 ? Theme.CASH : Theme.TEXT,
                    i == 2 ? Theme.CASH_BORDER : Theme.BORDER_STRONG);
            pChip.setMinHeight(Theme.dp(activity, 36));
            pChip.setOnClickListener(v -> {
                Theme.hapticTap(activity);
                List<Models.Bill> targets = singleBillId != null
                        ? singletonIfFound(LedgerEngine.findBill(state, singleBillId))
                        : LedgerEngine.getPartyBillsFifo(state, partyKey, scopeType[0]);
                double pending = 0;
                for (Models.Bill b : targets) pending += b.remaining();
                double chosen = frac >= 1.0 ? pending : Math.round(pending * frac);
                if (chosen > 0) {
                    inAmt.setText(FormatUtils.formatAmountInput(chosen));
                    inAmt.setSelection(inAmt.getText().length());
                }
            });
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, i == 2 ? 1.3f : 1f);
            if (i < 2) pLp.rightMargin = Theme.dp(activity, 7);
            presetsRow.addView(pChip, pLp);
        }
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = Theme.dp(activity, 10);
        body.addView(presetsRow, prLp);

        final LinearLayout previewBox = new LinearLayout(activity);
        previewBox.setOrientation(LinearLayout.VERTICAL);
        previewBox.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 12f));
        previewBox.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 10),
                Theme.dp(activity, 12), Theme.dp(activity, 10));
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.bottomMargin = Theme.dp(activity, 10);
        body.addView(previewBox, pbLp);

        final CheckBox chkPaper = new CheckBox(activity);
        chkPaper.setText("Add settled challan(s) to Paper Tear-Off Checklist");
        chkPaper.setTextSize(12.5f);
        chkPaper.setTextColor(Theme.TEXT);
        chkPaper.setChecked(true);
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cpLp.bottomMargin = Theme.dp(activity, 8);
        body.addView(chkPaper, cpLp);

        final SlideToConfirmView slider = new SlideToConfirmView(activity, false);
        slider.setSliderEnabled(false, "Enter amount above");
        body.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable updatePreview = () -> {
            List<Models.Bill> targets = singleBillId != null
                    ? singletonIfFound(LedgerEngine.findBill(state, singleBillId))
                    : LedgerEngine.getPartyBillsFifo(state, partyKey, scopeType[0]);

            boolean isGst = Models.TYPE_GST.equals(scopeType[0]);
            segCash.setBackground(Theme.roundRect(activity, isGst ? Color.TRANSPARENT : Theme.CASH, Color.TRANSPARENT, 0, 9));
            segCash.setTextColor(isGst ? (cashPendingTotal > 0 ? Theme.TEXT_MUTED : Theme.TEXT_LIGHT) : Color.WHITE);
            segGst.setBackground(Theme.roundRect(activity, isGst ? Theme.GST : Color.TRANSPARENT, Color.TRANSPARENT, 0, 9));
            segGst.setTextColor(isGst ? Color.WHITE : (gstPendingTotal > 0 ? Theme.TEXT_MUTED : Theme.TEXT_LIGHT));

            double pending = 0;
            for (Models.Bill b : targets) pending += b.remaining();
            maxLbl.setText("Pending in scope: " + FormatUtils.formatINR(pending));

            double entered = 0;
            try { entered = Double.parseDouble(inAmt.getText().toString().trim()); } catch (Exception ignored) {}

            previewBox.removeAllViews();
            if (targets.isEmpty()) {
                previewBox.addView(Theme.makeText(activity, "No open bills in this type.", 12.8f, Theme.TEXT_MUTED, false));
                slider.setSliderEnabled(false, "No open bills in scope");
                return;
            }
            if (entered <= 0.004) {
                previewBox.addView(Theme.makeText(activity,
                        "Enter an amount above to preview bill-by-bill adjustment.", 12.8f, Theme.TEXT_MUTED, false));
                slider.setSliderEnabled(false, "Enter amount above");
                return;
            }

            Models.AllocationPreview prev = LedgerEngine.previewAllocation(targets, entered);
            for (int i = 0; i < prev.lines.size(); i++) {
                Models.AllocationLine line = prev.lines.get(i);
                if (i > 0) previewBox.addView(Theme.makeDivider(activity),
                        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, Theme.dp(activity, 6), 0, Theme.dp(activity, 6));
                TextView l = Theme.makeText(activity,
                        "#" + line.bill.challanNo + " (" + FormatUtils.formatINR(line.beforeRemaining) + ")",
                        12.8f, Theme.TEXT, false);
                Theme.applyTabular(l);
                row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView r = Theme.makeText(activity,
                        line.willClear ? "Cleared & Wiped" : "Bal " + FormatUtils.formatINR(line.afterRemaining),
                        12.8f, line.willClear ? Theme.CASH : Theme.WARN, true);
                Theme.applyTabular(r);
                row.addView(r);
                previewBox.addView(row);
            }

            if (prev.excess > 0.004) {
                previewBox.addView(Theme.makeDivider(activity),
                        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
                LinearLayout exRow = new LinearLayout(activity);
                exRow.setOrientation(LinearLayout.HORIZONTAL);
                exRow.setPadding(0, Theme.dp(activity, 6), 0, Theme.dp(activity, 2));
                exRow.addView(Theme.makeText(activity, "Exceeds pending by", 12.8f, Theme.DANGER, true),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView exAmt = Theme.makeText(activity, FormatUtils.formatINR(prev.excess), 12.8f, Theme.DANGER, true);
                Theme.applyTabular(exAmt);
                exRow.addView(exAmt);
                previewBox.addView(exRow);
                slider.setSliderEnabled(false, "Amount exceeds pending dues");
            } else {
                slider.setSliderEnabled(true, null);
                slider.setLabels("Slide to confirm " + FormatUtils.formatINR(entered) + " →",
                        "Release to record payment");
            }
        };

        segCash.setOnClickListener(v -> { scopeType[0] = Models.TYPE_CASH; updatePreview.run(); });
        segGst.setOnClickListener(v -> { scopeType[0] = Models.TYPE_GST; updatePreview.run(); });
        inAmt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updatePreview.run(); }
        });

        slider.setListener(() -> {
            double amt;
            try { amt = Double.parseDouble(inAmt.getText().toString().trim()); } catch (Exception e) { amt = 0; }
            List<Models.Bill> targets = singleBillId != null
                    ? singletonIfFound(LedgerEngine.findBill(state, singleBillId))
                    : LedgerEngine.getPartyBillsFifo(state, partyKey, scopeType[0]);
            Models.UndoSnapshot undo = LedgerEngine.applyPayment(
                    state, targets, amt, chkPaper.isChecked(), System.currentTimeMillis());
            if (undo == null) {
                host.showToast("Enter a valid amount within pending dues", null);
                return;
            }
            host.saveStateAsync();
            d.dismiss();
            host.renderAll();
            host.showToast(undo.message, undo);
        });

        updatePreview.run();
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        d.show();
    }

    static void showSlideWipe(final Activity activity, final MainActivity host, final String billId) {
        final Models.AppState state = host.getAppState();
        final Models.Bill b = LedgerEngine.findBill(state, billId);
        if (b == null) return;

        LinearLayout root = Sheets.makeCenterContainer(activity);
        final Dialog d = Sheets.createCenterModal(activity, root, state.flagSecure);
        d.setCanceledOnTouchOutside(false);

        root.addView(Sheets.makeHeader(
                activity,
                "Settle Challan #" + b.challanNo,
                "Slide to confirm full payment received",
                v -> d.dismiss(),
                null
        ));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(activity, 18), Theme.dp(activity, 14),
                Theme.dp(activity, 18), Theme.dp(activity, 18));

        LinearLayout info = new LinearLayout(activity);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 12f));
        info.setPadding(Theme.dp(activity, 13), Theme.dp(activity, 12),
                Theme.dp(activity, 13), Theme.dp(activity, 12));

        info.addView(makeKeyValueRow(activity, "Party",
                b.city.isEmpty() ? b.party : b.party + " (" + b.city + ")", Theme.TEXT, false));
        info.addView(makeKeyValueRow(activity, "Type",
                b.isGst() ? "GST Bill" : "Cash (No GST)", b.isGst() ? Theme.GST : Theme.CASH, false));
        info.addView(makeKeyValueRow(activity, "Amount Settled",
                FormatUtils.formatINR(b.remaining()), Theme.CASH, true));
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iLp.bottomMargin = Theme.dp(activity, 12);
        body.addView(info, iLp);

        final CheckBox chkPaper = new CheckBox(activity);
        chkPaper.setText("Add Challan # to Paper Tear-Off Checklist");
        chkPaper.setTextSize(12.8f);
        chkPaper.setTextColor(Theme.TEXT);
        chkPaper.setChecked(true);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = Theme.dp(activity, 10);
        body.addView(chkPaper, cLp);

        SlideToConfirmView slider = new SlideToConfirmView(activity, true);
        slider.setLabels("Slide right to Mark Paid & Wipe →", "Release to settle & wipe");
        slider.setListener(() -> {
            Models.UndoSnapshot undo = LedgerEngine.settleSingleBill(
                    state, billId, chkPaper.isChecked(), System.currentTimeMillis());
            if (undo == null) return;
            host.saveStateAsync();
            d.dismiss();
            host.renderAll();
            host.showToast(undo.message, undo);
        });
        body.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView foot = Theme.makeText(activity,
                "Recoverable for 24 hours in Sync & Lock if done by mistake.", 11.5f, Theme.TEXT_MUTED, false);
        foot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = Theme.dp(activity, 10);
        body.addView(foot, fLp);

        root.addView(body);
        d.show();
    }

    private static List<Models.Bill> singletonIfFound(Models.Bill b) {
        List<Models.Bill> l = new ArrayList<>();
        if (b != null && b.remaining() > 0.004) l.add(b);
        return l;
    }

    private static LinearLayout makeKeyValueRow(
            Activity activity, String key, String value, int valColor, boolean big) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(activity, 3), 0, Theme.dp(activity, 3));
        row.addView(Theme.makeText(activity, key, 13f, Theme.TEXT_MUTED, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = Theme.makeText(activity, value, big ? 16.5f : 13.5f, valColor, true);
        Theme.applyTabular(v);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(v);
        return row;
    }
}
