package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.model.Models;

import java.util.List;

/**
 * Paper Tear-Off Checklist bottom sheet (sorted by serial number to match physical duplicate book).
 */
final class PaperQueueSheet {
    private PaperQueueSheet() {}

    static void show(final Activity activity, final MainActivity host) {
        final Models.AppState state = host.getAppState();
        final LinearLayout root = Sheets.makeSheetContainer(activity);
        final Dialog d = Sheets.createBottomSheet(activity, root, state.flagSecure);

        final Runnable[] renderQueue = new Runnable[1];
        renderQueue[0] = () -> {
            root.removeAllViews();
            List<Models.PaperQueueItem> items = LedgerEngine.getSortedPaperQueue(state);
            root.addView(Sheets.makeHeader(
                    activity,
                    "Paper Tear-Off Checklist",
                    items.isEmpty() ? "Synced with your physical book" : "Sorted by serial # — tear or tick in book",
                    v -> d.dismiss(),
                    null
            ));
            int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.72f);
            Sheets.MaxHeightScrollView scroll = new Sheets.MaxHeightScrollView(activity, maxH);
            LinearLayout body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(Theme.dp(activity, 18), Theme.dp(activity, 14),
                    Theme.dp(activity, 18), Theme.dp(activity, 24));

            if (items.isEmpty()) {
                TextView empty = Theme.makeText(activity,
                        "All settled slips are synced with your paper book.", 13.5f, Theme.TEXT_MUTED, false);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, Theme.dp(activity, 24), 0, Theme.dp(activity, 24));
                body.addView(empty);
            } else {
                for (Models.PaperQueueItem it : items) {
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 11f));
                    row.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 10),
                            Theme.dp(activity, 10), Theme.dp(activity, 10));

                    LinearLayout info = new LinearLayout(activity);
                    info.setOrientation(LinearLayout.VERTICAL);
                    TextView t = Theme.makeText(activity, "#" + it.challanNo + " — " + it.party,
                            13.5f, Theme.TEXT, true);
                    Theme.applyTabular(t);
                    t.setSingleLine(true);
                    t.setEllipsize(TextUtils.TruncateAt.END);
                    info.addView(t);

                    String subStr = (it.city.isEmpty() ? "" : it.city + " • ")
                            + (Models.TYPE_GST.equals(it.type) ? "GST " : "Cash ")
                            + FormatUtils.formatINR(it.amount) + " settled";
                    TextView sub = Theme.makeText(activity, subStr, 11.8f, Theme.TEXT_MUTED, false);
                    Theme.applyTabular(sub);
                    info.addView(sub);
                    row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView tornBtn = Theme.makeSmallButton(activity, "Torn ✓",
                            Theme.CASH, Color.WHITE, Color.TRANSPARENT);
                    final Models.PaperQueueItem ref = it;
                    tornBtn.setOnClickListener(v -> {
                        Models.UndoSnapshot undo = LedgerEngine.captureUndo(
                                state, "Marked #" + ref.challanNo + " torn");
                        state.paperQueue.removeIf(x -> x.id.equals(ref.id));
                        host.saveStateAsync();
                        if (state.paperQueue.isEmpty()) {
                            d.dismiss();
                        } else {
                            renderQueue[0].run();
                        }
                        host.renderAll();
                        host.showToast(undo.message, undo);
                    });
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tlp.leftMargin = Theme.dp(activity, 8);
                    row.addView(tornBtn, tlp);

                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = Theme.dp(activity, 8);
                    body.addView(row, rlp);
                }

                TextView clearBtn = Theme.makeButton(activity,
                        "All Torn / Checked — Clear List", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 44, 12);
                clearBtn.setOnClickListener(v -> {
                    Models.UndoSnapshot undo = LedgerEngine.captureUndo(state, "Paper checklist cleared");
                    state.paperQueue.clear();
                    host.saveStateAsync();
                    d.dismiss();
                    host.renderAll();
                    host.showToast(undo.message, undo);
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.topMargin = Theme.dp(activity, 6);
                body.addView(clearBtn, clp);
            }
            scroll.addView(body);
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        };

        renderQueue[0].run();
        d.show();
    }
}
