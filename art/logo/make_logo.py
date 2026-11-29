"""xer's mark: a bold x with a terminal cursor, drawn here so every size comes from one source.

    uv run -q --with pillow python -I art/logo/make_logo.py [repo root]

Writes the adaptive launcher layers (gradient background, white foreground and monochrome),
the white notification icon, and the rounded tiles for the app and README.
"""
import sys
from pathlib import Path

from PIL import Image, ImageColor, ImageDraw

ROOT = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[2]
RES = ROOT / "app/src/main/res"

SS = 4  # supersampling
ADAPTIVE = 108
VIEWPORT = 72

# Rex's warm upper-right glow and cool lower-left edge, with pink off the white strokes.
X_STOPS = (0.0, 0.48, 0.74, 1.0)
Y_STOPS = (0.0, 0.45, 1.0)
COLORS = (
    ("#E36CDA", "#FF661C", "#FF8B14", "#FFC500"),
    ("#B87DFF", "#CA4EB5", "#FDC7DA", "#FF735D"),
    ("#5FC6FF", "#9661ED", "#BC52CE", "#D76AF3"),
)


def blend_positions(size, stops, visible):
    for i in range(size):
        # Extend the nearest edge through the adaptive icon's bleed.
        p = min(1.0, max(0.0, 0.5 + ((i + 0.5) / size - 0.5) / visible))
        j = next(j for j in range(len(stops) - 1) if p <= stops[j + 1])
        t = (p - stops[j]) / (stops[j + 1] - stops[j])
        yield j, t * t * (3 - 2 * t)


def lerp(a, b, t):
    return tuple(v + (w - v) * t for v, w in zip(a, b))


def gradient(size, visible=1.0):
    """Blend horizontally and vertically across the colour mesh."""
    xs = list(blend_positions(size, X_STOPS, visible))
    rows = []
    for colors in COLORS:
        rgb = [ImageColor.getrgb(color) for color in colors]
        rows.append([lerp(rgb[j], rgb[j + 1], t) for j, t in xs])
    pixels = bytearray()
    for j, t in blend_positions(size, Y_STOPS, visible):
        for a, b in zip(rows[j], rows[j + 1]):
            pixels.extend(round(v) for v in lerp(a, b, t))
    return Image.frombytes("RGB", (size, size), bytes(pixels))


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


def white(size, inset):
    img = Image.new("RGBA", (size, size), (255, 255, 255, 0))
    img.putalpha(mark_mask(size, inset))
    return img


def on_tile(size):
    """The white mark on a rounded tile for the app and README."""
    big = size * SS
    mask = Image.new("L", (big, big), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, big - 1, big - 1], radius=round(big * 0.22), fill=255)
    tile = gradient(size)
    tile.putalpha(mask.resize((size, size), Image.LANCZOS))
    tile.alpha_composite(white(size, round(size * 0.18)))
    return tile


def save(img, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, optimize=True)
    print(path.relative_to(ROOT), f"{img.width}x{img.height}")


DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for name, scale in DENSITIES.items():
    # The 108dp layers have a 72dp viewport and a 66dp safe zone for the mark.
    layer = round(ADAPTIVE * scale)
    mark = white(layer, round(layer * 0.30))
    save(gradient(layer, VIEWPORT / ADAPTIVE), RES / f"drawable-{name}/ic_launcher_background.png")
    save(mark, RES / f"drawable-{name}/ic_launcher_foreground.png")
    save(mark, RES / f"drawable-{name}/ic_launcher_monochrome.png")
    # A notification icon is 24dp, white on clear, with 2dp around it.
    n = round(24 * scale)
    save(white(n, round(n * 2 / 24)), RES / f"drawable-{name}/ic_notification.png")
# Shown at 21–72dp in the app.
save(on_tile(288), RES / "drawable-nodpi/xer_mark.png")
save(on_tile(512), ROOT / "art/preview/logo.png")
