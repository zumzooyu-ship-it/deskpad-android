package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.model.Models;

import java.util.ArrayList;
import java.util.List;

/**
 * Payment & Settlement bottom sheets (all require Slide-to-Confirm, support swipe-down-to-close):
 *  - showBillSettlement: unified Full Settle + Part Pay sheet for a single challan
 *  - showPayment: party-level FIFO Receive Payment sheet (Cash or GST scope)
 * Settled bills go into the single 24-hour Recovery Bin (no duplicate checklist).
 */
final class PaymentSheets {
    private PaymentSheets() {}

    /** Unified single-bill Settle sheet with a crisp Full Settle vs Part Pay toggle inside. */
    static void showBillSettlement(final Activity activity, final MainActivity host, final String billId) {
        final Models.AppState state = host.getAppState();
        final Models.Bill b = LedgerEngine.findBill(state, billId);
        if (b == null || b.remaining() <= 0.004) return;

        final boolean[] isPartMode = {false};

        final Sheets.SwipeDismissLayout root = Sheets.makeSheetContainer(activity);
        final Dialog d = Sheets.createBottomSheet(activity, root, state.flagSecure);
        d.setCanceledOnTouchOutside(true);

        LinearLayout header = Sheets.makeHeader(
                activity,
                "Settle Challan #" + b.challanNo,
                b.party + (b.city.isEmpty() ? "" : " • " + b.city),
                v -> Sheets.safeDismiss(d),
                null
        );
        root.addView(header);

        int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.80f);
        Sheets.MaxHeightScrollView scroll = new Sheets.MaxHeightScrollView(activity, maxH);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(activity, 18), Theme.dp(activity, 14),
                Theme.dp(activity, 18), Theme.dp(activity, 24));

        // Segmented toggle: Full Settle | Part Pay
        LinearLayout seg = new LinearLayout(activity);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 12f));
        seg.setPadding(Theme.dp(activity, 4), Theme.dp(activity, 4),
                Theme.dp(activity, 4), Theme.dp(activity, 4));
        final TextView segFull = Theme.makeButton(activity, "Full Settle",
                Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 38, 9);
        final TextView segPart = Theme.makeButton(activity, "Part Pay",
                Color.TRANSPARENT, Theme.TEXT_MUTED, Color.TRANSPARENT, 38, 9);
        seg.addView(segFull, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        spLp.leftMargin = Theme.dp(activity, 6);
        seg.addView(segPart, spLp);
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.bottomMargin = Theme.dp(activity, 14);
        body.addView(seg, segLp);

        // Summary box
        LinearLayout info = new LinearLayout(activity);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 12f));
        info.setPadding(Theme.dp(activity, 13), Theme.dp(activity, 11),
                Theme.dp(activity, 13), Theme.dp(activity, 11));
        info.addView(makeKeyValueRow(activity, "Bill Type",
                b.isGst() ? "GST Bill" : "Cash (No GST)", b.isGst() ? Theme.GST : Theme.CASH, false));
        info.addView(makeKeyValueRow(activity, "Current Due",
                FormatUtils.formatINR(b.remaining()), Theme.TEXT, true));
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iLp.bottomMargin = Theme.dp(activity, 12);
        body.addView(info, iLp);

        // Part pay section (hidden in Full Settle mode for zero clutter!)
        final LinearLayout partSection = new LinearLayout(activity);
        partSection.setOrientation(LinearLayout.VERTICAL);
        partSection.setVisibility(View.GONE);

        partSection.addView(Sheets.makeFieldLabel(activity, "Amount Received (₹)"));
        final EditText inAmt = Sheets.makeInput(activity, "Enter partial amount",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        Theme.applyTabular(inAmt);
        partSection.addView(inAmt);

        LinearLayout presetsRow = new LinearLayout(activity);
        presetsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = Theme.dp(activity, 8);
        prLp.bottomMargin = Theme.dp(activity, 10);
        final String[] pLabels = {"25%", "50%", "75%"};
        final double[] pFracs = {0.25, 0.50, 0.75};
        for (int i = 0; i < 3; i++) {
            final double frac = pFracs[i];
            TextView pChip = Theme.makeSmallButton(activity, pLabels[i],
                    Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG);
            pChip.setMinHeight(Theme.dp(activity, 36));
            pChip.setOnClickListener(v -> {
                Theme.hapticTap(activity);
                double chosen = Math.round(b.remaining() * frac);
                if (chosen > 0) {
                    inAmt.setText(FormatUtils.formatAmountInput(chosen));
                    inAmt.setSelection(inAmt.getText().length());
                }
            });
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) plp.rightMargin = Theme.dp(activity, 7);
            presetsRow.addView(pChip, plp);
        }
        partSection.addView(presetsRow, prLp);

        final TextView partPreview = Theme.makeText(activity, "", 12.6f, Theme.TEXT_MUTED, true);
        Theme.applyTabular(partPreview);
        partPreview.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 9),
                Theme.dp(activity, 12), Theme.dp(activity, 9));
        partPreview.setBackground(Theme.roundRect(activity, Theme.SURFACE, Theme.BORDER, 1f, 10f));
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pvLp.bottomMargin = Theme.dp(activity, 12);
        partSection.addView(partPreview, pvLp);

        body.addView(partSection);

        final SlideToConfirmView slider = new SlideToConfirmView(activity, true);
        body.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable updateUi = () -> {
            boolean part = isPartMode[0];
            segFull.setBackground(Theme.roundRect(activity, part ? Color.TRANSPARENT : Theme.PRIMARY, Color.TRANSPARENT, 0, 9));
            segFull.setTextColor(part ? Theme.TEXT_MUTED : Color.WHITE);
            segPart.setBackground(Theme.roundRect(activity, part ? Theme.PRIMARY : Color.TRANSPARENT, Color.TRANSPARENT, 0, 9));
            segPart.setTextColor(part ? Color.WHITE : Theme.TEXT_MUTED);
            partSection.setVisibility(part ? View.VISIBLE : View.GONE);

            if (!part) {
                slider.setSliderEnabled(true, null);
                slider.setLabels("Slide to settle " + FormatUtils.formatINR(b.remaining()) + " →",
                        "Release to settle & wipe");
                return;
            }
            double entered = 0;
            try { entered = Double.parseDouble(inAmt.getText().toString().trim()); } catch (Exception ignored) {}
            double rem = b.remaining();
            if (entered <= 0.004) {
                partPreview.setText("Enter an amount received to preview remaining balance.");
                partPreview.setTextColor(Theme.TEXT_MUTED);
                slider.setSliderEnabled(false, "Enter amount above");
            } else if (entered > rem + 0.004) {
                partPreview.setText("Exceeds due amount by " + FormatUtils.formatINR(entered - rem));
                partPreview.setTextColor(Theme.DANGER);
                slider.setSliderEnabled(false, "Amount exceeds bill due");
            } else if (rem - entered <= 0.004) {
                partPreview.setText("Clears full bill & moves to 24h Recovery Bin.");
                partPreview.setTextColor(Theme.CASH);
                slider.setSliderEnabled(true, null);
                slider.setLabels("Slide to settle " + FormatUtils.formatINR(rem) + " →",
                        "Release to settle & wipe");
            } else {
                partPreview.setText("Remaining balance after payment: " + FormatUtils.formatINR(rem - entered));
                partPreview.setTextColor(Theme.WARN_TEXT);
                slider.setSliderEnabled(true, null);
                slider.setLabels("Slide to record " + FormatUtils.formatINR(entered) + " →",
                        "Release to save part pay");
            }
        };

        segFull.setOnClickListener(v -> { isPartMode[0] = false; updateUi.run(); });
        segPart.setOnClickListener(v -> { isPartMode[0] = true; updateUi.run(); });
        inAmt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateUi.run(); }
        });

        slider.setListener(() -> {
            Models.UndoSnapshot undo;
            if (!isPartMode[0]) {
                undo = LedgerEngine.settleSingleBill(state, billId, false, System.currentTimeMillis());
            } else {
                double amt = 0;
                try { amt = Double.parseDouble(inAmt.getText().toString().trim()); } catch (Exception ignored) {}
                undo = LedgerEngine.applyPayment(state, singletonIfFound(LedgerEngine.findBill(state, billId)),
                        amt, false, System.currentTimeMillis());
            }
            if (undo == null) {
                host.showToast("Enter a valid amount within pending dues", null);
                return;
            }
            host.saveStateAsync();
            Sheets.safeDismiss(d);
            host.renderAll();
            host.showToast(undo.message, undo);
        });

        TextView foot = Theme.makeText(activity,
                "Settled bills stay recoverable for 24h in Settings — tick them off there once torn from your book.",
                11.5f, Theme.TEXT_MUTED, false);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(Theme.dp(activity, 2), 1f);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = Theme.dp(activity, 12);
        body.addView(foot, fLp);

        updateUi.run();
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.setSwipeTargets(header, scroll);
        Sheets.safeShow(activity, d);
    }

    /** Party-level FIFO Receive Payment sheet (scoped to Cash or GST bills). */
    static void showPartyPayment(final Activity activity, final MainActivity host, final String partyKey) {
        final Models.AppState state = host.getAppState();
        List<Models.Bill> scopeBillsAll = LedgerEngine.getPartyBillsFifo(state, partyKey, null);
        if (scopeBillsAll.isEmpty()) return;

        boolean hasCash = false;
        double cashPend = 0, gstPend = 0;
        for (Models.Bill b : scopeBillsAll) {
            if (b.isGst()) gstPend += b.remaining();
            else { hasCash = true; cashPend += b.remaining(); }
        }
        final String[] scopeType = {hasCash ? Models.TYPE_CASH : Models.TYPE_GST};
        final double cashPendingTotal = cashPend;
        final double gstPendingTotal = gstPend;

        final Sheets.SwipeDismissLayout root = Sheets.makeSheetContainer(activity);
        final Dialog d = Sheets.createBottomSheet(activity, root, state.flagSecure);
        d.setCanceledOnTouchOutside(true);

        LinearLayout header = Sheets.makeHeader(
                activity,
                "Receive Payment — " + scopeBillsAll.get(0).party,
                "Auto-allocates oldest open challans first (FIFO)",
                v -> Sheets.safeDismiss(d),
                null
        );
        root.addView(header);

        int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.80f);
        Sheets.MaxHeightScrollView scroll = new Sheets.MaxHeightScrollView(activity, maxH);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(activity, 18), Theme.dp(activity, 14),
                Theme.dp(activity, 18), Theme.dp(activity, 24));

        final FitTextView segCash = makeFitSegmentBtn(activity, "Cash " + FormatUtils.formatINR(cashPendingTotal),
                Theme.CASH, Color.WHITE);
        final FitTextView segGst = makeFitSegmentBtn(activity, "GST " + FormatUtils.formatINR(gstPendingTotal),
                Color.TRANSPARENT, Theme.TEXT_MUTED);
        Theme.applyTabular(segCash);
        Theme.applyTabular(segGst);

        body.addView(Sheets.makeFieldLabel(activity, "Apply Payment Against"));
        LinearLayout seg = new LinearLayout(activity);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 12f));
        seg.setPadding(Theme.dp(activity, 4), Theme.dp(activity, 4), Theme.dp(activity, 4), Theme.dp(activity, 4));
        seg.addView(segCash, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams sgLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sgLp.leftMargin = Theme.dp(activity, 6);
        seg.addView(segGst, sgLp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = Theme.dp(activity, 14);
        body.addView(seg, slp);

        body.addView(Sheets.makeFieldLabel(activity, "Amount Received (₹)"));
        final EditText inAmt = Sheets.makeInput(activity, "Enter amount received",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        Theme.applyTabular(inAmt);
        body.addView(inAmt);

        final TextView maxLbl = Theme.makeText(activity, "Pending: ₹0", 12f, Theme.TEXT_MUTED, false);
        Theme.applyTabular(maxLbl);
        maxLbl.setPadding(0, Theme.dp(activity, 6), 0, Theme.dp(activity, 6));
        body.addView(maxLbl);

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
                List<Models.Bill> targets = LedgerEngine.getPartyBillsFifo(state, partyKey, scopeType[0]);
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
        pbLp.bottomMargin = Theme.dp(activity, 12);
        body.addView(previewBox, pbLp);

        final SlideToConfirmView slider = new SlideToConfirmView(activity, false);
        slider.setSliderEnabled(false, "Enter amount above");
        body.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable updatePreview = () -> {
            List<Models.Bill> targets = LedgerEngine.getPartyBillsFifo(state, partyKey, scopeType[0]);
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
                l.setSingleLine(true);
                l.setEllipsize(TextUtils.TruncateAt.END);
                Theme.applyTabular(l);
                LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lLp.rightMargin = Theme.dp(activity, 10);
                row.addView(l, lLp);
                TextView r = Theme.makeText(activity,
                        line.willClear ? "Cleared & Wiped" : "Bal " + FormatUtils.formatINR(line.afterRemaining),
                        12.8f, line.willClear ? Theme.CASH : Theme.WARN_TEXT, true);
                r.setSingleLine(true);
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
            List<Models.Bill> targets = LedgerEngine.getPartyBillsFifo(state, partyKey, scopeType[0]);
            Models.UndoSnapshot undo = LedgerEngine.applyPayment(
                    state, targets, amt, false, System.currentTimeMillis());
            if (undo == null) {
                host.showToast("Enter a valid amount within pending dues", null);
                return;
            }
            host.saveStateAsync();
            Sheets.safeDismiss(d);
            host.renderAll();
            host.showToast(undo.message, undo);
        });

        updatePreview.run();
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.setSwipeTargets(header, scroll);
        Sheets.safeShow(activity, d);
    }

    private static List<Models.Bill> singletonIfFound(Models.Bill b) {
        List<Models.Bill> l = new ArrayList<>();
        if (b != null && b.remaining() > 0.004) l.add(b);
        return l;
    }

    private static FitTextView makeFitSegmentBtn(Activity activity, String label, int bg, int fg) {
        FitTextView b = new FitTextView(activity, 13.2f, 9.5f);
        b.setText(label);
        b.setTextColor(fg);
        b.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Theme.dp(activity, 38));
        b.setPadding(Theme.dp(activity, 8), Theme.dp(activity, 6), Theme.dp(activity, 8), Theme.dp(activity, 6));
        b.setBackground(Theme.roundRect(activity, bg, Color.TRANSPARENT, 0, 9));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private static LinearLayout makeKeyValueRow(
            Activity activity, String key, String value, int valColor, boolean big) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(activity, 3.5f), 0, Theme.dp(activity, 3.5f));
        TextView kTv = Theme.makeText(activity, key, 13f, Theme.TEXT_MUTED, false);
        kTv.setSingleLine(true);
        LinearLayout.LayoutParams kLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kLp.rightMargin = Theme.dp(activity, 12);
        row.addView(kTv, kLp);
        TextView v = Theme.makeText(activity, value, big ? 16.5f : 13.5f, valColor, true);
        Theme.applyTabular(v);
        v.setGravity(Gravity.END);
        v.setMaxLines(2);
        v.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }
}
