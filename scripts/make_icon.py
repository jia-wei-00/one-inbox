"""Builds the adaptive launcher icon from the owner's artwork.

Usage: python -P scripts/make_icon.py docs/brand/icon-source.png app/src/main/res

The source is a 1024px blue tile with the mark (shield, envelope, chat confetti) and "INBOX"
text, on a painted checkerboard. We keep only the mark: for every row we estimate the tile's
background blue from the tile edges, and each pixel's alpha is how far it is from that blue.
The result sits on our own gradient background layer (drawable/ic_launcher_background.xml).
Also writes a white monochrome layer (Android 13 themed icons) and build/icon-preview.png.
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

# The mark's region in the 1024px source (above the "INBOX" text, inside the tile).
MARK_BOX = (290, 180, 760, 735)
# Columns inside the tile but clear of the mark, used to sample the background per row.
BG_COLUMNS = (240, 260, 790, 810)
# Color distance at which a pixel counts as fully part of the mark.
FULL_ALPHA_DISTANCE = 90.0
# Below this distance a pixel is background (the tile has a soft highlight the row estimate misses).
NOISE_DISTANCE = 22.0
# The mark's bounding-box diagonal as a share of the 108dp canvas: inside the 66dp safe circle.
DIAGONAL_SHARE = 66 / 108
DENSITIES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}


def extract_mark(src: Image.Image) -> Image.Image:
    rgb = src.convert("RGB")
    left, top, right, bottom = MARK_BOX
    out = Image.new("RGBA", (right - left, bottom - top))
    px, opx = rgb.load(), out.load()
    for y in range(top, bottom):
        samples = [px[x, y] for x in BG_COLUMNS]
        bg = tuple(sum(c[i] for c in samples) / len(samples) for i in range(3))
        for x in range(left, right):
            r, g, b = px[x, y]
            dist = ((r - bg[0]) ** 2 + (g - bg[1]) ** 2 + (b - bg[2]) ** 2) ** 0.5
            a = max(0.0, min(1.0, (dist - NOISE_DISTANCE) / (FULL_ALPHA_DISTANCE - NOISE_DISTANCE)))
            if a == 0:
                opx[x - left, y - top] = (0, 0, 0, 0)
                continue
            # Un-blend from the background so half-transparent edges keep their true color.
            fg = tuple(max(0, min(255, round(bg[i] + ((r, g, b)[i] - bg[i]) / a))) for i in range(3))
            opx[x - left, y - top] = (*fg, round(a * 255))
    return out.crop(out.getbbox())


def place(mark: Image.Image, size: int) -> Image.Image:
    w, h = mark.size
    scale = DIAGONAL_SHARE * size / (w * w + h * h) ** 0.5
    scaled = mark.resize((max(1, round(w * scale)), max(1, round(h * scale))), Image.LANCZOS)
    canvas = Image.new("RGBA", (size, size))
    canvas.alpha_composite(scaled, ((size - scaled.width) // 2, (size - scaled.height) // 2))
    return canvas


def monochrome(layer: Image.Image) -> Image.Image:
    alpha = layer.getchannel("A")
    white = Image.new("RGBA", layer.size, (255, 255, 255, 0))
    white.putalpha(alpha)
    return white


def preview(fg: Image.Image, path: Path) -> None:
    size = fg.width
    bg = Image.new("RGBA", (size, size))
    draw = ImageDraw.Draw(bg)
    top, mid, bottom = (0x22, 0x7F, 0xC1), (0x18, 0x4B, 0x8A), (0x13, 0x31, 0x71)
    for y in range(size):
        t = y / (size - 1)
        a, b, u = (top, mid, t * 2) if t < 0.5 else (mid, bottom, (t - 0.5) * 2)
        draw.line([(0, y), (size, y)], fill=tuple(round(a[i] + (b[i] - a[i]) * u) for i in range(3)) + (255,))
    bg.alpha_composite(fg)
    # What a circular launcher mask shows: the middle 72 of 108 units.
    inset = round(size * 18 / 108)
    shown = bg.crop((inset, inset, size - inset, size - inset))
    mask = Image.new("L", shown.size)
    ImageDraw.Draw(mask).ellipse((0, 0, shown.width - 1, shown.height - 1), fill=255)
    out = Image.new("RGBA", shown.size, (255, 255, 255, 255))
    out.paste(shown, mask=mask)
    out.save(path)


def main() -> None:
    src_path, res = Path(sys.argv[1]), Path(sys.argv[2])
    mark = extract_mark(Image.open(src_path))
    for density, size in DENSITIES.items():
        out_dir = res / f"mipmap-{density}"
        out_dir.mkdir(parents=True, exist_ok=True)
        layer = place(mark, size)
        layer.save(out_dir / "ic_launcher_foreground.png")
        monochrome(layer).save(out_dir / "ic_launcher_monochrome.png")
    preview_path = Path("build/icon-preview.png")
    preview_path.parent.mkdir(exist_ok=True)
    preview(place(mark, DENSITIES["xxxhdpi"]), preview_path)
    print("wrote icons to", res, "and", preview_path)


if __name__ == "__main__":
    main()
