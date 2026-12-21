package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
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
import com.deskpad.offline.model.Models;

import java.io.File;

/**
 * Clean read/action bottom sheet opened by tapping any bill card.
 * Keeps bill cards uncluttered while keeping Edit, Photo Zoom, Settle/Part Pay,
 * and Void Wrong Entry just one tap away. Supports swipe-down-to-dismiss.
 */
final class BillDetailSheet {
    private BillDetailSheet() {}

    static void show(final Activity activity, final MainActivity host, final String billId) {
        final Models.AppState state = host.getAppState();
        final Models.Bill b = LedgerEngine.findBill(state, billId);
        if (b == null) return;

        final Sheets.SwipeDismissLayout root = Sheets.makeSheetContainer(activity);
        final Dialog d = Sheets.createBottomSheet(activity, root, state.flagSecure);

        String sub = b.city.isEmpty() ? b.party : (b.party + " • " + b.city);
        LinearLayout header = Sheets.makeHeader(
                activity,
                "Challan #" + b.challanNo,
                sub,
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

        // Amount + badges card
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 14f));
        card.setPadding(Theme.dp(activity, 15), Theme.dp(activity, 13),
                Theme.dp(activity, 15), Theme.dp(activity, 13));

        TextView lbl = Theme.makeText(activity, "PENDING BALANCE", 10.5f, Theme.TEXT_MUTED, true);
        lbl.setLetterSpacing(0.09f);
        card.addView(lbl);

        FitTextView amtTv = new FitTextView(activity, 29f, 18f);
        amtTv.setText(FormatUtils.formatINR(b.remaining()));
        amtTv.setTextColor(Theme.TEXT);
        amtTv.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        Theme.applyTabular(amtTv);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Theme.dp(activity, 2);
        card.addView(amtTv, alp);

        BillCardBuilder.FlowBadges badges = new BillCardBuilder.FlowBadges(activity);
        badges.add(BillCardBuilder.makeSolidTypeBadge(activity, b.isGst()));
        int days = FormatUtils.ageDaysFrom(b.date, FormatUtils.todayLocalIso());
        badges.add(BillCardBuilder.makeAgingPill(activity, days));
        if (b.paid > 0.004) {
            badges.add(Theme.makeBadge(activity, "Partial Paid", Theme.WARN_TEXT, Theme.WARN_BG, Theme.WARN_BORDER, false));
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Theme.dp(activity, 10);
        card.addView(badges, blp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = Theme.dp(activity, 12);
        body.addView(card, clp);

        // Structured details
        LinearLayout infoBox = new LinearLayout(activity);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        infoBox.setBackground(Theme.roundRect(activity, Theme.SURFACE, Theme.BORDER, 1f, 14f));
        infoBox.setPadding(Theme.dp(activity, 14), Theme.dp(activity, 10),
                Theme.dp(activity, 14), Theme.dp(activity, 10));

        infoBox.addView(makeKvRow(activity, "Party", b.party, Theme.TEXT, true));
        if (!b.city.isEmpty()) infoBox.addView(makeKvRow(activity, "City / Town", b.city, Theme.TEXT, false));
        infoBox.addView(makeKvRow(activity, "Challan Date", FormatUtils.formatDateShort(b.date), Theme.TEXT, true));
        if (b.paid > 0.004) {
            infoBox.addView(makeKvRow(activity, "Original Amount", FormatUtils.formatINR(b.amount), Theme.TEXT, true));
            infoBox.addView(makeKvRow(activity, "Paid So Far", FormatUtils.formatINR(b.paid), Theme.WARN_TEXT, true));
        }
        if (b.note != null && !b.note.trim().isEmpty()) {
            View div = Theme.makeDivider(activity);
            LinearLayout.LayoutParams dvLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Theme.dp(activity, 1)));
            dvLp.topMargin = Theme.dp(activity, 7);
            dvLp.bottomMargin = Theme.dp(activity, 7);
            infoBox.addView(div, dvLp);
            TextView noteLbl = Theme.makeText(activity, "NOTE", 10f, Theme.TEXT_MUTED, true);
            noteLbl.setLetterSpacing(0.08f);
            infoBox.addView(noteLbl);
            TextView noteVal = Theme.makeText(activity, b.note.trim(), 13.5f, Theme.TEXT, false);
            noteVal.setLineSpacing(Theme.dp(activity, 2.5f), 1f);
            LinearLayout.LayoutParams nvLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nvLp.topMargin = Theme.dp(activity, 3);
            infoBox.addView(noteVal, nvLp);
        }
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ibLp.bottomMargin = Theme.dp(activity, 12);
        body.addView(infoBox, ibLp);

        // Slip photo preview if attached
        File pFile = b.photoFile != null ? host.getStorage().getPhotoFile(b.photoFile) : null;
        if (pFile != null && pFile.exists()) {
            LinearLayout photoCard = new LinearLayout(activity);
            photoCard.setOrientation(LinearLayout.VERTICAL);
            photoCard.setBackground(Theme.ripple(activity, Theme.SURFACE, Theme.BORDER, 1f, 14f,
                    Color.parseColor("#141E2421")));
            photoCard.setPadding(Theme.dp(activity, 10), Theme.dp(activity, 10),
                    Theme.dp(activity, 10), Theme.dp(activity, 10));
            photoCard.setClickable(true);

            final ImageView img = new ImageView(activity);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 10f));
            img.setClipToOutline(true);
            photoCard.addView(img, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(activity, 148)));

            LinearLayout pRow = new LinearLayout(activity);
            pRow.setOrientation(LinearLayout.HORIZONTAL);
            pRow.setGravity(Gravity.CENTER_VERTICAL);
            pRow.setPadding(Theme.dp(activity, 2), Theme.dp(activity, 8), Theme.dp(activity, 2), 0);
            pRow.addView(Theme.makeText(activity, "Tap slip photo to zoom & rotate", 12.2f, Theme.TEXT_MUTED, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            ImageView zi = new ImageView(activity);
            zi.setImageDrawable(Icons.create(activity, Icons.Kind.ZOOM_IN, Theme.PRIMARY, 16, 2.1f));
            pRow.addView(zi, new LinearLayout.LayoutParams(Theme.dp(activity, 16), Theme.dp(activity, 16)));
            photoCard.addView(pRow);

            LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pcLp.bottomMargin = Theme.dp(activity, 14);
            body.addView(photoCard, pcLp);

            final Runnable loadPreview = () -> {
                final int rot = b.photoRotation;
                host.runIo(() -> {
                    final Bitmap bmp = PhotoProcessor.loadFullBitmap(pFile, rot);
                    if (bmp != null) {
                        host.getUiHandler().post(() -> {
                            if (host.isAlive() && d.isShowing() && !bmp.isRecycled()) {
                                img.setImageBitmap(bmp);
                            } else if (!bmp.isRecycled()) {
                                bmp.recycle();
                            }
                        });
                    }
                });
            };
            photoCard.setOnClickListener(v -> PhotoLightbox.show(activity, host, b, loadPreview));
            loadPreview.run();
        }

        // Actions: Edit | Settle / Part Pay
        LinearLayout btns = new LinearLayout(activity);
        btns.setOrientation(LinearLayout.HORIZONTAL);

        TextView editBtn = Theme.makeButton(activity, "Edit Challan",
                Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 46, 12);
        editBtn.setOnClickListener(v -> {
            Sheets.safeDismiss(d);
            host.openChallanForm(null, null, b.id);
        });
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        eLp.rightMargin = Theme.dp(activity, 10);
        btns.addView(editBtn, eLp);

        TextView settleBtn = Theme.makeButton(activity, "Settle / Pay",
                Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 46, 12);
        settleBtn.setOnClickListener(v -> {
            Sheets.safeDismiss(d);
            PaymentSheets.showBillSettlement(activity, host, b.id);
        });
        btns.addView(settleBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));
        body.addView(btns);

        // Quiet void wrong entry action
        TextView voidBtn = Theme.makeText(activity, "Remove Wrong / Duplicate Entry",
                12.5f, Theme.DANGER, true);
        voidBtn.setGravity(Gravity.CENTER);
        voidBtn.setPadding(Theme.dp(activity, 10), Theme.dp(activity, 14),
                Theme.dp(activity, 10), Theme.dp(activity, 4));
        voidBtn.setClickable(true);
        voidBtn.setOnClickListener(v -> Sheets.showConfirmModal(
                activity, state.flagSecure,
                "Remove Challan #" + b.challanNo + "?",
                "Moves this mistaken entry to the 24-hour Recovery Bin without marking it paid.",
                "Remove Entry",
                Theme.DANGER,
                () -> {
                    Models.UndoSnapshot undo = LedgerEngine.voidBill(
                            state, b.id, System.currentTimeMillis());
                    if (undo != null) {
                        host.saveStateAsync();
                        Sheets.safeDismiss(d);
                        host.renderAll();
                        host.showToast(undo.message, undo);
                    }
                },
                null
        ));
        body.addView(voidBtn);

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.setSwipeTargets(header, scroll);
        Sheets.safeShow(activity, d);
    }

    private static LinearLayout makeKvRow(
            Activity activity, String key, String value, int valColor, boolean tabular) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(activity, 5), 0, Theme.dp(activity, 5));
        TextView k = Theme.makeText(activity, key, 12.8f, Theme.TEXT_MUTED, false);
        k.setSingleLine(true);
        LinearLayout.LayoutParams kLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kLp.rightMargin = Theme.dp(activity, 12);
        row.addView(k, kLp);
        TextView v = Theme.makeText(activity, value, 13.5f, valColor, true);
        if (tabular) Theme.applyTabular(v);
        v.setMaxLines(2);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setGravity(Gravity.END);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }
}
