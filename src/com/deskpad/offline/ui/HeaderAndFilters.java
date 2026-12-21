package com.deskpad.offline.ui;

import android.app.Activity;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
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
 * Warm Paper Ledger top header, hero summary card (Parties tab only), search bar,
 * circular A–Z quick-jump strip, section header + sort toggle, and optional sample banner.
 */
final class HeaderAndFilters {
    private final Activity activity;
    private final MainActivity host;

    final LinearLayout topHeader;
    final LinearLayout controlsWrap;
    final LinearLayout bannersWrap;

    private TextView brandTitleView;
    private ImageView brandBookIcon;
    private TextView brandSubtitleView;
    private TextView datePill;
    private LinearLayout brandOfflinePill;
    private TextView billsHeaderMeta;

    private LinearLayout summaryHeroCard;
    private TextView hdrLabel;
    private FitTextView hdrTotal;
    private LinearLayout cashPill;
    private FitTextView cashPillText;
    private LinearLayout gstPill;
    private FitTextView gstPillText;
    private TextView clearTypePill;
    private TextView hdrMeta;
    private TextView hdrOverduePill;

    private EditText searchInput;
    private View searchClearBtn;
    private HorizontalScrollView billsFilterScroll;
    private LinearLayout billsFilterRow;
    private LinearLayout azChipRow;
    private TextView sectionLabel;
    private TextView sortToggleBtn;

    private LinearLayout demoBanner;

    HeaderAndFilters(Activity activity, MainActivity host) {
        this.activity = activity;
        this.host = host;
        this.topHeader = buildTopHeader();
        this.controlsWrap = buildControlsWrap();
        this.bannersWrap = buildBanners();
    }

    void applyInsets(int left, int top, int right) {
        topHeader.setPadding(
                left + Theme.dp(activity, 18),
                top + Theme.dp(activity, 12),
                right + Theme.dp(activity, 18),
                Theme.dp(activity, 6)
        );
        controlsWrap.setPadding(
                left + Theme.dp(activity, 16),
                Theme.dp(activity, 10),
                right + Theme.dp(activity, 16),
                Theme.dp(activity, 4)
        );
        bannersWrap.setPadding(
                left + Theme.dp(activity, 16),
                Theme.dp(activity, 4),
                right + Theme.dp(activity, 16),
                Theme.dp(activity, 2)
        );
    }

    void clearSearchTextSilently() {
        searchInput.setText("");
    }

    void updateSortLabel(int activeTab, int partySortMode, int billSortMode) {
        if (activeTab == MainActivity.TAB_PARTIES) {
            sortToggleBtn.setText(partySortMode == LedgerEngine.SORT_AZ ? "A–Z ↕" : "₹ High ↕");
        } else {
            switch (billSortMode) {
                case LedgerEngine.BILL_SORT_OLDEST: sortToggleBtn.setText("Oldest ↕"); break;
                case LedgerEngine.BILL_SORT_SERIAL: sortToggleBtn.setText("# Serial ↕"); break;
                case LedgerEngine.BILL_SORT_HIGHEST: sortToggleBtn.setText("₹ High ↕"); break;
                default: sortToggleBtn.setText("Newest ↕"); break;
            }
        }
    }

    void updateSectionCount(int activeTab, int count) {
        if (activeTab == MainActivity.TAB_PARTIES) {
            sectionLabel.setText("ACTIVE PARTIES (" + count + ")");
        } else {
            sectionLabel.setText("OPEN BILLS (" + count + ")");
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
        // Refresh today's date pill
        String shortToday = FormatUtils.formatDateShort(FormatUtils.todayLocalIso());
        if (shortToday.length() > 3) {
            // Drop trailing 2-digit year for calm "Today, 19 Dec" look
            int sp = shortToday.lastIndexOf(' ');
            if (sp > 0) shortToday = shortToday.substring(0, sp);
        }
        datePill.setText(shortToday.isEmpty() ? "Today" : "Today, " + shortToday);

        boolean filterCash = LedgerEngine.FILTER_CASH.equals(typeFilter);
        boolean filterGst = LedgerEngine.FILTER_GST.equals(typeFilter);
        if (filterCash) {
            hdrLabel.setText("CASH PENDING");
            hdrTotal.setText(FormatUtils.formatINR(sum.totalCash));
        } else if (filterGst) {
            hdrLabel.setText("GST PENDING");
            hdrTotal.setText(FormatUtils.formatINR(sum.totalGst));
        } else {
            hdrLabel.setText("TOTAL PENDING");
            hdrTotal.setText(FormatUtils.formatINR(sum.totalAll));
        }

        cashPillText.setText("Cash • " + FormatUtils.formatINR(sum.totalCash));
        gstPillText.setText("GST • " + FormatUtils.formatINR(sum.totalGst));
        cashPill.setAlpha(filterGst ? 0.42f : 1f);
        gstPill.setAlpha(filterCash ? 0.42f : 1f);
        clearTypePill.setVisibility((filterCash || filterGst) ? View.VISIBLE : View.GONE);

        hdrMeta.setText(sum.partyCount + (sum.partyCount == 1 ? " Pending Party" : " Pending Parties")
                + "  •  " + sum.billCount + (sum.billCount == 1 ? " Bill" : " Bills"));

        if (sum.overdueCount > 0) {
            hdrOverduePill.setVisibility(View.VISIBLE);
            hdrOverduePill.setText(overdueOnly
                    ? "✕ " + sum.overdueCount + " Overdue"
                    : sum.overdueCount + " Overdue");
            hdrOverduePill.setBackground(Theme.roundRect(
                    activity,
                    overdueOnly ? Theme.DANGER : Theme.DANGER_BG,
                    overdueOnly ? Theme.DANGER : Theme.DANGER_BORDER,
                    1f,
                    99f
            ));
            hdrOverduePill.setTextColor(overdueOnly ? Color.WHITE : Theme.DANGER);
        } else {
            hdrOverduePill.setVisibility(View.GONE);
        }

        if (activeTab == MainActivity.TAB_PARTIES) {
            brandTitleView.setText("ChallanDesk");
            brandBookIcon.setVisibility(View.VISIBLE);
            brandSubtitleView.setText("PENDING CHALLAN TRACKER");
            brandSubtitleView.setVisibility(View.VISIBLE);
            brandOfflinePill.setVisibility(View.GONE);
            billsHeaderMeta.setVisibility(View.GONE);
            datePill.setVisibility(View.VISIBLE);
            summaryHeroCard.setVisibility(View.VISIBLE);
            billsFilterScroll.setVisibility(View.GONE);
        } else if (activeTab == MainActivity.TAB_BILLS) {
            brandTitleView.setText("All Open Bills");
            brandBookIcon.setVisibility(View.GONE);
            brandSubtitleView.setVisibility(View.GONE);
            brandOfflinePill.setVisibility(View.GONE);
            billsHeaderMeta.setText(sum.billCount + (sum.billCount == 1 ? " open bill" : " open bills")
                    + " • " + FormatUtils.formatINR(sum.totalAll));
            billsHeaderMeta.setVisibility(View.VISIBLE);
            datePill.setVisibility(View.GONE);
            summaryHeroCard.setVisibility(View.GONE);
            billsFilterScroll.setVisibility(View.VISIBLE);
            renderBillsFilterChips(sum, typeFilter, overdueOnly);
        } else {
            brandTitleView.setText("Settings");
            brandBookIcon.setVisibility(View.GONE);
            brandSubtitleView.setVisibility(View.GONE);
            brandOfflinePill.setVisibility(View.VISIBLE);
            billsHeaderMeta.setVisibility(View.GONE);
            datePill.setVisibility(View.GONE);
            summaryHeroCard.setVisibility(View.GONE);
            billsFilterScroll.setVisibility(View.GONE);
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

        // Rounded "All" pill + vertical divider + circular active letters (matches design photo!)
        boolean allActive = LedgerEngine.FILTER_ALL.equals(currentLetterFilter);
        TextView allBtn = Theme.makeText(activity, "All", 12.5f,
                allActive ? Color.WHITE : Theme.TEXT, true);
        allBtn.setGravity(Gravity.CENTER);
        allBtn.setMinWidth(Theme.dp(activity, 46));
        allBtn.setPadding(Theme.dp(activity, 13), 0, Theme.dp(activity, 13), 0);
        allBtn.setBackground(Theme.ripple(activity,
                allActive ? Theme.INK_DARK : Theme.SURFACE,
                allActive ? Theme.INK_DARK : Theme.BORDER_STRONG,
                1f, 99f, Color.parseColor("#181E2421")));
        allBtn.setClickable(true);
        allBtn.setOnClickListener(v -> {
            Theme.hapticTap(activity);
            host.setLetterFilterAndRender(LedgerEngine.FILTER_ALL);
        });
        azChipRow.addView(allBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Theme.dp(activity, 36)));

        if (!counts.isEmpty()) {
            View sep = new View(activity);
            sep.setBackgroundColor(Theme.BORDER_STRONG);
            LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                    Math.max(1, Theme.dp(activity, 1)), Theme.dp(activity, 20));
            sepLp.leftMargin = Theme.dp(activity, 10);
            sepLp.rightMargin = Theme.dp(activity, 10);
            sepLp.gravity = Gravity.CENTER_VERTICAL;
            azChipRow.addView(sep, sepLp);
        }

        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            final String letter = e.getKey();
            boolean active = letter.equals(currentLetterFilter);
            TextView circle = Theme.makeText(activity, letter, 13f,
                    active ? Color.WHITE : Theme.TEXT, true);
            circle.setGravity(Gravity.CENTER);
            circle.setBackground(Theme.ripple(activity,
                    active ? Theme.INK_DARK : Theme.SURFACE,
                    active ? Theme.INK_DARK : Theme.BORDER_STRONG,
                    1f, 99f, Color.parseColor("#181E2421")));
            circle.setClickable(true);
            circle.setContentDescription(letter + " (" + e.getValue() + " parties)");
            circle.setOnClickListener(v -> {
                Theme.hapticTap(activity);
                host.setLetterFilterAndRender(active ? LedgerEngine.FILTER_ALL : letter);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    Theme.dp(activity, 36), Theme.dp(activity, 36));
            clp.rightMargin = Theme.dp(activity, 8);
            azChipRow.addView(circle, clp);
        }
    }

    private LinearLayout buildTopHeader() {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(Theme.BG);
        header.setPadding(Theme.dp(activity, 18), Theme.dp(activity, 12),
                Theme.dp(activity, 18), Theme.dp(activity, 6));

        // Clean warm paper brand row
        LinearLayout brandRow = new LinearLayout(activity);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nameLine = new LinearLayout(activity);
        nameLine.setOrientation(LinearLayout.HORIZONTAL);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);
        brandTitleView = Theme.makeText(activity, "ChallanDesk", 21.5f, Theme.TEXT, true);
        brandTitleView.setSingleLine(true);
        brandTitleView.setEllipsize(TextUtils.TruncateAt.END);
        nameLine.addView(brandTitleView);

        brandBookIcon = new ImageView(activity);
        brandBookIcon.setImageDrawable(Icons.create(activity, Icons.Kind.BOOK, Theme.TEXT_MUTED, 18, 1.9f));
        LinearLayout.LayoutParams biLp = new LinearLayout.LayoutParams(
                Theme.dp(activity, 18), Theme.dp(activity, 18));
        biLp.leftMargin = Theme.dp(activity, 7);
        nameLine.addView(brandBookIcon, biLp);
        titleCol.addView(nameLine);

        brandSubtitleView = Theme.makeText(activity, "PENDING CHALLAN TRACKER", 9.6f, Theme.TEXT_MUTED, true);
        brandSubtitleView.setLetterSpacing(0.11f);
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bsLp.topMargin = Theme.dp(activity, 1.5f);
        titleCol.addView(brandSubtitleView, bsLp);

        brandOfflinePill = new LinearLayout(activity);
        brandOfflinePill.setOrientation(LinearLayout.HORIZONTAL);
        brandOfflinePill.setGravity(Gravity.CENTER_VERTICAL);
        brandOfflinePill.setBackground(Theme.roundRect(activity, Theme.SAGE_BG, Theme.SAGE_BORDER, 1f, 99f));
        brandOfflinePill.setPadding(Theme.dp(activity, 8), Theme.dp(activity, 2),
                Theme.dp(activity, 9), Theme.dp(activity, 2));
        View greenDot = new View(activity);
        greenDot.setBackground(Theme.circle(Theme.PRIMARY, Color.TRANSPARENT, 0));
        LinearLayout.LayoutParams gdLp = new LinearLayout.LayoutParams(Theme.dp(activity, 6), Theme.dp(activity, 6));
        gdLp.rightMargin = Theme.dp(activity, 5);
        brandOfflinePill.addView(greenDot, gdLp);
        brandOfflinePill.addView(Theme.makeText(activity, "100% Offline", 10.5f, Theme.SAGE_TEXT, true));
        brandOfflinePill.setVisibility(View.GONE);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = Theme.dp(activity, 3);
        titleCol.addView(brandOfflinePill, prLp);

        billsHeaderMeta = Theme.makeText(activity, "", 12f, Theme.TEXT_MUTED, true);
        Theme.applyTabular(billsHeaderMeta);
        billsHeaderMeta.setSingleLine(true);
        billsHeaderMeta.setVisibility(View.GONE);
        LinearLayout.LayoutParams bhmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bhmLp.topMargin = Theme.dp(activity, 2);
        titleCol.addView(billsHeaderMeta, bhmLp);

        brandRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Warm sand date pill (exact screenshot touch!)
        datePill = Theme.makeText(activity, "Today", 11.5f, Theme.TEXT_MUTED, true);
        datePill.setSingleLine(true);
        datePill.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 99f));
        datePill.setPadding(Theme.dp(activity, 11), Theme.dp(activity, 6),
                Theme.dp(activity, 11), Theme.dp(activity, 6));
        LinearLayout.LayoutParams dpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dpLp.rightMargin = Theme.dp(activity, 8);
        brandRow.addView(datePill, dpLp);

        // Circular warm sand Lock button
        FrameLayout lockBtn = new FrameLayout(activity);
        lockBtn.setBackground(Theme.ripple(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 99f,
                Color.parseColor("#181E2421")));
        lockBtn.setClickable(true);
        lockBtn.setFocusable(true);
        lockBtn.setContentDescription("Lock App");
        ImageView lockIv = new ImageView(activity);
        lockIv.setImageDrawable(Icons.create(activity, Icons.Kind.LOCK, Theme.TEXT, 16, 2.0f));
        lockBtn.addView(lockIv, new FrameLayout.LayoutParams(
                Theme.dp(activity, 16), Theme.dp(activity, 16), Gravity.CENTER));
        lockBtn.setOnClickListener(v -> host.onLockButtonClicked());
        brandRow.addView(lockBtn, new LinearLayout.LayoutParams(
                Theme.dp(activity, 36), Theme.dp(activity, 36)));

        header.addView(brandRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Subtle hairline divider under brand header
        View hDiv = Theme.makeDivider(activity);
        LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Theme.dp(activity, 1)));
        hdLp.topMargin = Theme.dp(activity, 11);
        header.addView(hDiv, hdLp);

        // Flat Warm Paper Summary Hero Card (ONLY on Parties tab — exact screenshot style!)
        summaryHeroCard = new LinearLayout(activity);
        summaryHeroCard.setOrientation(LinearLayout.VERTICAL);
        summaryHeroCard.setBackground(Theme.roundRect(activity, Theme.SURFACE, Theme.BORDER, 1f, 16f));
        summaryHeroCard.setPadding(Theme.dp(activity, 16), Theme.dp(activity, 14),
                Theme.dp(activity, 16), Theme.dp(activity, 14));

        hdrLabel = Theme.makeText(activity, "TOTAL PENDING", 11f, Theme.TEXT_MUTED, true);
        hdrLabel.setLetterSpacing(0.08f);
        summaryHeroCard.addView(hdrLabel);

        hdrTotal = new FitTextView(activity, 33f, 20f);
        hdrTotal.setText("₹0");
        hdrTotal.setTextColor(Theme.TEXT);
        hdrTotal.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        Theme.applyTabular(hdrTotal);
        LinearLayout.LayoutParams totLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        totLp.topMargin = Theme.dp(activity, 2);
        summaryHeroCard.addView(hdrTotal, totLp);

        // Solid Cash & GST toggle pills right below total (matching screenshot!)
        LinearLayout pillsRow = new LinearLayout(activity);
        pillsRow.setOrientation(LinearLayout.HORIZONTAL);
        pillsRow.setGravity(Gravity.CENTER_VERTICAL);

        cashPill = makeHeroFilterPill(Theme.CASH, Icons.Kind.CASH_NOTE, v -> {
            Theme.hapticTap(activity);
            host.toggleTypeFilter(LedgerEngine.FILTER_CASH);
        });
        cashPillText = (FitTextView) cashPill.getChildAt(1);
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cpLp.rightMargin = Theme.dp(activity, 8);
        pillsRow.addView(cashPill, cpLp);

        gstPill = makeHeroFilterPill(Theme.GST, Icons.Kind.DOC, v -> {
            Theme.hapticTap(activity);
            host.toggleTypeFilter(LedgerEngine.FILTER_GST);
        });
        gstPillText = (FitTextView) gstPill.getChildAt(1);
        pillsRow.addView(gstPill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams prwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prwLp.topMargin = Theme.dp(activity, 11);
        summaryHeroCard.addView(pillsRow, prwLp);

        // Quiet metadata row + optional Overdue & Clear filter chips
        BillCardBuilder.FlowBadges metaRow = new BillCardBuilder.FlowBadges(activity);
        hdrMeta = Theme.makeText(activity, "0 Pending Parties  •  0 Bills", 11.8f, Theme.TEXT_MUTED, false);
        Theme.applyTabular(hdrMeta);
        hdrMeta.setPadding(0, Theme.dp(activity, 3), Theme.dp(activity, 4), 0);
        metaRow.add(hdrMeta);

        hdrOverduePill = Theme.makeText(activity, "", 10.8f, Theme.DANGER, true);
        Theme.applyTabular(hdrOverduePill);
        hdrOverduePill.setPadding(Theme.dp(activity, 8), Theme.dp(activity, 2.5f),
                Theme.dp(activity, 8), Theme.dp(activity, 2.5f));
        hdrOverduePill.setSingleLine(true);
        hdrOverduePill.setClickable(true);
        hdrOverduePill.setVisibility(View.GONE);
        hdrOverduePill.setOnClickListener(v -> {
            Theme.hapticTap(activity);
            host.toggleOverdueFilter();
        });
        metaRow.add(hdrOverduePill);

        clearTypePill = Theme.makeText(activity, "✕ Show All", 10.8f, Theme.TEXT, true);
        clearTypePill.setBackground(Theme.roundRect(activity, Theme.SURFACE_2, Theme.BORDER_STRONG, 1f, 99f));
        clearTypePill.setPadding(Theme.dp(activity, 8), Theme.dp(activity, 2.5f),
                Theme.dp(activity, 8), Theme.dp(activity, 2.5f));
        clearTypePill.setSingleLine(true);
        clearTypePill.setClickable(true);
        clearTypePill.setVisibility(View.GONE);
        clearTypePill.setOnClickListener(v -> {
            Theme.hapticTap(activity);
            host.setTypeFilter(LedgerEngine.FILTER_ALL);
        });
        metaRow.add(clearTypePill);

        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrLp.topMargin = Theme.dp(activity, 9);
        summaryHeroCard.addView(metaRow, mrLp);

        LinearLayout.LayoutParams heroCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroCardLp.topMargin = Theme.dp(activity, 11);
        header.addView(summaryHeroCard, heroCardLp);
        return header;
    }

    private LinearLayout makeHeroFilterPill(int bgColor, Icons.Kind kind, View.OnClickListener onClick) {
        LinearLayout pill = new LinearLayout(activity);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        pill.setMinimumHeight(Theme.dp(activity, 34));
        pill.setBackground(Theme.ripple(activity, bgColor, Color.TRANSPARENT, 0f, 9f,
                Color.parseColor("#33FFFFFF")));
        pill.setPadding(Theme.dp(activity, 10), Theme.dp(activity, 6),
                Theme.dp(activity, 10), Theme.dp(activity, 6));
        pill.setClickable(true);
        pill.setFocusable(true);
        pill.setOnClickListener(onClick);

        ImageView ic = new ImageView(activity);
        ic.setImageDrawable(Icons.create(activity, kind, Color.WHITE, 14, 2.0f));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                Theme.dp(activity, 14), Theme.dp(activity, 14));
        ilp.rightMargin = Theme.dp(activity, 6);
        pill.addView(ic, ilp);

        FitTextView tv = new FitTextView(activity, 12.2f, 9.4f);
        tv.setText("Cash • ₹0");
        tv.setTextColor(Color.WHITE);
        tv.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        Theme.applyTabular(tv);
        pill.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return pill;
    }

    private LinearLayout buildControlsWrap() {
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Theme.BG);
        wrap.setPadding(Theme.dp(activity, 16), Theme.dp(activity, 10),
                Theme.dp(activity, 16), Theme.dp(activity, 4));

        // Clean full-width search bar (matches design photo!)
        FrameLayout searchBox = new FrameLayout(activity);
        searchBox.setBackground(Theme.roundRect(activity, Theme.SURFACE, Theme.BORDER_STRONG, 1f, 12f));

        ImageView sIcon = new ImageView(activity);
        sIcon.setImageDrawable(Icons.create(activity, Icons.Kind.SEARCH, Theme.TEXT_LIGHT, 16, 2.0f));
        FrameLayout.LayoutParams siLp = new FrameLayout.LayoutParams(
                Theme.dp(activity, 16), Theme.dp(activity, 16), Gravity.START | Gravity.CENTER_VERTICAL);
        siLp.leftMargin = Theme.dp(activity, 13);
        searchBox.addView(sIcon, siLp);

        searchInput = new EditText(activity);
        searchInput.setHint("Search parties, cities, or challan no...");
        searchInput.setHintTextColor(Theme.TEXT_LIGHT);
        searchInput.setTextColor(Theme.TEXT);
        searchInput.setTextSize(13.8f);
        searchInput.setSingleLine(true);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setBackground(null);
        searchInput.setPadding(Theme.dp(activity, 37), Theme.dp(activity, 10),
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
        clearWrap.setBackground(Theme.circle(Theme.SURFACE_2, Color.TRANSPARENT, 0));
        clearWrap.setClickable(true);
        clearWrap.setContentDescription("Clear search");
        ImageView xIcon = new ImageView(activity);
        xIcon.setImageDrawable(Icons.create(activity, Icons.Kind.CLOSE, Theme.TEXT_MUTED, 11, 2.3f));
        clearWrap.addView(xIcon, new FrameLayout.LayoutParams(
                Theme.dp(activity, 11), Theme.dp(activity, 11), Gravity.CENTER));
        clearWrap.setOnClickListener(v -> {
            searchInput.setText("");
            host.onSearchChanged("");
        });
        clearWrap.setVisibility(View.GONE);
        searchClearBtn = clearWrap;
        FrameLayout.LayoutParams cwLp = new FrameLayout.LayoutParams(
                Theme.dp(activity, 26), Theme.dp(activity, 26), Gravity.END | Gravity.CENTER_VERTICAL);
        cwLp.rightMargin = Theme.dp(activity, 9);
        searchBox.addView(clearWrap, cwLp);

        wrap.addView(searchBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(activity, 44)));

        // Compact All Bills filter chips
        billsFilterScroll = new HorizontalScrollView(activity);
        billsFilterScroll.setHorizontalScrollBarEnabled(false);
        billsFilterRow = new LinearLayout(activity);
        billsFilterRow.setOrientation(LinearLayout.HORIZONTAL);
        billsFilterRow.setPadding(0, Theme.dp(activity, 10), 0, 0);
        billsFilterScroll.addView(billsFilterRow);
        billsFilterScroll.setVisibility(View.GONE);
        wrap.addView(billsFilterScroll);

        // Circular A–Z quick-jump strip
        HorizontalScrollView azScroll = new HorizontalScrollView(activity);
        azScroll.setHorizontalScrollBarEnabled(false);
        azChipRow = new LinearLayout(activity);
        azChipRow.setOrientation(LinearLayout.HORIZONTAL);
        azChipRow.setGravity(Gravity.CENTER_VERTICAL);
        azChipRow.setPadding(0, Theme.dp(activity, 11), 0, Theme.dp(activity, 4));
        azScroll.addView(azChipRow);
        wrap.addView(azScroll);

        // Section label row: ACTIVE PARTIES (3) | Sort toggle pill
        LinearLayout secRow = new LinearLayout(activity);
        secRow.setOrientation(LinearLayout.HORIZONTAL);
        secRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = Theme.dp(activity, 10);
        srLp.bottomMargin = Theme.dp(activity, 4);

        sectionLabel = Theme.makeText(activity, "ACTIVE PARTIES (0)", 11.2f, Theme.TEXT_MUTED, true);
        sectionLabel.setLetterSpacing(0.08f);
        Theme.applyTabular(sectionLabel);
        secRow.addView(sectionLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sortToggleBtn = Theme.makeText(activity, "A–Z ↕", 11.2f, Theme.TEXT_MUTED, true);
        sortToggleBtn.setGravity(Gravity.CENTER);
        sortToggleBtn.setPadding(Theme.dp(activity, 10), Theme.dp(activity, 4),
                Theme.dp(activity, 10), Theme.dp(activity, 4));
        sortToggleBtn.setBackground(Theme.ripple(activity, Theme.SURFACE_2, Theme.BORDER, 1f, 99f,
                Color.parseColor("#181E2421")));
        sortToggleBtn.setClickable(true);
        sortToggleBtn.setOnClickListener(v -> {
            Theme.hapticTap(activity);
            host.cycleSortMode();
        });
        secRow.addView(sortToggleBtn);

        wrap.addView(secRow, srLp);
        return wrap;
    }

    private LinearLayout buildBanners() {
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Theme.BG);
        wrap.setPadding(Theme.dp(activity, 16), Theme.dp(activity, 2),
                Theme.dp(activity, 16), Theme.dp(activity, 2));

        demoBanner = new LinearLayout(activity);
        demoBanner.setOrientation(LinearLayout.HORIZONTAL);
        demoBanner.setGravity(Gravity.CENTER_VERTICAL);
        demoBanner.setBackground(Theme.roundRect(activity, Theme.INFO_BG, Theme.INFO_BORDER, 1f, 11f));
        demoBanner.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 7),
                Theme.dp(activity, 10), Theme.dp(activity, 7));

        demoBanner.addView(Theme.makeText(activity, "Sample data active for preview.", 12f, Theme.INFO_TEXT, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView clearBtn = Theme.makeSmallButton(activity, "Clear", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT);
        clearBtn.setMinHeight(Theme.dp(activity, 28));
        clearBtn.setTextSize(11.2f);
        clearBtn.setOnClickListener(v -> host.confirmClearDemo());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Theme.dp(activity, 8);
        demoBanner.addView(clearBtn, blp);

        demoBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.bottomMargin = Theme.dp(activity, 4);
        wrap.addView(demoBanner, dLp);
        return wrap;
    }

    private void renderBillsFilterChips(Models.Summary sum, String typeFilter, boolean overdueOnly) {
        billsFilterRow.removeAllViews();
        billsFilterRow.addView(makeTypeFilterChip("All " + sum.billCount,
                LedgerEngine.FILTER_ALL, Theme.INK_DARK, typeFilter));
        billsFilterRow.addView(makeTypeFilterChip("Cash " + FormatUtils.formatINR(sum.totalCash),
                LedgerEngine.FILTER_CASH, Theme.CASH, typeFilter));
        billsFilterRow.addView(makeTypeFilterChip("GST " + FormatUtils.formatINR(sum.totalGst),
                LedgerEngine.FILTER_GST, Theme.GST, typeFilter));
        if (sum.overdueCount > 0) {
            TextView ov = Theme.makeText(activity,
                    (overdueOnly ? "✕ " : "") + "Overdue " + sum.overdueCount, 11.8f,
                    overdueOnly ? Color.WHITE : Theme.DANGER, true);
            Theme.applyTabular(ov);
            ov.setGravity(Gravity.CENTER);
            ov.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 6),
                    Theme.dp(activity, 12), Theme.dp(activity, 6));
            ov.setMinimumHeight(Theme.dp(activity, 33));
            ov.setBackground(Theme.ripple(activity,
                    overdueOnly ? Theme.DANGER : Theme.DANGER_BG,
                    overdueOnly ? Theme.DANGER : Theme.DANGER_BORDER,
                    1f, 99f, Color.parseColor("#18C44D36")));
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
        TextView chip = Theme.makeText(activity, label, 11.8f, active ? Color.WHITE : Theme.TEXT, true);
        Theme.applyTabular(chip);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(Theme.dp(activity, 12), Theme.dp(activity, 6),
                Theme.dp(activity, 12), Theme.dp(activity, 6));
        chip.setMinimumHeight(Theme.dp(activity, 33));
        chip.setBackground(Theme.ripple(activity,
                active ? activeBg : Theme.SURFACE,
                active ? activeBg : Theme.BORDER_STRONG,
                1f, 99f, Color.parseColor("#181E2421")));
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
}
