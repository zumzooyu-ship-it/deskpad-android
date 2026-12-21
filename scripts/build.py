#!/usr/bin/env python3
"""
Builds DeskPad (ChallanDesk) pure-native Android APK using Termux's aapt2, javac, d8, apksigner.
Runs CoreTests on host JVM first, performs strict 4-byte zipalign, signs v1+v2+v3, and verifies.
"""
import os
import shutil
import struct
import subprocess
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOOLCHAIN = os.path.join(ROOT, "toolchain")
ANDROID_JAR = os.path.join(TOOLCHAIN, "android.jar")
KEYSTORE = os.path.join(TOOLCHAIN, "deskpad.keystore")
KEYSTORE_PASS_FILE = os.path.join(TOOLCHAIN, "keystore.pass")
KEY_ALIAS = "deskpad"


def load_key_pass():
    env_pw = os.environ.get("DESKPAD_KEY_PASS", "").strip()
    if env_pw:
        return env_pw
    if os.path.exists(KEYSTORE_PASS_FILE):
        with open(KEYSTORE_PASS_FILE, "r", encoding="utf-8") as f:
            pw = f.read().strip()
            if pw:
                return pw
    print(
        f"ERROR: Set DESKPAD_KEY_PASS env var or create {KEYSTORE_PASS_FILE}",
        file=sys.stderr,
    )
    sys.exit(1)

BUILD_DIR = os.path.join(ROOT, "build")
GEN_DIR = os.path.join(BUILD_DIR, "gen")
OBJ_DIR = os.path.join(BUILD_DIR, "classes")
TEST_OBJ_DIR = os.path.join(BUILD_DIR, "test-classes")
RES_ZIP = os.path.join(BUILD_DIR, "res.zip")
UNALIGNED_APK = os.path.join(BUILD_DIR, "DeskPad-unaligned.apk")
ALIGNED_APK = os.path.join(BUILD_DIR, "DeskPad-aligned.apk")
FINAL_APK = os.path.join(BUILD_DIR, "DeskPad.apk")
DOWNLOAD_APK = "/sdcard/Download/DeskPad.apk"


def run(cmd, cwd=ROOT):
    print("+", " ".join(cmd))
    res = subprocess.run(cmd, cwd=cwd)
    if res.returncode != 0:
        sys.exit(res.returncode)


def collect_java(base_dir):
    out = []
    for dp, _, files in os.walk(base_dir):
        for fn in sorted(files):
            if fn.endswith(".java"):
                out.append(os.path.join(dp, fn))
    return out


def zipalign_apk(src_path, dst_path):
    """
    Pure-Python 4-byte zipalign (and 4096-byte for .so).
    Ensures resources.arsc is ZIP_STORED and starts at a 4-byte aligned offset
    as required by Android 11+ (targetSdk >= 30).
    """
    with zipfile.ZipFile(src_path, "r") as zin:
        entries = []
        for info in zin.infolist():
            data = zin.read(info.filename)
            compress = info.compress_type
            # Force resources.arsc and stored media uncompressed
            if info.filename == "resources.arsc":
                compress = zipfile.ZIP_STORED
            entries.append((info, data, compress))

    with open(dst_path, "wb") as out:
        central = bytearray()
        for info, data, compress in entries:
            fname = info.filename.encode("utf-8")
            if compress == zipfile.ZIP_DEFLATED:
                comp = zipfile.zlib.compressobj(9, zipfile.zlib.DEFLATED, -15)
                payload = comp.compress(data) + comp.flush()
                align = 1
            else:
                payload = data
                align = 4096 if info.filename.endswith(".so") else 4

            crc = zipfile.zlib.crc32(data) & 0xFFFFFFFF
            offset = out.tell()
            # Local file header is 30 bytes + len(fname) + len(extra)
            base_end = offset + 30 + len(fname)
            pad = (align - (base_end % align)) % align if align > 1 else 0
            extra = b"\x00" * pad

            dos_time, dos_date = 0, 0x5421  # deterministic timestamp
            flags = 0
            lfh = struct.pack(
                "<IHHHHHIIIHH",
                0x04034B50,
                20,
                flags,
                compress,
                dos_time,
                dos_date,
                crc,
                len(payload),
                len(data),
                len(fname),
                len(extra),
            )
            out.write(lfh)
            out.write(fname)
            out.write(extra)
            data_offset = out.tell()
            if align > 1:
                assert data_offset % align == 0, f"Alignment failed for {info.filename}: {data_offset}"
            out.write(payload)

            cdh = struct.pack(
                "<IHHHHHHIIIHHHHHII",
                0x02014B50,
                20,
                20,
                flags,
                compress,
                dos_time,
                dos_date,
                crc,
                len(payload),
                len(data),
                len(fname),
                0,
                0,
                0,
                0,
                0,
                offset,
            )
            central.extend(cdh)
            central.extend(fname)

        cd_offset = out.tell()
        out.write(central)
        cd_size = len(central)
        eocd = struct.pack(
            "<IHHHHIIH",
            0x06054B50,
            0,
            0,
            len(entries),
            len(entries),
            cd_size,
            cd_offset,
            0,
        )
        out.write(eocd)
    print(f"zipaligned -> {dst_path} ({os.path.getsize(dst_path)} bytes)")


def ensure_keystore(key_pass):
    if os.path.exists(KEYSTORE):
        return
    os.makedirs(TOOLCHAIN, exist_ok=True)
    run([
        "keytool", "-genkeypair", "-v",
        "-keystore", KEYSTORE,
        "-storepass", key_pass,
        "-keypass", key_pass,
        "-alias", KEY_ALIAS,
        "-keyalg", "RSA",
        "-keysize", "2048",
        "-validity", "10000",
        "-dname", "CN=DeskPad,O=Local,C=IN",
    ])


def run_core_tests():
    print("\n=== Running pure-Java CoreTests ===")
    if os.path.exists(TEST_OBJ_DIR):
        shutil.rmtree(TEST_OBJ_DIR)
    os.makedirs(TEST_OBJ_DIR, exist_ok=True)

    pure_sources = []
    for sub in ("model", "core"):
        pure_sources.extend(collect_java(os.path.join(ROOT, "src", "com", "deskpad", "offline", sub)))
    pure_sources.append(os.path.join(ROOT, "tests", "CoreTests.java"))

    run(["javac", "-encoding", "UTF-8", "-d", TEST_OBJ_DIR] + pure_sources)
    run(["java", "-cp", TEST_OBJ_DIR, "CoreTests"])


def main():
    if not os.path.exists(ANDROID_JAR):
        print(f"ERROR: missing {ANDROID_JAR}", file=sys.stderr)
        sys.exit(1)

    os.makedirs(BUILD_DIR, exist_ok=True)
    for d in (GEN_DIR, OBJ_DIR):
        if os.path.exists(d):
            shutil.rmtree(d)
        os.makedirs(d, exist_ok=True)

    # 1. Run pure-Java unit tests first!
    run_core_tests()

    # 2. Ensure PNG fallback icons exist
    if not os.path.exists(os.path.join(ROOT, "res", "mipmap-xxhdpi", "ic_launcher.png")):
        run([sys.executable, os.path.join(ROOT, "scripts", "gen_icons.py")])

    # 3. Compile & link resources with aapt2
    print("\n=== Compiling & linking Android resources ===")
    run(["aapt2", "compile", "--dir", os.path.join(ROOT, "res"), "-o", RES_ZIP])
    run([
        "aapt2", "link",
        "-o", UNALIGNED_APK,
        "-I", ANDROID_JAR,
        "--manifest", os.path.join(ROOT, "AndroidManifest.xml"),
        "--java", GEN_DIR,
        "--auto-add-overlay",
        RES_ZIP,
    ])

    # 4. Compile Java sources (targeting Java 11 bytecode for d8)
    print("\n=== Compiling Java sources ===")
    java_files = collect_java(os.path.join(ROOT, "src")) + collect_java(GEN_DIR)
    run([
        "javac",
        "-encoding", "UTF-8",
        "--release", "11",
        "-cp", ANDROID_JAR,
        "-Xlint:deprecation",
        "-d", OBJ_DIR,
    ] + java_files)

    # 5. Dex with d8
    print("\n=== Converting bytecode to DEX with d8 ===")
    class_files = []
    for dp, _, files in os.walk(OBJ_DIR):
        for fn in sorted(files):
            if fn.endswith(".class"):
                class_files.append(os.path.join(dp, fn))
    dex_out = os.path.join(BUILD_DIR, "dex")
    if os.path.exists(dex_out):
        shutil.rmtree(dex_out)
    os.makedirs(dex_out, exist_ok=True)
    run([
        "d8",
        "--release",
        "--min-api", "24",
        "--lib", ANDROID_JAR,
        "--output", dex_out,
    ] + class_files)

    # 6. Inject classes.dex into APK zip
    with zipfile.ZipFile(UNALIGNED_APK, "a", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.write(os.path.join(dex_out, "classes.dex"), "classes.dex")

    # 7. Align APK (4-byte resources.arsc alignment)
    print("\n=== Zipaligning APK ===")
    zipalign_apk(UNALIGNED_APK, ALIGNED_APK)

    # 8. Sign APK (v1 + v2 + v3) & verify
    print("\n=== Signing & verifying APK ===")
    key_pass = load_key_pass()
    ensure_keystore(key_pass)
    if os.path.exists(FINAL_APK):
        os.remove(FINAL_APK)
    run([
        "apksigner", "sign",
        "--ks", KEYSTORE,
        "--ks-pass", f"pass:{key_pass}",
        "--key-pass", f"pass:{key_pass}",
        "--ks-key-alias", KEY_ALIAS,
        "--v1-signing-enabled", "true",
        "--v2-signing-enabled", "true",
        "--v3-signing-enabled", "true",
        "--out", FINAL_APK,
        ALIGNED_APK,
    ])
    run(["apksigner", "verify", "--verbose", FINAL_APK])

    # 9. Verify manifest badging & ZERO INTERNET permission!
    print("\n=== Inspecting APK permissions & badging ===")
    out = subprocess.check_output(["aapt2", "dump", "badging", FINAL_APK], text=True)
    for line in out.splitlines():
        if line.startswith(("package:", "sdkVersion:", "targetSdkVersion:", "application-label:", "uses-permission:")):
            print(" ", line)
    if "android.permission.INTERNET" in out:
        print("ERROR: INTERNET permission detected!", file=sys.stderr)
        sys.exit(2)

    size_kb = os.path.getsize(FINAL_APK) / 1024.0
    print(f"\nSUCCESS: {FINAL_APK} ({size_kb:.1f} KB)")

    # Copy to /sdcard/Download/DeskPad.apk atomically when possible
    try:
        dl_dir = os.path.dirname(DOWNLOAD_APK)
        os.makedirs(dl_dir, exist_ok=True)
        tmp_dl = DOWNLOAD_APK + ".tmp"
        shutil.copy2(FINAL_APK, tmp_dl)
        os.replace(tmp_dl, DOWNLOAD_APK)
        print(f"COPIED:  {DOWNLOAD_APK}")
    except Exception:
        try:
            shutil.copy2(FINAL_APK, DOWNLOAD_APK)
            print(f"COPIED:  {DOWNLOAD_APK}")
        except Exception as e:
            print(f"Note: could not copy to {DOWNLOAD_APK}: {e}")


if __name__ == "__main__":
    main()
