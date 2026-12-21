package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.DeskPadFileProvider;
import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.data.PhotoProcessor;
import com.deskpad.offline.model.Models;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Fast 8-second Add / Edit Challan bottom sheet with live autocomplete,
 * prefix/padding-aware serial auto-suggest, duplicate warning, DatePicker,
 * Camera + Gallery capture, live High-Contrast B&W Doc Mode, Rotate 90°,
 * Save & New, partial-pay amount guard, and Void Wrong Entry.
 */
final class ChallanFormSheet {
    private final Activity activity;
    private final MainActivity host;

    private File currentCameraTempFile = null;
    private byte[] pendingRawPhotoBytes = null;
    private byte[] pendingCompressedBytes = null;
    private String pendingExistingPhotoFile = null;
    private boolean pendingPhotoRemoved = false;
    private int pendingPhotoRotation = 0;
    private ImageView activePhotoPreviewImg = null;
    private TextView activePhotoSizeLabel = null;
    private LinearLayout activePhotoPreviewWrap = null;
    private boolean activeDocMode = true;

    ChallanFormSheet(Activity activity, MainActivity host) {
        this.activity = activity;
        this.host = host;
    }

    void show(String prefillParty, String prefillCity, final String editBillId) {
        final Models.AppState state = host.getAppState();
        final Models.Bill editing = editBillId != null ? LedgerEngine.findBill(state, editBillId) : null;
        if (editBillId != null && editing == null) return;

        pendingRawPhotoBytes = null;
        pendingCompressedBytes = null;
        pendingExistingPhotoFile = editing != null ? editing.photoFile : null;
        pendingPhotoRemoved = false;
        pendingPhotoRotation = editing != null ? editing.photoRotation : 0;
        activeDocMode = state.defaultDocMode;

        final String[] selectedType = {editing != null ? editing.type : Models.TYPE_CASH};
        final String[] selectedDate = {editing != null ? editing.date : FormatUtils.todayLocalIso()};
        final boolean[] autoChallanTouched = {editing != null};

        final Sheets.SwipeDismissLayout root = Sheets.makeSheetContainer(activity);
        final Dialog d = Sheets.createBottomSheet(activity, root, state.flagSecure);
        d.setCanceledOnTouchOutside(true);

        LinearLayout header = Sheets.makeHeader(
                activity,
                editing != null ? "Edit Challan #" + editing.challanNo : "Add Pending Challan",
                editing != null ? "Update details or replace slip photo" : "Fast counter entry • stays offline",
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

        // Party Name + live inline autocomplete dropdown
        body.addView(Sheets.makeFieldLabel(activity, "Party Name *"));
        final EditText inParty = Sheets.makeInput(activity, "e.g., Akif Traders",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        inParty.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        if (editing != null) inParty.setText(editing.party);
        else if (prefillParty != null) inParty.setText(prefillParty);
        body.addView(inParty);

        final LinearLayout acDropdown = new LinearLayout(activity);
        acDropdown.setOrientation(LinearLayout.VERTICAL);
        acDropdown.setBackground(Theme.roundRect(activity, Theme.SURFACE, Theme.BORDER_STRONG, 1f, 12f));
        acDropdown.setElevation(Theme.dp(activity, 4));
        acDropdown.setVisibility(View.GONE);
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.topMargin = Theme.dp(activity, 4);
        acLp.bottomMargin = Theme.dp(activity, 12);
        body.addView(acDropdown, acLp);

        // City / Town + Challan #
        LinearLayout row1 = new LinearLayout(activity);
        row1.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout cityCol = new LinearLayout(activity);
        cityCol.setOrientation(LinearLayout.VERTICAL);
        cityCol.addView(Sheets.makeFieldLabel(activity, "City / Town"));
        final EditText inCity = Sheets.makeInput(activity, "e.g., Panvel",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        inCity.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        if (editing != null) inCity.setText(editing.city);
        else if (prefillCity != null) inCity.setText(prefillCity);
        cityCol.addView(inCity);
        LinearLayout.LayoutParams cityLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cityLp.rightMargin = Theme.dp(activity, 10);
        row1.addView(cityCol, cityLp);

        LinearLayout noCol = new LinearLayout(activity);
        noCol.setOrientation(LinearLayout.VERTICAL);
        noCol.addView(Sheets.makeFieldLabel(activity, "Challan # *"));
        final EditText inNo = Sheets.makeInput(activity, "e.g., 515", InputType.TYPE_CLASS_TEXT);
        Theme.applyTabular(inNo);
        inNo.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        if (editing != null) inNo.setText(editing.challanNo);
        else inNo.setText(FormatUtils.suggestNextChallanNo(
                state.bills, selectedType[0], state.lastChallanNo, state.lastCashSerial, state.lastGstSerial));
        noCol.addView(inNo);
        row1.addView(noCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(row1);

        final TextView dupWarn = Theme.makeText(activity, "", 11.5f, Theme.WARN, true);
        dupWarn.setVisibility(View.GONE);
        LinearLayout.LayoutParams dwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dwLp.topMargin = Theme.dp(activity, 4);
        dwLp.bottomMargin = Theme.dp(activity, 10);
        body.addView(dupWarn, dwLp);

        // Amount + Date Picker
        LinearLayout row2 = new LinearLayout(activity);
        row2.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout amtCol = new LinearLayout(activity);
        amtCol.setOrientation(LinearLayout.VERTICAL);
        amtCol.addView(Sheets.makeFieldLabel(activity, "Amount (₹) *"));
        final EditText inAmt = Sheets.makeInput(activity, "e.g., 11300",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        Theme.applyTabular(inAmt);
        inAmt.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        if (editing != null) inAmt.setText(FormatUtils.formatAmountInput(editing.amount));
        amtCol.addView(inAmt);
        LinearLayout.LayoutParams amtLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        amtLp.rightMargin = Theme.dp(activity, 10);
        row2.addView(amtCol, amtLp);

        LinearLayout dateCol = new LinearLayout(activity);
        dateCol.setOrientation(LinearLayout.VERTICAL);
        dateCol.addView(Sheets.makeFieldLabel(activity, "Date"));
        final TextView inDateBtn = Theme.makeText(activity, formatDateLabel(selectedDate[0]),
                14f, Theme.TEXT, false);
        Theme.applyTabular(inDateBtn);
        inDateBtn.setSingleLine(true);
        inDateBtn.setEllipsize(TextUtils.TruncateAt.END);
        inDateBtn.setGravity(Gravity.CENTER_VERTICAL);
        inDateBtn.setMinimumHeight(Theme.dp(activity, 46));
        inDateBtn.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 10),
                Theme.dp(activity, 12), Theme.dp(activity, 10));
        inDateBtn.setBackground(Theme.ripple(activity, Theme.SURFACE, Theme.BORDER_STRONG,
                1.1f, 11f, Color.parseColor("#180F172A")));
        inDateBtn.setClickable(true);
        inDateBtn.setOnClickListener(v -> showDatePicker(selectedDate[0], newIso -> {
            selectedDate[0] = newIso;
            inDateBtn.setText(formatDateLabel(newIso));
        }));
        dateCol.addView(inDateBtn);
        row2.addView(dateCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.bottomMargin = (editing != null && editing.paid > 0.004) ? Theme.dp(activity, 4) : Theme.dp(activity, 12);
        body.addView(row2, r2Lp);

        if (editing != null && editing.paid > 0.004) {
            TextView paidHint = Theme.makeText(activity,
                    "Already paid: " + FormatUtils.formatINR(editing.paid)
                            + "  •  Amount must stay above this (use Settle to clear).",
                    11.5f, Theme.WARN, true);
            Theme.applyTabular(paidHint);
            LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            phLp.bottomMargin = Theme.dp(activity, 12);
            body.addView(paidHint, phLp);
        }

        // Bill Type Segmented Toggle
        body.addView(Sheets.makeFieldLabel(activity, "Bill Type"));
        LinearLayout seg = new LinearLayout(activity);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(Theme.roundRect(activity, Theme.BG, Theme.BORDER, 1f, 12f));
        seg.setPadding(Theme.dp(activity, 4), Theme.dp(activity, 4),
                Theme.dp(activity, 4), Theme.dp(activity, 4));
        final TextView segCash = Theme.makeButton(activity, "Cash (No GST)",
                Theme.CASH, Color.WHITE, Color.TRANSPARENT, 38, 9);
        final TextView segGst = Theme.makeButton(activity, "GST Bill",
                Color.TRANSPARENT, Theme.TEXT_MUTED, Color.TRANSPARENT, 38, 9);
        final Runnable refreshSeg = () -> {
            boolean isGst = Models.TYPE_GST.equals(selectedType[0]);
            segCash.setBackground(Theme.roundRect(activity, isGst ? Color.TRANSPARENT : Theme.CASH, Color.TRANSPARENT, 0, 9));
            segCash.setTextColor(isGst ? Theme.TEXT_MUTED : Color.WHITE);
            segGst.setBackground(Theme.roundRect(activity, isGst ? Theme.GST : Color.TRANSPARENT, Color.TRANSPARENT, 0, 9));
            segGst.setTextColor(isGst ? Color.WHITE : Theme.TEXT_MUTED);
        };
        final Runnable checkDup = () -> {
            Models.Bill dup = LedgerEngine.findDuplicateChallan(
                    state, inNo.getText().toString(), selectedType[0], editBillId);
            if (dup != null) {
                dupWarn.setText("Note: " + (dup.isGst() ? "GST" : "Cash") + " Challan #" + dup.challanNo
                        + " already exists for " + dup.party + " (" + FormatUtils.formatINR(dup.remaining()) + ").");
                dupWarn.setVisibility(View.VISIBLE);
            } else {
                dupWarn.setVisibility(View.GONE);
            }
        };
        segCash.setOnClickListener(v -> {
            selectedType[0] = Models.TYPE_CASH;
            refreshSeg.run();
            if (!autoChallanTouched[0]) {
                inNo.setText(FormatUtils.suggestNextChallanNo(
                        state.bills, Models.TYPE_CASH, state.lastChallanNo, state.lastCashSerial, state.lastGstSerial));
            }
            checkDup.run();
        });
        segGst.setOnClickListener(v -> {
            selectedType[0] = Models.TYPE_GST;
            refreshSeg.run();
            if (!autoChallanTouched[0]) {
                inNo.setText(FormatUtils.suggestNextChallanNo(
                        state.bills, Models.TYPE_GST, state.lastChallanNo, state.lastCashSerial, state.lastGstSerial));
            }
            checkDup.run();
        });
        refreshSeg.run();
        seg.addView(segCash, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams sgLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sgLp.leftMargin = Theme.dp(activity, 6);
        seg.addView(segGst, sgLp);
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.bottomMargin = Theme.dp(activity, 12);
        body.addView(seg, segLp);

        // Short Note
        body.addView(Sheets.makeFieldLabel(activity, "Short Note (Optional)"));
        final EditText inNote = Sheets.makeInput(activity, "e.g., Poly twine 10 bags",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        inNote.setImeOptions(EditorInfo.IME_ACTION_DONE);
        if (editing != null) inNote.setText(editing.note);
        LinearLayout.LayoutParams ntLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ntLp.bottomMargin = Theme.dp(activity, 12);
        body.addView(inNote, ntLp);

        // Photo Box
        body.addView(buildPhotoBox(editing));

        // Autocomplete wiring
        inParty.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                populateAutocomplete(acDropdown, inParty, inCity, inNo, s.toString());
            }
        });
        inNo.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (inNo.hasFocus()) autoChallanTouched[0] = true;
            }
            @Override public void afterTextChanged(Editable s) { checkDup.run(); }
        });
        checkDup.run();

        // Keyboard Next flow (guarded against duplicate key-up events)
        inParty.setOnEditorActionListener((v, actionId, ev) -> isNextAction(actionId, ev) && focusField(inCity));
        inCity.setOnEditorActionListener((v, actionId, ev) -> isNextAction(actionId, ev) && focusField(inNo));
        inNo.setOnEditorActionListener((v, actionId, ev) -> isNextAction(actionId, ev) && focusField(inAmt));
        inAmt.setOnEditorActionListener((v, actionId, ev) -> isNextAction(actionId, ev) && focusField(inNote));

        // Save buttons
        LinearLayout saveRow = new LinearLayout(activity);
        saveRow.setOrientation(LinearLayout.HORIZONTAL);
        if (editing == null) {
            TextView saveNewBtn = Theme.makeButton(activity, "Save & New",
                    Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 46, 12);
            saveNewBtn.setOnClickListener(v -> performSave(
                    null, inParty, inCity, inNo, inAmt, selectedDate[0], selectedType[0], inNote, true, d));
            LinearLayout.LayoutParams snLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            snLp.rightMargin = Theme.dp(activity, 10);
            saveRow.addView(saveNewBtn, snLp);
        }
        TextView saveBtn = Theme.makeButton(activity,
                editing != null ? "Save Changes" : "Save Challan",
                Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 46, 12);
        saveBtn.setOnClickListener(v -> performSave(
                editing, inParty, inCity, inNo, inAmt, selectedDate[0], selectedType[0], inNote, false, d));
        saveRow.addView(saveBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(saveRow);

        if (editing != null) {
            TextView voidBtn = Theme.makeText(activity, "Remove Wrong / Duplicate Entry",
                    12.8f, Theme.DANGER, true);
            voidBtn.setGravity(Gravity.CENTER);
            voidBtn.setPadding(Theme.dp(activity, 10), Theme.dp(activity, 14),
                    Theme.dp(activity, 10), Theme.dp(activity, 4));
            voidBtn.setClickable(true);
            voidBtn.setOnClickListener(v -> Sheets.showConfirmModal(
                    activity, state.flagSecure,
                    "Remove Challan #" + editing.challanNo + "?",
                    "Removes this mistaken entry to the 24-hour Recovery Bin without marking it paid.",
                    "Remove Entry",
                    Theme.DANGER,
                    () -> {
                        Models.UndoSnapshot undo = LedgerEngine.voidBill(
                                state, editing.id, System.currentTimeMillis());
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
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.setSwipeTargets(header, scroll);
        d.setOnDismissListener(dialog -> {
            activePhotoPreviewImg = null;
            activePhotoSizeLabel = null;
            activePhotoPreviewWrap = null;
            pendingRawPhotoBytes = null;
            pendingCompressedBytes = null;
        });
        Sheets.safeShow(activity, d);
    }

    private View buildPhotoBox(final Models.Bill editing) {
        final Models.AppState state = host.getAppState();
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(Sheets.makeFieldLabel(activity, "Photo of Handwritten Challan (Auto-Compressed)"));

        LinearLayout photoBox = new LinearLayout(activity);
        photoBox.setOrientation(LinearLayout.VERTICAL);
        photoBox.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER_STRONG, 1.2f, 14f));
        photoBox.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 12),
                Theme.dp(activity, 12), Theme.dp(activity, 12));

        LinearLayout pBtnRow = new LinearLayout(activity);
        pBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView camBtn = Theme.makeButton(activity, "Camera",
                Theme.SURFACE, Theme.TEXT, Theme.BORDER_STRONG, 40, 10);
        camBtn.setOnClickListener(v -> launchCameraCapture());
        LinearLayout.LayoutParams camLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        camLp.rightMargin = Theme.dp(activity, 8);
        pBtnRow.addView(camBtn, camLp);

        TextView galBtn = Theme.makeButton(activity, "Gallery",
                Theme.SURFACE, Theme.TEXT, Theme.BORDER_STRONG, 40, 10);
        galBtn.setOnClickListener(v -> launchGalleryPicker());
        pBtnRow.addView(galBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        photoBox.addView(pBtnRow);

        CheckBox chkDoc = new CheckBox(activity);
        chkDoc.setText("High-Contrast Doc Mode (sharper ink, ~80 KB)");
        chkDoc.setTextSize(12.2f);
        chkDoc.setTextColor(Theme.TEXT_MUTED);
        chkDoc.setChecked(activeDocMode);
        chkDoc.setOnCheckedChangeListener((btn, checked) -> {
            activeDocMode = checked;
            state.defaultDocMode = checked;
            host.saveStateAsync();
            reprocessPendingPhotoIfAny();
        });
        LinearLayout.LayoutParams cdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cdLp.topMargin = Theme.dp(activity, 6);
        photoBox.addView(chkDoc, cdLp);

        LinearLayout pWrap = new LinearLayout(activity);
        pWrap.setOrientation(LinearLayout.VERTICAL);
        pWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        pWrap.setVisibility(View.GONE);
        activePhotoPreviewWrap = pWrap;

        ImageView pImg = new ImageView(activity);
        pImg.setAdjustViewBounds(true);
        pImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pImg.setMaxHeight(Theme.dp(activity, 190));
        pImg.setBackground(Theme.roundRect(activity, Color.WHITE, Theme.BORDER, 1f, 10f));
        activePhotoPreviewImg = pImg;
        LinearLayout.LayoutParams piLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        piLp.topMargin = Theme.dp(activity, 8);
        pWrap.addView(pImg, piLp);

        LinearLayout pMetaRow = new LinearLayout(activity);
        pMetaRow.setOrientation(LinearLayout.HORIZONTAL);
        pMetaRow.setGravity(Gravity.CENTER);
        TextView pSize = Theme.makeText(activity, "0 KB", 12f, Theme.TEXT_MUTED, false);
        Theme.applyTabular(pSize);
        activePhotoSizeLabel = pSize;
        pMetaRow.addView(pSize);

        TextView rotBtn = Theme.makeSmallButton(activity, "Rotate 90°",
                Theme.SURFACE, Theme.TEXT, Theme.BORDER);
        rotBtn.setMinHeight(Theme.dp(activity, 32));
        rotBtn.setOnClickListener(v -> {
            pendingPhotoRotation = (pendingPhotoRotation + 90) % 360;
            reprocessPendingPhotoIfAny();
        });
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rtLp.leftMargin = Theme.dp(activity, 10);
        pMetaRow.addView(rotBtn, rtLp);

        TextView remBtn = Theme.makeSmallButton(activity, "Remove",
                Theme.DANGER_BG, Theme.DANGER, Theme.DANGER_BORDER);
        remBtn.setMinHeight(Theme.dp(activity, 32));
        remBtn.setOnClickListener(v -> {
            pendingRawPhotoBytes = null;
            pendingCompressedBytes = null;
            pendingPhotoRemoved = true;
            pendingPhotoRotation = 0;
            pWrap.setVisibility(View.GONE);
            pImg.setImageBitmap(null);
        });
        LinearLayout.LayoutParams rmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rmLp.leftMargin = Theme.dp(activity, 8);
        pMetaRow.addView(remBtn, rmLp);

        LinearLayout.LayoutParams pmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pmLp.topMargin = Theme.dp(activity, 8);
        pWrap.addView(pMetaRow, pmLp);
        photoBox.addView(pWrap);

        if (pendingExistingPhotoFile != null) {
            File f = host.getStorage().getPhotoFile(pendingExistingPhotoFile);
            if (f != null && f.exists()) {
                final int rot = pendingPhotoRotation;
                final long fLen = f.length();
                host.runIo(() -> {
                    Bitmap bmp = PhotoProcessor.loadFullBitmap(f, rot);
                    host.getUiHandler().post(() -> {
                        if (bmp != null && host.isAlive() && activePhotoPreviewImg == pImg) {
                            pImg.setImageBitmap(bmp);
                            pSize.setText("Saved: " + FormatUtils.formatBytes(fLen));
                            pWrap.setVisibility(View.VISIBLE);
                        }
                    });
                });
            }
        }

        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.bottomMargin = Theme.dp(activity, 16);
        wrap.addView(photoBox, pbLp);
        return wrap;
    }

    private void populateAutocomplete(
            LinearLayout acDropdown, EditText inParty, EditText inCity, EditText inNo, String raw) {
        String q = raw.trim().toLowerCase(Locale.ROOT);
        acDropdown.removeAllViews();
        if (q.isEmpty()) {
            acDropdown.setVisibility(View.GONE);
            return;
        }
        List<Models.PartyGroup> parties = LedgerEngine.groupParties(
                LedgerEngine.getActiveBills(host.getAppState()), FormatUtils.todayLocalIso());
        int shown = 0;
        for (Models.PartyGroup p : parties) {
            if (!p.party.toLowerCase(Locale.ROOT).contains(q)) continue;
            if (p.party.equalsIgnoreCase(raw.trim())
                    && p.city.equalsIgnoreCase(inCity.getText().toString().trim())) continue;
            if (shown > 0) acDropdown.addView(Theme.makeDivider(activity),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Theme.dp(activity, 13), Theme.dp(activity, 11),
                    Theme.dp(activity, 13), Theme.dp(activity, 11));
            row.setClickable(true);
            row.setBackground(Theme.ripple(activity, Color.TRANSPARENT, Color.TRANSPARENT,
                    0, 0, Color.parseColor("#120F172A")));
            row.addView(Theme.makeText(activity, p.party, 14f, Theme.TEXT, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(Theme.makeText(activity, p.city, 12.5f, Theme.TEXT_MUTED, false));
            final String chosenP = p.party;
            final String chosenC = p.city;
            row.setOnClickListener(v -> {
                inParty.setText(chosenP);
                inParty.setSelection(chosenP.length());
                inCity.setText(chosenC);
                acDropdown.setVisibility(View.GONE);
                inNo.requestFocus();
            });
            acDropdown.addView(row);
            shown++;
            if (shown >= 5) break;
        }
        acDropdown.setVisibility(shown > 0 ? View.VISIBLE : View.GONE);
    }

    private void performSave(
            Models.Bill editing,
            EditText inParty, EditText inCity, EditText inNo, EditText inAmt,
            String dateIso, String type, EditText inNote,
            boolean keepOpenForNext, Dialog dialog
    ) {
        Models.AppState state = host.getAppState();
        String party = inParty.getText().toString().trim();
        String city = inCity.getText().toString().trim();
        String challanNo = inNo.getText().toString().trim();
        String amtStr = inAmt.getText().toString().trim();
        String note = inNote.getText().toString().trim();

        if (party.isEmpty() || challanNo.isEmpty()) {
            Theme.hapticError(activity);
            host.showToast("Please fill Party Name and Challan #", null);
            return;
        }
        double amount;
        try { amount = Double.parseDouble(amtStr); } catch (Exception e) { amount = 0; }
        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount <= 0.0) {
            Theme.hapticError(activity);
            host.showToast("Enter a valid positive amount (₹)", null);
            return;
        }
        if (editing != null && amount <= editing.paid + 0.004) {
            Theme.hapticError(activity);
            host.showToast("Amount must exceed already paid " + FormatUtils.formatINR(editing.paid)
                    + " (use Settle to clear)", null);
            return;
        }

        long now = System.currentTimeMillis();
        Models.Bill target = editing != null ? editing : new Models.Bill();
        if (editing == null) {
            target.id = FormatUtils.safeId("b");
            target.paid = 0.0;
            target.createdAt = now;
        }
        target.party = party;
        target.city = city;
        target.challanNo = challanNo;
        target.amount = amount;
        target.date = dateIso;
        target.type = type;
        target.note = note;
        target.updatedAt = now;

        if (pendingCompressedBytes != null && pendingCompressedBytes.length > 0) {
            String oldFile = target.photoFile;
            String savedFile = host.getStorage().savePhotoBytes(pendingCompressedBytes, target.id);
            if (savedFile != null) {
                target.photoFile = savedFile;
                target.photoRotation = 0;
                if (oldFile != null) host.getStorage().deletePhoto(oldFile);
            }
        } else if (pendingPhotoRemoved) {
            String oldFile = target.photoFile;
            target.photoFile = null;
            target.photoRotation = 0;
            if (oldFile != null) host.getStorage().deletePhoto(oldFile);
        } else if (editing != null) {
            target.photoRotation = PhotoProcessor.normalizeRot(pendingPhotoRotation);
        }

        if (editing == null) state.bills.add(0, target);
        LedgerEngine.rememberSerial(state, target);
        host.saveStateAsync();
        Theme.hapticSuccess(activity);
        host.renderAll();
        Sheets.safeDismiss(dialog);
        host.showToast((editing != null ? "Updated Challan #" : "Saved Challan #")
                + challanNo + " (" + FormatUtils.formatINR(amount) + ")", null);

        if (keepOpenForNext) {
            host.getUiHandler().postDelayed(() -> {
                if (host.isAlive()) show(null, null, null);
            }, 100);
        }
    }

    private void launchCameraCapture() {
        try {
            currentCameraTempFile = host.getStorage().createCameraTempFile();
            Uri uri = DeskPadFileProvider.uriForCacheSubfile("camera", currentCameraTempFile.getName());
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.setClipData(ClipData.newRawUri("photo", uri));
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            host.setIgnoreNextAutoLock(true);
            activity.startActivityForResult(intent, MainActivity.REQ_CAMERA);
        } catch (Exception e) {
            host.setIgnoreNextAutoLock(false);
            host.showToast("Camera not available — use Gallery instead", null);
        }
    }

    private void launchGalleryPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            host.setIgnoreNextAutoLock(true);
            activity.startActivityForResult(
                    Intent.createChooser(intent, "Pick Challan Photo"),
                    MainActivity.REQ_GALLERY);
        } catch (Exception e) {
            host.setIgnoreNextAutoLock(false);
            host.showToast("No gallery picker available", null);
        }
    }

    String getCameraTempPath() {
        return currentCameraTempFile != null ? currentCameraTempFile.getAbsolutePath() : null;
    }

    void restoreCameraTempPath(String path) {
        if (path != null && !path.isEmpty()) currentCameraTempFile = new File(path);
    }

    void handleCameraResult() {
        if (currentCameraTempFile == null || !currentCameraTempFile.exists()) return;
        final File camFile = currentCameraTempFile;
        currentCameraTempFile = null;
        if (camFile.length() == 0L) {
            camFile.delete();
            host.showToast("No photo captured — try again", null);
            return;
        }
        host.runIo(() -> {
            try (InputStream is = new FileInputStream(camFile)) {
                byte[] bytes = MainActivity.readLimitedBytes(is, 25 * 1024 * 1024);
                camFile.delete();
                host.getUiHandler().post(() -> {
                    if (!host.isAlive()) return;
                    pendingRawPhotoBytes = bytes;
                    pendingPhotoRemoved = false;
                    pendingPhotoRotation = 0;
                    reprocessPendingPhotoIfAny();
                });
            } catch (Exception e) {
                host.getUiHandler().post(() -> host.showToast("Failed to read captured photo", null));
            }
        });
    }

    void handleGalleryResult(final Uri imgUri) {
        if (imgUri == null) return;
        host.runIo(() -> {
            try (InputStream is = activity.getContentResolver().openInputStream(imgUri)) {
                byte[] bytes = MainActivity.readLimitedBytes(is, 25 * 1024 * 1024);
                host.getUiHandler().post(() -> {
                    if (!host.isAlive()) return;
                    pendingRawPhotoBytes = bytes;
                    pendingPhotoRemoved = false;
                    pendingPhotoRotation = 0;
                    reprocessPendingPhotoIfAny();
                });
            } catch (Exception e) {
                host.getUiHandler().post(() -> host.showToast("Failed to read selected photo", null));
            }
        });
    }

    private void reprocessPendingPhotoIfAny() {
        if (activePhotoPreviewImg == null || activePhotoPreviewWrap == null || activePhotoSizeLabel == null) return;
        if (pendingRawPhotoBytes == null && (pendingExistingPhotoFile == null || pendingPhotoRemoved)) {
            return;
        }
        final ImageView pImg = activePhotoPreviewImg;
        final LinearLayout pWrap = activePhotoPreviewWrap;
        final TextView pSize = activePhotoSizeLabel;
        final boolean docMode = activeDocMode;
        final int rot = pendingPhotoRotation;
        final byte[] rawSnapshot = pendingRawPhotoBytes;
        final String existingSnapshot = pendingExistingPhotoFile;
        pSize.setText("Compressing photo...");
        pWrap.setVisibility(View.VISIBLE);

        host.runIo(() -> {
            try {
                byte[] src = rawSnapshot;
                if (src == null && existingSnapshot != null) {
                    File existing = host.getStorage().getPhotoFile(existingSnapshot);
                    if (existing != null && existing.exists()) {
                        try (InputStream is = new FileInputStream(existing)) {
                            src = MainActivity.readLimitedBytes(is, 25 * 1024 * 1024);
                        }
                    }
                }
                if (src == null || src.length == 0) return;
                final byte[] loadedSrc = src;
                PhotoProcessor.ProcessedPhoto pp = PhotoProcessor.processFromBytes(loadedSrc, docMode, rot);
                final Bitmap previewBmp = BitmapFactory.decodeByteArray(pp.jpegBytes, 0, pp.jpegBytes.length);
                final String label = "Compressed: " + FormatUtils.formatBytes(pp.jpegBytes.length);
                host.getUiHandler().post(() -> {
                    if (host.isAlive() && activePhotoPreviewImg == pImg && previewBmp != null) {
                        pendingRawPhotoBytes = loadedSrc;
                        pendingCompressedBytes = pp.jpegBytes;
                        pImg.setImageBitmap(previewBmp);
                        pSize.setText(label);
                        pWrap.setVisibility(View.VISIBLE);
                    }
                });
            } catch (Throwable e) {
                host.getUiHandler().post(() -> host.showToast("Could not process photo", null));
            }
        });
    }

    private String formatDateLabel(String iso) {
        return iso.equals(FormatUtils.todayLocalIso())
                ? "Today • " + FormatUtils.formatDateShort(iso)
                : FormatUtils.formatDateShort(iso);
    }

    private void showDatePicker(String currentIso, final DatePicked cb) {
        Calendar cal = Calendar.getInstance();
        try {
            String[] p = currentIso.split("-");
            if (p.length == 3) {
                cal.set(Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1, Integer.parseInt(p[2]));
            }
        } catch (Exception ignored) {}
        DatePickerDialog dp = new DatePickerDialog(
                activity,
                (view, year, month, dayOfMonth) -> cb.onPicked(FormatUtils.formatIso(year, month + 1, dayOfMonth)),
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
        );
        Sheets.safeShow(activity, dp);
    }

    private static boolean isNextAction(int actionId, KeyEvent ev) {
        return actionId == EditorInfo.IME_ACTION_NEXT
                || actionId == EditorInfo.IME_ACTION_DONE
                || (ev != null && ev.getAction() == KeyEvent.ACTION_DOWN && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER);
    }

    private static boolean focusField(EditText target) {
        target.requestFocus();
        return true;
    }

    private interface DatePicked { void onPicked(String iso); }
}
