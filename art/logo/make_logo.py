"""xer's mark: a bold x with a terminal cursor, drawn here so every size comes from one source.

    python3 art/logo/make_logo.py [repo root]

Writes the launcher icon (adaptive foreground and monochrome), the notification icon, the mark the
app shows in its header and welcome, and the README logo. Needs Pillow.
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[2]
RES = ROOT / "app/src/main/res"

BACKGROUND = (14, 26, 36, 255)  # ic_launcher_background.xml: #FF0E1A24
TOP = (56, 225, 200)  # teal
BOTTOM = (138, 108, 255)  # violet
SS = 4  # supersampling


def gradient(size):
    """A top-left to bottom-right blend from TOP to BOTTOM."""
    g = Image.new("RGBA", (size, size))
    px = g.load()
    for y in range(size):
        for x in range(size):
            t = (x + y) / (2 * (size - 1))
            px[x, y] = tuple(round(a + (b - a) * t) for a, b in zip(TOP, BOTTOM)) + (255,)
    return g


def mark_mask(size, inset):
    """The x and the cursor as an alpha mask, filling the square [inset, size - inset]."""
    big = size * SS
    m = Image.new("L", (big, big), 0)
    d = ImageDraw.Draw(m)
    lo, hi = inset * SS, (size - inset) * SS
    span = hi - lo
    w = round(span * 0.17)  # stroke width
    r = w // 2
    # The x sits up and left, leaving the cursor its corner.
    x0, y0 = lo + r, lo + r
    x1, y1 = lo + round(span * 0.70), lo + round(span * 0.70)
    for a, b in (((x0, y0), (x1, y1)), ((x0, y1), (x1, y0))):
        d.line([a, b], fill=255, width=w)
        for cx, cy in (a, b):
            d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=255)
    # The cursor: a block under the line, as a terminal shows it.
    cw, ch = round(span * 0.24), round(span * 0.11)
    cx1, cy1 = hi, hi
    d.rounded_rectangle([cx1 - cw, cy1 - ch, cx1, cy1], radius=ch // 3, fill=255)
    return m.resize((size, size), Image.LANCZOS)


def colored(size, inset):
    img = gradient(size)
    img.putalpha(mark_mask(size, inset))
    return img


def white(size, inset):
    img = Image.new("RGBA", (size, size), (255, 255, 255, 0))
    img.putalpha(mark_mask(size, inset))
    return img


def on_tile(size):
    """The mark on the launcher background, rounded, for the README."""
    big = size * SS
    tile = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    ImageDraw.Draw(tile).rounded_rectangle([0, 0, big - 1, big - 1], radius=round(big * 0.22), fill=BACKGROUND)
    tile = tile.resize((size, size), Image.LANCZOS)
    tile.alpha_composite(colored(size, round(size * 0.22)))
    return tile


def save(img, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, optimize=True)
    print(path.relative_to(ROOT), f"{img.width}x{img.height}")


DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for name, scale in DENSITIES.items():
    # An adaptive icon is 108dp, of which the middle 66dp always shows.
    fg = round(108 * scale)
    save(colored(fg, round(fg * 0.30)), RES / f"drawable-{name}/ic_launcher_foreground.png")
    save(white(fg, round(fg * 0.30)), RES / f"drawable-{name}/ic_launcher_monochrome.png")
    # A notification icon is 24dp, white on clear, with 2dp around it.
    n = round(24 * scale)
    save(white(n, round(n * 2 / 24)), RES / f"drawable-{name}/ic_notification.png")
# Shown at up to 72dp in the app.
save(colored(288, 0), RES / "drawable-nodpi/xer_mark.png")
save(on_tile(512), ROOT / "art/preview/logo.png")
