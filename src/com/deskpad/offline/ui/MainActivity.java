package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.deskpad.offline.DeskPadFileProvider;
import com.deskpad.offline.R;
import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.core.PinSecurity;
import com.deskpad.offline.core.SnapshotCodec;
import com.deskpad.offline.data.PhotoProcessor;
import com.deskpad.offline.data.StorageManager;
import com.deskpad.offline.model.Models;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * DeskPad (outer discreet name) / ChallanDesk (inner pending challan tracker).
 * 100% pure native Android Java Views UI, ZERO WebView, ZERO INTERNET permission.
 */
public final class MainActivity extends Activity {

    private static final int TAB_PARTIES = 0;
    private static final int TAB_BILLS = 1;
    private static final int TAB_SYNC = 2;

    private static final int REQ_CAMERA = 101;
    private static final int REQ_GALLERY = 102;
    private static final int REQ_IMPORT_JSON = 103;
    private static final int REQ_EXPORT_SAF = 104;

    private StorageManager storage;
    private final ExecutorService ioPool = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private Models.AppState state;
    private boolean appUnlocked = true;
    private boolean ignoreNextAutoLock = false;
    private boolean isChangingPin = false;
    private Uri pendingIncomingJsonUri = null;
    private String pendingExportJson = null;
    private File currentCameraTempFile = null;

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

    // Main layout refs
    private FrameLayout rootFrame;
    private LinearLayout mainColumn;
    private LinearLayout topHeader;
    private LinearLayout brandRowView;
    private FrameLayout brandLogoBox;
    private TextView brandTitleView;
    private LinearLayout brandOfflinePill;
    private TextView billsHeaderMeta;
    private FrameLayout paperBtnWrap;
    private LinearLayout summaryHeroCard;
    private TextView hdrLabel;
    private TextView hdrTotal;
    private TextView hdrMeta;
    private TextView hdrOverduePill;
    private TextView paperBadge;
    private final TextView[] typePillTitles = new TextView[3];
    private final TextView[] typePillVals = new TextView[3];
    private final LinearLayout[] typePills = new LinearLayout[3];

    private LinearLayout controlsWrap;
    private HorizontalScrollView billsFilterScroll;
    private LinearLayout billsFilterRow;
    private EditText searchInput;
    private View searchClearBtn;
    private TextView sortToggleBtn;
    private LinearLayout azChipRow;

    private LinearLayout demoBanner;
    private LinearLayout paperBanner;
    private TextView paperBannerText;

    private FrameLayout contentFrame;
    private ListView partiesListView;
    private ListView billsListView;
    private LinearLayout emptyStateView;
    private TextView emptyTitle;
    private TextView emptySub;
    private TextView emptyCta;
    private ScrollView syncScrollHost;

    private LinearLayout bottomNav;
    private final LinearLayout[] navItems = new LinearLayout[3];
    private final FrameLayout[] navIconWraps = new FrameLayout[3];
    private final ImageView[] navIcons = new ImageView[3];
    private final TextView[] navLabels = new TextView[3];
    private LinearLayout fabAdd;

    // Toast & Undo
    private LinearLayout toastBar;
    private TextView toastText;
    private TextView toastUndoBtn;
    private Models.UndoSnapshot lastUndo = null;
    private final Runnable hideToastRunnable = new Runnable() {
        @Override public void run() { hideToast(); }
    };

    // PIN Overlay
    private PinLockView pinOverlay;

    // Active Party Detail Dialog refresh hook
    private Dialog partyDetailDialog;
    private Runnable refreshPartyDetail;

    // Active Add/Edit Challan photo state (kept while dialog is open)
    private byte[] pendingRawPhotoBytes = null;
    private byte[] pendingCompressedBytes = null;
    private String pendingExistingPhotoFile = null;
    private boolean pendingPhotoRemoved = false;
    private int pendingPhotoRotation = 0;
    private ImageView activePhotoPreviewImg = null;
    private TextView activePhotoSizeLabel = null;
    private LinearLayout activePhotoPreviewWrap = null;
    private CheckBox activeDocModeChk = null;
    private boolean activeDocMode = true;

    // Adapters
    private PartyListAdapter partyAdapter;
    private BillListAdapter billAdapter;
    private List<Models.PartyGroup> displayedParties = new ArrayList<>();
    private List<Models.Bill> displayedBills = new ArrayList<>();

    // Cached insets
    private int insetTop = 0;
    private int insetBottom = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        storage = new StorageManager(this);
        state = storage.loadState();
        applyFlagSecure();

        buildRootUi();
        setContentView(rootFrame);
        installBackHandler();
        installInsetsHandler();

        handleIncomingIntent(getIntent());

        if (state.hasPin()) {
            appUnlocked = false;
            setLockChromeVisible(true);
            pinOverlay.showMode(PinLockView.Mode.UNLOCK);
        } else {
            appUnlocked = true;
            setLockChromeVisible(false);
            maybeProcessPendingIncomingIntent();
        }
        renderAll();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
        if (appUnlocked) maybeProcessPendingIncomingIntent();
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
        // Re-check 24h auto-purge cleanly on resume
        List<String> expired = LedgerEngine.purgeExpiredBin(state, System.currentTimeMillis());
        if (!expired.isEmpty()) {
            saveStateAsync();
            ioPool.execute(() -> storage.gcOrphanedPhotos(state));
        }
        if (appUnlocked) renderAll();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        ioPool.shutdown();
        super.onDestroy();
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

    /** Hides main UI + FAB + toast whenever PIN screen is up so nothing leaks or draws over it! */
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
        topHeader.setPadding(
                Theme.dp(this, 16),
                insetTop + Theme.dp(this, 12),
                Theme.dp(this, 16),
                Theme.dp(this, 12)
        );
        bottomNav.setPadding(
                Theme.dp(this, 8),
                Theme.dp(this, 7),
                Theme.dp(this, 8),
                insetBottom + Theme.dp(this, 9)
        );
        FrameLayout.LayoutParams fabLp = (FrameLayout.LayoutParams) fabAdd.getLayoutParams();
        fabLp.bottomMargin = insetBottom + Theme.dp(this, 72);
        fabAdd.setLayoutParams(fabLp);

        FrameLayout.LayoutParams tLp = (FrameLayout.LayoutParams) toastBar.getLayoutParams();
        tLp.bottomMargin = insetBottom + Theme.dp(this, 78);
        toastBar.setLayoutParams(tLp);

        pinOverlay.setPadding(
                Theme.dp(this, 24),
                insetTop + Theme.dp(this, 28),
                Theme.dp(this, 24),
                insetBottom + Theme.dp(this, 24)
        );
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
                setStatusBarLightMode(true, Theme.SURFACE);
                return;
            }
            // Discreetly exit to home screen without unlocking!
            moveTaskToBack(true);
            return;
        }
        if (toastBar.getVisibility() == View.VISIBLE && lastUndo != null) {
            // Leave toast alone? Navigating back tab is cleaner
        }
        if (activeTab != TAB_PARTIES) {
            switchTab(TAB_PARTIES);
            return;
        }
        if (!searchQuery.isEmpty() || overdueOnly || !LedgerEngine.FILTER_ALL.equals(letterFilter)) {
            searchQuery = "";
            searchInput.setText("");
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

    // ---- Build Main Screen ----

    private void buildRootUi() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(Theme.BG);

        mainColumn = new LinearLayout(this);
        mainColumn.setOrientation(LinearLayout.VERTICAL);

        mainColumn.addView(buildTopHeader());
        mainColumn.addView(buildControlsWrap());
        mainColumn.addView(buildBanners());

        contentFrame = new FrameLayout(this);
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

        // Floating Action Button (+ Add Challan)
        fabAdd = buildFab();
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Theme.dp(this, 52), Gravity.BOTTOM | Gravity.END);
        fabLp.rightMargin = Theme.dp(this, 16);
        fabLp.bottomMargin = Theme.dp(this, 72);
        rootFrame.addView(fabAdd, fabLp);

        // Floating Undo Toast
        toastBar = buildToastBar();
        FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tLp.leftMargin = Theme.dp(this, 16);
        tLp.rightMargin = Theme.dp(this, 16);
        tLp.bottomMargin = Theme.dp(this, 78);
        rootFrame.addView(toastBar, tLp);

        // Full-screen PIN lock overlay (z-order above everything including toast!)
        pinOverlay = new PinLockView(this, new PinLockView.Callbacks() {
            @Override public boolean verifyCandidatePin(String pin) {
                return PinSecurity.verifyPin(pin, state.pinHash, state.pinSalt);
            }
            @Override public void onUnlocked() {
                appUnlocked = true;
                setLockChromeVisible(false);
                renderAll();
                maybeProcessPendingIncomingIntent();
            }
            @Override public void onVerifiedForChange(String currentPin) {
                if (isChangingPin) {
                    pinOverlay.showMode(PinLockView.Mode.SET_NEW);
                } else {
                    // Removing PIN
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
                // Keep app LOCKED (mainColumn INVISIBLE, FAB GONE) if user cancels confirmation dialog!
                Sheets.showConfirmModal(
                        MainActivity.this,
                        state.flagSecure,
                        "Emergency Wipe & Reset PIN?",
                        "Forgot your PIN? This permanently erases all stored parties, bills, recovery bin, and slip photos, and removes the PIN lock.",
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

    private LinearLayout buildTopHeader() {
        topHeader = new LinearLayout(this);
        topHeader.setOrientation(LinearLayout.VERTICAL);
        topHeader.setBackgroundColor(Theme.SURFACE);
        topHeader.setElevation(Theme.dp(this, 2));
        topHeader.setPadding(Theme.dp(this, 16), Theme.dp(this, 14), Theme.dp(this, 16), Theme.dp(this, 12));

        // Brand row
        brandRowView = new LinearLayout(this);
        brandRowView.setOrientation(LinearLayout.HORIZONTAL);
        brandRowView.setGravity(Gravity.CENTER_VERTICAL);

        brandLogoBox = new FrameLayout(this);
        brandLogoBox.setBackground(Theme.roundRect(this, Theme.PRIMARY, Color.TRANSPARENT, 0, 10));
        ImageView logoIv = new ImageView(this);
        logoIv.setImageDrawable(Icons.create(this, Icons.Kind.DOC, Color.WHITE, 18, 2.2f));
        brandLogoBox.addView(logoIv, new FrameLayout.LayoutParams(Theme.dp(this, 18), Theme.dp(this, 18), Gravity.CENTER));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(Theme.dp(this, 36), Theme.dp(this, 36));
        logoLp.rightMargin = Theme.dp(this, 10);
        brandRowView.addView(brandLogoBox, logoLp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        brandTitleView = Theme.makeText(this, "ChallanDesk", 17.5f, Theme.TEXT, true);
        titleCol.addView(brandTitleView);

        brandOfflinePill = new LinearLayout(this);
        brandOfflinePill.setOrientation(LinearLayout.HORIZONTAL);
        brandOfflinePill.setGravity(Gravity.CENTER_VERTICAL);
        brandOfflinePill.setBackground(Theme.roundRect(this, Theme.CASH_BG, Theme.CASH_BORDER, 1f, 99f));
        brandOfflinePill.setPadding(Theme.dp(this, 7), Theme.dp(this, 1.5f), Theme.dp(this, 8), Theme.dp(this, 1.5f));
        View greenDot = new View(this);
        greenDot.setBackground(Theme.circle(Theme.CASH, Color.TRANSPARENT, 0));
        LinearLayout.LayoutParams gdLp = new LinearLayout.LayoutParams(Theme.dp(this, 6), Theme.dp(this, 6));
        gdLp.rightMargin = Theme.dp(this, 5);
        brandOfflinePill.addView(greenDot, gdLp);
        brandOfflinePill.addView(Theme.makeText(this, "100% Offline • On-Device", 10.5f, Theme.CASH, true));
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = Theme.dp(this, 2);
        titleCol.addView(brandOfflinePill, prLp);

        billsHeaderMeta = Theme.makeText(this, "", 12f, Theme.TEXT_MUTED, true);
        Theme.applyTabular(billsHeaderMeta);
        billsHeaderMeta.setSingleLine(true);
        billsHeaderMeta.setVisibility(View.GONE);
        LinearLayout.LayoutParams bhmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bhmLp.topMargin = Theme.dp(this, 1);
        titleCol.addView(billsHeaderMeta, bhmLp);

        brandRowView.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Paper Tear-Off Checklist icon button + amber badge
        paperBtnWrap = new FrameLayout(this);
        FrameLayout paperBtn = Sheets.makeIconButton(this, Icons.Kind.CHECKLIST, Theme.TEXT, 18f);
        paperBtn.setContentDescription("Paper Tear-Off Checklist");
        paperBtn.setOnClickListener(v -> openPaperQueueModal());
        paperBtnWrap.addView(paperBtn, new FrameLayout.LayoutParams(
                Theme.dp(this, 38), Theme.dp(this, 38), Gravity.CENTER));
        paperBadge = Theme.makeText(this, "0", 10f, Color.WHITE, true);
        Theme.applyTabular(paperBadge);
        paperBadge.setGravity(Gravity.CENTER);
        paperBadge.setBackground(Theme.roundRect(this, Theme.WARN, Color.WHITE, 1.2f, 99f));
        paperBadge.setMinWidth(Theme.dp(this, 18));
        paperBadge.setPadding(Theme.dp(this, 4), 0, Theme.dp(this, 4), 0);
        paperBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Theme.dp(this, 18), Gravity.TOP | Gravity.END);
        paperBtnWrap.addView(paperBadge, pbLp);
        LinearLayout.LayoutParams pWrapLp = new LinearLayout.LayoutParams(Theme.dp(this, 44), Theme.dp(this, 44));
        pWrapLp.rightMargin = Theme.dp(this, 4);
        brandRowView.addView(paperBtnWrap, pWrapLp);

        // Lock button
        FrameLayout lockBtn = Sheets.makeIconButton(this, Icons.Kind.LOCK, Theme.TEXT, 17f);
        lockBtn.setContentDescription("Lock App");
        lockBtn.setOnClickListener(v -> onLockButtonClicked());
        brandRowView.addView(lockBtn, new LinearLayout.LayoutParams(Theme.dp(this, 38), Theme.dp(this, 38)));

        topHeader.addView(brandRowView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Dark Summary Hero Card — shown ONLY on the Home (Parties) tab!
        summaryHeroCard = new LinearLayout(this);
        summaryHeroCard.setOrientation(LinearLayout.VERTICAL);
        summaryHeroCard.setBackground(Theme.heroGradient(this, 16));
        summaryHeroCard.setPadding(Theme.dp(this, 15), Theme.dp(this, 13), Theme.dp(this, 15), Theme.dp(this, 13));
        LinearLayout card = summaryHeroCard;

        LinearLayout sumTop = new LinearLayout(this);
        sumTop.setOrientation(LinearLayout.HORIZONTAL);
        sumTop.setGravity(Gravity.TOP);

        LinearLayout sumLeft = new LinearLayout(this);
        sumLeft.setOrientation(LinearLayout.VERTICAL);
        hdrLabel = Theme.makeText(this, "Total Pending Receivable", 12f, Theme.TEXT_LIGHT, false);
        sumLeft.addView(hdrLabel);

        hdrTotal = Theme.makeText(this, "₹0", 26f, Color.WHITE, true);
        Theme.applyTabular(hdrTotal);
        hdrTotal.setSingleLine(true);
        if (Build.VERSION.SDK_INT >= 26) {
            hdrTotal.setAutoSizeTextTypeUniformWithConfiguration(18, 26, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        sumLeft.addView(hdrTotal);
        sumTop.addView(sumLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout sumRight = new LinearLayout(this);
        sumRight.setOrientation(LinearLayout.VERTICAL);
        sumRight.setGravity(Gravity.END);

        hdrMeta = Theme.makeText(this, "0 parties • 0 bills", 11.5f, Color.parseColor("#E2E8F0"), true);
        Theme.applyTabular(hdrMeta);
        hdrMeta.setBackground(Theme.roundRect(this, Color.parseColor("#1FFFFFFF"), Color.TRANSPARENT, 0, 99f));
        hdrMeta.setPadding(Theme.dp(this, 9), Theme.dp(this, 4), Theme.dp(this, 9), Theme.dp(this, 4));
        hdrMeta.setSingleLine(true);
        sumRight.addView(hdrMeta);

        hdrOverduePill = Theme.makeText(this, "", 11f, Color.parseColor("#FECACA"), true);
        Theme.applyTabular(hdrOverduePill);
        hdrOverduePill.setBackground(Theme.roundRect(this, Color.parseColor("#44DC2626"), Color.parseColor("#99F87171"), 1f, 99f));
        hdrOverduePill.setPadding(Theme.dp(this, 9), Theme.dp(this, 3), Theme.dp(this, 9), Theme.dp(this, 3));
        hdrOverduePill.setSingleLine(true);
        hdrOverduePill.setClickable(true);
        hdrOverduePill.setVisibility(View.GONE);
        hdrOverduePill.setOnClickListener(v -> {
            Theme.hapticTap(this);
            overdueOnly = !overdueOnly;
            renderAll();
        });
        LinearLayout.LayoutParams ovLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ovLp.topMargin = Theme.dp(this, 5);
        sumRight.addView(hdrOverduePill, ovLp);

        sumTop.addView(sumRight);
        card.addView(sumTop);

        // 3 tappable breakdown pills
        LinearLayout pillsRow = new LinearLayout(this);
        pillsRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {"All Pending", "Cash", "GST"};
        final String[] keys = {LedgerEngine.FILTER_ALL, LedgerEngine.FILTER_CASH, LedgerEngine.FILTER_GST};
        int[] dotColors = {Color.TRANSPARENT, Theme.CASH_BRIGHT, Theme.GST_BRIGHT};

        for (int i = 0; i < 3; i++) {
            final String fKey = keys[i];
            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.VERTICAL);
            pill.setPadding(Theme.dp(this, 9), Theme.dp(this, 7), Theme.dp(this, 8), Theme.dp(this, 7));
            pill.setClickable(true);
            pill.setFocusable(true);
            pill.setOnClickListener(v -> {
                Theme.hapticTap(this);
                typeFilter = fKey;
                renderAll();
            });

            LinearLayout lblRow = new LinearLayout(this);
            lblRow.setOrientation(LinearLayout.HORIZONTAL);
            lblRow.setGravity(Gravity.CENTER_VERTICAL);
            if (dotColors[i] != Color.TRANSPARENT) {
                View dot = new View(this);
                dot.setBackground(Theme.circle(dotColors[i], Color.TRANSPARENT, 0));
                LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(Theme.dp(this, 7), Theme.dp(this, 7));
                dLp.rightMargin = Theme.dp(this, 5);
                lblRow.addView(dot, dLp);
            }
            TextView lbl = Theme.makeText(this, labels[i], 11f, Color.WHITE, true);
            lbl.setSingleLine(true);
            lblRow.addView(lbl);
            pill.addView(lblRow);

            TextView val = Theme.makeText(this, "₹0", 12.8f, Color.WHITE, true);
            Theme.applyTabular(val);
            val.setSingleLine(true);
            val.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vLp.topMargin = Theme.dp(this, 2);
            pill.addView(val, vLp);

            typePills[i] = pill;
            typePillTitles[i] = lbl;
            typePillVals[i] = val;

            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) plp.rightMargin = Theme.dp(this, 7);
            pillsRow.addView(pill, plp);
        }
        LinearLayout.LayoutParams prwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prwLp.topMargin = Theme.dp(this, 12);
        card.addView(pillsRow, prwLp);

        LinearLayout.LayoutParams heroCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroCardLp.topMargin = Theme.dp(this, 10);
        topHeader.addView(summaryHeroCard, heroCardLp);
        return topHeader;
    }

    private LinearLayout buildControlsWrap() {
        controlsWrap = new LinearLayout(this);
        controlsWrap.setOrientation(LinearLayout.VERTICAL);
        controlsWrap.setPadding(Theme.dp(this, 16), Theme.dp(this, 10), Theme.dp(this, 16), Theme.dp(this, 4));

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout searchBox = new FrameLayout(this);
        searchBox.setBackground(Theme.roundRect(this, Theme.SURFACE, Theme.BORDER, 1f, 12f));

        ImageView sIcon = new ImageView(this);
        sIcon.setImageDrawable(Icons.create(this, Icons.Kind.SEARCH, Theme.TEXT_LIGHT, 16, 2.2f));
        FrameLayout.LayoutParams siLp = new FrameLayout.LayoutParams(
                Theme.dp(this, 16), Theme.dp(this, 16), Gravity.START | Gravity.CENTER_VERTICAL);
        siLp.leftMargin = Theme.dp(this, 12);
        searchBox.addView(sIcon, siLp);

        searchInput = new EditText(this);
        searchInput.setHint("Search party, city, or challan #...");
        searchInput.setHintTextColor(Theme.TEXT_LIGHT);
        searchInput.setTextColor(Theme.TEXT);
        searchInput.setTextSize(14f);
        searchInput.setSingleLine(true);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setBackground(null);
        searchInput.setPadding(Theme.dp(this, 36), Theme.dp(this, 10), Theme.dp(this, 38), Theme.dp(this, 10));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s.toString();
                searchClearBtn.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                renderActiveListOnly();
            }
        });
        searchBox.addView(searchInput, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 44)));

        FrameLayout clearWrap = new FrameLayout(this);
        clearWrap.setBackground(Theme.circle(Theme.BG, Color.TRANSPARENT, 0));
        clearWrap.setClickable(true);
        clearWrap.setContentDescription("Clear search");
        ImageView xIcon = new ImageView(this);
        xIcon.setImageDrawable(Icons.create(this, Icons.Kind.CLOSE, Theme.TEXT_MUTED, 12, 2.4f));
        clearWrap.addView(xIcon, new FrameLayout.LayoutParams(Theme.dp(this, 12), Theme.dp(this, 12), Gravity.CENTER));
        clearWrap.setOnClickListener(v -> {
            searchInput.setText("");
            searchQuery = "";
            renderActiveListOnly();
        });
        clearWrap.setVisibility(View.GONE);
        searchClearBtn = clearWrap;
        FrameLayout.LayoutParams cwLp = new FrameLayout.LayoutParams(
                Theme.dp(this, 26), Theme.dp(this, 26), Gravity.END | Gravity.CENTER_VERTICAL);
        cwLp.rightMargin = Theme.dp(this, 8);
        searchBox.addView(clearWrap, cwLp);

        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, Theme.dp(this, 44), 1f);
        sbLp.rightMargin = Theme.dp(this, 8);
        searchRow.addView(searchBox, sbLp);

        sortToggleBtn = Theme.makeText(this, "A–Z", 12f, Theme.TEXT, true);
        sortToggleBtn.setGravity(Gravity.CENTER);
        sortToggleBtn.setMinimumWidth(Theme.dp(this, 68));
        sortToggleBtn.setPadding(Theme.dp(this, 11), 0, Theme.dp(this, 11), 0);
        sortToggleBtn.setBackground(Theme.ripple(this, Theme.SURFACE, Theme.BORDER, 1f, 12f, Color.parseColor("#180F172A")));
        sortToggleBtn.setClickable(true);
        sortToggleBtn.setOnClickListener(v -> {
            Theme.hapticTap(this);
            if (activeTab == TAB_PARTIES) {
                partySortMode = (partySortMode == LedgerEngine.SORT_AZ) ? LedgerEngine.SORT_HIGHEST : LedgerEngine.SORT_AZ;
            } else {
                billSortMode = (billSortMode + 1) % 4;
            }
            updateSortLabel();
            renderActiveListOnly();
        });
        searchRow.addView(sortToggleBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Theme.dp(this, 44)));
        controlsWrap.addView(searchRow);

        // Compact 1-tap filter chips (All / Cash / GST / Overdue) shown on All Bills tab
        billsFilterScroll = new HorizontalScrollView(this);
        billsFilterScroll.setHorizontalScrollBarEnabled(false);
        billsFilterRow = new LinearLayout(this);
        billsFilterRow.setOrientation(LinearLayout.HORIZONTAL);
        billsFilterRow.setPadding(0, Theme.dp(this, 9), 0, 0);
        billsFilterScroll.addView(billsFilterRow);
        billsFilterScroll.setVisibility(View.GONE);
        controlsWrap.addView(billsFilterScroll);

        // Horizontal A-Z quick-jump strip
        HorizontalScrollView azScroll = new HorizontalScrollView(this);
        azScroll.setHorizontalScrollBarEnabled(false);
        azChipRow = new LinearLayout(this);
        azChipRow.setOrientation(LinearLayout.HORIZONTAL);
        azChipRow.setPadding(0, Theme.dp(this, 8), 0, Theme.dp(this, 4));
        azScroll.addView(azChipRow);
        controlsWrap.addView(azScroll);

        return controlsWrap;
    }

    private LinearLayout buildBanners() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Theme.dp(this, 16), Theme.dp(this, 4), Theme.dp(this, 16), Theme.dp(this, 2));

        // Demo banner
        demoBanner = makeBanner(Theme.INFO_BG, Theme.INFO_BORDER, Theme.INFO_TEXT,
                "Loaded sample parties so you can test.", "Start Fresh",
                v -> Sheets.showConfirmModal(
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
                ));
        demoBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.bottomMargin = Theme.dp(this, 6);
        wrap.addView(demoBanner, dLp);

        // Paper Tear-Off banner
        paperBanner = makeBanner(Theme.WARN_BG, Theme.WARN_BORDER, Theme.WARN_TEXT,
                "Settled slips waiting to be torn/ticked.", "Check",
                v -> openPaperQueueModal());
        paperBannerText = (TextView) paperBanner.getChildAt(0);
        paperBanner.setVisibility(View.GONE);
        wrap.addView(paperBanner);

        return wrap;
    }

    private LinearLayout makeBanner(int bg, int border, int textColor, String text, String btnLbl, View.OnClickListener onBtn) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setBackground(Theme.roundRect(this, bg, border, 1f, 12f));
        b.setPadding(Theme.dp(this, 12), Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8));

        TextView tv = Theme.makeText(this, text, 12.2f, textColor, false);
        b.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btn = Theme.makeSmallButton(this, btnLbl, Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT);
        btn.setMinHeight(Theme.dp(this, 30));
        btn.setTextSize(11.5f);
        btn.setOnClickListener(onBtn);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Theme.dp(this, 8);
        b.addView(btn, blp);
        return b;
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
        wrap.setPadding(Theme.dp(this, 32), Theme.dp(this, 24), Theme.dp(this, 32), Theme.dp(this, 88));

        FrameLayout icBox = new FrameLayout(this);
        icBox.setBackground(Theme.roundRect(this, Theme.SURFACE, Theme.BORDER, 1f, 16f));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.create(this, Icons.Kind.CHECK, Theme.CASH, 24, 2.5f));
        icBox.addView(iv, new FrameLayout.LayoutParams(Theme.dp(this, 24), Theme.dp(this, 24), Gravity.CENTER));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(Theme.dp(this, 56), Theme.dp(this, 56));
        ibLp.bottomMargin = Theme.dp(this, 12);
        wrap.addView(icBox, ibLp);

        emptyTitle = Theme.makeText(this, "No pending dues", 16f, Theme.TEXT, true);
        emptyTitle.setGravity(Gravity.CENTER);
        wrap.addView(emptyTitle);

        emptySub = Theme.makeText(this, "Tap + Add Challan to log a pending slip.", 13.5f, Theme.TEXT_MUTED, false);
        emptySub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Theme.dp(this, 5);
        wrap.addView(emptySub, sLp);

        emptyCta = Theme.makeButton(this, "Clear Filters", Theme.SURFACE, Theme.TEXT, Theme.BORDER_STRONG, 40, 11);
        emptyCta.setOnClickListener(v -> {
            searchInput.setText("");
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
        bottomNav.setPadding(Theme.dp(this, 8), Theme.dp(this, 7), Theme.dp(this, 8), Theme.dp(this, 10));

        String[] names = {"Parties", "All Bills", "Sync & Lock"};
        Icons.Kind[] kinds = {Icons.Kind.USERS, Icons.Kind.DOC, Icons.Kind.SYNC};

        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(Theme.dp(this, 48));
            item.setPadding(Theme.dp(this, 4), Theme.dp(this, 4), Theme.dp(this, 4), Theme.dp(this, 4));
            item.setBackground(Theme.ripple(this, Color.TRANSPARENT, Color.TRANSPARENT, 0, 12, Color.parseColor("#120F172A")));
            item.setClickable(true);
            item.setFocusable(true);
            item.setOnClickListener(v -> switchTab(tabIdx));

            FrameLayout icWrap = new FrameLayout(this);
            icWrap.setMinimumWidth(Theme.dp(this, 56));
            icWrap.setMinimumHeight(Theme.dp(this, 30));
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(Icons.create(this, kinds[i], Theme.TEXT_MUTED, 20, 2.0f));
            icWrap.addView(iv, new FrameLayout.LayoutParams(Theme.dp(this, 20), Theme.dp(this, 20), Gravity.CENTER));
            item.addView(icWrap, new LinearLayout.LayoutParams(Theme.dp(this, 56), Theme.dp(this, 30)));

            TextView tv = Theme.makeText(this, names[i], 11.5f, Theme.TEXT_MUTED, true);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Theme.dp(this, 2);
            item.addView(tv, tlp);

            navItems[i] = item;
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
        fab.setBackground(Theme.ripple(this, Theme.PRIMARY, Color.TRANSPARENT, 0, 99f, Color.parseColor("#33FFFFFF")));
        fab.setElevation(Theme.dp(this, 8));
        fab.setPadding(Theme.dp(this, 18), 0, Theme.dp(this, 20), 0);
        fab.setClickable(true);
        fab.setFocusable(true);
        fab.setContentDescription("Add Pending Challan");
        fab.setOnClickListener(v -> {
            Theme.hapticTap(this);
            openChallanModal(null, null, null);
        });

        ImageView plus = new ImageView(this);
        plus.setImageDrawable(Icons.create(this, Icons.Kind.PLUS, Color.WHITE, 18, 2.6f));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(Theme.dp(this, 18), Theme.dp(this, 18));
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
        bar.setPadding(Theme.dp(this, 14), Theme.dp(this, 10), Theme.dp(this, 12), Theme.dp(this, 10));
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

    private void showToast(String msg, Models.UndoSnapshot undo) {
        if (!appUnlocked || pinOverlay.isShowing()) return; // Never leak info over lock screen!
        lastUndo = undo;
        toastText.setText(msg);
        toastUndoBtn.setVisibility(undo != null ? View.VISIBLE : View.GONE);
        toastBar.setVisibility(View.VISIBLE);
        // Hide FAB while toast is shown so Undo button is 100% unobstructed!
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
        if (fabAdd != null && activeTab != TAB_SYNC) {
            fabAdd.setVisibility(View.VISIBLE);
            fabAdd.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start();
        }
    }

    // ---- Navigation & Rendering ----

    private void switchTab(int tab) {
        activeTab = tab;
        updateNavStyles();
        updateSortLabel();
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

    private void updateSortLabel() {
        if (activeTab == TAB_PARTIES) {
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

    private void renderAll() {
        LedgerEngine.purgeExpiredBin(state, System.currentTimeMillis());
        String todayIso = FormatUtils.todayLocalIso();
        List<Models.Bill> allOpen = LedgerEngine.getActiveBills(state);
        Models.Summary sum = LedgerEngine.computeSummary(allOpen, todayIso);

        // Header summary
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
                    this,
                    overdueOnly ? Theme.DANGER : Color.parseColor("#44DC2626"),
                    Color.parseColor("#FCA5A5"),
                    1f,
                    99f
            ));
            hdrOverduePill.setTextColor(overdueOnly ? Color.WHITE : Color.parseColor("#FECACA"));
        } else {
            overdueOnly = false;
            hdrOverduePill.setVisibility(View.GONE);
        }

        typePillVals[0].setText(FormatUtils.formatINR(sum.totalAll));
        typePillVals[1].setText(FormatUtils.formatINR(sum.totalCash));
        typePillVals[2].setText(FormatUtils.formatINR(sum.totalGst));

        String[] keys = {LedgerEngine.FILTER_ALL, LedgerEngine.FILTER_CASH, LedgerEngine.FILTER_GST};
        for (int i = 0; i < 3; i++) {
            boolean active = keys[i].equals(typeFilter);
            typePills[i].setBackground(Theme.roundRect(
                    this,
                    active ? Color.WHITE : Color.parseColor("#14FFFFFF"),
                    active ? Color.WHITE : Color.parseColor("#26FFFFFF"),
                    1f,
                    11f
            ));
            typePillTitles[i].setTextColor(active ? Theme.TEXT_MUTED : Color.parseColor("#CBD5E1"));
            typePillVals[i].setTextColor(active ? Theme.TEXT : Color.WHITE);
        }

        // Per-tab header: dark Total Pending Receivable hero card ONLY on Parties (Home)!
        if (activeTab == TAB_PARTIES) {
            brandLogoBox.setVisibility(View.VISIBLE);
            brandTitleView.setText("ChallanDesk");
            brandOfflinePill.setVisibility(View.VISIBLE);
            billsHeaderMeta.setVisibility(View.GONE);
            paperBtnWrap.setVisibility(View.VISIBLE);
            summaryHeroCard.setVisibility(View.VISIBLE);
            billsFilterScroll.setVisibility(View.GONE);
        } else if (activeTab == TAB_BILLS) {
            brandLogoBox.setVisibility(View.GONE);
            brandTitleView.setText("All Open Bills");
            brandOfflinePill.setVisibility(View.GONE);
            billsHeaderMeta.setText(sum.billCount + (sum.billCount == 1 ? " open bill" : " open bills")
                    + " • " + FormatUtils.formatINR(sum.totalAll));
            billsHeaderMeta.setVisibility(View.VISIBLE);
            paperBtnWrap.setVisibility(View.VISIBLE);
            summaryHeroCard.setVisibility(View.GONE);
            billsFilterScroll.setVisibility(View.VISIBLE);
            renderBillsFilterChips(sum);
        } else {
            brandLogoBox.setVisibility(View.GONE);
            brandTitleView.setText("Sync & Lock");
            brandOfflinePill.setVisibility(View.VISIBLE);
            billsHeaderMeta.setVisibility(View.GONE);
            paperBtnWrap.setVisibility(state.paperQueue.isEmpty() ? View.GONE : View.VISIBLE);
            summaryHeroCard.setVisibility(View.GONE);
            billsFilterScroll.setVisibility(View.GONE);
        }

        // Paper queue badge & banner
        int pqCount = state.paperQueue.size();
        if (pqCount > 0) {
            paperBadge.setText(String.valueOf(pqCount));
            paperBadge.setVisibility(View.VISIBLE);
        } else {
            paperBadge.setVisibility(View.GONE);
        }
        if (pqCount > 0 && activeTab != TAB_SYNC) {
            paperBannerText.setText(pqCount + " settled " + (pqCount == 1 ? "slip" : "slips")
                    + " waiting to be torn/ticked in your book.");
            paperBanner.setVisibility(View.VISIBLE);
        } else {
            paperBanner.setVisibility(View.GONE);
        }

        demoBanner.setVisibility(state.isDemo && !allOpen.isEmpty() && activeTab != TAB_SYNC ? View.VISIBLE : View.GONE);
        controlsWrap.setVisibility(activeTab == TAB_SYNC ? View.GONE : View.VISIBLE);
        if (activeTab == TAB_SYNC || toastBar.getVisibility() == View.VISIBLE || pinOverlay.isShowing()) {
            fabAdd.setVisibility(View.GONE);
        } else {
            fabAdd.setAlpha(1f);
            fabAdd.setScaleX(1f);
            fabAdd.setScaleY(1f);
            fabAdd.setVisibility(View.VISIBLE);
        }

        updateNavStyles();
        updateSortLabel();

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

        if (openPartyKey != null && refreshPartyDetail != null && partyDetailDialog != null && partyDetailDialog.isShowing()) {
            refreshPartyDetail.run();
        }
    }

    /** Performance-focused: only rebuilds the visible tab list (never serializes photos on search!). */
    private void renderActiveListOnly() {
        if (activeTab == TAB_SYNC) return;
        String todayIso = FormatUtils.todayLocalIso();
        List<Models.Bill> typedBills = LedgerEngine.filterByType(LedgerEngine.getActiveBills(state), typeFilter);
        List<Models.PartyGroup> typedParties = LedgerEngine.groupParties(typedBills, todayIso);

        renderAzStrip(typedParties);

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
            emptySub.setText("No pending challans right now. Tap + Add Challan to log a slip or import a snapshot in Sync & Lock.");
            emptyCta.setVisibility(View.GONE);
        } else {
            emptyTitle.setText("No matching challans");
            emptySub.setText("Try clearing your search, letter, or bill type filter.");
            emptyCta.setVisibility(View.VISIBLE);
        }
    }

    private void renderAzStrip(List<Models.PartyGroup> parties) {
        Map<String, Integer> counts = LedgerEngine.computeLetterCounts(parties);
        if (!LedgerEngine.FILTER_ALL.equals(letterFilter) && !counts.containsKey(letterFilter)) {
            letterFilter = LedgerEngine.FILTER_ALL;
        }
        azChipRow.removeAllViews();
        azChipRow.addView(makeAzChip("All", parties.size(), LedgerEngine.FILTER_ALL));
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            azChipRow.addView(makeAzChip(e.getKey(), e.getValue(), e.getKey()));
        }
    }

    private View makeAzChip(String label, int count, final String key) {
        boolean active = key.equals(letterFilter);
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER);
        chip.setBackground(Theme.ripple(
                this,
                active ? Theme.PRIMARY : Theme.SURFACE,
                active ? Theme.PRIMARY : Theme.BORDER,
                1f,
                99f,
                Color.parseColor("#180F172A")
        ));
        chip.setPadding(Theme.dp(this, 11), Theme.dp(this, 6), Theme.dp(this, 11), Theme.dp(this, 6));
        chip.setMinimumHeight(Theme.dp(this, 32));
        chip.setClickable(true);
        chip.setOnClickListener(v -> {
            Theme.hapticTap(this);
            letterFilter = key;
            renderActiveListOnly();
        });

        TextView l = Theme.makeText(this, label, 12f, active ? Color.WHITE : Theme.TEXT, true);
        chip.addView(l);

        TextView c = Theme.makeText(this, " " + count, 10.5f,
                active ? Color.parseColor("#CBD5E1") : Theme.TEXT_LIGHT, true);
        Theme.applyTabular(c);
        chip.addView(c);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Theme.dp(this, 6);
        chip.setLayoutParams(lp);
        return chip;
    }

    private void renderSyncTab(int partyCount, int billCount) {
        syncScrollHost.removeAllViews();
        long sizeBytes = storage.computeVaultSizeBytes();
        int photoCount = storage.countStoredPhotos();

        ScrollView content = SyncTabBuilder.build(this, state, partyCount, billCount, sizeBytes, photoCount,
                new SyncTabBuilder.Callbacks() {
                    @Override public void onExportShare() { exportSnapshot(false); }
                    @Override public void onExportSaveFile() { exportSnapshot(true); }
                    @Override public void onImportSnapshot() { launchImportPicker(); }
                    @Override public void onRestoreBinItem(Models.BinEntry entry) {
                        if (entry == null || entry.bill == null) return;
                        Models.Bill restored = LedgerEngine.restoreFromBin(state, entry.bill.id, System.currentTimeMillis());
                        if (restored != null) {
                            saveStateAsync();
                            renderAll();
                            Theme.hapticSuccess(MainActivity.this);
                            showToast("Restored Challan #" + restored.challanNo + " (" + FormatUtils.formatINR(restored.remaining()) + " due)", null);
                        }
                    }
                    @Override public void onEmptyBinNow() {
                        Sheets.showConfirmModal(
                                MainActivity.this, state.flagSecure,
                                "Empty Recovery Bin?",
                                "Permanently delete all " + state.bin.size() + " settled bills and their slip photos from the 24h recovery bin? This cannot be undone.",
                                "Empty Now",
                                Theme.DANGER,
                                () -> {
                                    state.bin.clear();
                                    saveStateAsync();
                                    ioPool.execute(() -> storage.gcOrphanedPhotos(state));
                                    renderAll();
                                    showToast("Recovery bin permanently emptied", null);
                                },
                                null
                        );
                    }
                    @Override public void onSetOrChangePin() {
                        isChangingPin = true;
                        setLockChromeVisible(true);
                        if (state.hasPin()) {
                            pinOverlay.showMode(PinLockView.Mode.VERIFY_CURRENT);
                        } else {
                            pinOverlay.showMode(PinLockView.Mode.SET_NEW);
                        }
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
                        showToast(enabled ? "Screenshots & Recents preview blocked" : "Screenshots & Recents preview allowed", null);
                    }
                    @Override public void onWipeAll() {
                        Sheets.showConfirmModal(
                                MainActivity.this, state.flagSecure,
                                "Wipe All Offline Data?",
                                "Permanently deletes all parties, open challans, recovery bin, paper checklist, and stored slip photos from this phone.",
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
        // Extract inner child so we don't nest ScrollViews
        View inner = content.getChildAt(0);
        content.removeAllViews();
        syncScrollHost.addView(inner);
    }

    private void renderBillsFilterChips(Models.Summary sum) {
        billsFilterRow.removeAllViews();
        billsFilterRow.addView(makeTypeFilterChip("All " + sum.billCount, LedgerEngine.FILTER_ALL, Theme.PRIMARY));
        billsFilterRow.addView(makeTypeFilterChip("Cash " + FormatUtils.formatINR(sum.totalCash), LedgerEngine.FILTER_CASH, Theme.CASH));
        billsFilterRow.addView(makeTypeFilterChip("GST " + FormatUtils.formatINR(sum.totalGst), LedgerEngine.FILTER_GST, Theme.GST));
        if (sum.overdueCount > 0) {
            TextView ov = Theme.makeText(this, (overdueOnly ? "✕ " : "") + "Overdue " + sum.overdueCount, 12f,
                    overdueOnly ? Color.WHITE : Theme.DANGER, true);
            Theme.applyTabular(ov);
            ov.setGravity(Gravity.CENTER);
            ov.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 12), Theme.dp(this, 6));
            ov.setMinimumHeight(Theme.dp(this, 34));
            ov.setBackground(Theme.ripple(this,
                    overdueOnly ? Theme.DANGER : Theme.DANGER_BG,
                    overdueOnly ? Theme.DANGER : Theme.DANGER_BORDER,
                    1f, 99f, Color.parseColor("#18DC2626")));
            ov.setClickable(true);
            ov.setOnClickListener(v -> {
                Theme.hapticTap(this);
                overdueOnly = !overdueOnly;
                renderAll();
            });
            billsFilterRow.addView(ov);
        }
    }

    private View makeTypeFilterChip(String label, final String key, int activeBg) {
        boolean active = key.equals(typeFilter);
        TextView chip = Theme.makeText(this, label, 12f, active ? Color.WHITE : Theme.TEXT, true);
        Theme.applyTabular(chip);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 12), Theme.dp(this, 6));
        chip.setMinimumHeight(Theme.dp(this, 34));
        chip.setBackground(Theme.ripple(this,
                active ? activeBg : Theme.SURFACE,
                active ? activeBg : Theme.BORDER,
                1f, 99f, Color.parseColor("#180F172A")));
        chip.setClickable(true);
        chip.setOnClickListener(v -> {
            Theme.hapticTap(this);
            typeFilter = key;
            renderAll();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Theme.dp(this, 7);
        chip.setLayoutParams(lp);
        return chip;
    }

    private void onLockButtonClicked() {
        if (!state.hasPin()) {
            isChangingPin = true;
            setLockChromeVisible(true);
            pinOverlay.showMode(PinLockView.Mode.SET_NEW);
            return;
        }
        lockNowInternal();
    }

    private void lockNowInternal() {
        // Dismiss ALL open dialogs so Party Detail / Add Challan / Lightbox can NEVER sit over the lock screen!
        Sheets.dismissAllDialogs();
        appUnlocked = false;
        setLockChromeVisible(true);
        pinOverlay.showMode(PinLockView.Mode.UNLOCK);
    }

    // ---- ListView Adapters ----

    private final class PartyListAdapter extends BaseAdapter {
        @Override public int getCount() { return displayedParties.size(); }
        @Override public Object getItem(int position) { return displayedParties.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            final Models.PartyGroup pg = displayedParties.get(position);
            return BillCardBuilder.buildPartyCard(MainActivity.this, pg, v -> openPartyDetail(pg.key));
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
        @Override public void onViewPhoto(Models.Bill bill) { openLightbox(bill); }
        @Override public void onEdit(Models.Bill bill) { openChallanModal(null, null, bill.id); }
        @Override public void onPartPay(Models.Bill bill) { openPaymentModal(null, bill.id); }
        @Override public void onSettle(Models.Bill bill) { openSlideWipeModal(bill.id); }
    };

    // ---- MODAL 1: Party Detail Sheet ----

    private void openPartyDetail(final String partyKey) {
        openPartyKey = partyKey;
        final LinearLayout root = Sheets.makeSheetContainer(this);
        final Dialog d = Sheets.createBottomSheet(this, root, state.flagSecure);
        partyDetailDialog = d;

        final Runnable buildBody = new Runnable() {
            @Override
            public void run() {
                List<Models.Bill> bills = LedgerEngine.getPartyBillsFifo(state, openPartyKey, null);
                if (bills.isEmpty()) {
                    if (d.isShowing()) d.dismiss();
                    openPartyKey = null;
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
                FrameLayout editPartyBtn = Sheets.makeIconButton(MainActivity.this, Icons.Kind.EDIT, Theme.TEXT, 16f);
                editPartyBtn.setContentDescription("Rename Party or City");
                editPartyBtn.setOnClickListener(v -> openRenamePartyModal(openPartyKey, pName, pCity));

                root.addView(Sheets.makeHeader(
                        MainActivity.this,
                        pName,
                        pCity.isEmpty() ? "No city" : pCity,
                        v -> d.dismiss(),
                        editPartyBtn
                ));

                int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.78f);
                Sheets.MaxHeightScrollView scroll = new Sheets.MaxHeightScrollView(MainActivity.this, maxH);
                LinearLayout body = new LinearLayout(MainActivity.this);
                body.setOrientation(LinearLayout.VERTICAL);
                body.setPadding(Theme.dp(MainActivity.this, 16), Theme.dp(MainActivity.this, 14),
                        Theme.dp(MainActivity.this, 16), Theme.dp(MainActivity.this, 24));

                // Summary card
                LinearLayout hero = new LinearLayout(MainActivity.this);
                hero.setOrientation(LinearLayout.VERTICAL);
                hero.setBackground(Theme.heroGradient(MainActivity.this, 15));
                hero.setPadding(Theme.dp(MainActivity.this, 15), Theme.dp(MainActivity.this, 13),
                        Theme.dp(MainActivity.this, 15), Theme.dp(MainActivity.this, 13));

                LinearLayout hTop = new LinearLayout(MainActivity.this);
                hTop.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout hL = new LinearLayout(MainActivity.this);
                hL.setOrientation(LinearLayout.VERTICAL);
                hL.addView(Theme.makeText(MainActivity.this, "Party Pending Balance", 12f, Theme.TEXT_LIGHT, false));
                TextView totTv = Theme.makeText(MainActivity.this, FormatUtils.formatINR(total), 25f, Color.WHITE, true);
                Theme.applyTabular(totTv);
                hL.addView(totTv);
                hTop.addView(hL, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView cnt = Theme.makeText(MainActivity.this,
                        bills.size() + (bills.size() == 1 ? " challan" : " challans"),
                        12f, Color.parseColor("#E2E8F0"), true);
                Theme.applyTabular(cnt);
                cnt.setBackground(Theme.roundRect(MainActivity.this, Color.parseColor("#1FFFFFFF"), Color.TRANSPARENT, 0, 99f));
                cnt.setPadding(Theme.dp(MainActivity.this, 10), Theme.dp(MainActivity.this, 4),
                        Theme.dp(MainActivity.this, 10), Theme.dp(MainActivity.this, 4));
                hTop.addView(cnt);
                hero.addView(hTop);

                LinearLayout split = new LinearLayout(MainActivity.this);
                split.setOrientation(LinearLayout.HORIZONTAL);
                TextView cTxt = Theme.makeText(MainActivity.this, "● Cash: " + FormatUtils.formatINR(cash), 12.5f, Color.parseColor("#A7F3D0"), true);
                Theme.applyTabular(cTxt);
                TextView gTxt = Theme.makeText(MainActivity.this, "● GST: " + FormatUtils.formatINR(gst), 12.5f, Color.parseColor("#C7D2FE"), true);
                Theme.applyTabular(gTxt);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = Theme.dp(MainActivity.this, 16);
                split.addView(cTxt, clp);
                split.addView(gTxt);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = Theme.dp(MainActivity.this, 10);
                hero.addView(split, slp);

                LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                heroLp.bottomMargin = Theme.dp(MainActivity.this, 12);
                body.addView(hero, heroLp);

                // Action buttons
                LinearLayout actRow = new LinearLayout(MainActivity.this);
                actRow.setOrientation(LinearLayout.HORIZONTAL);
                TextView recvBtn = Theme.makeButton(MainActivity.this, "₹ Receive Payment", Theme.CASH, Color.WHITE, Color.TRANSPARENT, 44, 12);
                recvBtn.setOnClickListener(v -> openPaymentModal(openPartyKey, null));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                rlp.rightMargin = Theme.dp(MainActivity.this, 10);
                actRow.addView(recvBtn, rlp);

                TextView addBtn = Theme.makeButton(MainActivity.this, "+ Add Challan", Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 44, 12);
                addBtn.setOnClickListener(v -> openChallanModal(pName, pCity, null));
                actRow.addView(addBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                arLp.bottomMargin = Theme.dp(MainActivity.this, 12);
                body.addView(actRow, arLp);

                TextView fifoLbl = Theme.makeText(MainActivity.this, "Open Challans (oldest first)", 12f, Theme.TEXT_MUTED, true);
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                flp.bottomMargin = Theme.dp(MainActivity.this, 4);
                body.addView(fifoLbl, flp);

                String todayIso = FormatUtils.todayLocalIso();
                for (Models.Bill b : bills) {
                    body.addView(BillCardBuilder.buildBillCard(
                            MainActivity.this, b, false, false, todayIso,
                            storage, ioPool, uiHandler, billActions));
                }

                scroll.addView(body);
                root.addView(scroll, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        };

        refreshPartyDetail = buildBody;
        buildBody.run();
        d.setOnDismissListener(dialog -> {
            openPartyKey = null;
            refreshPartyDetail = null;
            partyDetailDialog = null;
        });
        d.show();
    }

    private void openRenamePartyModal(final String oldKey, String currentParty, String currentCity) {
        LinearLayout root = Sheets.makeCenterContainer(this);
        final Dialog d = Sheets.createCenterModal(this, root, state.flagSecure);

        root.addView(Sheets.makeHeader(this, "Rename Party / City", "Updates all open challans (merges duplicates)", v -> d.dismiss(), null));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(this, 18), Theme.dp(this, 14), Theme.dp(this, 18), Theme.dp(this, 18));

        body.addView(Sheets.makeFieldLabel(this, "Party Name *"));
        EditText inParty = Sheets.makeInput(this, "Party name", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        inParty.setText(currentParty);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.bottomMargin = Theme.dp(this, 12);
        body.addView(inParty, lp1);

        body.addView(Sheets.makeFieldLabel(this, "City / Town"));
        EditText inCity = Sheets.makeInput(this, "City / Town", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        inCity.setText(currentCity);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.bottomMargin = Theme.dp(this, 16);
        body.addView(inCity, lp2);

        TextView saveBtn = Theme.makeButton(this, "Update All Open Bills", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 46, 12);
        saveBtn.setOnClickListener(v -> {
            String np = inParty.getText().toString().trim();
            String nc = inCity.getText().toString().trim();
            if (np.isEmpty()) {
                showToast("Party name cannot be empty", null);
                return;
            }
            int updated = LedgerEngine.renameParty(state, oldKey, np, nc, System.currentTimeMillis());
            openPartyKey = FormatUtils.partyKeyOf(np, nc);
            saveStateAsync();
            d.dismiss();
            renderAll();
            showToast("Updated " + updated + (updated == 1 ? " bill" : " bills"), null);
        });
        body.addView(saveBtn);
        root.addView(body);
        d.show();
    }

    // ---- MODAL 2: Add / Edit Challan (Fast 8-Second Entry + Live Compression) ----

    private void openChallanModal(String prefillParty, String prefillCity, final String editBillId) {
        final Models.Bill editing = editBillId != null ? LedgerEngine.findBill(state, editBillId) : null;
        if (editBillId != null && editing == null) return;

        // Reset pending photo staging
        pendingRawPhotoBytes = null;
        pendingCompressedBytes = null;
        pendingExistingPhotoFile = editing != null ? editing.photoFile : null;
        pendingPhotoRemoved = false;
        pendingPhotoRotation = editing != null ? editing.photoRotation : 0;
        activeDocMode = state.defaultDocMode;

        final String[] selectedType = {editing != null ? editing.type : Models.TYPE_CASH};
        final String[] selectedDate = {editing != null ? editing.date : FormatUtils.todayLocalIso()};
        final boolean[] autoChallanTouched = {editing != null};

        LinearLayout root = Sheets.makeSheetContainer(this);
        final Dialog d = Sheets.createBottomSheet(this, root, state.flagSecure);
        d.setCanceledOnTouchOutside(false);

        root.addView(Sheets.makeHeader(
                this,
                editing != null ? "Edit Challan #" + editing.challanNo : "Add Pending Challan",
                editing != null ? "Update details or replace slip photo" : "Fast counter entry • stays offline",
                v -> d.dismiss(),
                null
        ));

        int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.80f);
        Sheets.MaxHeightScrollView scroll = new Sheets.MaxHeightScrollView(this, maxH);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(this, 18), Theme.dp(this, 14), Theme.dp(this, 18), Theme.dp(this, 24));

        // Party Name + live inline autocomplete dropdown
        body.addView(Sheets.makeFieldLabel(this, "Party Name *"));
        final EditText inParty = Sheets.makeInput(this, "e.g., Akif Traders",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        inParty.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        if (editing != null) inParty.setText(editing.party);
        else if (prefillParty != null) inParty.setText(prefillParty);
        body.addView(inParty);

        final LinearLayout acDropdown = new LinearLayout(this);
        acDropdown.setOrientation(LinearLayout.VERTICAL);
        acDropdown.setBackground(Theme.roundRect(this, Theme.SURFACE, Theme.BORDER_STRONG, 1f, 12f));
        acDropdown.setElevation(Theme.dp(this, 4));
        acDropdown.setVisibility(View.GONE);
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.topMargin = Theme.dp(this, 4);
        acLp.bottomMargin = Theme.dp(this, 12);
        body.addView(acDropdown, acLp);

        // City / Town + Challan #
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout cityCol = new LinearLayout(this);
        cityCol.setOrientation(LinearLayout.VERTICAL);
        cityCol.addView(Sheets.makeFieldLabel(this, "City / Town *"));
        final EditText inCity = Sheets.makeInput(this, "e.g., Panvel",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        inCity.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        if (editing != null) inCity.setText(editing.city);
        else if (prefillCity != null) inCity.setText(prefillCity);
        cityCol.addView(inCity);
        LinearLayout.LayoutParams cityLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cityLp.rightMargin = Theme.dp(this, 10);
        row1.addView(cityCol, cityLp);

        LinearLayout noCol = new LinearLayout(this);
        noCol.setOrientation(LinearLayout.VERTICAL);
        noCol.addView(Sheets.makeFieldLabel(this, "Challan # *"));
        final EditText inNo = Sheets.makeInput(this, "e.g., 515", InputType.TYPE_CLASS_TEXT);
        Theme.applyTabular(inNo);
        inNo.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        if (editing != null) inNo.setText(editing.challanNo);
        else inNo.setText(FormatUtils.suggestNextChallanNo(
                state.bills, selectedType[0], state.lastChallanNo, state.lastCashSerial, state.lastGstSerial));
        noCol.addView(inNo);
        row1.addView(noCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(row1);

        final TextView dupWarn = Theme.makeText(this, "", 11.5f, Theme.WARN, true);
        dupWarn.setVisibility(View.GONE);
        LinearLayout.LayoutParams dwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dwLp.topMargin = Theme.dp(this, 4);
        dwLp.bottomMargin = Theme.dp(this, 10);
        body.addView(dupWarn, dwLp);

        // Amount + Date Picker
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout amtCol = new LinearLayout(this);
        amtCol.setOrientation(LinearLayout.VERTICAL);
        amtCol.addView(Sheets.makeFieldLabel(this, "Amount (₹) *"));
        final EditText inAmt = Sheets.makeInput(this, "e.g., 11300",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        Theme.applyTabular(inAmt);
        inAmt.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        if (editing != null) inAmt.setText(FormatUtils.formatAmountInput(editing.amount));
        amtCol.addView(inAmt);
        LinearLayout.LayoutParams amtLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        amtLp.rightMargin = Theme.dp(this, 10);
        row2.addView(amtCol, amtLp);

        LinearLayout dateCol = new LinearLayout(this);
        dateCol.setOrientation(LinearLayout.VERTICAL);
        dateCol.addView(Sheets.makeFieldLabel(this, "Date"));
        final TextView inDateBtn = Theme.makeText(
                this,
                selectedDate[0].equals(FormatUtils.todayLocalIso())
                        ? "Today • " + FormatUtils.formatDateShort(selectedDate[0])
                        : FormatUtils.formatDateShort(selectedDate[0]),
                14f, Theme.TEXT, false
        );
        Theme.applyTabular(inDateBtn);
        inDateBtn.setSingleLine(true);
        inDateBtn.setEllipsize(TextUtils.TruncateAt.END);
        inDateBtn.setGravity(Gravity.CENTER_VERTICAL);
        inDateBtn.setMinimumHeight(Theme.dp(this, 46));
        inDateBtn.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 12), Theme.dp(this, 10));
        inDateBtn.setBackground(Theme.ripple(this, Theme.SURFACE, Theme.BORDER_STRONG, 1.1f, 11f, Color.parseColor("#180F172A")));
        inDateBtn.setClickable(true);
        inDateBtn.setOnClickListener(v -> showDatePicker(selectedDate[0], newIso -> {
            selectedDate[0] = newIso;
            inDateBtn.setText(newIso.equals(FormatUtils.todayLocalIso())
                    ? "Today • " + FormatUtils.formatDateShort(newIso)
                    : FormatUtils.formatDateShort(newIso));
        }));
        dateCol.addView(inDateBtn);
        row2.addView(dateCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.bottomMargin = (editing != null && editing.paid > 0.004) ? Theme.dp(this, 4) : Theme.dp(this, 12);
        body.addView(row2, r2Lp);

        if (editing != null && editing.paid > 0.004) {
            TextView paidHint = Theme.makeText(
                    this,
                    "Already paid: " + FormatUtils.formatINR(editing.paid) + "  •  Amount must stay above this (use Settle to clear).",
                    11.5f, Theme.WARN, true
            );
            Theme.applyTabular(paidHint);
            LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            phLp.bottomMargin = Theme.dp(this, 12);
            body.addView(paidHint, phLp);
        }

        // Bill Type Segmented Toggle
        body.addView(Sheets.makeFieldLabel(this, "Bill Type"));
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(Theme.roundRect(this, Theme.BG, Theme.BORDER, 1f, 12f));
        seg.setPadding(Theme.dp(this, 4), Theme.dp(this, 4), Theme.dp(this, 4), Theme.dp(this, 4));
        final TextView segCash = Theme.makeButton(this, "Cash (No GST)", Theme.CASH, Color.WHITE, Color.TRANSPARENT, 38, 9);
        final TextView segGst = Theme.makeButton(this, "GST Bill", Color.TRANSPARENT, Theme.TEXT_MUTED, Color.TRANSPARENT, 38, 9);
        final Runnable refreshSeg = () -> {
            boolean isGst = Models.TYPE_GST.equals(selectedType[0]);
            segCash.setBackground(Theme.roundRect(this, isGst ? Color.TRANSPARENT : Theme.CASH, Color.TRANSPARENT, 0, 9));
            segCash.setTextColor(isGst ? Theme.TEXT_MUTED : Color.WHITE);
            segGst.setBackground(Theme.roundRect(this, isGst ? Theme.GST : Color.TRANSPARENT, Color.TRANSPARENT, 0, 9));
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
        sgLp.leftMargin = Theme.dp(this, 6);
        seg.addView(segGst, sgLp);
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.bottomMargin = Theme.dp(this, 12);
        body.addView(seg, segLp);

        // Short Note
        body.addView(Sheets.makeFieldLabel(this, "Short Note (Optional)"));
        final EditText inNote = Sheets.makeInput(this, "e.g., Poly twine 10 bags",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (editing != null) inNote.setText(editing.note);
        LinearLayout.LayoutParams ntLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ntLp.bottomMargin = Theme.dp(this, 12);
        body.addView(inNote, ntLp);

        // Photo Box (Camera + Gallery + live Doc Mode + Rotate + Remove)
        body.addView(Sheets.makeFieldLabel(this, "Photo of Handwritten Challan (Auto-Compressed)"));
        LinearLayout photoBox = new LinearLayout(this);
        photoBox.setOrientation(LinearLayout.VERTICAL);
        photoBox.setBackground(Theme.roundRect(this, Theme.SURFACE_2, Theme.BORDER_STRONG, 1.2f, 14f));
        photoBox.setPadding(Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 12));

        LinearLayout pBtnRow = new LinearLayout(this);
        pBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView camBtn = Theme.makeButton(this, "Camera", Theme.SURFACE, Theme.TEXT, Theme.BORDER_STRONG, 40, 10);
        camBtn.setOnClickListener(v -> launchCameraCapture());
        LinearLayout.LayoutParams camLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        camLp.rightMargin = Theme.dp(this, 8);
        pBtnRow.addView(camBtn, camLp);

        TextView galBtn = Theme.makeButton(this, "Gallery", Theme.SURFACE, Theme.TEXT, Theme.BORDER_STRONG, 40, 10);
        galBtn.setOnClickListener(v -> launchGalleryPicker());
        pBtnRow.addView(galBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        photoBox.addView(pBtnRow);

        CheckBox chkDoc = new CheckBox(this);
        chkDoc.setText("High-Contrast Doc Mode (sharper ink, ~80 KB)");
        chkDoc.setTextSize(12.2f);
        chkDoc.setTextColor(Theme.TEXT_MUTED);
        chkDoc.setChecked(activeDocMode);
        activeDocModeChk = chkDoc;
        chkDoc.setOnCheckedChangeListener((btn, checked) -> {
            activeDocMode = checked;
            state.defaultDocMode = checked;
            saveStateAsync();
            reprocessPendingPhotoIfAny();
        });
        LinearLayout.LayoutParams cdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cdLp.topMargin = Theme.dp(this, 6);
        photoBox.addView(chkDoc, cdLp);

        LinearLayout pWrap = new LinearLayout(this);
        pWrap.setOrientation(LinearLayout.VERTICAL);
        pWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        pWrap.setVisibility(View.GONE);
        activePhotoPreviewWrap = pWrap;

        ImageView pImg = new ImageView(this);
        pImg.setAdjustViewBounds(true);
        pImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pImg.setMaxHeight(Theme.dp(this, 190));
        pImg.setBackground(Theme.roundRect(this, Color.WHITE, Theme.BORDER, 1f, 10f));
        activePhotoPreviewImg = pImg;
        LinearLayout.LayoutParams piLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        piLp.topMargin = Theme.dp(this, 8);
        pWrap.addView(pImg, piLp);

        LinearLayout pMetaRow = new LinearLayout(this);
        pMetaRow.setOrientation(LinearLayout.HORIZONTAL);
        pMetaRow.setGravity(Gravity.CENTER);
        TextView pSize = Theme.makeText(this, "0 KB", 12f, Theme.TEXT_MUTED, false);
        Theme.applyTabular(pSize);
        activePhotoSizeLabel = pSize;
        pMetaRow.addView(pSize);

        TextView rotBtn = Theme.makeSmallButton(this, "Rotate 90°", Theme.SURFACE, Theme.TEXT, Theme.BORDER);
        rotBtn.setMinHeight(Theme.dp(this, 30));
        rotBtn.setOnClickListener(v -> {
            pendingPhotoRotation = (pendingPhotoRotation + 90) % 360;
            reprocessPendingPhotoIfAny();
        });
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rtLp.leftMargin = Theme.dp(this, 10);
        pMetaRow.addView(rotBtn, rtLp);

        TextView remBtn = Theme.makeSmallButton(this, "Remove", Theme.DANGER_BG, Theme.DANGER, Theme.DANGER_BORDER);
        remBtn.setMinHeight(Theme.dp(this, 30));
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
        rmLp.leftMargin = Theme.dp(this, 8);
        pMetaRow.addView(remBtn, rmLp);

        LinearLayout.LayoutParams pmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pmLp.topMargin = Theme.dp(this, 8);
        pWrap.addView(pMetaRow, pmLp);
        photoBox.addView(pWrap);

        // Load existing photo preview when editing
        if (pendingExistingPhotoFile != null) {
            File f = storage.getPhotoFile(pendingExistingPhotoFile);
            if (f != null && f.exists()) {
                final int rot = pendingPhotoRotation;
                final long fLen = f.length();
                ioPool.execute(() -> {
                    Bitmap bmp = PhotoProcessor.loadFullBitmap(f, rot);
                    uiHandler.post(() -> {
                        if (bmp != null && activePhotoPreviewImg == pImg) {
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
        pbLp.bottomMargin = Theme.dp(this, 16);
        body.addView(photoBox, pbLp);

        // Autocomplete wiring
        inParty.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                String q = s.toString().trim().toLowerCase(Locale.ROOT);
                acDropdown.removeAllViews();
                if (q.isEmpty()) {
                    acDropdown.setVisibility(View.GONE);
                    return;
                }
                List<Models.PartyGroup> parties = LedgerEngine.groupParties(
                        LedgerEngine.getActiveBills(state), FormatUtils.todayLocalIso());
                int shown = 0;
                for (Models.PartyGroup p : parties) {
                    if (!p.party.toLowerCase(Locale.ROOT).contains(q)) continue;
                    if (p.party.equalsIgnoreCase(s.toString().trim()) && p.city.equalsIgnoreCase(inCity.getText().toString().trim())) continue;
                    if (shown > 0) acDropdown.addView(Theme.makeDivider(MainActivity.this),
                            new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(Theme.dp(MainActivity.this, 13), Theme.dp(MainActivity.this, 11),
                            Theme.dp(MainActivity.this, 13), Theme.dp(MainActivity.this, 11));
                    row.setClickable(true);
                    row.setBackground(Theme.ripple(MainActivity.this, Color.TRANSPARENT, Color.TRANSPARENT, 0, 0, Color.parseColor("#120F172A")));
                    row.addView(Theme.makeText(MainActivity.this, p.party, 14f, Theme.TEXT, true),
                            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.addView(Theme.makeText(MainActivity.this, p.city, 12.5f, Theme.TEXT_MUTED, false));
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
        });

        inNo.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (inNo.hasFocus()) autoChallanTouched[0] = true;
            }
            @Override public void afterTextChanged(Editable s) { checkDup.run(); }
        });
        checkDup.run();

        // Save buttons
        LinearLayout saveRow = new LinearLayout(this);
        saveRow.setOrientation(LinearLayout.HORIZONTAL);

        final Runnable[] saveAction = new Runnable[2];
        saveAction[0] = () -> performSaveChallan(editing, inParty, inCity, inNo, inAmt, selectedDate[0], selectedType[0], inNote, false, d);
        saveAction[1] = () -> performSaveChallan(editing, inParty, inCity, inNo, inAmt, selectedDate[0], selectedType[0], inNote, true, d);

        if (editing == null) {
            TextView saveNewBtn = Theme.makeButton(this, "Save & New", Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 46, 12);
            saveNewBtn.setOnClickListener(v -> saveAction[1].run());
            LinearLayout.LayoutParams snLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            snLp.rightMargin = Theme.dp(this, 10);
            saveRow.addView(saveNewBtn, snLp);
        }

        inNote.setImeOptions(EditorInfo.IME_ACTION_DONE);
        inParty.setOnEditorActionListener((v, actionId, ev) -> { inCity.requestFocus(); return true; });
        inCity.setOnEditorActionListener((v, actionId, ev) -> { inNo.requestFocus(); return true; });
        inNo.setOnEditorActionListener((v, actionId, ev) -> { inAmt.requestFocus(); return true; });
        inAmt.setOnEditorActionListener((v, actionId, ev) -> { inNote.requestFocus(); return true; });

        TextView saveBtn = Theme.makeButton(this, editing != null ? "Save Changes" : "Save Challan",
                Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 46, 12);
        saveBtn.setOnClickListener(v -> saveAction[0].run());
        saveRow.addView(saveBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(saveRow);

        if (editing != null) {
            TextView voidBtn = Theme.makeText(this, "Remove Wrong / Duplicate Entry", 12.8f, Theme.DANGER, true);
            voidBtn.setGravity(Gravity.CENTER);
            voidBtn.setPadding(Theme.dp(this, 10), Theme.dp(this, 14), Theme.dp(this, 10), Theme.dp(this, 4));
            voidBtn.setClickable(true);
            voidBtn.setOnClickListener(v -> Sheets.showConfirmModal(
                    MainActivity.this, state.flagSecure,
                    "Remove Challan #" + editing.challanNo + "?",
                    "Removes this mistaken entry to the 24-hour Recovery Bin without marking it paid or adding it to your Paper Tear-Off Checklist.",
                    "Remove Entry",
                    Theme.DANGER,
                    () -> {
                        Models.UndoSnapshot undo = LedgerEngine.voidBill(state, editing.id, System.currentTimeMillis());
                        if (undo != null) {
                            saveStateAsync();
                            d.dismiss();
                            renderAll();
                            showToast(undo.message, undo);
                        }
                    },
                    null
            ));
            body.addView(voidBtn);
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        d.setOnDismissListener(dialog -> {
            activePhotoPreviewImg = null;
            activePhotoSizeLabel = null;
            activePhotoPreviewWrap = null;
            activeDocModeChk = null;
            pendingRawPhotoBytes = null;
            pendingCompressedBytes = null;
        });
        d.show();
    }

    private void performSaveChallan(
            Models.Bill editing,
            EditText inParty, EditText inCity, EditText inNo, EditText inAmt,
            String dateIso, String type, EditText inNote,
            boolean keepOpenForNext, Dialog dialog
    ) {
        String party = inParty.getText().toString().trim();
        String city = inCity.getText().toString().trim();
        String challanNo = inNo.getText().toString().trim();
        String amtStr = inAmt.getText().toString().trim();
        String note = inNote.getText().toString().trim();

        if (party.isEmpty() || challanNo.isEmpty()) {
            Theme.hapticError(this);
            showToast("Please fill Party Name and Challan #", null);
            return;
        }
        double amount;
        try {
            amount = Double.parseDouble(amtStr);
        } catch (Exception e) {
            amount = 0;
        }
        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount <= 0.0) {
            Theme.hapticError(this);
            showToast("Enter a valid positive amount (₹)", null);
            return;
        }
        if (editing != null && amount <= editing.paid + 0.004) {
            Theme.hapticError(this);
            showToast("Amount must exceed already paid " + FormatUtils.formatINR(editing.paid) + " (use Settle to clear)", null);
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

        // Photo commit
        if (pendingCompressedBytes != null && pendingCompressedBytes.length > 0) {
            String oldFile = target.photoFile;
            String savedFile = storage.savePhotoBytes(pendingCompressedBytes, target.id);
            if (savedFile != null) {
                target.photoFile = savedFile;
                target.photoRotation = 0; // already baked in!
                if (oldFile != null) storage.deletePhoto(oldFile);
            }
        } else if (pendingPhotoRemoved) {
            String oldFile = target.photoFile;
            target.photoFile = null;
            target.photoRotation = 0;
            if (oldFile != null) storage.deletePhoto(oldFile);
        } else if (editing != null) {
            target.photoRotation = PhotoProcessor.normalizeRot(pendingPhotoRotation);
        }

        if (editing == null) {
            state.bills.add(0, target);
        }
        LedgerEngine.rememberSerial(state, target);
        saveStateAsync();
        Theme.hapticSuccess(this);
        renderAll();
        dialog.dismiss();
        showToast((editing != null ? "Updated Challan #" : "Saved Challan #")
                + challanNo + " (" + FormatUtils.formatINR(amount) + ")", null);

        if (keepOpenForNext) {
            uiHandler.postDelayed(() -> openChallanModal(null, null, null), 100);
        }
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
                this,
                (view, year, month, dayOfMonth) -> cb.onPicked(FormatUtils.formatIso(year, month + 1, dayOfMonth)),
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
        );
        dp.show();
    }

    private interface DatePicked { void onPicked(String iso); }

    // ---- MODAL 3: Receive Payment / Part Pay (FIFO Preview + Disabled-until-Valid Slider) ----

    private void openPaymentModal(final String partyKey, final String singleBillId) {
        List<Models.Bill> scopeBillsAll = singleBillId != null
                ? singletonIfFound(LedgerEngine.findBill(state, singleBillId))
                : LedgerEngine.getPartyBillsFifo(state, partyKey, null);
        if (scopeBillsAll.isEmpty()) return;

        boolean hasCash = false, hasGst = false;
        double cashPend = 0, gstPend = 0;
        for (Models.Bill b : scopeBillsAll) {
            if (b.isGst()) { hasGst = true; gstPend += b.remaining(); }
            else { hasCash = true; cashPend += b.remaining(); }
        }
        final String[] scopeType = {
                singleBillId != null ? scopeBillsAll.get(0).type : (hasCash ? Models.TYPE_CASH : Models.TYPE_GST)
        };
        final double cashPendingTotal = cashPend;
        final double gstPendingTotal = gstPend;

        LinearLayout root = Sheets.makeSheetContainer(this);
        final Dialog d = Sheets.createBottomSheet(this, root, state.flagSecure);
        d.setCanceledOnTouchOutside(false);

        String title = singleBillId != null
                ? "Part Pay Challan #" + scopeBillsAll.get(0).challanNo
                : "Receive Payment — " + scopeBillsAll.get(0).party;
        String sub = singleBillId != null
                ? scopeBillsAll.get(0).party + (scopeBillsAll.get(0).city.isEmpty() ? "" : " • " + scopeBillsAll.get(0).city)
                : "Auto-allocates oldest open challans first (FIFO)";
        root.addView(Sheets.makeHeader(this, title, sub, v -> d.dismiss(), null));

        int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.78f);
        Sheets.MaxHeightScrollView scroll = new Sheets.MaxHeightScrollView(this, maxH);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(this, 18), Theme.dp(this, 14), Theme.dp(this, 18), Theme.dp(this, 24));

        final TextView segCash = Theme.makeButton(this, "Cash " + FormatUtils.formatINR(cashPendingTotal), Theme.CASH, Color.WHITE, Color.TRANSPARENT, 38, 9);
        final TextView segGst = Theme.makeButton(this, "GST " + FormatUtils.formatINR(gstPendingTotal), Color.TRANSPARENT, Theme.TEXT_MUTED, Color.TRANSPARENT, 38, 9);
        Theme.applyTabular(segCash);
        Theme.applyTabular(segGst);

        if (singleBillId == null) {
            body.addView(Sheets.makeFieldLabel(this, "Apply Payment Against"));
            LinearLayout seg = new LinearLayout(this);
            seg.setOrientation(LinearLayout.HORIZONTAL);
            seg.setBackground(Theme.roundRect(this, Theme.BG, Theme.BORDER, 1f, 12f));
            seg.setPadding(Theme.dp(this, 4), Theme.dp(this, 4), Theme.dp(this, 4), Theme.dp(this, 4));
            seg.addView(segCash, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams sgLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            sgLp.leftMargin = Theme.dp(this, 6);
            seg.addView(segGst, sgLp);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.bottomMargin = Theme.dp(this, 14);
            body.addView(seg, slp);
        }

        body.addView(Sheets.makeFieldLabel(this, "Amount Received (₹)"));
        final EditText inAmt = Sheets.makeInput(this, "Enter amount received",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        Theme.applyTabular(inAmt);
        body.addView(inAmt);

        LinearLayout maxRow = new LinearLayout(this);
        maxRow.setOrientation(LinearLayout.HORIZONTAL);
        maxRow.setGravity(Gravity.CENTER_VERTICAL);
        maxRow.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 6));
        final TextView maxLbl = Theme.makeText(this, "Pending: ₹0", 12f, Theme.TEXT_MUTED, false);
        Theme.applyTabular(maxLbl);
        maxRow.addView(maxLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(maxRow);

        // Quick 25% / 50% / Full amount preset chips
        LinearLayout presetsRow = new LinearLayout(this);
        presetsRow.setOrientation(LinearLayout.HORIZONTAL);
        final String[] pLabels = {"25%", "50%", "Full Amount"};
        final double[] pFracs = {0.25, 0.50, 1.0};
        for (int i = 0; i < 3; i++) {
            final double frac = pFracs[i];
            TextView pChip = Theme.makeSmallButton(this, pLabels[i],
                    i == 2 ? Theme.CASH_BG : Theme.SURFACE_2,
                    i == 2 ? Theme.CASH : Theme.TEXT,
                    i == 2 ? Theme.CASH_BORDER : Theme.BORDER_STRONG);
            pChip.setMinHeight(Theme.dp(this, 36));
            pChip.setOnClickListener(v -> {
                Theme.hapticTap(this);
                List<Models.Bill> targets = singleBillId != null
                        ? singletonIfFound(LedgerEngine.findBill(state, singleBillId))
                        : LedgerEngine.getPartyBillsFifo(state, partyKey, scopeType[0]);
                double pending = 0;
                for (Models.Bill b : targets) pending += b.remaining();
                double chosen = frac >= 1.0 ? pending : Math.round(pending * frac);
                if (chosen > 0) {
                    inAmt.setText(FormatUtils.formatAmountInput(chosen));
                    inAmt.setSelection(inAmt.getText().length());
                }
            });
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, i == 2 ? 1.3f : 1f);
            if (i < 2) pLp.rightMargin = Theme.dp(this, 7);
            presetsRow.addView(pChip, pLp);
        }
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = Theme.dp(this, 10);
        body.addView(presetsRow, prLp);

        final LinearLayout previewBox = new LinearLayout(this);
        previewBox.setOrientation(LinearLayout.VERTICAL);
        previewBox.setBackground(Theme.roundRect(this, Theme.SURFACE_2, Theme.BORDER, 1f, 12f));
        previewBox.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 12), Theme.dp(this, 10));
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.bottomMargin = Theme.dp(this, 10);
        body.addView(previewBox, pbLp);

        final CheckBox chkPaper = new CheckBox(this);
        chkPaper.setText("Add settled challan(s) to Paper Tear-Off Checklist");
        chkPaper.setTextSize(12.5f);
        chkPaper.setTextColor(Theme.TEXT);
        chkPaper.setChecked(true);
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cpLp.bottomMargin = Theme.dp(this, 8);
        body.addView(chkPaper, cpLp);

        final SlideToConfirmView slider = new SlideToConfirmView(this, false);
        slider.setSliderEnabled(false, "Enter amount above");
        body.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable updatePreview = () -> {
            List<Models.Bill> targets = singleBillId != null
                    ? singletonIfFound(LedgerEngine.findBill(state, singleBillId))
                    : LedgerEngine.getPartyBillsFifo(state, partyKey, scopeType[0]);

            boolean isGst = Models.TYPE_GST.equals(scopeType[0]);
            segCash.setBackground(Theme.roundRect(this, isGst ? Color.TRANSPARENT : Theme.CASH, Color.TRANSPARENT, 0, 9));
            segCash.setTextColor(isGst ? (cashPendingTotal > 0 ? Theme.TEXT_MUTED : Theme.TEXT_LIGHT) : Color.WHITE);
            segGst.setBackground(Theme.roundRect(this, isGst ? Theme.GST : Color.TRANSPARENT, Color.TRANSPARENT, 0, 9));
            segGst.setTextColor(isGst ? Color.WHITE : (gstPendingTotal > 0 ? Theme.TEXT_MUTED : Theme.TEXT_LIGHT));

            double pending = 0;
            for (Models.Bill b : targets) pending += b.remaining();
            maxLbl.setText("Pending in scope: " + FormatUtils.formatINR(pending));

            double entered = 0;
            try { entered = Double.parseDouble(inAmt.getText().toString().trim()); } catch (Exception ignored) {}

            previewBox.removeAllViews();
            if (targets.isEmpty()) {
                previewBox.addView(Theme.makeText(this, "No open bills in this type.", 12.8f, Theme.TEXT_MUTED, false));
                slider.setSliderEnabled(false, "No open bills in scope");
                return;
            }
            if (entered <= 0.004) {
                previewBox.addView(Theme.makeText(this, "Enter an amount above to preview bill-by-bill adjustment.", 12.8f, Theme.TEXT_MUTED, false));
                slider.setSliderEnabled(false, "Enter amount above");
                return;
            }

            Models.AllocationPreview prev = LedgerEngine.previewAllocation(targets, entered);
            for (int i = 0; i < prev.lines.size(); i++) {
                Models.AllocationLine line = prev.lines.get(i);
                if (i > 0) previewBox.addView(Theme.makeDivider(this),
                        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 6));
                TextView l = Theme.makeText(this, "#" + line.bill.challanNo + " (" + FormatUtils.formatINR(line.beforeRemaining) + ")", 12.8f, Theme.TEXT, false);
                Theme.applyTabular(l);
                row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView r = Theme.makeText(this,
                        line.willClear ? "Cleared & Wiped" : "Bal " + FormatUtils.formatINR(line.afterRemaining),
                        12.8f, line.willClear ? Theme.CASH : Theme.WARN, true);
                Theme.applyTabular(r);
                row.addView(r);
                previewBox.addView(row);
            }

            if (prev.excess > 0.004) {
                previewBox.addView(Theme.makeDivider(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
                LinearLayout exRow = new LinearLayout(this);
                exRow.setOrientation(LinearLayout.HORIZONTAL);
                exRow.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 2));
                exRow.addView(Theme.makeText(this, "Exceeds pending by", 12.8f, Theme.DANGER, true),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView exAmt = Theme.makeText(this, FormatUtils.formatINR(prev.excess), 12.8f, Theme.DANGER, true);
                Theme.applyTabular(exAmt);
                exRow.addView(exAmt);
                previewBox.addView(exRow);
                slider.setSliderEnabled(false, "Amount exceeds pending dues");
            } else {
                slider.setSliderEnabled(true, null);
                slider.setLabels("Slide to confirm " + FormatUtils.formatINR(entered) + " →", "Release to record payment");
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
            List<Models.Bill> targets = singleBillId != null
                    ? singletonIfFound(LedgerEngine.findBill(state, singleBillId))
                    : LedgerEngine.getPartyBillsFifo(state, partyKey, scopeType[0]);
            Models.UndoSnapshot undo = LedgerEngine.applyPayment(state, targets, amt, chkPaper.isChecked(), System.currentTimeMillis());
            if (undo == null) {
                showToast("Enter a valid amount within pending dues", null);
                return;
            }
            saveStateAsync();
            d.dismiss();
            renderAll();
            showToast(undo.message, undo);
        });

        updatePreview.run();
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        d.show();
    }

    private List<Models.Bill> singletonIfFound(Models.Bill b) {
        List<Models.Bill> l = new ArrayList<>();
        if (b != null && b.remaining() > 0.004) l.add(b);
        return l;
    }

    // ---- MODAL 4: Slide-to-Settle Single Bill ----

    private void openSlideWipeModal(final String billId) {
        final Models.Bill b = LedgerEngine.findBill(state, billId);
        if (b == null) return;

        LinearLayout root = Sheets.makeCenterContainer(this);
        final Dialog d = Sheets.createCenterModal(this, root, state.flagSecure);
        d.setCanceledOnTouchOutside(false);

        root.addView(Sheets.makeHeader(
                this,
                "Settle Challan #" + b.challanNo,
                "Slide to confirm full payment received",
                v -> d.dismiss(),
                null
        ));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(this, 18), Theme.dp(this, 14), Theme.dp(this, 18), Theme.dp(this, 18));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(Theme.roundRect(this, Theme.SURFACE_2, Theme.BORDER, 1f, 12f));
        info.setPadding(Theme.dp(this, 13), Theme.dp(this, 12), Theme.dp(this, 13), Theme.dp(this, 12));

        info.addView(makeKeyValueRow("Party", b.city.isEmpty() ? b.party : b.party + " (" + b.city + ")", Theme.TEXT, false));
        info.addView(makeKeyValueRow("Type", b.isGst() ? "GST Bill" : "Cash (No GST)", b.isGst() ? Theme.GST : Theme.CASH, false));
        info.addView(makeKeyValueRow("Amount Settled", FormatUtils.formatINR(b.remaining()), Theme.CASH, true));
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iLp.bottomMargin = Theme.dp(this, 12);
        body.addView(info, iLp);

        final CheckBox chkPaper = new CheckBox(this);
        chkPaper.setText("Add Challan # to Paper Tear-Off Checklist");
        chkPaper.setTextSize(12.8f);
        chkPaper.setTextColor(Theme.TEXT);
        chkPaper.setChecked(true);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = Theme.dp(this, 10);
        body.addView(chkPaper, cLp);

        SlideToConfirmView slider = new SlideToConfirmView(this, true);
        slider.setLabels("Slide right to Mark Paid & Wipe →", "Release to settle & wipe");
        slider.setListener(() -> {
            Models.UndoSnapshot undo = LedgerEngine.settleSingleBill(state, billId, chkPaper.isChecked(), System.currentTimeMillis());
            if (undo == null) return;
            saveStateAsync();
            d.dismiss();
            renderAll();
            showToast(undo.message, undo);
        });
        body.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView foot = Theme.makeText(this, "Recoverable for 24 hours in Sync & Lock if done by mistake.", 11.5f, Theme.TEXT_MUTED, false);
        foot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = Theme.dp(this, 10);
        body.addView(foot, fLp);

        root.addView(body);
        d.show();
    }

    private LinearLayout makeKeyValueRow(String key, String value, int valColor, boolean big) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(this, 3), 0, Theme.dp(this, 3));
        row.addView(Theme.makeText(this, key, 13f, Theme.TEXT_MUTED, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = Theme.makeText(this, value, big ? 16.5f : 13.5f, valColor, true);
        Theme.applyTabular(v);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(v);
        return row;
    }

    // ---- MODAL 5: Paper Tear-Off Checklist (Serial Order!) ----

    private void openPaperQueueModal() {
        final LinearLayout root = Sheets.makeSheetContainer(this);
        final Dialog d = Sheets.createBottomSheet(this, root, state.flagSecure);

        final Runnable[] renderQueue = new Runnable[1];
        renderQueue[0] = () -> {
            root.removeAllViews();
            List<Models.PaperQueueItem> items = LedgerEngine.getSortedPaperQueue(state);
            root.addView(Sheets.makeHeader(
                    this,
                    "Paper Tear-Off Checklist",
                    items.isEmpty() ? "Synced with your physical book" : "Sorted by serial # — tear or tick in book",
                    v -> d.dismiss(),
                    null
            ));
            int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.72f);
            Sheets.MaxHeightScrollView scroll = new Sheets.MaxHeightScrollView(this, maxH);
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(Theme.dp(this, 18), Theme.dp(this, 14), Theme.dp(this, 18), Theme.dp(this, 24));

            if (items.isEmpty()) {
                TextView empty = Theme.makeText(this, "All settled slips are synced with your paper book.", 13.5f, Theme.TEXT_MUTED, false);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, Theme.dp(this, 24), 0, Theme.dp(this, 24));
                body.addView(empty);
            } else {
                for (Models.PaperQueueItem it : items) {
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setBackground(Theme.roundRect(this, Theme.SURFACE_2, Theme.BORDER, 1f, 11f));
                    row.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 10), Theme.dp(this, 10));

                    LinearLayout info = new LinearLayout(this);
                    info.setOrientation(LinearLayout.VERTICAL);
                    TextView t = Theme.makeText(this, "#" + it.challanNo + " — " + it.party, 13.5f, Theme.TEXT, true);
                    Theme.applyTabular(t);
                    t.setSingleLine(true);
                    t.setEllipsize(TextUtils.TruncateAt.END);
                    info.addView(t);

                    String subStr = (it.city.isEmpty() ? "" : it.city + " • ")
                            + (Models.TYPE_GST.equals(it.type) ? "GST " : "Cash ")
                            + FormatUtils.formatINR(it.amount) + " settled";
                    TextView sub = Theme.makeText(this, subStr, 11.8f, Theme.TEXT_MUTED, false);
                    Theme.applyTabular(sub);
                    info.addView(sub);
                    row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView tornBtn = Theme.makeSmallButton(this, "Torn ✓", Theme.CASH, Color.WHITE, Color.TRANSPARENT);
                    final Models.PaperQueueItem ref = it;
                    tornBtn.setOnClickListener(v -> {
                        Models.UndoSnapshot undo = LedgerEngine.captureUndo(state, "Marked #" + ref.challanNo + " torn");
                        state.paperQueue.removeIf(x -> x.id.equals(ref.id));
                        saveStateAsync();
                        if (state.paperQueue.isEmpty()) {
                            d.dismiss();
                        } else {
                            renderQueue[0].run();
                        }
                        renderAll();
                        showToast(undo.message, undo);
                    });
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tlp.leftMargin = Theme.dp(this, 8);
                    row.addView(tornBtn, tlp);

                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = Theme.dp(this, 8);
                    body.addView(row, rlp);
                }

                TextView clearBtn = Theme.makeButton(this, "All Torn / Checked — Clear List", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 44, 12);
                clearBtn.setOnClickListener(v -> {
                    Models.UndoSnapshot undo = LedgerEngine.captureUndo(state, "Paper checklist cleared");
                    state.paperQueue.clear();
                    saveStateAsync();
                    d.dismiss();
                    renderAll();
                    showToast(undo.message, undo);
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.topMargin = Theme.dp(this, 6);
                body.addView(clearBtn, clp);
            }
            scroll.addView(body);
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        };

        renderQueue[0].run();
        d.show();
    }

    // ---- Full-Screen Zoomable Photo Lightbox ----

    private void openLightbox(final Models.Bill bill) {
        if (bill.photoFile == null) return;
        final File f = storage.getPhotoFile(bill.photoFile);
        if (f == null || !f.exists()) {
            showToast("Slip photo not found on device", null);
            return;
        }

        final Dialog d = new Dialog(this, R.style.FullscreenDarkDialog);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w = d.getWindow();
        if (w != null) {
            if (state.flagSecure) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl != null) {
                    int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(0, mask);
                }
            }
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#020617"));

        // Top bar
        final LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Theme.dp(this, 16), insetTop + Theme.dp(this, 12), Theme.dp(this, 16), Theme.dp(this, 12));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = Theme.makeText(this, "Challan #" + bill.challanNo + " • " + FormatUtils.formatINR(bill.remaining()),
                15f, Color.WHITE, true);
        Theme.applyTabular(t);
        titleCol.addView(t);
        titleCol.addView(Theme.makeText(this, bill.party
                + (bill.city.isEmpty() ? "" : " (" + bill.city + ")")
                + " • " + FormatUtils.formatDateShort(bill.date), 12f, Theme.TEXT_LIGHT, false));
        top.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = makeLightboxBtn("Close ✕");
        closeBtn.setOnClickListener(v -> d.dismiss());
        top.addView(closeBtn);
        root.addView(top);

        // ZoomImageView stage
        final ZoomImageView zoomView = new ZoomImageView(this);
        root.addView(zoomView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable loadCurrent = () -> ioPool.execute(() -> {
            Bitmap bmp = PhotoProcessor.loadFullBitmap(f, bill.photoRotation);
            uiHandler.post(() -> {
                if (bmp != null) zoomView.setImageBitmap(bmp);
            });
        });
        loadCurrent.run();

        // Bottom controls
        final LinearLayout botWrap = new LinearLayout(this);
        botWrap.setOrientation(LinearLayout.VERTICAL);
        botWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        botWrap.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 12), insetBottom + Theme.dp(this, 14));

        TextView hint = Theme.makeText(this, "Pinch or double-tap to zoom", 11f, Theme.TEXT_LIGHT, false);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = Theme.dp(this, 8);
        botWrap.addView(hint, hlp);

        LinearLayout bot = new LinearLayout(this);
        bot.setOrientation(LinearLayout.HORIZONTAL);
        bot.setGravity(Gravity.CENTER);

        TextView zOut = makeLightboxBtn("Zoom −");
        zOut.setOnClickListener(v -> zoomView.zoomBy(0.75f));
        TextView zReset = makeLightboxBtn("100%");
        zReset.setOnClickListener(v -> zoomView.resetZoom());
        TextView zIn = makeLightboxBtn("Zoom +");
        zIn.setOnClickListener(v -> zoomView.zoomBy(1.35f));
        TextView rot = makeLightboxBtn("Rotate 90°");
        rot.setOnClickListener(v -> {
            bill.photoRotation = (bill.photoRotation + 90) % 360;
            bill.updatedAt = System.currentTimeMillis();
            saveStateAsync();
            loadCurrent.run();
            renderAll();
        });

        LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        g.leftMargin = Theme.dp(this, 4);
        g.rightMargin = Theme.dp(this, 4);
        bot.addView(zOut, g);
        bot.addView(zReset, g);
        bot.addView(zIn, g);
        bot.addView(rot, g);
        botWrap.addView(bot);
        root.addView(botWrap);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int tPad, bPad;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                tPad = sys.top;
                bPad = sys.bottom;
            } else {
                tPad = insetTop;
                bPad = insetBottom;
            }
            top.setPadding(Theme.dp(this, 16), tPad + Theme.dp(this, 12), Theme.dp(this, 16), Theme.dp(this, 12));
            botWrap.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 12), bPad + Theme.dp(this, 14));
            return insets;
        });

        d.setContentView(root);
        Sheets.trackDialog(d);
        d.show();
    }

    private TextView makeLightboxBtn(String label) {
        TextView b = Theme.makeText(this, label, 12.5f, Color.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Theme.dp(this, 38));
        b.setPadding(Theme.dp(this, 13), Theme.dp(this, 8), Theme.dp(this, 13), Theme.dp(this, 8));
        b.setBackground(Theme.ripple(
                this,
                Color.parseColor("#24FFFFFF"),
                Color.parseColor("#38FFFFFF"),
                1f,
                10f,
                Color.parseColor("#44FFFFFF")
        ));
        b.setClickable(true);
        return b;
    }

    // ---- Camera, Gallery & Live Photo Compression ----

    private void launchCameraCapture() {
        try {
            currentCameraTempFile = storage.createCameraTempFile();
            Uri uri = DeskPadFileProvider.uriForCacheSubfile("camera", currentCameraTempFile.getName());
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.setClipData(ClipData.newRawUri("photo", uri));
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ignoreNextAutoLock = true;
            startActivityForResult(intent, REQ_CAMERA);
        } catch (Exception e) {
            ignoreNextAutoLock = false;
            showToast("Camera not available — use Gallery instead", null);
        }
    }

    private void launchGalleryPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            ignoreNextAutoLock = true;
            startActivityForResult(Intent.createChooser(intent, "Pick Challan Photo"), REQ_GALLERY);
        } catch (Exception e) {
            ignoreNextAutoLock = false;
            showToast("No gallery picker available", null);
        }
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
        pSize.setText("Compressing photo...");
        pWrap.setVisibility(View.VISIBLE);

        ioPool.execute(() -> {
            try {
                if (pendingRawPhotoBytes == null && pendingExistingPhotoFile != null && !pendingPhotoRemoved) {
                    File existing = storage.getPhotoFile(pendingExistingPhotoFile);
                    if (existing != null && existing.exists()) {
                        try (InputStream is = new java.io.FileInputStream(existing)) {
                            pendingRawPhotoBytes = PhotoProcessor.readAllBytes(is);
                        }
                    }
                }
                if (pendingRawPhotoBytes == null) return;
                PhotoProcessor.ProcessedPhoto pp = PhotoProcessor.processFromBytes(pendingRawPhotoBytes, docMode, rot);
                pendingCompressedBytes = pp.jpegBytes;
                final Bitmap previewBmp = android.graphics.BitmapFactory.decodeByteArray(pp.jpegBytes, 0, pp.jpegBytes.length);
                final String label = "Compressed: " + FormatUtils.formatBytes(pp.jpegBytes.length);
                uiHandler.post(() -> {
                    if (activePhotoPreviewImg == pImg && previewBmp != null) {
                        pImg.setImageBitmap(previewBmp);
                        pSize.setText(label);
                        pWrap.setVisibility(View.VISIBLE);
                    }
                });
            } catch (Exception e) {
                uiHandler.post(() -> showToast("Could not process photo", null));
            }
        });
    }

    // ---- Export / Import Snapshot (Quick Share / LocalSend / SAF) ----

    private void exportSnapshot(final boolean saveToFile) {
        showToast("Preparing snapshot...", null);
        ioPool.execute(() -> {
            try {
                long now = System.currentTimeMillis();
                String json = SnapshotCodec.encodeSnapshot(state, now, storage.createPhotoBridge());
                String fileName = "ChallanDesk_" + FormatUtils.todayLocalIso() + ".json";
                if (saveToFile) {
                    pendingExportJson = json;
                    uiHandler.post(() -> {
                        try {
                            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                            intent.addCategory(Intent.CATEGORY_OPENABLE);
                            intent.setType("application/json");
                            intent.putExtra(Intent.EXTRA_TITLE, fileName);
                            ignoreNextAutoLock = true;
                            startActivityForResult(intent, REQ_EXPORT_SAF);
                        } catch (Exception e) {
                            ignoreNextAutoLock = false;
                            showToast("Could not open file saver", null);
                        }
                    });
                } else {
                    File out = storage.writeExportSnapshotToCache(fileName, json);
                    Uri shareUri = DeskPadFileProvider.uriForCacheSubfile("exports", out.getName());
                    state.lastExportAt = now;
                    storage.saveState(state);
                    uiHandler.post(() -> {
                        try {
                            Intent share = new Intent(Intent.ACTION_SEND);
                            share.setType("application/json");
                            share.putExtra(Intent.EXTRA_STREAM, shareUri);
                            share.putExtra(Intent.EXTRA_SUBJECT, "ChallanDesk Offline Snapshot");
                            share.setClipData(ClipData.newRawUri("snapshot", shareUri));
                            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            ignoreNextAutoLock = true;
                            startActivity(Intent.createChooser(share, "Share Snapshot via Quick Share / LocalSend"));
                            renderAll();
                        } catch (Exception e) {
                            ignoreNextAutoLock = false;
                            showToast("Share sheet unavailable — try Save to File", null);
                        }
                    });
                }
            } catch (Exception e) {
                uiHandler.post(() -> showToast("Export failed: " + e.getMessage(), null));
            }
        });
    }

    private void launchImportPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
            ignoreNextAutoLock = true;
            startActivityForResult(Intent.createChooser(intent, "Select Snapshot (.json)"), REQ_IMPORT_JSON);
        } catch (Exception e) {
            ignoreNextAutoLock = false;
            showToast("Could not open file picker", null);
        }
    }

    @SuppressWarnings("deprecation")
    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        Uri uri = null;
        if (Intent.ACTION_VIEW.equals(action)) {
            uri = intent.getData();
        } else if (Intent.ACTION_SEND.equals(action)) {
            if (Build.VERSION.SDK_INT >= 33) {
                uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            } else {
                uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            }
        }
        if (uri != null) {
            pendingIncomingJsonUri = uri;
        }
    }

    private void maybeProcessPendingIncomingIntent() {
        if (pendingIncomingJsonUri == null) return;
        Uri u = pendingIncomingJsonUri;
        pendingIncomingJsonUri = null;
        importFromUri(u);
    }

    private void importFromUri(final Uri uri) {
        showToast("Reading snapshot...", null);
        ioPool.execute(() -> {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                byte[] bytes = readLimitedBytes(is, 50 * 1024 * 1024);
                String json = new String(bytes, StandardCharsets.UTF_8);
                final SnapshotCodec.ParsedSnapshot parsed = SnapshotCodec.decodeSnapshot(json, storage.createPhotoBridge());
                uiHandler.post(() -> openImportModeDialog(parsed));
            } catch (Exception e) {
                uiHandler.post(() -> {
                    Theme.hapticError(MainActivity.this);
                    showToast("Invalid or unreadable snapshot file", null);
                });
            }
        });
    }

    private void openImportModeDialog(final SnapshotCodec.ParsedSnapshot parsed) {
        LinearLayout root = Sheets.makeCenterContainer(this);
        final Dialog d = Sheets.createCenterModal(this, root, state.flagSecure);
        d.setCanceledOnTouchOutside(false);
        final boolean[] committed = {false};

        root.addView(Sheets.makeHeader(
                this,
                "Import " + parsed.bills.size() + " Challans",
                parsed.partyCount + " parties • " + parsed.photoCount + " slip photos",
                v -> d.dismiss(),
                null
        ));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(this, 18), Theme.dp(this, 14), Theme.dp(this, 18), Theme.dp(this, 18));

        String expInfo = (parsed.exportedAt != null && !parsed.exportedAt.isEmpty())
                ? "Snapshot date: " + parsed.exportedAt.replace('T', ' ') + "\n\n"
                : "";
        TextView desc = Theme.makeText(
                this,
                expInfo + "Choose \"Smart Merge\" to combine bills from both phones (keeps newer edits), or \"Replace All\" to mirror the Office Phone exactly.",
                13.5f, Theme.TEXT_MUTED, false
        );
        desc.setLineSpacing(Theme.dp(this, 3), 1f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.bottomMargin = Theme.dp(this, 16);
        body.addView(desc, dlp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);

        TextView mergeBtn = Theme.makeButton(this, "Smart Merge", Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 44, 12);
        mergeBtn.setOnClickListener(v -> {
            committed[0] = true;
            Models.MergeStats stats = LedgerEngine.mergeImportedBills(state, parsed.bills, false, System.currentTimeMillis());
            saveStateAsync();
            ioPool.execute(() -> storage.gcOrphanedPhotos(state));
            letterFilter = LedgerEngine.FILTER_ALL;
            openPartyKey = null;
            d.dismiss();
            renderAll();
            Theme.hapticSuccess(this);
            showToast("Merged: +" + stats.added + " new, " + stats.updated + " updated, " + stats.keptLocal + " kept", null);
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mlp.rightMargin = Theme.dp(this, 10);
        btns.addView(mergeBtn, mlp);

        TextView repBtn = Theme.makeButton(this, "Replace All", Theme.PRIMARY, Color.WHITE, Color.TRANSPARENT, 44, 12);
        repBtn.setOnClickListener(v -> {
            committed[0] = true;
            d.dismiss();
            if (!state.isDemo && !state.bills.isEmpty()) {
                Sheets.showConfirmModal(
                        this, state.flagSecure,
                        "Replace All Local Bills?",
                        "Replace your " + state.bills.size() + " local open bills with " + parsed.bills.size() + " imported bills?",
                        "Replace All",
                        Theme.DANGER,
                        () -> executeReplaceAll(parsed),
                        () -> ioPool.execute(() -> storage.gcOrphanedPhotos(state))
                );
            } else {
                executeReplaceAll(parsed);
            }
        });
        btns.addView(repBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        body.addView(btns);
        root.addView(body);
        d.setOnDismissListener(dialog -> {
            if (!committed[0]) {
                ioPool.execute(() -> storage.gcOrphanedPhotos(state));
            }
        });
        d.show();
    }

    private void executeReplaceAll(SnapshotCodec.ParsedSnapshot parsed) {
        LedgerEngine.mergeImportedBills(state, parsed.bills, true, System.currentTimeMillis());
        saveStateAsync();
        ioPool.execute(() -> storage.gcOrphanedPhotos(state));
        letterFilter = LedgerEngine.FILTER_ALL;
        overdueOnly = false;
        openPartyKey = null;
        renderAll();
        Theme.hapticSuccess(this);
        showToast("Snapshot replaced (" + parsed.bills.size() + " bills)", null);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        ignoreNextAutoLock = false;
        if (resultCode != RESULT_OK) return;

        if (requestCode == REQ_CAMERA && currentCameraTempFile != null && currentCameraTempFile.exists()) {
            final File camFile = currentCameraTempFile;
            if (camFile.length() == 0L) {
                camFile.delete();
                showToast("No photo captured — try again", null);
                return;
            }
            ioPool.execute(() -> {
                try (InputStream is = new java.io.FileInputStream(camFile)) {
                    pendingRawPhotoBytes = PhotoProcessor.readAllBytes(is);
                    pendingPhotoRemoved = false;
                    pendingPhotoRotation = 0;
                    camFile.delete();
                    uiHandler.post(this::reprocessPendingPhotoIfAny);
                } catch (Exception e) {
                    uiHandler.post(() -> showToast("Failed to read captured photo", null));
                }
            });
        } else if (requestCode == REQ_GALLERY && data != null && data.getData() != null) {
            final Uri imgUri = data.getData();
            ioPool.execute(() -> {
                try (InputStream is = getContentResolver().openInputStream(imgUri)) {
                    pendingRawPhotoBytes = PhotoProcessor.readAllBytes(is);
                    pendingPhotoRemoved = false;
                    pendingPhotoRotation = 0;
                    uiHandler.post(this::reprocessPendingPhotoIfAny);
                } catch (Exception e) {
                    uiHandler.post(() -> showToast("Failed to read selected photo", null));
                }
            });
        } else if (requestCode == REQ_IMPORT_JSON && data != null && data.getData() != null) {
            importFromUri(data.getData());
        } else if (requestCode == REQ_EXPORT_SAF && data != null && data.getData() != null && pendingExportJson != null) {
            final Uri outUri = data.getData();
            final String json = pendingExportJson;
            pendingExportJson = null;
            ioPool.execute(() -> {
                try (java.io.OutputStream os = getContentResolver().openOutputStream(outUri)) {
                    if (os == null) throw new IllegalStateException("Cannot write file");
                    os.write(json.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                    state.lastExportAt = System.currentTimeMillis();
                    storage.saveState(state);
                    uiHandler.post(() -> {
                        renderAll();
                        Theme.hapticSuccess(MainActivity.this);
                        showToast("Snapshot saved cleanly", null);
                    });
                } catch (Exception e) {
                    uiHandler.post(() -> showToast("Could not save snapshot", null));
                }
            });
        }
    }

    private static byte[] readLimitedBytes(InputStream is, int maxBytes) throws Exception {
        if (is == null) return new byte[0];
        try {
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int total = 0;
            int n;
            while ((n = is.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    throw new IllegalArgumentException("File exceeds 50 MB limit");
                }
                baos.write(buf, 0, n);
            }
            return baos.toByteArray();
        } finally {
            try { is.close(); } catch (Exception ignored) {}
        }
    }

    private void saveStateAsync() {
        final Models.AppState snapshot = state;
        ioPool.execute(() -> storage.saveState(snapshot));
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }
}
