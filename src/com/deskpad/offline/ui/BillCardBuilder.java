package com.deskpad.offline.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.data.PhotoProcessor;
import com.deskpad.offline.data.StorageManager;
import com.deskpad.offline.model.Models;

import java.io.File;
import java.util.concurrent.ExecutorService;

/**
 * Calm, clutter-free Warm Paper Ledger card builders for Parties and Bills.
 *  - Party cards: Party Name + Total ₹ / City • N Challans + Aging pill (plus subtle split only when mixed/partial).
 *  - Bill cards: Tap card body for details & edit; ONE clean Settle button on the card (Part Pay lives inside Settle sheet).
 */
public final class BillCardBuilder {
    private BillCardBuilder() {}

    public interface BillActions {
        void onOpenDetail(Models.Bill bill);
        void onViewPhoto(Models.Bill bill);
        void onSettle(Models.Bill bill);
    }

    /** Exact aging pill styling matching the warm paper ledger palette. */
    static TextView makeAgingPill(Context ctx, int days) {
        String text;
        int fg, bg;
        if (days >= LedgerEngine.OVERDUE_DAYS) {
            text = days + " Days Overdue";
            fg = Color.WHITE;
            bg = Theme.DANGER;
        } else if (days >= 15) {
            text = days + " Days";
            fg = Theme.WARN_TEXT;
            bg = Theme.WARN_BG;
        } else if (days <= 0) {
            text = "Today";
            fg = Theme.SAGE_TEXT;
            bg = Theme.SAGE_BG;
        } else {
            text = days + (days == 1 ? " Day" : " Days");
            fg = Theme.SAGE_TEXT;
            bg = Theme.SAGE_BG;
        }
        TextView tv = Theme.makeText(ctx, text, 11f, fg, true);
        Theme.applyTabular(tv);
        tv.setSingleLine(true);
        tv.setPadding(Theme.dp(ctx, 9), Theme.dp(ctx, 3.5f), Theme.dp(ctx, 9), Theme.dp(ctx, 3.5f));
        tv.setBackground(Theme.roundRect(ctx, bg, Color.TRANSPARENT, 0f, 7f));
        return tv;
    }

    /** Solid mini Cash/GST badge with crisp vector icon matching the hero pills. */
    static LinearLayout makeSolidTypeBadge(Context ctx, boolean isGst) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        int bg = isGst ? Theme.GST : Theme.CASH;
        pill.setBackground(Theme.roundRect(ctx, bg, Color.TRANSPARENT, 0f, 6f));
        pill.setPadding(Theme.dp(ctx, 6.5f), Theme.dp(ctx, 2.5f), Theme.dp(ctx, 7f), Theme.dp(ctx, 2.5f));

        ImageView ic = new ImageView(ctx);
        ic.setImageDrawable(Icons.create(ctx, isGst ? Icons.Kind.DOC : Icons.Kind.CASH_NOTE, Color.WHITE, 11, 2.0f));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Theme.dp(ctx, 11), Theme.dp(ctx, 11));
        ilp.rightMargin = Theme.dp(ctx, 4);
        pill.addView(ic, ilp);

        TextView tv = Theme.makeText(ctx, isGst ? "GST" : "Cash", 10.5f, Color.WHITE, true);
        tv.setSingleLine(true);
        pill.addView(tv);
        return pill;
    }

    public static View buildPartyCard(Context ctx, Models.PartyGroup p, View.OnClickListener onClick) {
        LinearLayout outer = new LinearLayout(ctx);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 4.5f), Theme.dp(ctx, 16), Theme.dp(ctx, 4.5f));

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.cardRipple(ctx));
        card.setPadding(Theme.dp(ctx, 15), Theme.dp(ctx, 14), Theme.dp(ctx, 15), Theme.dp(ctx, 14));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(onClick);

        // Row 1: Party Name | Total ₹
        LinearLayout r1 = new LinearLayout(ctx);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = Theme.makeText(ctx, p.party, 15.8f, Theme.TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.rightMargin = Theme.dp(ctx, 10);
        r1.addView(name, nlp);

        FitTextView amt = new FitTextView(ctx, 16.5f, 11.0f);
        amt.setText(FormatUtils.formatINR(p.total));
        amt.setTextColor(Theme.TEXT);
        amt.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        amt.setGravity(Gravity.END);
        amt.setMaxWidth(Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.42f));
        Theme.applyTabular(amt);
        r1.addView(amt, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(r1);

        // Row 2: City • N Challans | Aging Pill
        LinearLayout r2 = new LinearLayout(ctx);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = Theme.dp(ctx, 6);

        int count = p.bills.size();
        String subText = (p.city.isEmpty() ? "No city" : p.city)
                + "  •  " + count + (count == 1 ? " Challan" : " Challans");
        TextView sub = Theme.makeText(ctx, subText, 12.6f, Theme.TEXT_MUTED, false);
        Theme.applyTabular(sub);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slp.rightMargin = Theme.dp(ctx, 8);
        r2.addView(sub, slp);

        r2.addView(makeAgingPill(ctx, p.oldestAgeDays));
        card.addView(r2, r2Lp);

        // Optional subtle split line ONLY when mixed Cash+GST or partial payment exists
        boolean mixed = (p.cashTotal > 0.004 && p.gstTotal > 0.004);
        if (mixed || p.hasPartial) {
            FlowBadges splitRow = new FlowBadges(ctx);
            if (p.cashTotal > 0.004) {
                splitRow.add(Theme.makeBadge(ctx, "Cash " + FormatUtils.formatINR(p.cashTotal),
                        Theme.CASH, Theme.CASH_BG, Theme.CASH_BORDER, true));
            }
            if (p.gstTotal > 0.004) {
                splitRow.add(Theme.makeBadge(ctx, "GST " + FormatUtils.formatINR(p.gstTotal),
                        Theme.GST, Theme.GST_BG, Theme.GST_BORDER, true));
            }
            if (p.hasPartial) {
                splitRow.add(Theme.makeBadge(ctx, "Partial",
                        Theme.WARN_TEXT, Theme.WARN_BG, Theme.WARN_BORDER, false));
            }
            LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            srLp.topMargin = Theme.dp(ctx, 8);
            card.addView(splitRow, srLp);
        }

        outer.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return outer;
    }

    public static View buildBillCard(
            Context ctx,
            Models.Bill b,
            boolean showParty,
            boolean withOuterPadding,
            String todayIso,
            StorageManager storage,
            ExecutorService ioPool,
            Handler uiHandler,
            BillActions actions
    ) {
        LinearLayout outer = new LinearLayout(ctx);
        outer.setOrientation(LinearLayout.VERTICAL);
        if (withOuterPadding) {
            outer.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 4.5f), Theme.dp(ctx, 16), Theme.dp(ctx, 5));
        } else {
            outer.setPadding(0, Theme.dp(ctx, 4.5f), 0, Theme.dp(ctx, 5));
        }

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.cardRipple(ctx));
        card.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 13), Theme.dp(ctx, 14), Theme.dp(ctx, 12));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> actions.onOpenDetail(b));

        // Top row: #serial + type + date | Remaining ₹
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.TOP);

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);

        FlowBadges meta = new FlowBadges(ctx);
        TextView challanBadge = Theme.makeBadge(ctx, "#" + b.challanNo, Theme.TEXT, Theme.SURFACE_2, Theme.BORDER, true);
        challanBadge.setTextSize(11.8f);
        meta.add(challanBadge);
        meta.add(makeSolidTypeBadge(ctx, b.isGst()));

        String dateStr = FormatUtils.formatDateShort(b.date);
        if (!dateStr.isEmpty()) {
            TextView dt = Theme.makeText(ctx, dateStr, 11.8f, Theme.TEXT_MUTED, false);
            Theme.applyTabular(dt);
            dt.setPadding(Theme.dp(ctx, 2), Theme.dp(ctx, 3), Theme.dp(ctx, 2), 0);
            meta.add(dt);
        }
        left.addView(meta);

        if (showParty) {
            String pLine = b.city.isEmpty() ? b.party : (b.party + " • " + b.city);
            TextView partyTv = Theme.makeText(ctx, pLine, 14.8f, Theme.TEXT, true);
            partyTv.setMaxLines(1);
            partyTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.topMargin = Theme.dp(ctx, 7);
            left.addView(partyTv, plp);
        }

        if (b.note != null && !b.note.trim().isEmpty()) {
            TextView noteTv = Theme.makeText(ctx, b.note.trim(), 12.5f, Theme.TEXT_MUTED, false);
            noteTv.setMaxLines(1);
            noteTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Theme.dp(ctx, 3);
            left.addView(noteTv, nlp);
        }

        top.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Amount column right
        LinearLayout amtCol = new LinearLayout(ctx);
        amtCol.setOrientation(LinearLayout.VERTICAL);
        amtCol.setGravity(Gravity.END);
        amtCol.setPadding(Theme.dp(ctx, 8), 0, 0, 0);

        int maxAmtW = Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.38f);
        FitTextView remTv = new FitTextView(ctx, 16.8f, 11.0f);
        remTv.setText(FormatUtils.formatINR(b.remaining()));
        remTv.setTextColor(Theme.TEXT);
        remTv.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        remTv.setGravity(Gravity.END);
        remTv.setMaxWidth(maxAmtW);
        Theme.applyTabular(remTv);
        amtCol.addView(remTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (b.paid > 0.004) {
            FitTextView origTv = new FitTextView(ctx, 11.2f, 9.0f);
            origTv.setText(FormatUtils.formatINR(b.amount));
            origTv.setTextColor(Theme.TEXT_MUTED);
            origTv.setGravity(Gravity.END);
            origTv.setMaxWidth(maxAmtW);
            Theme.applyTabular(origTv);
            origTv.setPaintFlags(origTv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            amtCol.addView(origTv);

            FitTextView paidTv = new FitTextView(ctx, 11f, 8.8f);
            paidTv.setText("Paid " + FormatUtils.formatINR(b.paid));
            paidTv.setTextColor(Theme.WARN_TEXT);
            paidTv.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
            paidTv.setGravity(Gravity.END);
            paidTv.setMaxWidth(maxAmtW);
            Theme.applyTabular(paidTv);
            amtCol.addView(paidTv);
        }
        top.addView(amtCol);
        card.addView(top);

        // Optional crisp slip photo chip (tap thumbnail directly to open zoomable lightbox!)
        File pFile = b.photoFile != null ? storage.getPhotoFile(b.photoFile) : null;
        if (pFile != null && pFile.exists()) {
            LinearLayout chip = new LinearLayout(ctx);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(Theme.ripple(ctx, Theme.SURFACE_2, Theme.BORDER, 1f, 9f, Color.parseColor("#141E2421")));
            chip.setPadding(Theme.dp(ctx, 6), Theme.dp(ctx, 5), Theme.dp(ctx, 10), Theme.dp(ctx, 5));
            chip.setMinimumHeight(Theme.dp(ctx, 36));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> actions.onViewPhoto(b));

            final ImageView thumb = new ImageView(ctx);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(Theme.roundRect(ctx, Theme.BORDER, Theme.BORDER, 1f, 6f));
            thumb.setClipToOutline(true);
            final String tagKey = pFile.getName() + "@" + b.photoRotation;
            thumb.setTag(tagKey);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Theme.dp(ctx, 26), Theme.dp(ctx, 26));
            tlp.rightMargin = Theme.dp(ctx, 8);
            chip.addView(thumb, tlp);

            TextView slipLbl = Theme.makeText(ctx, "Slip Photo", 12f, Theme.TEXT, true);
            slipLbl.setSingleLine(true);
            chip.addView(slipLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            ImageView zIc = new ImageView(ctx);
            zIc.setImageDrawable(Icons.create(ctx, Icons.Kind.ZOOM_IN, Theme.TEXT_MUTED, 14, 2.0f));
            chip.addView(zIc, new LinearLayout.LayoutParams(Theme.dp(ctx, 14), Theme.dp(ctx, 14)));

            LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chLp.topMargin = Theme.dp(ctx, 9);
            card.addView(chip, chLp);

            final int rot = b.photoRotation;
            try {
                ioPool.execute(() -> {
                    final Bitmap bmp = PhotoProcessor.loadThumbnail(pFile, rot);
                    if (bmp != null) {
                        uiHandler.post(() -> {
                            if (tagKey.equals(thumb.getTag()) && !bmp.isRecycled()) {
                                thumb.setImageBitmap(bmp);
                            }
                        });
                    }
                });
            } catch (Throwable ignored) {}
        }

        // Single clean footer row: Aging pill (left) + ONE crisp Settle pill (right)!
        // (Tap anywhere on the card for full details & Edit; Part Pay lives right inside Settle!)
        LinearLayout foot = new LinearLayout(ctx);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = Theme.dp(ctx, 10);

        int days = FormatUtils.ageDaysFrom(b.date, todayIso);
        LinearLayout leftMeta = new LinearLayout(ctx);
        leftMeta.setOrientation(LinearLayout.HORIZONTAL);
        leftMeta.setGravity(Gravity.CENTER_VERTICAL);
        leftMeta.addView(makeAgingPill(ctx, days));
        foot.addView(leftMeta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView settleBtn = Theme.makeText(ctx, "Settle", 12.8f, Color.WHITE, true);
        settleBtn.setGravity(Gravity.CENTER);
        settleBtn.setMinHeight(Theme.dp(ctx, 36));
        settleBtn.setPadding(Theme.dp(ctx, 20), Theme.dp(ctx, 7), Theme.dp(ctx, 20), Theme.dp(ctx, 7));
        settleBtn.setBackground(Theme.ripple(ctx, Theme.PRIMARY, Color.TRANSPARENT, 0f, 99f,
                Color.parseColor("#33FFFFFF")));
        settleBtn.setClickable(true);
        settleBtn.setFocusable(true);
        settleBtn.setOnClickListener(v -> actions.onSettle(b));
        foot.addView(settleBtn);

        card.addView(foot, fLp);
        outer.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return outer;
    }

    /** Lightweight wrapping badge row (prevents horizontal overflow on narrow 320dp phones!). */
    public static final class FlowBadges extends ViewGroup {
        private final int hGap;
        private final int vGap;

        public FlowBadges(Context ctx) {
            super(ctx);
            this.hGap = Theme.dp(ctx, 6);
            this.vGap = Theme.dp(ctx, 5);
        }

        public void add(View child) {
            addView(child, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int maxW = MeasureSpec.getSize(widthMeasureSpec);
            int modeW = MeasureSpec.getMode(widthMeasureSpec);
            if (modeW == MeasureSpec.UNSPECIFIED) maxW = Integer.MAX_VALUE;

            int x = 0, y = 0, rowH = 0, widest = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                measureChild(child, MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int cw = child.getMeasuredWidth();
                int ch = child.getMeasuredHeight();
                if (x > 0 && x + cw > maxW) {
                    widest = Math.max(widest, x - hGap);
                    x = 0;
                    y += rowH + vGap;
                    rowH = 0;
                }
                x += cw + hGap;
                rowH = Math.max(rowH, ch);
            }
            widest = Math.max(widest, x > 0 ? x - hGap : 0);
            int totalH = y + rowH;
            int resolvedW = (modeW == MeasureSpec.EXACTLY) ? maxW : Math.min(widest, maxW);
            setMeasuredDimension(resolvedW, totalH);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int maxW = r - l;
            int x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                int cw = child.getMeasuredWidth();
                int ch = child.getMeasuredHeight();
                if (x > 0 && x + cw > maxW) {
                    x = 0;
                    y += rowH + vGap;
                    rowH = 0;
                }
                child.layout(x, y, x + cw, y + ch);
                x += cw + hGap;
                rowH = Math.max(rowH, ch);
            }
        }
    }
}
