#!/usr/bin/env python3
"""Make the app's fonts smaller without changing how any character is drawn.

    git archive v0.4.86 app/src/main/res/font | tar -x -C /tmp    # the originals
    pip install fonttools
    scripts/build-fonts.py /tmp/app/src/main/res/font

- The Nerd Font icons are drawn the same in JetBrains Mono Regular and Bold, and nearly all of them in
  Jetendard too, so they go in one font of their own, nerd_icons.ttf, that ui/Fonts.kt falls back to.
- Pretendard keeps the weights the chat uses, 400 to 700.
- Glyphs no character reaches, glyph names and the MATH table are left out: Android doesn't use them.

Jetendard is named .otf so the APK deflates it (androidResources in app/build.gradle.kts).

The fonts whose licenses reserve their names are renamed inside, as the Open Font License asks of
modified versions.
"""
import sys
from concurrent.futures import ProcessPoolExecutor
from io import BytesIO
from pathlib import Path

from fontTools import subset
from fontTools.pens.recordingPen import DecomposingRecordingPen
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/font"

# Original, result, and the name inside the result where the license reserves the original's.
FONTS = [
    ("pretendard_variable.ttf", "pretendard_variable.ttf", "xer Sans P"),
    ("d2coding_regular.ttf", "d2coding_regular.ttf", "xer Mono D"),
    ("d2coding_bold.ttf", "d2coding_bold.ttf", "xer Mono D"),
    ("jetendard_regular.ttf", "jetendard_regular.otf", "xer Mono J"),
    ("jetendard_bold.ttf", "jetendard_bold.otf", "xer Mono J"),
    ("jetbrains_mono.ttf", "nerd_icons.ttf", None),
    ("jetbrains_mono.ttf", "jetbrains_mono.ttf", None),
    ("jetbrains_mono_bold.ttf", "jetbrains_mono_bold.ttf", None),
    ("noto_sans_math.ttf", "noto_sans_math.ttf", None),
    ("noto_sans_symbols.ttf", "noto_sans_symbols.ttf", None),
    ("noto_sans_symbols2.ttf", "noto_sans_symbols2.ttf", None),
]


def icon(cp):
    return 0xE000 <= cp <= 0xF8FF or cp >= 0xF0000


def drawing(font, glyphs, cp):
    name = font.getBestCmap()[cp]
    pen = DecomposingRecordingPen(glyphs)
    glyphs[name].draw(pen)
    return font["hmtx"][name][0], pen.value


def save(font, chars, name, rename=None):
    options = subset.Options(layout_features=["*"], glyph_names=False, notdef_outline=True,
                             name_IDs=["*"], name_languages=["*"], hinting=True, drop_tables=["MATH", "DSIG"])
    cut = subset.Subsetter(options)
    cut.populate(unicodes=chars)
    cut.subset(font)
    if rename:
        for record in font["name"].names:
            if record.nameID in (1, 3, 4, 16, 18, 21):
                record.string = rename
            elif record.nameID in (6, 25):
                record.string = rename.replace(" ", "")
    font.save(OUT / name)
    print(f"{name}: {(OUT / name).stat().st_size / 1e6:.2f} MB")


def shared_icons(originals):
    """The icons JetBrains Mono Regular and Bold draw alike, and how."""
    regular, bold = (TTFont(originals / name) for name in ("jetbrains_mono.ttf", "jetbrains_mono_bold.ttf"))
    drawn, drawn_bold, in_bold = regular.getGlyphSet(), bold.getGlyphSet(), bold.getBestCmap()
    icons = {cp: drawing(regular, drawn, cp) for cp in regular.getBestCmap() if icon(cp) and cp in in_bold}
    return {cp: d for cp, d in icons.items() if drawing(bold, drawn_bold, cp) == d}


def build(originals, icons, source, name, rename):
    font = TTFont(originals / source)
    chars = set(font.getBestCmap())
    if name == "nerd_icons.ttf":
        chars = set(icons)
    elif "mono" in name or "jetendard" in name:
        glyphs = font.getGlyphSet()
        chars = {cp for cp in chars if cp not in icons or drawing(font, glyphs, cp) != icons[cp]}
    elif name == "pretendard_variable.ttf":
        limited, font = instancer.instantiateVariableFont(font, {"wght": (400, 400, 700)}), BytesIO()
        limited.save(font)
        font = TTFont(font)
    save(font, chars, name, rename)


def main(originals):
    icons = shared_icons(originals)
    with ProcessPoolExecutor(3) as pool:
        jobs = [pool.submit(build, originals, icons, *font) for font in FONTS]
        for job in jobs:
            job.result()


if __name__ == "__main__":
    main(Path(sys.argv[1]))
