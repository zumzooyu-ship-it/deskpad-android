#!/usr/bin/env python3
"""Generate crisp discreet DeskPad fallback PNG launcher icons using pure Python stdlib."""
import math
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def png_bytes(w, h, rgba):
    raw = bytearray()
    for y in range(h):
        raw.append(0)
        start = y * w * 4
        raw.extend(rgba[start:start + w * 4])

    def chunk(tag, data):
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")


def in_round_rect(px, py, x0, y0, x1, y1, r):
    cx = max(x0 + r, min(px, x1 - r))
    cy = max(y0 + r, min(py, y1 - r))
    return (px - cx) ** 2 + (py - cy) ** 2 <= r * r


def blend(dst, r, g, b, a):
    if a <= 0:
        return dst
    dr, dg, db, da = dst
    sa = a / 255.0
    inv = 1.0 - sa
    oa = sa + (da / 255.0) * inv
    if oa <= 0:
        return (0, 0, 0, 0)
    nr = int((r * sa + dr * (da / 255.0) * inv) / oa)
    ng = int((g * sa + dg * (da / 255.0) * inv) / oa)
    nb = int((b * sa + db * (da / 255.0) * inv) / oa)
    return (nr, ng, nb, int(oa * 255))


def render_icon(size, is_round):
    rgba = bytearray(size * size * 4)
    # 2x2 supersampling for crisp anti-aliased edges
    for y in range(size):
        for x in range(size):
            ar = ag = ab = aa = 0
            for sy in (0.25, 0.75):
                for sx in (0.25, 0.75):
                    nx = (x + sx) / size * 108.0
                    ny = (y + sy) / size * 108.0
                    if is_round:
                        if (nx - 54.0) ** 2 + (ny - 54.0) ** 2 > 50.0 ** 2:
                            continue
                    else:
                        if not in_round_rect(nx, ny, 4, 4, 104, 104, 22):
                            continue
                    c = (30, 41, 59, 255)  # #1E293B
                    # Subtle wave
                    wave_y = 66.0 - 9.0 * math.sin(math.pi * nx / 108.0)
                    if ny >= wave_y:
                        c = (51, 65, 85, 255)  # #334155
                    # Neutral notepad card
                    if in_round_rect(nx, ny, 28, 25, 80, 86, 6):
                        c = (255, 255, 255, 255)
                        # Soft note lines
                        if in_round_rect(nx, ny, 37, 46, 71, 50.5, 2.2):
                            c = (203, 213, 225, 255)
                        elif in_round_rect(nx, ny, 37, 58, 63, 62.5, 2.2):
                            c = (203, 213, 225, 255)
                        elif in_round_rect(nx, ny, 37, 70, 56, 74.5, 2.2):
                            c = (203, 213, 225, 255)
                        # Subtle sky dot accent
                        if (nx - 67.5) ** 2 + (ny - 72.2) ** 2 <= 4.3 ** 2:
                            c = (14, 165, 233, 255)
                    # Top binding clip
                    if in_round_rect(nx, ny, 39, 20, 69, 32, 3.5):
                        c = (100, 116, 139, 255)
                    ar += c[0]
                    ag += c[1]
                    ab += c[2]
                    aa += c[3]
            idx = (y * size + x) * 4
            if aa > 0:
                rgba[idx] = ar // 4
                rgba[idx + 1] = ag // 4
                rgba[idx + 2] = ab // 4
                rgba[idx + 3] = aa // 4
    return png_bytes(size, size, rgba)


def main():
    densities = {
        "mdpi": 48,
        "hdpi": 72,
        "xhdpi": 96,
        "xxhdpi": 144,
        "xxxhdpi": 192,
    }
    for d, px in densities.items():
        out_dir = os.path.join(ROOT, "res", f"mipmap-{d}")
        os.makedirs(out_dir, exist_ok=True)
        for name, is_round in [("ic_launcher.png", False), ("ic_launcher_round.png", True)]:
            path = os.path.join(out_dir, name)
            with open(path, "wb") as f:
                f.write(render_icon(px, is_round))
            print(f"wrote {path} ({px}x{px})")


if __name__ == "__main__":
    main()
