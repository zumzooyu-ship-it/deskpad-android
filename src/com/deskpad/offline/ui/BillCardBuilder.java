package com.deskpad.offline.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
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
 * Clean card builders for Party rows and Bill rows (used in All Bills & Party Detail).
 * Bill cards feature a dedicated full-width 42dp action button row (Edit / Part Pay / Settle)
 * for effortless single-thumb tapping at a busy shop counter.
 */
public final class BillCardBuilder {
    private BillCardBuilder() {}

    public interface BillActions {
        void onViewPhoto(Models.Bill bill);
        void onEdit(Models.Bill bill);
        void onPartPay(Models.Bill bill);
        void onSettle(Models.Bill bill);
    }

    public static View buildPartyCard(Context ctx, Models.PartyGroup p, View.OnClickListener onClick) {
        LinearLayout outer = new LinearLayout(ctx);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 5), Theme.dp(ctx, 16), Theme.dp(ctx, 5));

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Theme.cardRipple(ctx));
        card.setElevation(Theme.dp(ctx, 1));
        card.setPadding(Theme.dp(ctx, 13), Theme.dp(ctx, 13), Theme.dp(ctx, 11), Theme.dp(ctx, 13));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(onClick);

        // Avatar
        String initial = p.party.isEmpty() ? "?" : p.party.substring(0, 1).toUpperCase();
        TextView avatar = Theme.makeText(ctx, initial, 16f, Theme.PRIMARY, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(Theme.roundRect(ctx, Theme.SURFACE_2, Theme.BORDER, 1f, 12f));
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(Theme.dp(ctx, 42), Theme.dp(ctx, 42));
        avLp.rightMargin = Theme.dp(ctx, 12);
        card.addView(avatar, avLp);

        // Info column
        LinearLayout info = new LinearLayout(ctx);
        info.setOrientation(LinearLayout.VERTICAL);

        TextView name = Theme.makeText(ctx, p.party, 15.2f, Theme.TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(name);

        TextView city = Theme.makeText(ctx, p.city.isEmpty() ? "No city" : p.city, 12.5f, Theme.TEXT_MUTED, false);
        city.setSingleLine(true);
        city.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(city);

        FlowBadges badges = new FlowBadges(ctx);
        if (p.cashTotal > 0.004) {
            badges.add(Theme.makeBadge(ctx, "Cash " + FormatUtils.formatINR(p.cashTotal), Theme.CASH, Theme.CASH_BG, Theme.CASH_BORDER, true));
        }
        if (p.gstTotal > 0.004) {
            badges.add(Theme.makeBadge(ctx, "GST " + FormatUtils.formatINR(p.gstTotal), Theme.GST, Theme.GST_BG, Theme.GST_BORDER, true));
        }
        if (p.hasPartial) {
            badges.add(Theme.makeBadge(ctx, "Partial", Theme.WARN, Theme.WARN_BG, Theme.WARN_BORDER, false));
        }
        if (p.oldestAgeDays >= LedgerEngine.OVERDUE_DAYS) {
            badges.add(Theme.makeBadge(ctx, p.oldestAgeDays + "d old", Theme.DANGER, Theme.DANGER_BG, Theme.DANGER_BORDER, true));
        }
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = Theme.dp(ctx, 6);
        info.addView(badges, bLp);

        card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Amount column
        LinearLayout right = new LinearLayout(ctx);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        right.setPadding(Theme.dp(ctx, 10), 0, Theme.dp(ctx, 4), 0);

        TextView amt = Theme.makeText(ctx, FormatUtils.formatINR(p.total), 16.5f, Theme.TEXT, true);
        Theme.applyTabular(amt);
        amt.setSingleLine(true);
        right.addView(amt);

        int count = p.bills.size();
        TextView cnt = Theme.makeText(ctx, count + (count == 1 ? " challan" : " challans"), 11.5f, Theme.TEXT_MUTED, false);
        Theme.applyTabular(cnt);
        cnt.setSingleLine(true);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = Theme.dp(ctx, 2);
        right.addView(cnt, cLp);
        card.addView(right);

        // Subtle chevron signaling card opens detail view
        ImageView chev = new ImageView(ctx);
        chev.setImageDrawable(Icons.create(ctx, Icons.Kind.CHEVRON_RIGHT, Theme.TEXT_LIGHT, 16, 2.2f));
        card.addView(chev, new LinearLayout.LayoutParams(Theme.dp(ctx, 16), Theme.dp(ctx, 16)));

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
            outer.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 5), Theme.dp(ctx, 16), Theme.dp(ctx, 6));
        } else {
            outer.setPadding(0, Theme.dp(ctx, 5), 0, Theme.dp(ctx, 6));
        }

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.roundRect(ctx, Theme.SURFACE, Theme.BORDER, 1f, 16f));
        card.setElevation(Theme.dp(ctx, 1));
        card.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 13), Theme.dp(ctx, 14), Theme.dp(ctx, 13));

        // Top row: metadata left + amount right
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.TOP);

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);

        FlowBadges meta = new FlowBadges(ctx);
        TextView challanBadge = Theme.makeBadge(ctx, "#" + b.challanNo, Theme.TEXT, Theme.SURFACE_2, Theme.BORDER, true);
        challanBadge.setTextSize(12.2f);
        meta.add(challanBadge);

        if (b.isGst()) {
            meta.add(Theme.makeBadge(ctx, "GST", Theme.GST, Theme.GST_BG, Theme.GST_BORDER, false));
        } else {
            meta.add(Theme.makeBadge(ctx, "Cash", Theme.CASH, Theme.CASH_BG, Theme.CASH_BORDER, false));
        }

        String dateStr = FormatUtils.formatDateShort(b.date);
        if (!dateStr.isEmpty()) {
            TextView dt = Theme.makeText(ctx, dateStr, 12f, Theme.TEXT_MUTED, false);
            Theme.applyTabular(dt);
            dt.setPadding(Theme.dp(ctx, 2), Theme.dp(ctx, 3), Theme.dp(ctx, 2), 0);
            meta.add(dt);
        }

        int days = FormatUtils.ageDaysFrom(b.date, todayIso);
        if (days >= LedgerEngine.OVERDUE_DAYS) {
            meta.add(Theme.makeBadge(ctx, days + "d old", Theme.DANGER, Theme.DANGER_BG, Theme.DANGER_BORDER, true));
        } else if (days > 0) {
            meta.add(Theme.makeBadge(ctx, days + "d", Theme.TEXT_MUTED, Theme.SURFACE_2, Theme.BORDER, true));
        }
        left.addView(meta);

        if (showParty) {
            String pLine = b.city.isEmpty() ? b.party : (b.party + " • " + b.city);
            TextView partyTv = Theme.makeText(ctx, pLine, 14.5f, Theme.TEXT, true);
            partyTv.setMaxLines(2);
            partyTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.topMargin = Theme.dp(ctx, 7);
            left.addView(partyTv, plp);
        }

        if (b.note != null && !b.note.trim().isEmpty()) {
            TextView noteTv = Theme.makeText(ctx, b.note.trim(), 12.8f, Theme.TEXT_MUTED, false);
            noteTv.setMaxLines(2);
            noteTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Theme.dp(ctx, 4);
            left.addView(noteTv, nlp);
        }

        top.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Amount column right
        LinearLayout amtCol = new LinearLayout(ctx);
        amtCol.setOrientation(LinearLayout.VERTICAL);
        amtCol.setGravity(Gravity.END);
        amtCol.setPadding(Theme.dp(ctx, 10), 0, 0, 0);

        TextView remTv = Theme.makeText(ctx, FormatUtils.formatINR(b.remaining()), 17.5f, Theme.TEXT, true);
        Theme.applyTabular(remTv);
        remTv.setSingleLine(true);
        amtCol.addView(remTv);

        if (b.paid > 0.004) {
            TextView origTv = Theme.makeText(ctx, FormatUtils.formatINR(b.amount), 11.8f, Theme.TEXT_MUTED, false);
            Theme.applyTabular(origTv);
            origTv.setPaintFlags(origTv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            origTv.setSingleLine(true);
            amtCol.addView(origTv);

            TextView paidTv = Theme.makeText(ctx, "Paid " + FormatUtils.formatINR(b.paid), 11.5f, Theme.WARN, true);
            Theme.applyTabular(paidTv);
            paidTv.setSingleLine(true);
            amtCol.addView(paidTv);
        }
        top.addView(amtCol);
        card.addView(top);

        // Optional crisp slip photo row (only shown when a slip photo is attached — zero clutter otherwise!)
        File pFile = b.photoFile != null ? storage.getPhotoFile(b.photoFile) : null;
        if (pFile != null && pFile.exists()) {
            LinearLayout chip = new LinearLayout(ctx);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(Theme.ripple(ctx, Theme.SURFACE_2, Theme.BORDER, 1f, 10f, Color.parseColor("#180F172A")));
            chip.setPadding(Theme.dp(ctx, 7), Theme.dp(ctx, 6), Theme.dp(ctx, 10), Theme.dp(ctx, 6));
            chip.setMinimumHeight(Theme.dp(ctx, 40));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> actions.onViewPhoto(b));

            final ImageView thumb = new ImageView(ctx);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(Theme.roundRect(ctx, Theme.BORDER, Theme.BORDER, 1f, 6f));
            thumb.setClipToOutline(true);
            final String tagKey = pFile.getName() + "@" + b.photoRotation;
            thumb.setTag(tagKey);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Theme.dp(ctx, 28), Theme.dp(ctx, 28));
            tlp.rightMargin = Theme.dp(ctx, 9);
            chip.addView(thumb, tlp);

            TextView slipLbl = Theme.makeText(ctx, "View Slip Photo", 12.5f, Theme.TEXT, true);
            slipLbl.setSingleLine(true);
            chip.addView(slipLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            ImageView zIc = new ImageView(ctx);
            zIc.setImageDrawable(Icons.create(ctx, Icons.Kind.ZOOM_IN, Theme.TEXT_MUTED, 15, 2.0f));
            chip.addView(zIc, new LinearLayout.LayoutParams(Theme.dp(ctx, 15), Theme.dp(ctx, 15)));

            LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chLp.topMargin = Theme.dp(ctx, 10);
            card.addView(chip, chLp);

            final int rot = b.photoRotation;
            ioPool.execute(() -> {
                final Bitmap bmp = PhotoProcessor.loadThumbnail(pFile, rot);
                if (bmp != null) {
                    uiHandler.post(() -> {
                        if (tagKey.equals(thumb.getTag())) thumb.setImageBitmap(bmp);
                    });
                }
            });
        }

        // Dashed divider
        View dash = new View(ctx);
        GradientDrawable dashGd = new GradientDrawable();
        dashGd.setShape(GradientDrawable.LINE);
        dashGd.setStroke(Theme.dp(ctx, 1), Theme.BORDER, Theme.dp(ctx, 4), Theme.dp(ctx, 4));
        dash.setBackground(dashGd);
        dash.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 2));
        dlp.topMargin = Theme.dp(ctx, 11);
        dlp.bottomMargin = Theme.dp(ctx, 10);
        card.addView(dash, dlp);

        // Dedicated full-width 42dp action button row (easy thumb targets — zero mis-taps!)
        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER_VERTICAL);

        TextView editBtn = makeCardActionBtn(ctx, "Edit", Theme.SURFACE_2, Theme.TEXT_MUTED, Theme.BORDER_STRONG);
        editBtn.setOnClickListener(v -> actions.onEdit(b));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f);
        eLp.rightMargin = Theme.dp(ctx, 8);
        btns.addView(editBtn, eLp);

        TextView partBtn = makeCardActionBtn(ctx, "Part Pay", Theme.WARN_BG, Theme.WARN, Theme.WARN_BORDER);
        partBtn.setOnClickListener(v -> actions.onPartPay(b));
        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f);
        ppLp.rightMargin = Theme.dp(ctx, 8);
        btns.addView(partBtn, ppLp);

        TextView settleBtn = makeCardActionBtn(ctx, "Settle", Theme.CASH, Color.WHITE, Color.TRANSPARENT);
        settleBtn.setOnClickListener(v -> actions.onSettle(b));
        btns.addView(settleBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f));

        card.addView(btns, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        outer.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return outer;
    }

    private static TextView makeCardActionBtn(Context ctx, String label, int bgColor, int textColor, int strokeColor) {
        TextView btn = Theme.makeText(ctx, label, 13.2f, textColor, true);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(Theme.dp(ctx, 42));
        btn.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 9), Theme.dp(ctx, 8), Theme.dp(ctx, 9));
        int rip = (Color.luminance(bgColor) < 0.45f)
                ? Color.parseColor("#33FFFFFF")
                : Color.parseColor("#180F172A");
        btn.setBackground(Theme.ripple(ctx, bgColor, strokeColor, strokeColor == Color.TRANSPARENT ? 0f : 1f, 11f, rip));
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setSingleLine(true);
        btn.setEllipsize(TextUtils.TruncateAt.END);
        return btn;
    }

    /** Lightweight wrapping badge row (prevents horizontal overflow on narrow 320dp phones!). */
    public static final class FlowBadges extends ViewGroup {
        private final int hGap;
        private final int vGap;

        public FlowBadges(Context ctx) {
            super(ctx);
            this.hGap = Theme.dp(ctx, 5);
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
