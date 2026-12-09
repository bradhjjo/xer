"""xer's F·Glass icon, drawn here so every size comes from one source.

    uv run -q --with pillow python -I art/logo/make_logo.py [repo root]

Writes the adaptive launcher layers, the white notification icon, and the
rounded tiles for the app and README.
"""
import sys
from math import hypot
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[2]
RES = ROOT / "app/src/main/res"

SS = 4  # supersampling
ADAPTIVE = 108
VIEWPORT = 72
TOP = (58, 58, 70)
BASE = (16, 16, 20)
CURSOR = (255, 102, 28)
X_BOTTOM = (201, 201, 214)


def lerp(a, b, t):
    return tuple(round(v + (w - v) * t) for v, w in zip(a, b))


def gradient(size, viewport):
    """The light is centered at the top of the visible tile, with its edge extended into the bleed."""
    edge = (size - viewport) / 2
    pixels = bytearray()
    for y in range(size):
        dy = min(viewport, max(0, y + 0.5 - edge))
        for x in range(size):
            dx = min(viewport / 2, abs(x + 0.5 - size / 2))
            pixels.extend(lerp(TOP, BASE, min(1, hypot(dx, dy) / (viewport * 0.9))))
    return Image.frombytes("RGB", (size, size), bytes(pixels))


def mark(size, scale, left, top, *, monochrome=False):
    """Draw the reference X and cursor, with a uniform scale in both axes."""
    big = size * SS
    unit = scale * SS

    def box(x, y, width, height):
        return ((left + x * scale) * SS, (top + y * scale) * SS,
                (left + (x + width) * scale) * SS, (top + (y + height) * scale) * SS)

    strokes = Image.new("L", (big, big))
    draw = ImageDraw.Draw(strokes)
    opacity = 255 if monochrome else round(0.92 * 255)
    for start_x, end_x in ((30, 66), (66, 30)):
        start = ((left + start_x * scale) * SS, (top + 30 * scale) * SS)
        end = ((left + end_x * scale) * SS, (top + 66 * scale) * SS)
        draw.line([start, end], fill=opacity, width=round(11 * unit))
        for x, y in ((start_x, 30), (end_x, 66)):
            draw.ellipse(box(x - 5.5, y - 5.5, 11, 11), fill=opacity)

    cursor = Image.new("L", (big, big))
    ImageDraw.Draw(cursor).rounded_rectangle(box(70, 72, 16, 7), radius=2 * unit, fill=255)

    def layer(color, mask):
        img = Image.new("RGBA", (size, size), color)
        img.putalpha(mask.resize((size, size), Image.Resampling.LANCZOS))
        return img

    white = (255, 255, 255)
    if monochrome:
        result = layer(white, strokes)
        result.alpha_composite(layer(white, cursor))
        return result

    glow = Image.new("L", (big, big))
    ImageDraw.Draw(glow).rounded_rectangle(box(68, 72, 20, 8), radius=3 * unit, fill=round(0.9 * 255))
    result = layer(CURSOR, glow.filter(ImageFilter.GaussianBlur(4 * unit)))
    x_mark = Image.new("RGBA", (size, size))
    rows = ImageDraw.Draw(x_mark)
    for y in range(size):
        fraction = (y + 0.5 - top - 24.5 * scale) / (47 * scale)
        rows.line([(0, y), (size - 1, y)], fill=lerp(white, X_BOTTOM, min(1, max(0, fraction))))
    x_mark.putalpha(strokes.resize((size, size), Image.Resampling.LANCZOS))
    result.alpha_composite(x_mark)
    result.alpha_composite(layer(CURSOR, cursor))
    return result


def on_tile(size):
    """The full rounded reference tile for the app and README."""
    big = size * SS
    unit = big / ADAPTIVE
    mask = Image.new("L", (big, big))
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, big - 1, big - 1], radius=26 * unit, fill=255)
    tile = gradient(size, size).convert("RGBA")
    tile.alpha_composite(mark(size, size / ADAPTIVE, 0, 0))
    rim_mask = Image.new("L", (big, big))
    # Pillow draws inward, so the outer edge is half the stroke width outside the reference path.
    inset = 0.25 * unit
    ImageDraw.Draw(rim_mask).rounded_rectangle(
        [inset, inset, big - 1 - inset, big - 1 - inset],
        radius=25.75 * unit, outline=round(0.14 * 255), width=round(1.5 * unit),
    )
    rim = Image.new("RGBA", (size, size), "white")
    rim.putalpha(rim_mask.resize((size, size), Image.Resampling.LANCZOS))
    tile.alpha_composite(rim)
    tile.putalpha(mask.resize((size, size), Image.Resampling.LANCZOS))
    return tile


def save(img, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, optimize=True)
    print(path.relative_to(ROOT), f"{img.width}x{img.height}")


DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for name, density in DENSITIES.items():
    # Fit the tile to the 72dp viewport. The mark then sits inside the 66dp safe zone.
    layer = round(ADAPTIVE * density)
    viewport = layer * VIEWPORT / ADAPTIVE
    inset = (layer - viewport) / 2
    scale = viewport / ADAPTIVE
    save(gradient(layer, viewport), RES / f"drawable-{name}/ic_launcher_background.png")
    save(mark(layer, scale, inset, inset), RES / f"drawable-{name}/ic_launcher_foreground.png")
    save(mark(layer, scale, inset, inset, monochrome=True), RES / f"drawable-{name}/ic_launcher_monochrome.png")

    # Fit the same mark to a 24dp notification icon with at least 2dp of clear space.
    n = round(24 * density)
    scale = n * (20 / 24) / (86 - 24.5)
    left = n / 2 - (24.5 + 86) / 2 * scale
    top = n / 2 - (24.5 + 79) / 2 * scale
    save(mark(n, scale, left, top, monochrome=True), RES / f"drawable-{name}/ic_notification.png")

# Shown at 21–72dp in the app.
save(on_tile(288), RES / "drawable-nodpi/xer_mark.png")
save(on_tile(512), ROOT / "art/preview/logo.png")
