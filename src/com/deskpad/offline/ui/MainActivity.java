package com.deskpad.offline.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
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
import com.deskpad.offline.core.SnapshotCodec;
import com.deskpad.offline.data.AutoBackupManager;
import com.deskpad.offline.data.StorageManager;
import com.deskpad.offline.model.Models;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * DeskPad (outer discreet name) / ChallanDesk (inner pending challan tracker).
 * Pure native Android Java Views UI — ZERO WebView, ZERO INTERNET permission.
 * Features Warm Paper Ledger UI, Biometric + PIN Lock (no lock-screen wipe button),
 * and Persistent External Folder Auto-Backup (survives uninstall & Clear Data).
 */
public final class MainActivity extends Activity {

    static final int TAB_PARTIES = 0;
    static final int TAB_BILLS = 1;
    static final int TAB_SYNC = 2;

    static final int REQ_CAMERA = 101;
    static final int REQ_GALLERY = 102;
    static final int REQ_IMPORT_JSON = 103;
    static final int REQ_EXPORT_SAF = 104;
    static final int REQ_PICK_BACKUP_DIR = 105;

    private static final int MAX_BACKUP_BYTES = 50 * 1024 * 1024;
    private static final long AUTO_BACKUP_DEBOUNCE_MS = 1500L;

    private StorageManager storage;
    private final ExecutorService ioPool = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private Models.AppState state;
    private boolean appUnlocked = true;
    private boolean ignoreNextAutoLock = false;
    private boolean isChangingPin = false;
    private boolean isPaused = false;

    // Biometric prompt lifecycle state
    private CancellationSignal biometricSignal = null;
    private boolean biometricPromptActive = false;
    private boolean biometricAutoTriedThisLock = false;

    // Persistent external auto-backup debounce
    private boolean autoBackupPending = false;
    private final Runnable autoBackupRunnable = () -> {
        autoBackupPending = false;
        runAutoBackupAsync(false);
    };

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
    private FrameLayout contentFrame;
    private ListView partiesListView;
    private ListView billsListView;
    private LinearLayout emptyStateView;
    private TextView emptyTitle;
    private TextView emptySub;
    private TextView emptyCta;
    private TextView emptySampleBtn;
    private ScrollView syncScrollHost;

    // Floating pill bottom dock (Parties | All Bills | Settings | + Add Challan)
    private LinearLayout floatingDock;
    private final ImageView[] navIcons = new ImageView[3];
    private final TextView[] navLabels = new TextView[3];

    private LinearLayout toastBar;
    private TextView toastText;
    private TextView toastUndoBtn;
    private Models.UndoSnapshot lastUndo = null;
    private boolean pendingPhotoGc = false;
    private final Runnable hideToastRunnable = this::hideToast;

    private PinLockView pinOverlay;
    private Dialog partyDetailDialog;
    private Runnable refreshPartyDetail;

    private PartyListAdapter partyAdapter;
    private BillListAdapter billAdapter;
    private List<Models.PartyGroup> displayedParties = new ArrayList<>();
    private List<Models.Bill> displayedBills = new ArrayList<>();

    private int insetLeft = 0;
    private int insetRight = 0;
    private int insetTop = 0;
    private int insetBottom = 0;

    // ---- Package-private host accessors ----
    Models.AppState getAppState() { return state; }
    StorageManager getStorage() { return storage; }
    ExecutorService getIoPool() { return ioPool; }
    Handler getUiHandler() { return uiHandler; }
    int getInsetLeft() { return insetLeft; }
    int getInsetRight() { return insetRight; }
    int getInsetTop() { return insetTop; }
    int getInsetBottom() { return insetBottom; }
    boolean isAlive() { return !isFinishing() && !isDestroyed(); }
    String getOpenPartyKey() { return openPartyKey; }
    void setOpenPartyKey(String key) { openPartyKey = key; }
    void setLetterFilter(String key) { letterFilter = key; }
    void setIgnoreNextAutoLock(boolean ignore) { ignoreNextAutoLock = ignore; }
    BillCardBuilder.BillActions getBillActions() { return billActions; }

    void runIo(Runnable task) {
        if (task == null || !isAlive() || ioPool.isShutdown()) return;
        try {
            ioPool.execute(task);
        } catch (RejectedExecutionException ignored) {}
    }

    static byte[] readLimitedBytes(InputStream is, int maxBytes) throws IOException {
        if (is == null) throw new IOException("Empty input stream");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = is.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("File exceeds maximum allowed size");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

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

    void setTypeFilter(String filter) {
        typeFilter = filter;
        renderAll();
    }

    void toggleTypeFilter(String filter) {
        typeFilter = filter.equals(typeFilter) ? LedgerEngine.FILTER_ALL : filter;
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

    void tryLoadSampleData() {
        if (!state.bills.isEmpty() || !state.bin.isEmpty()) {
            Sheets.showConfirmModal(
                    this, state.flagSecure,
                    "App Is Not Empty",
                    "Sample data can only be loaded when there are no open or recovery-bin challans, "
                            + "so your real records are never replaced.",
                    "Got It",
                    Theme.PRIMARY,
                    null,
                    null
            );
            return;
        }
        Sheets.showConfirmModal(
                this, state.flagSecure,
                "Load Sample Data?",
                "Adds 6 preview parties with mixed Cash/GST bills and sample slip photos so you can try out the app. "
                        + "You can clear them anytime in one tap.",
                "Load Samples",
                Theme.PRIMARY,
                () -> {
                    if (!state.bills.isEmpty() || !state.bin.isEmpty()) return;
                    Models.AppState demo = storage.createDemoState();
                    state.bills = demo.bills;
                    state.bin.clear();
                    state.paperQueue.clear();
                    state.isDemo = true;
                    state.lastChallanNo = demo.lastChallanNo;
                    state.lastCashSerial = demo.lastCashSerial;
                    state.lastGstSerial = demo.lastGstSerial;
                    saveLocalStateOnlyAsync();
                    activeTab = TAB_PARTIES;
                    renderAll();
                    Theme.hapticSuccess(this);
                    showToast("Sample parties loaded for preview", null);
                },
                null
        );
    }

    void confirmClearDemo() {
        Sheets.showConfirmModal(
                this, state.flagSecure,
                "Clear Sample Data?",
                "Removes preview parties and sample slips so you can enter your real pending challans.",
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
                    runIo(() -> storage.wipeAllPhotos());
                    saveLocalStateOnlyAsync();
                    renderAll();
                    showToast("Ready for your real challans", null);
                },
                null
        );
    }

    /** Saves local state AND schedules a debounced external folder auto-backup (if enabled & non-demo). */
    void saveStateAsync() {
        saveLocalStateOnlyAsync();
        scheduleAutoBackup();
    }

    private void saveLocalStateOnlyAsync() {
        final Models.AppState snapshot = state.snapshotCopy();
        runIo(() -> storage.saveState(snapshot));
    }

    void gcPhotosAsync() {
        final Models.AppState snapshot = state.snapshotCopy();
        runIo(() -> storage.gcOrphanedPhotos(snapshot));
    }

    // ---- Persistent External Auto-Backup (SAF Folder) ----

    private void launchBackupFolderPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
            ignoreNextAutoLock = true;
            startActivityForResult(intent, REQ_PICK_BACKUP_DIR);
            showToast("Pick or create a subfolder (e.g., Download → DeskPadBackup)", null);
        } catch (Exception e) {
            ignoreNextAutoLock = false;
            showToast("Folder picker not available on this device", null);
        }
    }

    private void handleBackupFolderPicked(Uri treeUri) {
        if (treeUri == null) return;
        try {
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            getContentResolver().takePersistableUriPermission(treeUri, flags);
        } catch (Throwable ignored) {}

        final String uriStr = treeUri.toString();
        final String label = AutoBackupManager.extractFolderLabel(treeUri);
        state.backupTreeUri = uriStr;
        state.backupFolderLabel = label;
        saveLocalStateOnlyAsync();
        renderAll();

        // Check immediately whether DeskPad_AutoBackup.json ALREADY exists before ever overwriting!
        runIo(() -> {
            byte[] existingBytes = null;
            try {
                existingBytes = AutoBackupManager.readBackup(MainActivity.this, uriStr, MAX_BACKUP_BYTES);
            } catch (Throwable ignored) {}

            final byte[] found = existingBytes;
            uiHandler.post(() -> {
                if (!isAlive()) return;
                if (found != null && found.length > 0) {
                    try {
                        String json = new String(found, StandardCharsets.UTF_8);
                        if (json.startsWith("\uFEFF")) json = json.substring(1);
                        final SnapshotCodec.ParsedSnapshot parsed =
                                SnapshotCodec.decodeSnapshot(json, storage.createPhotoBridge());
                        if (!parsed.bills.isEmpty()) {
                            Sheets.showConfirmModal(
                                    MainActivity.this, state.flagSecure,
                                    "Existing Backup Found",
                                    "Found " + parsed.bills.size() + " challans (" + parsed.partyCount
                                            + " parties) inside " + AutoBackupManager.BACKUP_FILE_NAME
                                            + ". Would you like to restore them now?",
                                    "Restore Now",
                                    Theme.PRIMARY,
                                    () -> syncController.openImportModeDialog(parsed),
                                    () -> {
                                        gcPhotosAsync();
                                        showToast("Backup folder linked — existing backup kept", null);
                                    }
                            );
                            return;
                        }
                    } catch (Throwable ignored) {
                        gcPhotosAsync();
                    }
                }
                if (!state.isDemo && !state.bills.isEmpty()) {
                    runAutoBackupAsync(false);
                } else {
                    showToast("Auto-backup folder connected: " + label, null);
                }
            });
        });
    }

    private void scheduleAutoBackup() {
        if (state == null || state.isDemo || (state.bills.isEmpty() && state.lastAutoBackupAt <= 0L)) return;
        if (state.backupTreeUri == null || state.backupTreeUri.isEmpty()) return;
        autoBackupPending = true;
        uiHandler.removeCallbacks(autoBackupRunnable);
        uiHandler.postDelayed(autoBackupRunnable, AUTO_BACKUP_DEBOUNCE_MS);
    }

    private void runAutoBackupAsync(final boolean explicitManual) {
        if (state == null || state.backupTreeUri == null || state.backupTreeUri.isEmpty()) return;
        if (!explicitManual && (state.isDemo || (state.bills.isEmpty() && state.lastAutoBackupAt <= 0L))) return;
        if (!AutoBackupManager.hasPersistedWritePermission(this, state.backupTreeUri)) {
            if (explicitManual) showToast("Please reconnect your backup folder first", null);
            return;
        }
        final String uriStr = state.backupTreeUri;
        final Models.AppState snapCopy = state.snapshotCopy();
        if (explicitManual) showToast("Backing up to folder...", null);
        runIo(() -> {
            try {
                long now = System.currentTimeMillis();
                String json = SnapshotCodec.encodeSnapshot(snapCopy, now, storage.createPhotoBridge());
                final long savedAt = AutoBackupManager.writeBackup(MainActivity.this, uriStr, json);
                uiHandler.post(() -> {
                    if (!isAlive()) return;
                    state.lastAutoBackupAt = savedAt;
                    saveLocalStateOnlyAsync();
                    if (activeTab == TAB_SYNC) renderAll();
                    if (explicitManual) {
                        Theme.hapticSuccess(MainActivity.this);
                        showToast("Saved " + AutoBackupManager.BACKUP_FILE_NAME, null);
                    }
                });
            } catch (Throwable e) {
                if (explicitManual) {
                    uiHandler.post(() -> {
                        if (isAlive()) showToast("Backup failed — check folder permission", null);
                    });
                }
            }
        });
    }

    private void restoreFromBackupFolder() {
        if (state.backupTreeUri == null || state.backupTreeUri.isEmpty()) return;
        final String uriStr = state.backupTreeUri;
        showToast("Reading backup file...", null);
        runIo(() -> {
            try {
                byte[] bytes = AutoBackupManager.readBackup(MainActivity.this, uriStr, MAX_BACKUP_BYTES);
                String json = new String(bytes, StandardCharsets.UTF_8);
                if (json.startsWith("\uFEFF")) json = json.substring(1);
                final SnapshotCodec.ParsedSnapshot parsed =
                        SnapshotCodec.decodeSnapshot(json, storage.createPhotoBridge());
                uiHandler.post(() -> {
                    if (isAlive()) syncController.openImportModeDialog(parsed);
                });
            } catch (Throwable e) {
                uiHandler.post(() -> {
                    if (isAlive()) {
                        Theme.hapticError(MainActivity.this);
                        showToast("No readable backup found in that folder", null);
                    }
                });
            }
        });
    }

    private void disableAutoBackup() {
        if (state.backupTreeUri != null && !state.backupTreeUri.isEmpty()) {
            try {
                getContentResolver().releasePersistableUriPermission(
                        Uri.parse(state.backupTreeUri),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Throwable ignored) {}
        }
        uiHandler.removeCallbacks(autoBackupRunnable);
        autoBackupPending = false;
        state.backupTreeUri = "";
        state.backupFolderLabel = "";
        state.lastAutoBackupAt = 0L;
        saveLocalStateOnlyAsync();
        renderAll();
        showToast("Auto-backup turned off (existing file kept)", null);
    }

    // ---- Biometric Unlock Helpers ----

    private boolean canUseBiometricUnlock() {
        return state != null && state.hasPin() && state.biometricEnabled
                && BiometricHelper.canAuthenticate(this);
    }

    private void triggerBiometricPrompt() {
        if (isPaused || !isAlive() || appUnlocked || !canUseBiometricUnlock() || biometricPromptActive) {
            return;
        }
        cancelBiometricPrompt();
        biometricPromptActive = true;
        biometricSignal = BiometricHelper.promptUnlock(
                this,
                () -> {
                    biometricPromptActive = false;
                    biometricSignal = null;
                    if (!isAlive() || appUnlocked) return;
                    clearFailedPinAttempts();
                    Theme.hapticSuccess(MainActivity.this);
                    pinOverlay.setVisibility(View.GONE);
                    appUnlocked = true;
                    setLockChromeVisible(false);
                    renderAll();
                    syncController.maybeProcessPendingIncomingIntent();
                },
                () -> {
                    biometricPromptActive = false;
                    biometricSignal = null;
                }
        );
        if (biometricSignal == null) {
            biometricPromptActive = false;
        }
    }

    private void cancelBiometricPrompt() {
        biometricPromptActive = false;
        if (biometricSignal != null) {
            try { biometricSignal.cancel(); } catch (Throwable ignored) {}
            biometricSignal = null;
        }
    }

    private void clearFailedPinAttempts() {
        if (state.pinFailedAttempts != 0 || state.pinLockoutUntilMs != 0L) {
            state.pinFailedAttempts = 0;
            state.pinLockoutUntilMs = 0L;
            saveLocalStateOnlyAsync();
        }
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
        if (savedInstanceState != null) {
            challanForm.restoreCameraTempPath(savedInstanceState.getString("cam_temp_path"));
            syncController.restorePendingIncomingUri(savedInstanceState.getString("pending_in_uri"));
            activeTab = savedInstanceState.getInt("active_tab", TAB_PARTIES);
            typeFilter = savedInstanceState.getString("type_filter", LedgerEngine.FILTER_ALL);
            letterFilter = savedInstanceState.getString("letter_filter", LedgerEngine.FILTER_ALL);
            overdueOnly = savedInstanceState.getBoolean("overdue_only", false);
            partySortMode = savedInstanceState.getInt("party_sort", LedgerEngine.SORT_AZ);
            billSortMode = savedInstanceState.getInt("bill_sort", LedgerEngine.BILL_SORT_NEWEST);
        }

        buildRootUi();
        setContentView(rootFrame);
        installBackHandler();
        installInsetsHandler();

        syncController.handleIncomingIntent(getIntent());

        if (state.hasPin()) {
            appUnlocked = false;
            biometricAutoTriedThisLock = false;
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
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (challanForm != null) {
            String camPath = challanForm.getCameraTempPath();
            if (camPath != null) outState.putString("cam_temp_path", camPath);
        }
        if (syncController != null) {
            String inUri = syncController.getPendingIncomingUri();
            if (inUri != null) outState.putString("pending_in_uri", inUri);
        }
        outState.putInt("active_tab", activeTab);
        outState.putString("type_filter", typeFilter);
        outState.putString("letter_filter", letterFilter);
        outState.putBoolean("overdue_only", overdueOnly);
        outState.putInt("party_sort", partySortMode);
        outState.putInt("bill_sort", billSortMode);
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
        isPaused = true;
        if (autoBackupPending) {
            uiHandler.removeCallbacks(autoBackupRunnable);
            autoBackupPending = false;
            runAutoBackupAsync(false);
        }
        if (!biometricPromptActive) {
            cancelBiometricPrompt();
        }
        if (state.hasPin() && state.autoLock && !ignoreNextAutoLock && !biometricPromptActive
                && (!pinOverlay.isShowing() || pinOverlay.getMode() != PinLockView.Mode.UNLOCK)) {
            lockNowInternal();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isPaused = false;
        ignoreNextAutoLock = false;
        List<String> expired = LedgerEngine.purgeExpiredBin(state, System.currentTimeMillis());
        if (!expired.isEmpty()) {
            saveLocalStateOnlyAsync();
            gcPhotosAsync();
        }
        if (appUnlocked) {
            renderAll();
        } else if (pinOverlay.isShowing() && pinOverlay.getMode() == PinLockView.Mode.UNLOCK
                && canUseBiometricUnlock() && !biometricAutoTriedThisLock && !biometricPromptActive) {
            biometricAutoTriedThisLock = true;
            uiHandler.postDelayed(this::triggerBiometricPrompt, 120L);
        }
    }

    @Override
    protected void onDestroy() {
        cancelBiometricPrompt();
        uiHandler.removeCallbacks(autoBackupRunnable);
        if (pinOverlay != null) pinOverlay.cancelTimers();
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
        } else if (requestCode == REQ_PICK_BACKUP_DIR && data != null && data.getData() != null) {
            handleBackupFolderPicked(data.getData());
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
                w.setNavigationBarColor(lightBars ? Theme.BG : Theme.PRIMARY);
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                if (w.peekDecorView() != null) {
                    android.view.WindowInsetsController ctrl = w.getInsetsController();
                    if (ctrl != null) {
                        int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                        ctrl.setSystemBarsAppearance(lightBars ? mask : 0, mask);
                    }
                }
            } catch (Throwable ignored) {}
        } else {
            try {
                View decor = w.peekDecorView();
                if (decor == null) return;
                int flags = decor.getSystemUiVisibility();
                if (lightBars) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) {
                    if (lightBars) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
                decor.setSystemUiVisibility(flags);
            } catch (Throwable ignored) {}
        }
    }

    private void setLockChromeVisible(boolean locked) {
        if (locked) {
            hideToast(false);
            mainColumn.setVisibility(View.INVISIBLE);
            floatingDock.setVisibility(View.GONE);
            setStatusBarLightMode(false, Theme.PRIMARY);
        } else {
            mainColumn.setVisibility(View.VISIBLE);
            floatingDock.setVisibility(View.VISIBLE);
            setStatusBarLightMode(true, Theme.BG);
        }
    }

    @SuppressWarnings("deprecation")
    private void installInsetsHandler() {
        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                insetLeft = sys.left;
                insetRight = sys.right;
                insetTop = sys.top;
                insetBottom = sys.bottom;
            } else {
                insetLeft = insets.getSystemWindowInsetLeft();
                insetRight = insets.getSystemWindowInsetRight();
                insetTop = insets.getSystemWindowInsetTop();
                insetBottom = insets.getSystemWindowInsetBottom();
            }
            applyInsetsPadding();
            return insets;
        });
        rootFrame.requestApplyInsets();
    }

    private void applyInsetsPadding() {
        headerUi.applyInsets(insetLeft, insetTop, insetRight);
        if (contentFrame != null) {
            contentFrame.setPadding(insetLeft, 0, insetRight, 0);
        }
        int listBottomPad = insetBottom + Theme.dp(this, 96);
        partiesListView.setPadding(0, Theme.dp(this, 4), 0, listBottomPad);
        billsListView.setPadding(0, Theme.dp(this, 4), 0, listBottomPad);

        FrameLayout.LayoutParams dLp = (FrameLayout.LayoutParams) floatingDock.getLayoutParams();
        dLp.leftMargin = insetLeft + Theme.dp(this, 14);
        dLp.rightMargin = insetRight + Theme.dp(this, 14);
        dLp.bottomMargin = insetBottom + Theme.dp(this, 12);
        floatingDock.setLayoutParams(dLp);

        FrameLayout.LayoutParams tLp = (FrameLayout.LayoutParams) toastBar.getLayoutParams();
        tLp.leftMargin = insetLeft + Theme.dp(this, 16);
        tLp.rightMargin = insetRight + Theme.dp(this, 16);
        tLp.bottomMargin = insetBottom + Theme.dp(this, 84);
        toastBar.setLayoutParams(tLp);

        pinOverlay.applyInsets(insetLeft, insetTop, insetRight, insetBottom);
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
        mainColumn.setBackgroundColor(Theme.BG);
        mainColumn.addView(headerUi.topHeader);
        mainColumn.addView(headerUi.controlsWrap);
        mainColumn.addView(headerUi.bannersWrap);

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
        rootFrame.addView(mainColumn, matchParent());

        // Signature Floating Pill Bottom Dock (Parties | All Bills | Settings | + Add Challan)
        floatingDock = buildFloatingDock();
        FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 64), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dockLp.leftMargin = Theme.dp(this, 14);
        dockLp.rightMargin = Theme.dp(this, 14);
        dockLp.bottomMargin = Theme.dp(this, 12);
        rootFrame.addView(floatingDock, dockLp);

        toastBar = buildToastBar();
        FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tLp.leftMargin = Theme.dp(this, 16);
        tLp.rightMargin = Theme.dp(this, 16);
        tLp.bottomMargin = Theme.dp(this, 84);
        rootFrame.addView(toastBar, tLp);

        pinOverlay = new PinLockView(this, new PinLockView.Callbacks() {
            @Override public boolean verifyCandidatePin(String pin) {
                return PinSecurity.verifyPin(pin, state.pinHash, state.pinSalt);
            }
            @Override public boolean canUseBiometricUnlock() {
                return MainActivity.this.canUseBiometricUnlock();
            }
            @Override public void onBiometricUnlockRequested() {
                triggerBiometricPrompt();
            }
            @Override public long getLockoutRemainingMs() {
                return Math.max(0L, state.pinLockoutUntilMs - System.currentTimeMillis());
            }
            @Override public void recordFailedUnlockAttempt() {
                state.pinFailedAttempts++;
                long now = System.currentTimeMillis();
                if (state.pinFailedAttempts >= 10) {
                    state.pinLockoutUntilMs = now + 60_000L;
                } else if (state.pinFailedAttempts >= 5) {
                    state.pinLockoutUntilMs = now + 30_000L;
                }
                saveLocalStateOnlyAsync();
            }
            @Override public void clearFailedUnlockAttempts() {
                clearFailedPinAttempts();
            }
            @Override public void onUnlocked() {
                cancelBiometricPrompt();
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
                    state.biometricEnabled = false;
                    state.pinFailedAttempts = 0;
                    state.pinLockoutUntilMs = 0L;
                    saveLocalStateOnlyAsync();
                    renderAll();
                    showToast("Privacy PIN removed", null);
                }
            }
            @Override public void onNewPinConfirmed(String newPin) {
                isChangingPin = false;
                String salt = PinSecurity.generateSalt();
                state.pinSalt = salt;
                state.pinHash = PinSecurity.hashPin(newPin, salt);
                state.pinFailedAttempts = 0;
                state.pinLockoutUntilMs = 0L;
                appUnlocked = true;
                setLockChromeVisible(false);
                saveLocalStateOnlyAsync();
                renderAll();
                showToast("4-digit Privacy PIN saved", null);
            }
            @Override public void onCancelSetup() {
                isChangingPin = false;
                pinOverlay.setVisibility(View.GONE);
                setLockChromeVisible(false);
                renderAll();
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
        wrap.setPadding(Theme.dp(this, 32), Theme.dp(this, 20),
                Theme.dp(this, 32), Theme.dp(this, 100));

        FrameLayout icBox = new FrameLayout(this);
        icBox.setBackground(Theme.roundRect(this, Theme.SURFACE, Theme.BORDER, 1f, 16f));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.create(this, Icons.Kind.BOOK, Theme.PRIMARY, 24, 2.0f));
        icBox.addView(iv, new FrameLayout.LayoutParams(
                Theme.dp(this, 24), Theme.dp(this, 24), Gravity.CENTER));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(
                Theme.dp(this, 56), Theme.dp(this, 56));
        ibLp.bottomMargin = Theme.dp(this, 12);
        wrap.addView(icBox, ibLp);

        emptyTitle = Theme.makeText(this, "No pending challans", 16.5f, Theme.TEXT, true);
        emptyTitle.setGravity(Gravity.CENTER);
        wrap.addView(emptyTitle);

        emptySub = Theme.makeText(this, "Tap + Add Challan below to log your first slip.",
                13.2f, Theme.TEXT_MUTED, false);
        emptySub.setGravity(Gravity.CENTER);
        emptySub.setLineSpacing(Theme.dp(this, 2.5f), 1f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Theme.dp(this, 5);
        wrap.addView(emptySub, sLp);

        emptyCta = Theme.makeButton(this, "Clear Filters",
                Theme.SURFACE, Theme.TEXT, Theme.BORDER_STRONG, 40, 12);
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

        emptySampleBtn = Theme.makeButton(this, "Load Sample Data to Try",
                Theme.SURFACE_2, Theme.TEXT, Theme.BORDER_STRONG, 40, 99f);
        emptySampleBtn.setPadding(Theme.dp(this, 18), Theme.dp(this, 8),
                Theme.dp(this, 18), Theme.dp(this, 8));
        emptySampleBtn.setTextSize(12.5f);
        emptySampleBtn.setOnClickListener(v -> tryLoadSampleData());
        emptySampleBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams smLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        smLp.topMargin = Theme.dp(this, 14);
        wrap.addView(emptySampleBtn, smLp);
        return wrap;
    }

    private LinearLayout buildFloatingDock() {
        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setBackground(Theme.roundRect(this, Theme.SURFACE, Theme.BORDER, 1f, 32f));
        dock.setElevation(Theme.dp(this, 10));
        dock.setPadding(Theme.dp(this, 6), Theme.dp(this, 6),
                Theme.dp(this, 6), Theme.dp(this, 6));

        String[] names = {"Parties", "All Bills", "Settings"};
        Icons.Kind[] kinds = {Icons.Kind.USERS, Icons.Kind.DOC, Icons.Kind.SYNC};

        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(Theme.dp(this, 48));
            item.setPadding(Theme.dp(this, 2), Theme.dp(this, 4),
                    Theme.dp(this, 2), Theme.dp(this, 4));
            item.setBackground(Theme.ripple(this, Color.TRANSPARENT, Color.TRANSPARENT,
                    0, 20, Color.parseColor("#141E2421")));
            item.setClickable(true);
            item.setFocusable(true);
            item.setOnClickListener(v -> switchTab(tabIdx));

            ImageView iv = new ImageView(this);
            iv.setImageDrawable(Icons.create(this, kinds[i], Theme.TEXT_MUTED, 19, 2.0f));
            item.addView(iv, new LinearLayout.LayoutParams(
                    Theme.dp(this, 19), Theme.dp(this, 19)));

            FitTextView tv = new FitTextView(this, 10.6f, 8.8f);
            tv.setText(names[i]);
            tv.setTextColor(Theme.TEXT_MUTED);
            tv.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
            tv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Theme.dp(this, 2.5f);
            item.addView(tv, tlp);

            navIcons[i] = iv;
            navLabels[i] = tv;
            dock.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }

        int screenWdp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        String addLabel = screenWdp < 350 ? "Add" : "Add Challan";

        LinearLayout addPill = new LinearLayout(this);
        addPill.setOrientation(LinearLayout.HORIZONTAL);
        addPill.setGravity(Gravity.CENTER);
        addPill.setBackground(Theme.ripple(this, Theme.PRIMARY, Color.TRANSPARENT,
                0, 99f, Color.parseColor("#33FFFFFF")));
        addPill.setPadding(Theme.dp(this, 13), 0, Theme.dp(this, 15), 0);
        addPill.setClickable(true);
        addPill.setFocusable(true);
        addPill.setContentDescription("Add Pending Challan");
        addPill.setOnClickListener(v -> {
            Theme.hapticTap(this);
            challanForm.show(null, null, null);
        });

        ImageView plus = new ImageView(this);
        plus.setImageDrawable(Icons.create(this, Icons.Kind.PLUS, Color.WHITE, 15, 2.5f));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                Theme.dp(this, 15), Theme.dp(this, 15));
        pLp.rightMargin = Theme.dp(this, 5);
        addPill.addView(plus, pLp);

        TextView addTxt = Theme.makeText(this, addLabel, 12.8f, Color.WHITE, true);
        addTxt.setSingleLine(true);
        addTxt.setEllipsize(TextUtils.TruncateAt.END);
        addPill.addView(addTxt);

        LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Theme.dp(this, 46));
        apLp.leftMargin = Theme.dp(this, 4);
        dock.addView(addPill, apLp);
        return dock;
    }

    private LinearLayout buildToastBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Theme.roundRect(this, Theme.INK_DARK, Color.parseColor("#2AFFFFFF"), 1f, 14f));
        bar.setElevation(Theme.dp(this, 12));
        bar.setPadding(Theme.dp(this, 14), Theme.dp(this, 10),
                Theme.dp(this, 12), Theme.dp(this, 10));
        bar.setVisibility(View.GONE);

        toastText = Theme.makeText(this, "", 12.8f, Color.WHITE, true);
        toastText.setMaxLines(3);
        toastText.setEllipsize(TextUtils.TruncateAt.END);
        toastText.setLineSpacing(Theme.dp(this, 2), 1f);
        bar.addView(toastText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        toastUndoBtn = Theme.makeSmallButton(this, "Undo", Theme.PRIMARY_2, Color.WHITE, Color.parseColor("#44FFFFFF"));
        toastUndoBtn.setSingleLine(true);
        toastUndoBtn.setMinHeight(Theme.dp(this, 32));
        toastUndoBtn.setVisibility(View.GONE);
        toastUndoBtn.setOnClickListener(v -> {
            Models.UndoSnapshot u = lastUndo;
            lastUndo = null;
            pendingPhotoGc = false;
            hideToast(false);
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
        uiHandler.removeCallbacks(hideToastRunnable);
        uiHandler.postDelayed(hideToastRunnable, undo != null ? 8000L : 2600L);
    }

    private void hideToast() {
        hideToast(true);
    }

    private void hideToast(boolean runDeferredGc) {
        uiHandler.removeCallbacks(hideToastRunnable);
        toastBar.setVisibility(View.GONE);
        lastUndo = null;
        if (runDeferredGc && pendingPhotoGc) {
            pendingPhotoGc = false;
            gcPhotosAsync();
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
            navIcons[i].setImageDrawable(Icons.create(this, kinds[i], color, 19, active ? 2.35f : 1.85f));
            navLabels[i].setTextColor(color);
        }
    }

    void renderAll() {
        List<String> expired = LedgerEngine.purgeExpiredBin(state, System.currentTimeMillis());
        if (!expired.isEmpty()) {
            saveLocalStateOnlyAsync();
            gcPhotosAsync();
        }
        String todayIso = FormatUtils.todayLocalIso();
        List<Models.Bill> allOpen = LedgerEngine.getActiveBills(state);
        Models.Summary sum = LedgerEngine.computeSummary(allOpen, todayIso);
        if (sum.overdueCount == 0) overdueOnly = false;

        headerUi.renderHeader(activeTab, sum, state, allOpen.size(), typeFilter, overdueOnly);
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
            headerUi.updateSectionCount(activeTab, displayedParties.size());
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
            headerUi.updateSectionCount(activeTab, displayedBills.size());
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
        boolean completelyBlank = state.bills.isEmpty() && state.bin.isEmpty();

        if (zeroDataInType && !hasFilters) {
            emptyTitle.setText("No pending challans");
            emptySub.setText("Tap + Add Challan below to log your first slip,\n"
                    + "or restore a backup / snapshot in Settings.");
            emptyCta.setVisibility(View.GONE);
            emptySampleBtn.setVisibility(completelyBlank ? View.VISIBLE : View.GONE);
        } else {
            emptyTitle.setText("No matching challans");
            emptySub.setText("Try clearing your search, letter, or bill type filter.");
            emptyCta.setVisibility(View.VISIBLE);
            emptySampleBtn.setVisibility(View.GONE);
        }
    }

    private void renderSyncTab(int partyCount, int billCount) {
        final int prevScrollY = syncScrollHost.getScrollY();
        syncScrollHost.removeAllViews();
        long sizeBytes = storage.computeVaultSizeBytes();
        int photoCount = storage.countStoredPhotos();

        ScrollView content = SyncTabBuilder.build(this, state, partyCount, billCount, sizeBytes, photoCount,
                new SyncTabBuilder.Callbacks() {
                    @Override public void onChooseBackupFolder() { launchBackupFolderPicker(); }
                    @Override public void onBackupNow() { runAutoBackupAsync(true); }
                    @Override public void onRestoreFromBackupFolder() { restoreFromBackupFolder(); }
                    @Override public void onDisableAutoBackup() { disableAutoBackup(); }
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
                    @Override public void onMarkBinItemTorn(Models.BinEntry entry) {
                        if (entry == null || entry.bill == null) return;
                        Models.UndoSnapshot undo = LedgerEngine.captureUndo(
                                state, "Cleared #" + entry.bill.challanNo + " from bin");
                        LedgerEngine.removeFromBin(state, entry.bill.id);
                        saveLocalStateOnlyAsync();
                        pendingPhotoGc = true;
                        renderAll();
                        Theme.hapticSuccess(MainActivity.this);
                        showToast(undo.message, undo);
                    }
                    @Override public void onEmptyBinNow() {
                        Sheets.showConfirmModal(
                                MainActivity.this, state.flagSecure,
                                "Clear Recovery Bin?",
                                "Permanently remove all " + state.bin.size()
                                        + " settled bills and their slip photos from the 24h recovery bin? "
                                        + "This cannot be undone.",
                                "Clear Bin",
                                Theme.DANGER,
                                () -> {
                                    state.bin.clear();
                                    saveLocalStateOnlyAsync();
                                    gcPhotosAsync();
                                    renderAll();
                                    showToast("Recovery bin cleared", null);
                                },
                                null
                        );
                    }
                    @Override public void onLoadSampleData() { tryLoadSampleData(); }
                    @Override public void onClearSampleData() { confirmClearDemo(); }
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
                    @Override public void onToggleBiometric(boolean enabled) {
                        state.biometricEnabled = enabled;
                        saveLocalStateOnlyAsync();
                        showToast(enabled ? "Biometric unlock enabled" : "Biometric unlock disabled", null);
                    }
                    @Override public void onToggleAutoLock(boolean enabled) {
                        state.autoLock = enabled;
                        saveLocalStateOnlyAsync();
                    }
                    @Override public void onToggleFlagSecure(boolean enabled) {
                        state.flagSecure = enabled;
                        applyFlagSecure();
                        saveLocalStateOnlyAsync();
                        showToast(enabled ? "Screenshots & Recents preview blocked"
                                : "Screenshots & Recents preview allowed", null);
                    }
                    @Override public void onWipeAll() {
                        Sheets.showConfirmModal(
                                MainActivity.this, state.flagSecure,
                                "Wipe App Data?",
                                "Deletes all parties, open challans, recovery bin, and stored slip photos from this app. "
                                        + "Your external Auto-Backup Folder file is left untouched.",
                                "Wipe App Data",
                                Theme.DANGER,
                                () -> {
                                    uiHandler.removeCallbacks(autoBackupRunnable);
                                    autoBackupPending = false;
                                    state.bills.clear();
                                    state.bin.clear();
                                    state.paperQueue.clear();
                                    state.isDemo = false;
                                    state.lastChallanNo = "";
                                    state.lastCashSerial = "";
                                    state.lastGstSerial = "";
                                    runIo(() -> storage.wipeAllPhotos());
                                    saveLocalStateOnlyAsync();
                                    renderAll();
                                    showToast("App data wiped (external backup untouched)", null);
                                },
                                null
                        );
                    }
                });
        View inner = content.getChildAt(0);
        content.removeAllViews();
        syncScrollHost.addView(inner);
        if (prevScrollY > 0) {
            syncScrollHost.post(() -> syncScrollHost.scrollTo(0, prevScrollY));
        }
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
        cancelBiometricPrompt();
        biometricAutoTriedThisLock = false;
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
        @Override public void onOpenDetail(Models.Bill bill) {
            BillDetailSheet.show(MainActivity.this, MainActivity.this, bill.id);
        }
        @Override public void onViewPhoto(Models.Bill bill) {
            PhotoLightbox.show(MainActivity.this, MainActivity.this, bill);
        }
        @Override public void onSettle(Models.Bill bill) {
            PaymentSheets.showBillSettlement(MainActivity.this, MainActivity.this, bill.id);
        }
    };

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }
}
