"""Generates the Hermes client icons (same as the phone's adaptive launcher icon).

Renders the 108x108 adaptive-icon canvas (full-bleed tile + 'H' path from ic_fg.xml) and crops the central
72x72 safe zone. Output: desktop/src/main/resources/hermes_{dark,light}_<n>.png (n = 16..256) and
desktop/icons/hermes.ico (dark variant, PNG-in-ICO). Run: python -I scripts/make_icons.py
"""
import io
import os
import struct
from PIL import Image, ImageDraw

SIZES = (16, 32, 48, 64, 128, 256)
# M35,31h10v18h18v-18h10v46h-10v-19h-18v19h-10z
H = [(35, 31), (45, 31), (45, 49), (63, 49), (63, 31), (73, 31), (73, 77), (63, 77), (63, 58), (45, 58), (45, 77), (35, 77)]
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "desktop", "src", "main", "resources")
ICO = os.path.join(ROOT, "desktop", "icons", "hermes.ico")


def render(n, bg, fg):
    k = 8 * n  # supersampled canvas for the 72 unit safe zone
    s = k / 72.0
    img = Image.new("RGB", (k, k), bg)
    ImageDraw.Draw(img).polygon([((x - 18) * s, (y - 18) * s) for x, y in H], fill=fg)
    return img.resize((n, n), Image.LANCZOS).convert("RGBA")


def main():
    os.makedirs(RES, exist_ok=True)
    os.makedirs(os.path.dirname(ICO), exist_ok=True)
    variants = {"dark": ((0, 0, 0), (255, 255, 255)), "light": ((255, 255, 255), (0, 0, 0))}
    pngs = {}
    for name, (bg, fg) in variants.items():
        for n in SIZES:
            im = render(n, bg, fg)
            im.save(os.path.join(RES, "hermes_%s_%d.png" % (name, n)))
            if name == "dark":
                b = io.BytesIO(); im.save(b, "PNG"); pngs[n] = b.getvalue()
    out = struct.pack("<HHH", 0, 1, len(SIZES))
    off = 6 + 16 * len(SIZES)
    for n in SIZES:
        out += struct.pack("<BBBBHHII", n % 256, n % 256, 0, 0, 1, 32, len(pngs[n]), off)
        off += len(pngs[n])
    with open(ICO, "wb") as f:
        f.write(out + b"".join(pngs[n] for n in SIZES))


main()
