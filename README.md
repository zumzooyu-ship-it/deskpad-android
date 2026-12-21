# DeskPad (ChallanDesk v2.4.0) — Offline Pending Challan Tracker

Pure native Android Java Views app (`com.deskpad.offline`) built with zero WebView, zero third-party SDKs, and **zero `INTERNET` permission** (OS-enforced 100% offline privacy).

## Build Constraints (Important for Contributors / Reviewers)
- Pure Android SDK Java (`minSdkVersion 24`, `targetSdkVersion 35`, Java 11 bytecode via `javac` + `d8`).
- **No Gradle, no AndroidX, no Kotlin, no third-party libraries, no WebView.**
- **Zero `android.permission.INTERNET`** (only `VIBRATE` and `USE_BIOMETRIC`).
- Keep the outer app drawer name, launcher icon, and lock screen discreet (**DeskPad**); **ChallanDesk** appears only inside after unlocking.
- Fresh installs start **100% blank** (sample data is opt-in and only available when the app is completely empty).
- Local builds require `toolchain/android.jar` (API 35) and `toolchain/deskpad.keystore` + `toolchain/keystore.pass` (all gitignored).

## Key Features (v2.4.0)
- **Warm Paper Ledger UI**: cream paper canvas, ivory hairline cards, forest-green Cash / slate-navy GST pills, terracotta/sand/sage aging badges, circular A–Z quick-jump strip, auto-shrinking `FitTextView` rupee totals (never clip), and an integrated floating pill bottom dock (`Parties`, `All Bills`, `Settings`, `+ Add Challan`).
- **Uncluttered Bill Flow**: bill cards show one clean **Settle** button (opens a unified **Full Settle | Part Pay** sheet with Slide-to-Confirm); tapping the card opens **BillDetailSheet** (full note, slip photo preview/zoom, **Edit Challan**, **Settle / Pay**, and **Remove Wrong Entry**).
- **Swipe-Down-to-Close Sheets**: `Sheets.SwipeDismissLayout` provides drag-follow, dim interpolation, velocity flick dismiss, and spring-back on bottom sheets without interfering with vertical scroll or `SlideToConfirmView`.
- **Single 24-Hour Recovery Bin**: replaces the old duplicate Paper Tear-Off Checklist; settled/removed bills stay excluded from totals for 24h with **Restore**, **Torn / Clear ✓**, and **Clear Bin Now**.
- **Privacy Lock**: 4-digit PIN (salted SHA-256 with brute-force cooldown), native **Biometric Unlock** (API 28+ `BiometricPrompt` / `BiometricManager`), auto-lock when switching apps, `FLAG_SECURE` ON by default, and **no wipe/reset button on the lock screen**.
- **Persistent Auto-Backup Folder**: pick any subfolder via Android SAF (`ACTION_OPEN_DOCUMENT_TREE`, zero storage permissions). Automatically updates `DeskPad_AutoBackup.json` (open bills + slip photos) after real changes — survives uninstall and Clear Data, never auto-overwrites with demo or empty `0`-bill states, and detects existing backups on reconnect.

## Discreet Outer Name
- Launcher label, icon, and PIN lock screen display **DeskPad** with a neutral notepad icon (no mention of challans, rupees, or GST from the outside).
- Inside after unlocking, the workspace shows **ChallanDesk**.

## Architecture
- `src/com/deskpad/offline/model/Models.java` — Pure-Java data models (`Bill`, `BinEntry`, `PartyGroup`, `AppState` with `snapshotCopy()`)
- `src/com/deskpad/offline/core/` — Pure-Java JVM-testable business logic:
  - `FormatUtils.java` — Indian Rupee (`₹` en-IN) formatting, local IST-safe dates & aging, smart prefix/padding serial suggestion
  - `PinSecurity.java` — Salted, 1000-round SHA-256 PIN hashing & constant-time verification
  - `MiniJson.java` — Strict RFC-8259 JSON parser/writer (zero external libs, full Unicode `₹`/Devanagari/Gujarati)
  - `LedgerEngine.java` — Party grouping, A–Z counts, search, overdue filter, FIFO payment preview/apply, full Undo snapshots, 24h Recovery Bin auto-purge & `removeFromBin`, exact `prevPaid` restore, rename/merge, duplicate serial warnings, Smart Merge / Replace All
  - `SnapshotCodec.java` — Local state JSON (includes PIN lockout, biometric flag, backup folder metadata) & portable `ChallanDesk v2` `.json` snapshot format (excludes local-only device settings)
- `src/com/deskpad/offline/data/` — Android persistence & imaging:
  - `StorageManager.java` — Blank fresh-install default, atomic `.tmp -> fsync -> renameTo` state file, `files/photos/*.jpg`, orphaned photo GC, opt-in demo generator
  - `AutoBackupManager.java` — Persistent SAF (`ACTION_OPEN_DOCUMENT_TREE`) writer/reader for `DeskPad_AutoBackup.json`
  - `PhotoProcessor.java` — Memory-safe downsampling, EXIF orientation fix, adaptive High-Contrast B&W Document Mode, ~80–120 KB JPEG compression loop, LRU thumbnail cache, sample slip generator
- `src/com/deskpad/offline/DeskPadFileProvider.java` — Zero-dependency `ContentProvider` with strict canonical-path checks for camera & snapshot sharing
- `src/com/deskpad/offline/ui/` — Native Android UI:
  - `Theme.java`, `Icons.java`, `FitTextView.java`, `Sheets.java` (with `SwipeDismissLayout`), `BillCardBuilder.java`, `SyncTabBuilder.java`
  - `SlideToConfirmView.java` — Haptic drag-to-confirm safety slider
  - `ZoomImageView.java` — Pinch-to-zoom, double-tap, pan & NaN-safe zoom controls
  - `PinLockView.java` — Custom 4-digit keypad + biometric button (no lock-screen wipe button) + brute-force cooldown
  - `BiometricHelper.java` — Pure-SDK `BiometricPrompt` / `BiometricManager` helper (API 28+)
  - `HeaderAndFilters.java` — Warm paper brand header, `TOTAL PENDING` card (Parties tab only), solid Cash/GST filter pills, search, circular A–Z strip, section header & sort toggle
  - `PartyDetailSheet.java` — Party Detail bottom sheet & Rename/Merge modal
  - `BillDetailSheet.java` — Bill detail sheet opened by tapping a bill card (Edit, Settle / Pay, photo preview with live rotate sync, Remove Wrong Entry)
  - `ChallanFormSheet.java` — Add/Edit Challan sheet, autocomplete, photo capture/Doc Mode, Void entry
  - `PaymentSheets.java` — Unified single-bill **Full Settle | Part Pay** sheet & party-level FIFO **Receive Payment** sheet
  - `PhotoLightbox.java` — Full-screen pinch-zoom, double-tap, rotate lightbox (decor-safe `WindowInsetsController` order, `FLAG_SECURE` before show)
  - `SyncController.java` — Export (Share Sheet / SAF), Import (50 MB guard, UTF-8 BOM strip), Smart Merge / Replace All
  - `MainActivity.java` — Lifecycle, safe-area insets, floating pill bottom dock, biometric prompt coordination, debounced SAF auto-backup, and toast coordinator

See [FILES.md](FILES.md) for direct plain-text `raw.githubusercontent.com` URLs of every source file.

## Build & Test
```bash
python3 scripts/build.py
```
1. Compiles and executes `tests/CoreTests.java` on the host JVM (`134/134` checks passing in v2.4.0).
2. Compiles resources and generates `R.java` via `aapt2`.
3. Compiles Java 11 bytecode via `javac -Xlint:deprecation` against `toolchain/android.jar` (API 35).
4. Converts to DEX via `d8 --release --min-api 24`.
5. Performs 4-byte `zipalign` (`resources.arsc` & launcher PNGs uncompressed and aligned).
6. Signs v1+v2+v3 with `apksigner` using `toolchain/deskpad.keystore`.
7. Verifies signature & asserts `android.permission.INTERNET` is absent.
8. Outputs `build/DeskPad.apk` and copies atomically to `/sdcard/Download/DeskPad.apk`.

## Security Note
- `toolchain/deskpad.keystore` is a local signing keystore kept private on the build machine so future updates install cleanly over previous builds. It is **not** committed to this repository.
