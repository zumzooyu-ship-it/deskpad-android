# DeskPad (ChallanDesk v2.1.0) — Offline Pending Challan Tracker

Pure native Android Java Views app (`com.deskpad.offline`) built with zero WebView, zero third-party SDKs, and **zero `INTERNET` permission** (OS-enforced 100% offline privacy).

## Build Constraints (Important for Contributors / Reviewers)
- Pure Android SDK Java (`minSdkVersion 24`, `targetSdkVersion 35`, Java 11 bytecode via `javac` + `d8`).
- **No Gradle, no AndroidX, no Kotlin, no third-party libraries, no WebView.**
- **Zero `android.permission.INTERNET`** (only `VIBRATE`).
- Keep the outer app drawer name, launcher icon, and lock screen discreet (**DeskPad**); **ChallanDesk** appears only inside after unlocking.
- Local builds require `toolchain/android.jar` (API 35) and `toolchain/deskpad.keystore` + `toolchain/keystore.pass` (all gitignored).

## Discreet Outer Name
- Launcher label, icon, and PIN lock screen display **DeskPad** with a neutral notepad icon (no mention of challans, rupees, or GST from the outside).
- Inside after unlocking, the workspace shows **ChallanDesk**.

## Architecture
- `src/com/deskpad/offline/model/Models.java` — Pure-Java data models (`Bill`, `BinEntry`, `PaperQueueItem`, `PartyGroup`, `AppState`)
- `src/com/deskpad/offline/core/` — Pure-Java JVM-testable business logic:
  - `FormatUtils.java` — Indian Rupee (`₹` en-IN) formatting, local IST-safe dates & aging, smart prefix/padding serial suggestion
  - `PinSecurity.java` — Salted, 1000-round SHA-256 PIN hashing & constant-time verification
  - `MiniJson.java` — Strict RFC-8259 JSON parser/writer (zero external libs, full Unicode `₹`/Devanagari/Gujarati)
  - `LedgerEngine.java` — Party grouping, A–Z counts, search, overdue filter, FIFO payment preview/apply, full Undo snapshots (including `paperQueue`), 24h Recovery Bin auto-purge with exact `prevPaid` restore, rename/merge, duplicate serial warnings, Smart Merge / Replace All
  - `SnapshotCodec.java` — Lightweight local state JSON & portable `ChallanDesk v2` `.json` snapshot format
- `src/com/deskpad/offline/data/` — Android persistence & imaging:
  - `StorageManager.java` — Atomic `.tmp -> fsync -> renameTo` state file + individual `files/photos/*.jpg` files + orphaned photo GC
  - `PhotoProcessor.java` — Memory-safe downsampling, EXIF orientation fix, adaptive High-Contrast B&W Document Mode, ~80–120 KB JPEG compression loop, LRU thumbnail cache, sample slip generator
- `src/com/deskpad/offline/DeskPadFileProvider.java` — Zero-dependency `ContentProvider` with strict canonical-path checks for camera & snapshot sharing
- `src/com/deskpad/offline/ui/` — Native Android UI:
  - `Theme.java`, `Icons.java`, `Sheets.java`, `BillCardBuilder.java`, `SyncTabBuilder.java`
  - `SlideToConfirmView.java` — Haptic drag-to-confirm safety slider
  - `ZoomImageView.java` — Pinch-to-zoom, double-tap, pan & rotate lightbox view
  - `PinLockView.java` — Custom 4-digit keypad (`UNLOCK` / `VERIFY_CURRENT` / `SET_NEW` / `CONFIRM_NEW`)
  - `MainActivity.java` — Complete navigation, lifecycle auto-lock (ignoring camera/share intents), `FLAG_SECURE`, edge-to-edge insets, SAF & Quick Share/LocalSend handoff

## Build & Test
```bash
python3 scripts/build.py
```
1. Compiles and executes `tests/CoreTests.java` on the host JVM.
2. Compiles resources and generates `R.java` via `aapt2`.
3. Compiles Java 11 bytecode via `javac` against `toolchain/android.jar` (API 35).
4. Converts to DEX via `d8 --release --min-api 24`.
5. Performs 4-byte `zipalign` (`resources.arsc` uncompressed & aligned).
6. Signs v1+v2+v3 with `apksigner` using `toolchain/deskpad.keystore`.
7. Verifies signature & asserts `android.permission.INTERNET` is absent.
8. Outputs `build/DeskPad.apk` and copies to `/sdcard/Download/DeskPad.apk`.

## Security Note
- `toolchain/deskpad.keystore` is a local signing keystore generated specifically for this device so future updates install cleanly over previous builds. Keep it private if distributing.
