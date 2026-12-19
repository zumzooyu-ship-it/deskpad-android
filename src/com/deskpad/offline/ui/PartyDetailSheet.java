package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.model.Models;

import java.util.List;

/**
 * Party Detail bottom sheet (summary, Cash/GST breakdown, FIFO bills list,
 * direct Receive Payment & Add Challan buttons) plus Rename Party / City modal.
 */
final class PartyDetailSheet {
    private PartyDetailSheet() {}

    static void show(final Activity activity, final MainActivity host, final String partyKey) {
        final Models.AppState state = host.getAppState();
        host.setOpenPartyKey(partyKey);
        final LinearLayout root = Sheets.makeSheetContainer(activity);
        final Dialog d = Sheets.createBottomSheet(activity, root, state.flagSecure);

        final Runnable buildBody = new Runnable() {
            @Override
            public void run() {
                String currentKey = host.getOpenPartyKey();
                List<Models.Bill> bills = LedgerEngine.getPartyBillsFifo(state, currentKey, null);
                if (bills.isEmpty()) {
                    if (d.isShowing()) d.dismiss();
                    host.setOpenPartyKey(null);
                    return;
                }
                double total = 0, cash = 0, gst = 0;
                for (Models.Bill b : bills) {
                    double r = b.remaining();
                    total += r;
                    if (b.isGst()) gst += r; else cash += r;
                }
                final String pName = bills.get(0).party;
                final String pCity = bills.get(0).city;

                root.removeAllViews();
                FrameLayout editPartyBtn = Sheets.makeIconButton(activity, Icons.Kind.EDIT, Theme.TEXT, 16f);
                editPartyBtn.setContentDescription("Rename Party or City");
                editPartyBtn.setOnClickListener(v -> showRenameModal(activity, host, currentKey, pName, pCity));

                root.addView(Sheets.makeHeader(
                        activity,
                        pName,
                        pCity.isEmpty() ? "No city" : pCity,
                        v -> d.dismiss(),
                        editPartyBtn
                ));

                int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.78f);
                Sheets.MaxHeightScrollView scroll = new Sheets.MaxHeightScrollView(activity, maxH);
                LinearLayout body = new LinearLayout(activity);
                body.setOrientation(LinearLayout.VERTICAL);
                body.setPadding(Theme.dp(activity, 16), Theme.dp(activity, 14),
                        Theme.dp(activity, 16), Theme.dp(activity, 24));

                // Summary card
                LinearLayout hero = new LinearLayout(activity);
                hero.setOrientation(LinearLayout.VERTICAL);
                hero.setBackground(Theme.heroGradient(activity, 15));
                hero.setPadding(Theme.dp(activity, 15), Theme.dp(activity, 13),
                        Theme.dp(activity, 15), Theme.dp(activity, 13));

                LinearLayout hTop = new LinearLayout(activity);
                hTop.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout hL = new LinearLayout(activity);
                hL.setOrientation(LinearLayout.VERTICAL);
                hL.addView(Theme.makeText(activity, "Party Pending Balance", 12f, Theme.TEXT_LIGHT, false));
                TextView totTv = Theme.makeText(activity, FormatUtils.formatINR(total), 25f, Color.WHITE, true);
                Theme.applyTabular(totTv);
                hL.addView(totTv);
                hTop.addView(hL, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView cnt = Theme.makeText(activity,
                        bills.size() + (bills.size() == 1 ? " challan" : " challans"),
                        12f, Color.parseColor("#E2E8F0"), true);
                Theme.applyTabular(cnt);
                cnt.setBackground(Theme.roundRect(activity, Color.parseColor("#1FFFFFFF"), Color.TRANSPARENT, 0, 99f));
                cnt.setPadding(Theme.dp(activity, 10), Theme.dp(activity, 4),
                        Theme.dp(activity, 10), Theme.dp(activity, 4));
                hTop.addView(cnt);
                hero.addView(hTop);

                LinearLayout split = new LinearLayout(activity);
                split.setOrientation(LinearLayout.HORIZONTAL);
                TextView cTxt = Theme.makeText(activity, "● Cash: " + FormatUtils.formatINR(cash),
                        12.5f, Color.parseColor("#A7F3D0"), true);
                Theme.applyTabular(cTxt);
                TextView gTxt = Theme.makeText(activity, "● GST: " + FormatUtils.formatINR(gst),
                        12.5f, Color.parseColor("#C7D2FE"), true);
                Theme.applyTabular(gTxt);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = Theme.dp(activity, 16);
                split.addView(cTxt, clp);
                split.addView(gTxt);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = Theme.dp(activity, 10);
                hero.addView(split, slp);

                LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                heroLp.bottomMargin = Theme.dp(activity, 12);
                body.addView(hero, heroLp);

                // Action buttons
                LinearLayout actRow = new LinearLayout(activity);
                actRow.setOrientation(LinearLayout.HORIZONTAL);
                TextView recvBtn = Theme.makeButton(activity, "₹ Receive Payment",
                        Theme.CASH, Color.WHITE, Color.TRANSPARENT, 44, 12);
                recvBtn.setOnClickListener(v -> PaymentSheets.showPayment(activity, host, host.getOpenPartyKey(), null));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                rlp.rightMargin = Theme.dp(activity, 10);
                actRow.addView(recvBtn, rlp);

                TextView addBtn = Theme.makeButton(activity, "+ Add Challan",
                        Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 44, 12);
                addBtn.setOnClickListener(v -> host.openChallanForm(pName, pCity, null));
                actRow.addView(addBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                arLp.bottomMargin = Theme.dp(activity, 12);
                body.addView(actRow, arLp);

                TextView fifoLbl = Theme.makeText(activity, "Open Challans (oldest first)",
                        12f, Theme.TEXT_MUTED, true);
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                flp.bottomMargin = Theme.dp(activity, 4);
                body.addView(fifoLbl, flp);

                String todayIso = FormatUtils.todayLocalIso();
                for (Models.Bill b : bills) {
                    body.addView(BillCardBuilder.buildBillCard(
                            activity, b, false, false, todayIso,
                            host.getStorage(), host.getIoPool(), host.getUiHandler(), host.getBillActions()));
                }

                scroll.addView(body);
                root.addView(scroll, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        };

        host.setPartyDetailHooks(d, buildBody);
        buildBody.run();
        d.setOnDismissListener(dialog -> {
            host.setOpenPartyKey(null);
            host.setPartyDetailHooks(null, null);
        });
        d.show();
    }

    private static void showRenameModal(
            final Activity activity,
            final MainActivity host,
            final String oldKey,
            String currentParty,
            String currentCity
    ) {
        final Models.AppState state = host.getAppState();
        LinearLayout root = Sheets.makeCenterContainer(activity);
        final Dialog d = Sheets.createCenterModal(activity, root, state.flagSecure);

        root.addView(Sheets.makeHeader(activity, "Rename Party / City",
                "Updates all open challans (merges duplicates)", v -> d.dismiss(), null));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(activity, 18), Theme.dp(activity, 14),
                Theme.dp(activity, 18), Theme.dp(activity, 18));

        body.addView(Sheets.makeFieldLabel(activity, "Party Name *"));
        EditText inParty = Sheets.makeInput(activity, "Party name",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        inParty.setText(currentParty);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.bottomMargin = Theme.dp(activity, 12);
        body.addView(inParty, lp1);

        body.addView(Sheets.makeFieldLabel(activity, "City / Town"));
        EditText inCity = Sheets.makeInput(activity, "City / Town",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        inCity.setText(currentCity);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.bottomMargin = Theme.dp(activity, 16);
        body.addView(inCity, lp2);

        TextView saveBtn = Theme.makeButton(activity, "Update All Open Bills",
                Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 46, 12);
        saveBtn.setOnClickListener(v -> {
            String np = inParty.getText().toString().trim();
            String nc = inCity.getText().toString().trim();
            if (np.isEmpty()) {
                host.showToast("Party name cannot be empty", null);
                return;
            }
            int updated = LedgerEngine.renameParty(state, oldKey, np, nc, System.currentTimeMillis());
            host.setOpenPartyKey(FormatUtils.partyKeyOf(np, nc));
            host.saveStateAsync();
            d.dismiss();
            host.renderAll();
            host.showToast("Updated " + updated + (updated == 1 ? " bill" : " bills"), null);
        });
        body.addView(saveBtn);
        root.addView(body);
        d.show();
    }
}
