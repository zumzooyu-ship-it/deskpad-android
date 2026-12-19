package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.core.PinSecurity;
import com.deskpad.offline.data.StorageManager;
import com.deskpad.offline.model.Models;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * DeskPad (outer discreet name) / ChallanDesk (inner pending challan tracker).
 * Thin coordinator delegating UI sheets and flows to focused classes in this package.
 * 100% pure native Android Java Views UI — ZERO WebView, ZERO INTERNET permission.
 */
public final class MainActivity extends Activity {

    static final int TAB_PARTIES = 0;
    static final int TAB_BILLS = 1;
    static final int TAB_SYNC = 2;

    static final int REQ_CAMERA = 101;
    static final int REQ_GALLERY = 102;
    static final int REQ_IMPORT_JSON = 103;
    static final int REQ_EXPORT_SAF = 104;

    private StorageManager storage;
    private final ExecutorService ioPool = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private Models.AppState state;
    private boolean appUnlocked = true;
    private boolean ignoreNextAutoLock = false;
    private boolean isChangingPin = false;

    // UI filter state
    private int activeTab = TAB_PARTIES;
    private String typeFilter = LedgerEngine.FILTER_ALL;
    private String letterFilter = LedgerEngine.FILTER_ALL;
    private String searchQuery = "";
    private boolean overdueOnly = false;
    private int partySortMode = LedgerEngine.SORT_AZ;
    private int billSortMode = LedgerEngine.BILL_SORT_NEWEST;
    private String openPartyKey = null;
    private long lastBackPressMs = 0L;

    // Collaborators
    private HeaderAndFilters headerUi;
    private ChallanFormSheet challanForm;
    private SyncController syncController;

    // Layout refs
    private FrameLayout rootFrame;
    private LinearLayout mainColumn;
    private ListView partiesListView;
    private ListView billsListView;
    private LinearLayout emptyStateView;
    private TextView emptyTitle;
    private TextView emptySub;
    private TextView emptyCta;
    private ScrollView syncScrollHost;

    private LinearLayout bottomNav;
    private final FrameLayout[] navIconWraps = new FrameLayout[3];
    private final ImageView[] navIcons = new ImageView[3];
    private final TextView[] navLabels = new TextView[3];
    private LinearLayout fabAdd;

    private LinearLayout toastBar;
    private TextView toastText;
    private TextView toastUndoBtn;
    private Models.UndoSnapshot lastUndo = null;
    private final Runnable hideToastRunnable = this::hideToast;

    private PinLockView pinOverlay;
    private Dialog partyDetailDialog;
    private Runnable refreshPartyDetail;

    private PartyListAdapter partyAdapter;
    private BillListAdapter billAdapter;
    private List<Models.PartyGroup> displayedParties = new ArrayList<>();
    private List<Models.Bill> displayedBills = new ArrayList<>();

    private int insetTop = 0;
    private int insetBottom = 0;

    // ---- Package-private host accessors ----
    Models.AppState getAppState() { return state; }
    StorageManager getStorage() { return storage; }
    ExecutorService getIoPool() { return ioPool; }
    Handler getUiHandler() { return uiHandler; }
    int getInsetTop() { return insetTop; }
    int getInsetBottom() { return insetBottom; }
    String getOpenPartyKey() { return openPartyKey; }
    void setOpenPartyKey(String key) { openPartyKey = key; }
    void setLetterFilter(String key) { letterFilter = key; }
    void setIgnoreNextAutoLock(boolean ignore) { ignoreNextAutoLock = ignore; }
    BillCardBuilder.BillActions getBillActions() { return billActions; }

    void setPartyDetailHooks(Dialog d, Runnable refresh) {
        partyDetailDialog = d;
        refreshPartyDetail = refresh;
    }

    void resetFiltersAfterImport() {
        letterFilter = LedgerEngine.FILTER_ALL;
        overdueOnly = false;
        openPartyKey = null;
    }

    void openChallanForm(String prefillParty, String prefillCity, String editBillId) {
        challanForm.show(prefillParty, prefillCity, editBillId);
    }

    void openPaperQueue() {
        PaperQueueSheet.show(this, this);
    }

    void setTypeFilter(String filter) {
        typeFilter = filter;
        renderAll();
    }

    void toggleOverdueFilter() {
        overdueOnly = !overdueOnly;
        renderAll();
    }

    void setLetterFilterAndRender(String key) {
        letterFilter = key;
        renderActiveListOnly();
    }

    void onSearchChanged(String q) {
        searchQuery = q;
        renderActiveListOnly();
    }

    void cycleSortMode() {
        if (activeTab == TAB_PARTIES) {
            partySortMode = (partySortMode == LedgerEngine.SORT_AZ)
                    ? LedgerEngine.SORT_HIGHEST : LedgerEngine.SORT_AZ;
        } else {
            billSortMode = (billSortMode + 1) % 4;
        }
        headerUi.updateSortLabel(activeTab, partySortMode, billSortMode);
        renderActiveListOnly();
    }

    void confirmClearDemo() {
        Sheets.showConfirmModal(
                this, state.flagSecure,
                "Clear Sample Data?",
                "Removes demo parties and sample slips so you can enter your real pending challans.",
                "Start Fresh",
                Theme.PRIMARY,
                () -> {
                    state.bills.clear();
                    state.bin.clear();
                    state.paperQueue.clear();
                    state.isDemo = false;
                    state.lastChallanNo = "";
                    state.lastCashSerial = "";
                    state.lastGstSerial = "";
                    ioPool.execute(() -> storage.wipeAllPhotos());
                    saveStateAsync();
                    renderAll();
                    showToast("Ready for your real challans", null);
                },
                null
        );
    }

    void saveStateAsync() {
        final Models.AppState snapshot = state;
        ioPool.execute(() -> storage.saveState(snapshot));
    }

    void gcPhotosAsync() {
        ioPool.execute(() -> storage.gcOrphanedPhotos(state));
    }

    // ---- Activity Lifecycle ----

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        storage = new StorageManager(this);
        state = storage.loadState();
        applyFlagSecure();

        challanForm = new ChallanFormSheet(this, this);
        syncController = new SyncController(this, this);
        headerUi = new HeaderAndFilters(this, this);

        buildRootUi();
        setContentView(rootFrame);
        installBackHandler();
        installInsetsHandler();

        syncController.handleIncomingIntent(getIntent());

        if (state.hasPin()) {
            appUnlocked = false;
            setLockChromeVisible(true);
            pinOverlay.showMode(PinLockView.Mode.UNLOCK);
        } else {
            appUnlocked = true;
            setLockChromeVisible(false);
            syncController.maybeProcessPendingIncomingIntent();
        }
        renderAll();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        syncController.handleIncomingIntent(intent);
        if (appUnlocked) syncController.maybeProcessPendingIncomingIntent();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (state.hasPin() && state.autoLock && !ignoreNextAutoLock
                && (!pinOverlay.isShowing() || pinOverlay.getMode() != PinLockView.Mode.UNLOCK)) {
            lockNowInternal();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ignoreNextAutoLock = false;
        List<String> expired = LedgerEngine.purgeExpiredBin(state, System.currentTimeMillis());
        if (!expired.isEmpty()) {
            saveStateAsync();
            gcPhotosAsync();
        }
        if (appUnlocked) renderAll();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        ioPool.shutdown();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        ignoreNextAutoLock = false;
        if (resultCode != RESULT_OK) return;

        if (requestCode == REQ_CAMERA) {
            challanForm.handleCameraResult();
        } else if (requestCode == REQ_GALLERY && data != null) {
            challanForm.handleGalleryResult(data.getData());
        } else if (requestCode == REQ_IMPORT_JSON && data != null && data.getData() != null) {
            syncController.importFromUri(data.getData());
        } else if (requestCode == REQ_EXPORT_SAF && data != null) {
            syncController.finishSafExport(data.getData());
        }
    }

    private void applyFlagSecure() {
        Window w = getWindow();
        if (w == null) return;
        if (state != null && state.flagSecure) {
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    @SuppressWarnings("deprecation")
    private void setStatusBarLightMode(boolean lightBars, int barColor) {
        Window w = getWindow();
        if (w == null) return;
        if (Build.VERSION.SDK_INT < 35) {
            w.setStatusBarColor(barColor);
            if (Build.VERSION.SDK_INT >= 27) {
                w.setNavigationBarColor(lightBars ? Theme.SURFACE : Theme.PRIMARY);
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController ctrl = w.getInsetsController();
            if (ctrl != null) {
                int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(lightBars ? mask : 0, mask);
            }
        } else {
            View decor = w.getDecorView();
            int flags = decor.getSystemUiVisibility();
            if (lightBars) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) {
                if (lightBars) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    private void setLockChromeVisible(boolean locked) {
        if (locked) {
            hideToast();
            mainColumn.setVisibility(View.INVISIBLE);
            fabAdd.setVisibility(View.GONE);
            setStatusBarLightMode(false, Theme.PRIMARY);
        } else {
            mainColumn.setVisibility(View.VISIBLE);
            setStatusBarLightMode(true, Theme.SURFACE);
        }
    }

    @SuppressWarnings("deprecation")
    private void installInsetsHandler() {
        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                insetTop = sys.top;
                insetBottom = sys.bottom;
            } else {
                insetTop = insets.getSystemWindowInsetTop();
                insetBottom = insets.getSystemWindowInsetBottom();
            }
            applyInsetsPadding();
            return insets;
        });
        rootFrame.requestApplyInsets();
    }

    private void applyInsetsPadding() {
        headerUi.applyTopInset(insetTop);
        bottomNav.setPadding(
                Theme.dp(this, 8), Theme.dp(this, 7),
                Theme.dp(this, 8), insetBottom + Theme.dp(this, 9));
        FrameLayout.LayoutParams fabLp = (FrameLayout.LayoutParams) fabAdd.getLayoutParams();
        fabLp.bottomMargin = insetBottom + Theme.dp(this, 72);
        fabAdd.setLayoutParams(fabLp);

        FrameLayout.LayoutParams tLp = (FrameLayout.LayoutParams) toastBar.getLayoutParams();
        tLp.bottomMargin = insetBottom + Theme.dp(this, 78);
        toastBar.setLayoutParams(tLp);

        pinOverlay.setPadding(
                Theme.dp(this, 20), insetTop + Theme.dp(this, 28),
                Theme.dp(this, 20), insetBottom + Theme.dp(this, 24));
    }

    private void installBackHandler() {
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    new OnBackInvokedCallback() {
                        @Override public void onBackInvoked() { handleBackAction(); }
                    }
            );
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        handleBackAction();
    }

    private void handleBackAction() {
        if (pinOverlay.isShowing()) {
            if (pinOverlay.getMode() != PinLockView.Mode.UNLOCK) {
                pinOverlay.setVisibility(View.GONE);
                isChangingPin = false;
                setLockChromeVisible(false);
                renderAll();
                return;
            }
            moveTaskToBack(true);
            return;
        }
        if (activeTab != TAB_PARTIES) {
            switchTab(TAB_PARTIES);
            return;
        }
        if (!searchQuery.isEmpty() || overdueOnly || !LedgerEngine.FILTER_ALL.equals(letterFilter)) {
            searchQuery = "";
            headerUi.clearSearchTextSilently();
            overdueOnly = false;
            letterFilter = LedgerEngine.FILTER_ALL;
            renderAll();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPressMs < 2000L) {
            finish();
        } else {
            lastBackPressMs = now;
            showToast("Press back again to exit", null);
        }
    }

    // ---- Main Screen Shell ----

    private void buildRootUi() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(Theme.BG);

        mainColumn = new LinearLayout(this);
        mainColumn.setOrientation(LinearLayout.VERTICAL);
        mainColumn.addView(headerUi.topHeader);
        mainColumn.addView(headerUi.controlsWrap);
        mainColumn.addView(headerUi.bannersWrap);

        FrameLayout contentFrame = new FrameLayout(this);
        partiesListView = makeCleanListView();
        partyAdapter = new PartyListAdapter();
        partiesListView.setAdapter(partyAdapter);
        contentFrame.addView(partiesListView, matchParent());

        billsListView = makeCleanListView();
        billAdapter = new BillListAdapter();
        billsListView.setAdapter(billAdapter);
        billsListView.setVisibility(View.GONE);
        contentFrame.addView(billsListView, matchParent());

        emptyStateView = buildEmptyState();
        emptyStateView.setVisibility(View.GONE);
        contentFrame.addView(emptyStateView, matchParent());

        syncScrollHost = new ScrollView(this);
        syncScrollHost.setVisibility(View.GONE);
        contentFrame.addView(syncScrollHost, matchParent());

        mainColumn.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout navDividerWrap = new LinearLayout(this);
        navDividerWrap.setOrientation(LinearLayout.VERTICAL);
        navDividerWrap.setBackgroundColor(Theme.SURFACE);
        navDividerWrap.setElevation(Theme.dp(this, 6));
        navDividerWrap.addView(Theme.makeDivider(this), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Theme.dp(this, 1))));
        navDividerWrap.addView(buildBottomNav(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mainColumn.addView(navDividerWrap);
        rootFrame.addView(mainColumn, matchParent());

        fabAdd = buildFab();
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Theme.dp(this, 52), Gravity.BOTTOM | Gravity.END);
        fabLp.rightMargin = Theme.dp(this, 16);
        fabLp.bottomMargin = Theme.dp(this, 72);
        rootFrame.addView(fabAdd, fabLp);

        toastBar = buildToastBar();
        FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tLp.leftMargin = Theme.dp(this, 16);
        tLp.rightMargin = Theme.dp(this, 16);
        tLp.bottomMargin = Theme.dp(this, 78);
        rootFrame.addView(toastBar, tLp);

        pinOverlay = new PinLockView(this, new PinLockView.Callbacks() {
            @Override public boolean verifyCandidatePin(String pin) {
                return PinSecurity.verifyPin(pin, state.pinHash, state.pinSalt);
            }
            @Override public void onUnlocked() {
                appUnlocked = true;
                setLockChromeVisible(false);
                renderAll();
                syncController.maybeProcessPendingIncomingIntent();
            }
            @Override public void onVerifiedForChange(String currentPin) {
                if (isChangingPin) {
                    pinOverlay.showMode(PinLockView.Mode.SET_NEW);
                } else {
                    pinOverlay.setVisibility(View.GONE);
                    setLockChromeVisible(false);
                    state.pinHash = "";
                    state.pinSalt = "";
                    saveStateAsync();
                    renderAll();
                    showToast("Privacy PIN removed", null);
                }
            }
            @Override public void onNewPinConfirmed(String newPin) {
                isChangingPin = false;
                String salt = PinSecurity.generateSalt();
                state.pinSalt = salt;
                state.pinHash = PinSecurity.hashPin(newPin, salt);
                appUnlocked = true;
                setLockChromeVisible(false);
                saveStateAsync();
                renderAll();
                showToast("4-digit Privacy PIN saved", null);
            }
            @Override public void onCancelSetup() {
                isChangingPin = false;
                pinOverlay.setVisibility(View.GONE);
                setLockChromeVisible(false);
                renderAll();
            }
            @Override public void onForgotPinRequested() {
                Sheets.showConfirmModal(
                        MainActivity.this, state.flagSecure,
                        "Emergency Wipe & Reset PIN?",
                        "Forgot your PIN? This permanently erases all stored parties, bills, "
                                + "recovery bin, and slip photos, and removes the PIN lock.",
                        "Wipe & Unlock",
                        Theme.DANGER,
                        () -> {
                            state.bills.clear();
                            state.bin.clear();
                            state.paperQueue.clear();
                            state.pinHash = "";
                            state.pinSalt = "";
                            state.isDemo = false;
                            state.lastChallanNo = "";
                            state.lastCashSerial = "";
                            state.lastGstSerial = "";
                            ioPool.execute(() -> storage.wipeAllPhotos());
                            saveStateAsync();
                            appUnlocked = true;
                            pinOverlay.setVisibility(View.GONE);
                            setLockChromeVisible(false);
                            renderAll();
                            showToast("PIN removed & all data wiped", null);
                        },
                        () -> {
                            if (!appUnlocked) {
                                setLockChromeVisible(true);
                                pinOverlay.showMode(PinLockView.Mode.UNLOCK);
                            }
                        }
                );
            }
        });
        pinOverlay.setVisibility(View.GONE);
        rootFrame.addView(pinOverlay, matchParent());
    }

    private ListView makeCleanListView() {
        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setDividerHeight(0);
        lv.setClipToPadding(false);
        lv.setPadding(0, Theme.dp(this, 4), 0, Theme.dp(this, 96));
        lv.setSelector(android.R.color.transparent);
        lv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        return lv;
    }

    private LinearLayout buildEmptyState() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        wrap.setPadding(Theme.dp(this, 32), Theme.dp(this, 24),
                Theme.dp(this, 32), Theme.dp(this, 88));

        FrameLayout icBox = new FrameLayout(this);
        icBox.setBackground(Theme.roundRect(this, Theme.SURFACE, Theme.BORDER, 1f, 16f));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.create(this, Icons.Kind.CHECK, Theme.CASH, 24, 2.5f));
        icBox.addView(iv, new FrameLayout.LayoutParams(
                Theme.dp(this, 24), Theme.dp(this, 24), Gravity.CENTER));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(
                Theme.dp(this, 56), Theme.dp(this, 56));
        ibLp.bottomMargin = Theme.dp(this, 12);
        wrap.addView(icBox, ibLp);

        emptyTitle = Theme.makeText(this, "No pending dues", 16f, Theme.TEXT, true);
        emptyTitle.setGravity(Gravity.CENTER);
        wrap.addView(emptyTitle);

        emptySub = Theme.makeText(this, "Tap + Add Challan to log a pending slip.",
                13.5f, Theme.TEXT_MUTED, false);
        emptySub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Theme.dp(this, 5);
        wrap.addView(emptySub, sLp);

        emptyCta = Theme.makeButton(this, "Clear Filters",
                Theme.SURFACE, Theme.TEXT, Theme.BORDER_STRONG, 40, 11);
        emptyCta.setOnClickListener(v -> {
            headerUi.clearSearchTextSilently();
            searchQuery = "";
            typeFilter = LedgerEngine.FILTER_ALL;
            letterFilter = LedgerEngine.FILTER_ALL;
            overdueOnly = false;
            renderAll();
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = Theme.dp(this, 14);
        wrap.addView(emptyCta, cLp);
        return wrap;
    }

    private LinearLayout buildBottomNav() {
        bottomNav = new LinearLayout(this);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setBackgroundColor(Theme.SURFACE);
        bottomNav.setPadding(Theme.dp(this, 8), Theme.dp(this, 7),
                Theme.dp(this, 8), Theme.dp(this, 10));

        String[] names = {"Parties", "All Bills", "Sync & Lock"};
        Icons.Kind[] kinds = {Icons.Kind.USERS, Icons.Kind.DOC, Icons.Kind.SYNC};

        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(Theme.dp(this, 48));
            item.setPadding(Theme.dp(this, 4), Theme.dp(this, 4),
                    Theme.dp(this, 4), Theme.dp(this, 4));
            item.setBackground(Theme.ripple(this, Color.TRANSPARENT, Color.TRANSPARENT,
                    0, 12, Color.parseColor("#120F172A")));
            item.setClickable(true);
            item.setFocusable(true);
            item.setOnClickListener(v -> switchTab(tabIdx));

            FrameLayout icWrap = new FrameLayout(this);
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(Icons.create(this, kinds[i], Theme.TEXT_MUTED, 20, 2.0f));
            icWrap.addView(iv, new FrameLayout.LayoutParams(
                    Theme.dp(this, 20), Theme.dp(this, 20), Gravity.CENTER));
            item.addView(icWrap, new LinearLayout.LayoutParams(
                    Theme.dp(this, 56), Theme.dp(this, 30)));

            TextView tv = Theme.makeText(this, names[i], 11.5f, Theme.TEXT_MUTED, true);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Theme.dp(this, 2);
            item.addView(tv, tlp);

            navIconWraps[i] = icWrap;
            navIcons[i] = iv;
            navLabels[i] = tv;
            bottomNav.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return bottomNav;
    }

    private LinearLayout buildFab() {
        LinearLayout fab = new LinearLayout(this);
        fab.setOrientation(LinearLayout.HORIZONTAL);
        fab.setGravity(Gravity.CENTER);
        fab.setBackground(Theme.ripple(this, Theme.PRIMARY, Color.TRANSPARENT,
                0, 99f, Color.parseColor("#33FFFFFF")));
        fab.setElevation(Theme.dp(this, 8));
        fab.setPadding(Theme.dp(this, 18), 0, Theme.dp(this, 20), 0);
        fab.setClickable(true);
        fab.setFocusable(true);
        fab.setContentDescription("Add Pending Challan");
        fab.setOnClickListener(v -> {
            Theme.hapticTap(this);
            challanForm.show(null, null, null);
        });

        ImageView plus = new ImageView(this);
        plus.setImageDrawable(Icons.create(this, Icons.Kind.PLUS, Color.WHITE, 18, 2.6f));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                Theme.dp(this, 18), Theme.dp(this, 18));
        pLp.rightMargin = Theme.dp(this, 7);
        fab.addView(plus, pLp);
        fab.addView(Theme.makeText(this, "Add Challan", 14f, Color.WHITE, true));
        return fab;
    }

    private LinearLayout buildToastBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Theme.roundRect(this, Theme.PRIMARY, Color.parseColor("#33FFFFFF"), 1f, 14f));
        bar.setElevation(Theme.dp(this, 10));
        bar.setPadding(Theme.dp(this, 14), Theme.dp(this, 10),
                Theme.dp(this, 12), Theme.dp(this, 10));
        bar.setVisibility(View.GONE);

        toastText = Theme.makeText(this, "", 13f, Color.WHITE, true);
        toastText.setMaxLines(2);
        bar.addView(toastText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        toastUndoBtn = Theme.makeSmallButton(this, "Undo", Theme.CASH_BRIGHT, Color.WHITE, Color.TRANSPARENT);
        toastUndoBtn.setMinHeight(Theme.dp(this, 30));
        toastUndoBtn.setVisibility(View.GONE);
        toastUndoBtn.setOnClickListener(v -> {
            Models.UndoSnapshot u = lastUndo;
            lastUndo = null;
            hideToast();
            if (u != null) {
                LedgerEngine.restoreUndo(state, u);
                saveStateAsync();
                renderAll();
                Theme.hapticSuccess(this);
                showToast("Action undone", null);
            }
        });
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.leftMargin = Theme.dp(this, 12);
        bar.addView(toastUndoBtn, ulp);
        return bar;
    }

    void showToast(String msg, Models.UndoSnapshot undo) {
        if (!appUnlocked || pinOverlay.isShowing()) return;
        lastUndo = undo;
        toastText.setText(msg);
        toastUndoBtn.setVisibility(undo != null ? View.VISIBLE : View.GONE);
        toastBar.setVisibility(View.VISIBLE);
        if (fabAdd != null && activeTab != TAB_SYNC) {
            fabAdd.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(120).withEndAction(() -> {
                if (toastBar.getVisibility() == View.VISIBLE) fabAdd.setVisibility(View.GONE);
            }).start();
        }
        uiHandler.removeCallbacks(hideToastRunnable);
        uiHandler.postDelayed(hideToastRunnable, undo != null ? 8000L : 2600L);
    }

    private void hideToast() {
        toastBar.setVisibility(View.GONE);
        lastUndo = null;
        if (fabAdd != null && activeTab != TAB_SYNC && !pinOverlay.isShowing()) {
            fabAdd.setVisibility(View.VISIBLE);
            fabAdd.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start();
        }
    }

    // ---- Navigation & Rendering ----

    private void switchTab(int tab) {
        activeTab = tab;
        updateNavStyles();
        headerUi.updateSortLabel(activeTab, partySortMode, billSortMode);
        renderAll();
    }

    private void updateNavStyles() {
        Icons.Kind[] kinds = {Icons.Kind.USERS, Icons.Kind.DOC, Icons.Kind.SYNC};
        for (int i = 0; i < 3; i++) {
            boolean active = (i == activeTab);
            int color = active ? Theme.PRIMARY : Theme.TEXT_MUTED;
            navIconWraps[i].setBackground(active
                    ? Theme.roundRect(this, Color.parseColor("#E2E8F0"), Color.TRANSPARENT, 0, 99f)
                    : null);
            navIcons[i].setImageDrawable(Icons.create(this, kinds[i], color, 20, active ? 2.4f : 1.9f));
            navLabels[i].setTextColor(color);
        }
    }

    void renderAll() {
        LedgerEngine.purgeExpiredBin(state, System.currentTimeMillis());
        String todayIso = FormatUtils.todayLocalIso();
        List<Models.Bill> allOpen = LedgerEngine.getActiveBills(state);
        Models.Summary sum = LedgerEngine.computeSummary(allOpen, todayIso);
        if (sum.overdueCount == 0) overdueOnly = false;

        headerUi.renderHeader(activeTab, sum, state, allOpen.size(), typeFilter, overdueOnly);
        if (activeTab == TAB_SYNC || toastBar.getVisibility() == View.VISIBLE || pinOverlay.isShowing()) {
            fabAdd.setVisibility(View.GONE);
        } else {
            fabAdd.setAlpha(1f);
            fabAdd.setScaleX(1f);
            fabAdd.setScaleY(1f);
            fabAdd.setVisibility(View.VISIBLE);
        }

        updateNavStyles();
        headerUi.updateSortLabel(activeTab, partySortMode, billSortMode);

        if (activeTab == TAB_SYNC) {
            partiesListView.setVisibility(View.GONE);
            billsListView.setVisibility(View.GONE);
            emptyStateView.setVisibility(View.GONE);
            syncScrollHost.setVisibility(View.VISIBLE);
            renderSyncTab(sum.partyCount, sum.billCount);
        } else {
            syncScrollHost.setVisibility(View.GONE);
            renderActiveListOnly();
        }

        if (openPartyKey != null && refreshPartyDetail != null
                && partyDetailDialog != null && partyDetailDialog.isShowing()) {
            refreshPartyDetail.run();
        }
    }

    private void renderActiveListOnly() {
        if (activeTab == TAB_SYNC) return;
        String todayIso = FormatUtils.todayLocalIso();
        List<Models.Bill> typedBills = LedgerEngine.filterByType(
                LedgerEngine.getActiveBills(state), typeFilter);
        List<Models.PartyGroup> typedParties = LedgerEngine.groupParties(typedBills, todayIso);
        headerUi.renderAzStrip(typedParties, letterFilter);

        if (activeTab == TAB_PARTIES) {
            billsListView.setVisibility(View.GONE);
            displayedParties = LedgerEngine.filterAndSortParties(
                    typedParties, letterFilter, searchQuery, overdueOnly, partySortMode);
            partyAdapter.notifyDataSetChanged();
            if (displayedParties.isEmpty()) {
                partiesListView.setVisibility(View.GONE);
                showEmptyStateForFilters(typedParties.isEmpty());
            } else {
                emptyStateView.setVisibility(View.GONE);
                partiesListView.setVisibility(View.VISIBLE);
            }
        } else {
            partiesListView.setVisibility(View.GONE);
            displayedBills = LedgerEngine.filterAndSortBills(
                    typedBills, letterFilter, searchQuery, overdueOnly, todayIso, billSortMode);
            billAdapter.notifyDataSetChanged();
            if (displayedBills.isEmpty()) {
                billsListView.setVisibility(View.GONE);
                showEmptyStateForFilters(typedBills.isEmpty());
            } else {
                emptyStateView.setVisibility(View.GONE);
                billsListView.setVisibility(View.VISIBLE);
            }
        }
    }

    private void showEmptyStateForFilters(boolean zeroDataInType) {
        emptyStateView.setVisibility(View.VISIBLE);
        boolean hasFilters = !searchQuery.trim().isEmpty()
                || !LedgerEngine.FILTER_ALL.equals(letterFilter)
                || overdueOnly
                || !LedgerEngine.FILTER_ALL.equals(typeFilter);
        if (zeroDataInType && !hasFilters) {
            emptyTitle.setText("All caught up!");
            emptySub.setText("No pending challans right now. Tap + Add Challan to log a slip "
                    + "or import a snapshot in Sync & Lock.");
            emptyCta.setVisibility(View.GONE);
        } else {
            emptyTitle.setText("No matching challans");
            emptySub.setText("Try clearing your search, letter, or bill type filter.");
            emptyCta.setVisibility(View.VISIBLE);
        }
    }

    private void renderSyncTab(int partyCount, int billCount) {
        syncScrollHost.removeAllViews();
        long sizeBytes = storage.computeVaultSizeBytes();
        int photoCount = storage.countStoredPhotos();

        ScrollView content = SyncTabBuilder.build(this, state, partyCount, billCount, sizeBytes, photoCount,
                new SyncTabBuilder.Callbacks() {
                    @Override public void onExportShare() { syncController.exportSnapshot(false); }
                    @Override public void onExportSaveFile() { syncController.exportSnapshot(true); }
                    @Override public void onImportSnapshot() { syncController.launchImportPicker(); }
                    @Override public void onRestoreBinItem(Models.BinEntry entry) {
                        if (entry == null || entry.bill == null) return;
                        Models.Bill restored = LedgerEngine.restoreFromBin(
                                state, entry.bill.id, System.currentTimeMillis());
                        if (restored != null) {
                            saveStateAsync();
                            renderAll();
                            Theme.hapticSuccess(MainActivity.this);
                            showToast("Restored Challan #" + restored.challanNo
                                    + " (" + FormatUtils.formatINR(restored.remaining()) + " due)", null);
                        }
                    }
                    @Override public void onEmptyBinNow() {
                        Sheets.showConfirmModal(
                                MainActivity.this, state.flagSecure,
                                "Empty Recovery Bin?",
                                "Permanently delete all " + state.bin.size()
                                        + " settled bills and their slip photos from the 24h recovery bin? "
                                        + "This cannot be undone.",
                                "Empty Now",
                                Theme.DANGER,
                                () -> {
                                    state.bin.clear();
                                    saveStateAsync();
                                    gcPhotosAsync();
                                    renderAll();
                                    showToast("Recovery bin permanently emptied", null);
                                },
                                null
                        );
                    }
                    @Override public void onSetOrChangePin() {
                        isChangingPin = true;
                        setLockChromeVisible(true);
                        pinOverlay.showMode(state.hasPin()
                                ? PinLockView.Mode.VERIFY_CURRENT : PinLockView.Mode.SET_NEW);
                    }
                    @Override public void onRemovePin() {
                        isChangingPin = false;
                        setLockChromeVisible(true);
                        pinOverlay.showMode(PinLockView.Mode.VERIFY_CURRENT);
                    }
                    @Override public void onLockNow() { onLockButtonClicked(); }
                    @Override public void onToggleAutoLock(boolean enabled) {
                        state.autoLock = enabled;
                        saveStateAsync();
                    }
                    @Override public void onToggleFlagSecure(boolean enabled) {
                        state.flagSecure = enabled;
                        applyFlagSecure();
                        saveStateAsync();
                        showToast(enabled ? "Screenshots & Recents preview blocked"
                                : "Screenshots & Recents preview allowed", null);
                    }
                    @Override public void onWipeAll() {
                        Sheets.showConfirmModal(
                                MainActivity.this, state.flagSecure,
                                "Wipe All Offline Data?",
                                "Permanently deletes all parties, open challans, recovery bin, "
                                        + "paper checklist, and stored slip photos from this phone.",
                                "Wipe Everything",
                                Theme.DANGER,
                                () -> {
                                    state.bills.clear();
                                    state.bin.clear();
                                    state.paperQueue.clear();
                                    state.isDemo = false;
                                    state.lastChallanNo = "";
                                    state.lastCashSerial = "";
                                    state.lastGstSerial = "";
                                    ioPool.execute(() -> storage.wipeAllPhotos());
                                    saveStateAsync();
                                    renderAll();
                                    showToast("All local data wiped", null);
                                },
                                null
                        );
                    }
                });
        View inner = content.getChildAt(0);
        content.removeAllViews();
        syncScrollHost.addView(inner);
    }

    void onLockButtonClicked() {
        if (!state.hasPin()) {
            isChangingPin = true;
            setLockChromeVisible(true);
            pinOverlay.showMode(PinLockView.Mode.SET_NEW);
            return;
        }
        lockNowInternal();
    }

    private void lockNowInternal() {
        Sheets.dismissAllDialogs();
        appUnlocked = false;
        setLockChromeVisible(true);
        pinOverlay.showMode(PinLockView.Mode.UNLOCK);
    }

    // ---- ListView Adapters & Bill Actions ----

    private final class PartyListAdapter extends BaseAdapter {
        @Override public int getCount() { return displayedParties.size(); }
        @Override public Object getItem(int position) { return displayedParties.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            final Models.PartyGroup pg = displayedParties.get(position);
            return BillCardBuilder.buildPartyCard(MainActivity.this, pg,
                    v -> PartyDetailSheet.show(MainActivity.this, MainActivity.this, pg.key));
        }
    }

    private final class BillListAdapter extends BaseAdapter {
        @Override public int getCount() { return displayedBills.size(); }
        @Override public Object getItem(int position) { return displayedBills.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            final Models.Bill b = displayedBills.get(position);
            return BillCardBuilder.buildBillCard(
                    MainActivity.this, b, true, true, FormatUtils.todayLocalIso(),
                    storage, ioPool, uiHandler, billActions);
        }
    }

    private final BillCardBuilder.BillActions billActions = new BillCardBuilder.BillActions() {
        @Override public void onViewPhoto(Models.Bill bill) {
            PhotoLightbox.show(MainActivity.this, MainActivity.this, bill);
        }
        @Override public void onEdit(Models.Bill bill) {
            challanForm.show(null, null, bill.id);
        }
        @Override public void onPartPay(Models.Bill bill) {
            PaymentSheets.showPayment(MainActivity.this, MainActivity.this, null, bill.id);
        }
        @Override public void onSettle(Models.Bill bill) {
            PaymentSheets.showSlideWipe(MainActivity.this, MainActivity.this, bill.id);
        }
    };

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }
}
