package com.deskpad.offline.ui;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.model.Models;

import java.util.List;
import java.util.Map;

/**
 * Top header (per-tab: full hero card ONLY on Parties home tab, compact header on
 * All Bills & Sync & Lock), search bar, sort toggle, 1-tap All Bills filter chips,
 * horizontal A–Z quick-jump strip, and demo / paper-checklist banners.
 */
final class HeaderAndFilters {
    private final Activity activity;
    private final MainActivity host;

    final LinearLayout topHeader;
    final LinearLayout controlsWrap;
    final LinearLayout bannersWrap;

    private FrameLayout brandLogoBox;
    private TextView brandTitleView;
    private LinearLayout brandOfflinePill;
    private TextView billsHeaderMeta;
    private FrameLayout paperBtnWrap;
    private TextView paperBadge;
    private LinearLayout summaryHeroCard;
    private TextView hdrLabel;
    private TextView hdrTotal;
    private TextView hdrMeta;
    private TextView hdrOverduePill;
    private final LinearLayout[] typePills = new LinearLayout[3];
    private final TextView[] typePillTitles = new TextView[3];
    private final TextView[] typePillVals = new TextView[3];

    private EditText searchInput;
    private View searchClearBtn;
    private TextView sortToggleBtn;
    private HorizontalScrollView billsFilterScroll;
    private LinearLayout billsFilterRow;
    private LinearLayout azChipRow;

    private LinearLayout demoBanner;
    private LinearLayout paperBanner;
    private TextView paperBannerText;

    HeaderAndFilters(Activity activity, MainActivity host) {
        this.activity = activity;
        this.host = host;
        this.topHeader = buildTopHeader();
        this.controlsWrap = buildControlsWrap();
        this.bannersWrap = buildBanners();
    }

    void applyTopInset(int insetTop) {
        topHeader.setPadding(
                Theme.dp(activity, 16),
                insetTop + Theme.dp(activity, 12),
                Theme.dp(activity, 16),
                Theme.dp(activity, 12)
        );
    }

    void clearSearchTextSilently() {
        searchInput.setText("");
    }

    void updateSortLabel(int activeTab, int partySortMode, int billSortMode) {
        if (activeTab == MainActivity.TAB_PARTIES) {
            sortToggleBtn.setText(partySortMode == LedgerEngine.SORT_AZ ? "A–Z" : "₹ High");
        } else {
            switch (billSortMode) {
                case LedgerEngine.BILL_SORT_OLDEST: sortToggleBtn.setText("Oldest"); break;
                case LedgerEngine.BILL_SORT_SERIAL: sortToggleBtn.setText("# Serial"); break;
                case LedgerEngine.BILL_SORT_HIGHEST: sortToggleBtn.setText("₹ High"); break;
                default: sortToggleBtn.setText("Newest"); break;
            }
        }
    }

    void renderHeader(
            int activeTab,
            Models.Summary sum,
            Models.AppState state,
            int openCount,
            String typeFilter,
            boolean overdueOnly
    ) {
        if (LedgerEngine.FILTER_CASH.equals(typeFilter)) {
            hdrLabel.setText("Cash Pending Receivable");
            hdrTotal.setText(FormatUtils.formatINR(sum.totalCash));
        } else if (LedgerEngine.FILTER_GST.equals(typeFilter)) {
            hdrLabel.setText("GST Pending Receivable");
            hdrTotal.setText(FormatUtils.formatINR(sum.totalGst));
        } else {
            hdrLabel.setText("Total Pending Receivable");
            hdrTotal.setText(FormatUtils.formatINR(sum.totalAll));
        }
        hdrMeta.setText(sum.partyCount + (sum.partyCount == 1 ? " party" : " parties")
                + " • " + sum.billCount + (sum.billCount == 1 ? " bill" : " bills"));

        if (sum.overdueCount > 0) {
            hdrOverduePill.setVisibility(View.VISIBLE);
            hdrOverduePill.setText(overdueOnly
                    ? "✕ " + sum.overdueCount + " overdue (30d+)"
                    : sum.overdueCount + " overdue (30d+)");
            hdrOverduePill.setBackground(Theme.roundRect(
                    activity,
                    overdueOnly ? Theme.DANGER : Color.parseColor("#44DC2626"),
                    Color.parseColor("#FCA5A5"),
                    1f,
                    99f
            ));
            hdrOverduePill.setTextColor(overdueOnly ? Color.WHITE : Color.parseColor("#FECACA"));
        } else {
            hdrOverduePill.setVisibility(View.GONE);
        }

        typePillVals[0].setText(FormatUtils.formatINR(sum.totalAll));
        typePillVals[1].setText(FormatUtils.formatINR(sum.totalCash));
        typePillVals[2].setText(FormatUtils.formatINR(sum.totalGst));

        String[] keys = {LedgerEngine.FILTER_ALL, LedgerEngine.FILTER_CASH, LedgerEngine.FILTER_GST};
        for (int i = 0; i < 3; i++) {
            boolean active = keys[i].equals(typeFilter);
            typePills[i].setBackground(Theme.roundRect(
                    activity,
                    active ? Color.WHITE : Color.parseColor("#14FFFFFF"),
                    active ? Color.WHITE : Color.parseColor("#26FFFFFF"),
                    1f,
                    11f
            ));
            typePillTitles[i].setTextColor(active ? Theme.TEXT_MUTED : Color.parseColor("#CBD5E1"));
            typePillVals[i].setTextColor(active ? Theme.TEXT : Color.WHITE);
        }

        if (activeTab == MainActivity.TAB_PARTIES) {
            brandLogoBox.setVisibility(View.VISIBLE);
            brandTitleView.setText("ChallanDesk");
            brandOfflinePill.setVisibility(View.VISIBLE);
            billsHeaderMeta.setVisibility(View.GONE);
            paperBtnWrap.setVisibility(View.VISIBLE);
            summaryHeroCard.setVisibility(View.VISIBLE);
            billsFilterScroll.setVisibility(View.GONE);
        } else if (activeTab == MainActivity.TAB_BILLS) {
            brandLogoBox.setVisibility(View.GONE);
            brandTitleView.setText("All Open Bills");
            brandOfflinePill.setVisibility(View.GONE);
            billsHeaderMeta.setText(sum.billCount + (sum.billCount == 1 ? " open bill" : " open bills")
                    + " • " + FormatUtils.formatINR(sum.totalAll));
            billsHeaderMeta.setVisibility(View.VISIBLE);
            paperBtnWrap.setVisibility(View.VISIBLE);
            summaryHeroCard.setVisibility(View.GONE);
            billsFilterScroll.setVisibility(View.VISIBLE);
            renderBillsFilterChips(sum, typeFilter, overdueOnly);
        } else {
            brandLogoBox.setVisibility(View.GONE);
            brandTitleView.setText("Sync & Lock");
            brandOfflinePill.setVisibility(View.VISIBLE);
            billsHeaderMeta.setVisibility(View.GONE);
            paperBtnWrap.setVisibility(state.paperQueue.isEmpty() ? View.GONE : View.VISIBLE);
            summaryHeroCard.setVisibility(View.GONE);
            billsFilterScroll.setVisibility(View.GONE);
        }

        int pqCount = state.paperQueue.size();
        if (pqCount > 0) {
            paperBadge.setText(String.valueOf(pqCount));
            paperBadge.setVisibility(View.VISIBLE);
        } else {
            paperBadge.setVisibility(View.GONE);
        }
        if (pqCount > 0 && activeTab != MainActivity.TAB_SYNC) {
            paperBannerText.setText(pqCount + " settled " + (pqCount == 1 ? "slip" : "slips")
                    + " waiting to be torn/ticked in your book.");
            paperBanner.setVisibility(View.VISIBLE);
        } else {
            paperBanner.setVisibility(View.GONE);
        }

        demoBanner.setVisibility(state.isDemo && openCount > 0 && activeTab != MainActivity.TAB_SYNC
                ? View.VISIBLE : View.GONE);
        controlsWrap.setVisibility(activeTab == MainActivity.TAB_SYNC ? View.GONE : View.VISIBLE);
    }

    void renderAzStrip(List<Models.PartyGroup> parties, String currentLetterFilter) {
        Map<String, Integer> counts = LedgerEngine.computeLetterCounts(parties);
        if (!LedgerEngine.FILTER_ALL.equals(currentLetterFilter) && !counts.containsKey(currentLetterFilter)) {
            host.setLetterFilter(LedgerEngine.FILTER_ALL);
            currentLetterFilter = LedgerEngine.FILTER_ALL;
        }
        azChipRow.removeAllViews();
        azChipRow.addView(makeAzChip("All", parties.size(), LedgerEngine.FILTER_ALL, currentLetterFilter));
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            azChipRow.addView(makeAzChip(e.getKey(), e.getValue(), e.getKey(), currentLetterFilter));
        }
    }

    private LinearLayout buildTopHeader() {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(Theme.SURFACE);
        header.setElevation(Theme.dp(activity, 2));
        header.setPadding(Theme.dp(activity, 16), Theme.dp(activity, 14),
                Theme.dp(activity, 16), Theme.dp(activity, 12));

        LinearLayout brandRow = new LinearLayout(activity);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);

        brandLogoBox = new FrameLayout(activity);
        brandLogoBox.setBackground(Theme.roundRect(activity, Theme.PRIMARY, Color.TRANSPARENT, 0, 10));
        ImageView logoIv = new ImageView(activity);
        logoIv.setImageDrawable(Icons.create(activity, Icons.Kind.DOC, Color.WHITE, 18, 2.2f));
        brandLogoBox.addView(logoIv, new FrameLayout.LayoutParams(
                Theme.dp(activity, 18), Theme.dp(activity, 18), Gravity.CENTER));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(
                Theme.dp(activity, 36), Theme.dp(activity, 36));
        logoLp.rightMargin = Theme.dp(activity, 10);
        brandRow.addView(brandLogoBox, logoLp);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        brandTitleView = Theme.makeText(activity, "ChallanDesk", 17.5f, Theme.TEXT, true);
        titleCol.addView(brandTitleView);

        brandOfflinePill = new LinearLayout(activity);
        brandOfflinePill.setOrientation(LinearLayout.HORIZONTAL);
        brandOfflinePill.setGravity(Gravity.CENTER_VERTICAL);
        brandOfflinePill.setBackground(Theme.roundRect(activity, Theme.CASH_BG, Theme.CASH_BORDER, 1f, 99f));
        brandOfflinePill.setPadding(Theme.dp(activity, 7), Theme.dp(activity, 1.5f),
                Theme.dp(activity, 8), Theme.dp(activity, 1.5f));
        View greenDot = new View(activity);
        greenDot.setBackground(Theme.circle(Theme.CASH, Color.TRANSPARENT, 0));
        LinearLayout.LayoutParams gdLp = new LinearLayout.LayoutParams(Theme.dp(activity, 6), Theme.dp(activity, 6));
        gdLp.rightMargin = Theme.dp(activity, 5);
        brandOfflinePill.addView(greenDot, gdLp);
        brandOfflinePill.addView(Theme.makeText(activity, "100% Offline • On-Device", 10.5f, Theme.CASH, true));
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = Theme.dp(activity, 2);
        titleCol.addView(brandOfflinePill, prLp);

        billsHeaderMeta = Theme.makeText(activity, "", 12f, Theme.TEXT_MUTED, true);
        Theme.applyTabular(billsHeaderMeta);
        billsHeaderMeta.setSingleLine(true);
        billsHeaderMeta.setVisibility(View.GONE);
        LinearLayout.LayoutParams bhmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bhmLp.topMargin = Theme.dp(activity, 1);
        titleCol.addView(billsHeaderMeta, bhmLp);

        brandRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        paperBtnWrap = new FrameLayout(activity);
        FrameLayout paperBtn = Sheets.makeIconButton(activity, Icons.Kind.CHECKLIST, Theme.TEXT, 18f);
        paperBtn.setContentDescription("Paper Tear-Off Checklist");
        paperBtn.setOnClickListener(v -> host.openPaperQueue());
        paperBtnWrap.addView(paperBtn, new FrameLayout.LayoutParams(
                Theme.dp(activity, 38), Theme.dp(activity, 38), Gravity.CENTER));
        paperBadge = Theme.makeText(activity, "0", 10f, Color.WHITE, true);
        Theme.applyTabular(paperBadge);
        paperBadge.setGravity(Gravity.CENTER);
        paperBadge.setBackground(Theme.roundRect(activity, Theme.WARN, Color.WHITE, 1.2f, 99f));
        paperBadge.setMinWidth(Theme.dp(activity, 18));
        paperBadge.setPadding(Theme.dp(activity, 4), 0, Theme.dp(activity, 4), 0);
        paperBadge.setVisibility(View.GONE);
        paperBtnWrap.addView(paperBadge, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Theme.dp(activity, 18), Gravity.TOP | Gravity.END));
        LinearLayout.LayoutParams pWrapLp = new LinearLayout.LayoutParams(
                Theme.dp(activity, 44), Theme.dp(activity, 44));
        pWrapLp.rightMargin = Theme.dp(activity, 4);
        brandRow.addView(paperBtnWrap, pWrapLp);

        FrameLayout lockBtn = Sheets.makeIconButton(activity, Icons.Kind.LOCK, Theme.TEXT, 17f);
        lockBtn.setContentDescription("Lock App");
        lockBtn.setOnClickListener(v -> host.onLockButtonClicked());
        brandRow.addView(lockBtn, new LinearLayout.LayoutParams(
                Theme.dp(activity, 38), Theme.dp(activity, 38)));

        header.addView(brandRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Dark Summary Hero Card — shown ONLY on Parties (Home) tab!
        summaryHeroCard = new LinearLayout(activity);
        summaryHeroCard.setOrientation(LinearLayout.VERTICAL);
        summaryHeroCard.setBackground(Theme.heroGradient(activity, 16));
        summaryHeroCard.setPadding(Theme.dp(activity, 15), Theme.dp(activity, 13),
                Theme.dp(activity, 15), Theme.dp(activity, 13));

        LinearLayout sumTop = new LinearLayout(activity);
        sumTop.setOrientation(LinearLayout.HORIZONTAL);
        sumTop.setGravity(Gravity.TOP);

        LinearLayout sumLeft = new LinearLayout(activity);
        sumLeft.setOrientation(LinearLayout.VERTICAL);
        hdrLabel = Theme.makeText(activity, "Total Pending Receivable", 12f, Theme.TEXT_LIGHT, false);
        sumLeft.addView(hdrLabel);

        hdrTotal = Theme.makeText(activity, "₹0", 26f, Color.WHITE, true);
        Theme.applyTabular(hdrTotal);
        hdrTotal.setSingleLine(true);
        if (Build.VERSION.SDK_INT >= 26) {
            hdrTotal.setAutoSizeTextTypeUniformWithConfiguration(18, 26, 1, TypedValue.COMPLEX_UNIT_SP);
        }
        sumLeft.addView(hdrTotal);
        sumTop.addView(sumLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout sumRight = new LinearLayout(activity);
        sumRight.setOrientation(LinearLayout.VERTICAL);
        sumRight.setGravity(Gravity.END);

        hdrMeta = Theme.makeText(activity, "0 parties • 0 bills", 11.5f, Color.parseColor("#E2E8F0"), true);
        Theme.applyTabular(hdrMeta);
        hdrMeta.setBackground(Theme.roundRect(activity, Color.parseColor("#1FFFFFFF"), Color.TRANSPARENT, 0, 99f));
        hdrMeta.setPadding(Theme.dp(activity, 9), Theme.dp(activity, 4),
                Theme.dp(activity, 9), Theme.dp(activity, 4));
        hdrMeta.setSingleLine(true);
        sumRight.addView(hdrMeta);

        hdrOverduePill = Theme.makeText(activity, "", 11f, Color.parseColor("#FECACA"), true);
        Theme.applyTabular(hdrOverduePill);
        hdrOverduePill.setPadding(Theme.dp(activity, 9), Theme.dp(activity, 3),
                Theme.dp(activity, 9), Theme.dp(activity, 3));
        hdrOverduePill.setSingleLine(true);
        hdrOverduePill.setClickable(true);
        hdrOverduePill.setVisibility(View.GONE);
        hdrOverduePill.setOnClickListener(v -> {
            Theme.hapticTap(activity);
            host.toggleOverdueFilter();
        });
        LinearLayout.LayoutParams ovLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ovLp.topMargin = Theme.dp(activity, 5);
        sumRight.addView(hdrOverduePill, ovLp);

        sumTop.addView(sumRight);
        summaryHeroCard.addView(sumTop);

        LinearLayout pillsRow = new LinearLayout(activity);
        pillsRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {"All Pending", "Cash", "GST"};
        final String[] keys = {LedgerEngine.FILTER_ALL, LedgerEngine.FILTER_CASH, LedgerEngine.FILTER_GST};
        int[] dotColors = {Color.TRANSPARENT, Theme.CASH_BRIGHT, Theme.GST_BRIGHT};

        for (int i = 0; i < 3; i++) {
            final String fKey = keys[i];
            LinearLayout pill = new LinearLayout(activity);
            pill.setOrientation(LinearLayout.VERTICAL);
            pill.setPadding(Theme.dp(activity, 9), Theme.dp(activity, 7),
                    Theme.dp(activity, 8), Theme.dp(activity, 7));
            pill.setClickable(true);
            pill.setFocusable(true);
            pill.setOnClickListener(v -> {
                Theme.hapticTap(activity);
                host.setTypeFilter(fKey);
            });

            LinearLayout lblRow = new LinearLayout(activity);
            lblRow.setOrientation(LinearLayout.HORIZONTAL);
            lblRow.setGravity(Gravity.CENTER_VERTICAL);
            if (dotColors[i] != Color.TRANSPARENT) {
                View dot = new View(activity);
                dot.setBackground(Theme.circle(dotColors[i], Color.TRANSPARENT, 0));
                LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                        Theme.dp(activity, 7), Theme.dp(activity, 7));
                dLp.rightMargin = Theme.dp(activity, 5);
                lblRow.addView(dot, dLp);
            }
            TextView lbl = Theme.makeText(activity, labels[i], 11f, Color.WHITE, true);
            lbl.setSingleLine(true);
            lblRow.addView(lbl);
            pill.addView(lblRow);

            TextView val = Theme.makeText(activity, "₹0", 12.8f, Color.WHITE, true);
            Theme.applyTabular(val);
            val.setSingleLine(true);
            val.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vLp.topMargin = Theme.dp(activity, 2);
            pill.addView(val, vLp);

            typePills[i] = pill;
            typePillTitles[i] = lbl;
            typePillVals[i] = val;

            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) plp.rightMargin = Theme.dp(activity, 7);
            pillsRow.addView(pill, plp);
        }
        LinearLayout.LayoutParams prwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prwLp.topMargin = Theme.dp(activity, 12);
        summaryHeroCard.addView(pillsRow, prwLp);

        LinearLayout.LayoutParams heroCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroCardLp.topMargin = Theme.dp(activity, 10);
        header.addView(summaryHeroCard, heroCardLp);
        return header;
    }

    private LinearLayout buildControlsWrap() {
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Theme.dp(activity, 16), Theme.dp(activity, 10),
                Theme.dp(activity, 16), Theme.dp(activity, 4));

        LinearLayout searchRow = new LinearLayout(activity);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout searchBox = new FrameLayout(activity);
        searchBox.setBackground(Theme.roundRect(activity, Theme.SURFACE, Theme.BORDER, 1f, 12f));

        ImageView sIcon = new ImageView(activity);
        sIcon.setImageDrawable(Icons.create(activity, Icons.Kind.SEARCH, Theme.TEXT_LIGHT, 16, 2.2f));
        FrameLayout.LayoutParams siLp = new FrameLayout.LayoutParams(
                Theme.dp(activity, 16), Theme.dp(activity, 16), Gravity.START | Gravity.CENTER_VERTICAL);
        siLp.leftMargin = Theme.dp(activity, 12);
        searchBox.addView(sIcon, siLp);

        searchInput = new EditText(activity);
        searchInput.setHint("Search party, city, or challan #...");
        searchInput.setHintTextColor(Theme.TEXT_LIGHT);
        searchInput.setTextColor(Theme.TEXT);
        searchInput.setTextSize(14f);
        searchInput.setSingleLine(true);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setBackground(null);
        searchInput.setPadding(Theme.dp(activity, 36), Theme.dp(activity, 10),
                Theme.dp(activity, 38), Theme.dp(activity, 10));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                String q = s.toString();
                searchClearBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                host.onSearchChanged(q);
            }
        });
        searchBox.addView(searchInput, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(activity, 44)));

        FrameLayout clearWrap = new FrameLayout(activity);
        clearWrap.setBackground(Theme.circle(Theme.BG, Color.TRANSPARENT, 0));
        clearWrap.setClickable(true);
        clearWrap.setContentDescription("Clear search");
        ImageView xIcon = new ImageView(activity);
        xIcon.setImageDrawable(Icons.create(activity, Icons.Kind.CLOSE, Theme.TEXT_MUTED, 12, 2.4f));
        clearWrap.addView(xIcon, new FrameLayout.LayoutParams(
                Theme.dp(activity, 12), Theme.dp(activity, 12), Gravity.CENTER));
        clearWrap.setOnClickListener(v -> {
            searchInput.setText("");
            host.onSearchChanged("");
        });
        clearWrap.setVisibility(View.GONE);
        searchClearBtn = clearWrap;
        FrameLayout.LayoutParams cwLp = new FrameLayout.LayoutParams(
                Theme.dp(activity, 26), Theme.dp(activity, 26), Gravity.END | Gravity.CENTER_VERTICAL);
        cwLp.rightMargin = Theme.dp(activity, 8);
        searchBox.addView(clearWrap, cwLp);

        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, Theme.dp(activity, 44), 1f);
        sbLp.rightMargin = Theme.dp(activity, 8);
        searchRow.addView(searchBox, sbLp);

        sortToggleBtn = Theme.makeText(activity, "A–Z", 12f, Theme.TEXT, true);
        sortToggleBtn.setGravity(Gravity.CENTER);
        sortToggleBtn.setMinimumWidth(Theme.dp(activity, 68));
        sortToggleBtn.setPadding(Theme.dp(activity, 11), 0, Theme.dp(activity, 11), 0);
        sortToggleBtn.setBackground(Theme.ripple(activity, Theme.SURFACE, Theme.BORDER, 1f, 12f,
                Color.parseColor("#180F172A")));
        sortToggleBtn.setClickable(true);
        sortToggleBtn.setOnClickListener(v -> {
            Theme.hapticTap(activity);
            host.cycleSortMode();
        });
        searchRow.addView(sortToggleBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Theme.dp(activity, 44)));
        wrap.addView(searchRow);

        billsFilterScroll = new HorizontalScrollView(activity);
        billsFilterScroll.setHorizontalScrollBarEnabled(false);
        billsFilterRow = new LinearLayout(activity);
        billsFilterRow.setOrientation(LinearLayout.HORIZONTAL);
        billsFilterRow.setPadding(0, Theme.dp(activity, 9), 0, 0);
        billsFilterScroll.addView(billsFilterRow);
        billsFilterScroll.setVisibility(View.GONE);
        wrap.addView(billsFilterScroll);

        HorizontalScrollView azScroll = new HorizontalScrollView(activity);
        azScroll.setHorizontalScrollBarEnabled(false);
        azChipRow = new LinearLayout(activity);
        azChipRow.setOrientation(LinearLayout.HORIZONTAL);
        azChipRow.setPadding(0, Theme.dp(activity, 8), 0, Theme.dp(activity, 4));
        azScroll.addView(azChipRow);
        wrap.addView(azScroll);
        return wrap;
    }

    private LinearLayout buildBanners() {
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Theme.dp(activity, 16), Theme.dp(activity, 4),
                Theme.dp(activity, 16), Theme.dp(activity, 2));

        demoBanner = makeBanner(Theme.INFO_BG, Theme.INFO_BORDER, Theme.INFO_TEXT,
                "Loaded sample parties so you can test.", "Start Fresh",
                v -> host.confirmClearDemo());
        demoBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.bottomMargin = Theme.dp(activity, 6);
        wrap.addView(demoBanner, dLp);

        paperBanner = makeBanner(Theme.WARN_BG, Theme.WARN_BORDER, Theme.WARN_TEXT,
                "Settled slips waiting to be torn/ticked.", "Check",
                v -> host.openPaperQueue());
        paperBannerText = (TextView) paperBanner.getChildAt(0);
        paperBanner.setVisibility(View.GONE);
        wrap.addView(paperBanner);
        return wrap;
    }

    private LinearLayout makeBanner(
            int bg, int border, int textColor, String text, String btnLbl, View.OnClickListener onBtn) {
        LinearLayout b = new LinearLayout(activity);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setBackground(Theme.roundRect(activity, bg, border, 1f, 12f));
        b.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 8),
                Theme.dp(activity, 10), Theme.dp(activity, 8));

        TextView tv = Theme.makeText(activity, text, 12.2f, textColor, false);
        b.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btn = Theme.makeSmallButton(activity, btnLbl, Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT);
        btn.setMinHeight(Theme.dp(activity, 30));
        btn.setTextSize(11.5f);
        btn.setOnClickListener(onBtn);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Theme.dp(activity, 8);
        b.addView(btn, blp);
        return b;
    }

    private void renderBillsFilterChips(Models.Summary sum, String typeFilter, boolean overdueOnly) {
        billsFilterRow.removeAllViews();
        billsFilterRow.addView(makeTypeFilterChip("All " + sum.billCount,
                LedgerEngine.FILTER_ALL, Theme.PRIMARY, typeFilter));
        billsFilterRow.addView(makeTypeFilterChip("Cash " + FormatUtils.formatINR(sum.totalCash),
                LedgerEngine.FILTER_CASH, Theme.CASH, typeFilter));
        billsFilterRow.addView(makeTypeFilterChip("GST " + FormatUtils.formatINR(sum.totalGst),
                LedgerEngine.FILTER_GST, Theme.GST, typeFilter));
        if (sum.overdueCount > 0) {
            TextView ov = Theme.makeText(activity,
                    (overdueOnly ? "✕ " : "") + "Overdue " + sum.overdueCount, 12f,
                    overdueOnly ? Color.WHITE : Theme.DANGER, true);
            Theme.applyTabular(ov);
            ov.setGravity(Gravity.CENTER);
            ov.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 6),
                    Theme.dp(activity, 12), Theme.dp(activity, 6));
            ov.setMinimumHeight(Theme.dp(activity, 34));
            ov.setBackground(Theme.ripple(activity,
                    overdueOnly ? Theme.DANGER : Theme.DANGER_BG,
                    overdueOnly ? Theme.DANGER : Theme.DANGER_BORDER,
                    1f, 99f, Color.parseColor("#18DC2626")));
            ov.setClickable(true);
            ov.setOnClickListener(v -> {
                Theme.hapticTap(activity);
                host.toggleOverdueFilter();
            });
            billsFilterRow.addView(ov);
        }
    }

    private View makeTypeFilterChip(String label, final String key, int activeBg, String currentFilter) {
        boolean active = key.equals(currentFilter);
        TextView chip = Theme.makeText(activity, label, 12f, active ? Color.WHITE : Theme.TEXT, true);
        Theme.applyTabular(chip);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 6),
                Theme.dp(activity, 12), Theme.dp(activity, 6));
        chip.setMinimumHeight(Theme.dp(activity, 34));
        chip.setBackground(Theme.ripple(activity,
                active ? activeBg : Theme.SURFACE,
                active ? activeBg : Theme.BORDER,
                1f, 99f, Color.parseColor("#180F172A")));
        chip.setClickable(true);
        chip.setOnClickListener(v -> {
            Theme.hapticTap(activity);
            host.setTypeFilter(key);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Theme.dp(activity, 7);
        chip.setLayoutParams(lp);
        return chip;
    }

    private View makeAzChip(String label, int count, final String key, String activeLetter) {
        boolean active = key.equals(activeLetter);
        LinearLayout chip = new LinearLayout(activity);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER);
        chip.setBackground(Theme.ripple(activity,
                active ? Theme.PRIMARY : Theme.SURFACE,
                active ? Theme.PRIMARY : Theme.BORDER,
                1f, 99f, Color.parseColor("#180F172A")));
        chip.setPadding(Theme.dp(activity, 11), Theme.dp(activity, 6),
                Theme.dp(activity, 11), Theme.dp(activity, 6));
        chip.setMinimumHeight(Theme.dp(activity, 32));
        chip.setClickable(true);
        chip.setOnClickListener(v -> {
            Theme.hapticTap(activity);
            host.setLetterFilterAndRender(key);
        });

        chip.addView(Theme.makeText(activity, label, 12f, active ? Color.WHITE : Theme.TEXT, true));
        TextView c = Theme.makeText(activity, " " + count, 10.5f,
                active ? Color.parseColor("#CBD5E1") : Theme.TEXT_LIGHT, true);
        Theme.applyTabular(c);
        chip.addView(c);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Theme.dp(activity, 6);
        chip.setLayoutParams(lp);
        return chip;
    }
}
