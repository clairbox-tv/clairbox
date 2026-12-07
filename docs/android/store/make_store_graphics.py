#!/usr/bin/env python3
"""Draws the static Google Play graphics of the Clairbox phone app.

    python3 docs/android/store/make_store_graphics.py [--fonts DIR] [--out DIR]

Writes, next to this script by default:

- icon-512.png                    512 x 512, 32-bit, the launcher icon (adaptive icon, visible area), opaque.
- feature-graphic-1024x500.png    1024 x 500, no alpha, English line.
- feature-graphic-1024x500.fr.png 1024 x 500, no alpha, French line.

Needs Python 3 and Pillow (`pip install Pillow`), and the Inter font (SIL Open Font License, https://rsms.me/inter/),
the desktop app's typeface: the static `Inter-*.otf` / `InterDisplay-*.otf` (or `.ttf`) files, found in the usual font
folders or in `--fonts DIR`.

Everything is drawn from the brand tokens below (src/Clairbox.Desktop/App.axaml, android ui/theme/Color.kt) and the mark
of src/Clairbox.Desktop/Assets/clairbox-mark.svg, at 4x and then scaled down, so the output is the same on every system
that has the same Pillow and Inter versions.
"""

from __future__ import annotations

import argparse
import math
import os
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

# Brand tokens (dark theme).
BACKGROUND = (0x11, 0x13, 0x17)
SURFACE = (0x1B, 0x1E, 0x24)
BORDER = (0x32, 0x38, 0x44)
TEXT = (0xF2, 0xF4, 0xF7)
MUTED_TEXT = (0xA3, 0xAA, 0xB5)
ACCENT = (0x4F, 0xB3, 0xFF)
SPARK = (0x3D, 0xD6, 0x8C)
SCREEN = (0x11, 0x13, 0x17)
WHITE = (0xFF, 0xFF, 0xFF)

SUPERSAMPLE = 4

TAGLINES = {
    "": "Set up your TV box from your phone",
    ".fr": "Configurez votre box depuis votre téléphone",
}

# --- The mark, in the 256 x 256 units of clairbox-mark.svg ------------------------------------------------------------

TV_BODY = (40, 60, 216, 180, 22)  # x0, y0, x1, y1, radius
TV_STAND = (100, 196, 156, 210, 7)
# Four-pointed stars: centre, half width, half height, and how far the curve's control point sits from the centre.
BIG_STAR = (124, 120, 42, 42, 7)
SMALL_STAR = (176, 86, 14, 14, 3)


def quad(p0, p1, p2, steps=24):
    """Points of a quadratic Bezier curve, without its first point."""
    return [
        (
            (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t**2 * p2[0],
            (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t**2 * p2[1],
        )
        for t in (i / steps for i in range(1, steps + 1))
    ]


def star_points(star):
    """The sparkle of the mark: `M cx,top Q cx+k,cy-k right,cy Q ... Z` as in the SVG."""
    cx, cy, rx, ry, k = star
    top, right, bottom, left = (cx, cy - ry), (cx + rx, cy), (cx, cy + ry), (cx - rx, cy)
    points = [top]
    points += quad(top, (cx + k, cy - k), right)
    points += quad(right, (cx + k, cy + k), bottom)
    points += quad(bottom, (cx - k, cy + k), left)
    points += quad(left, (cx - k, cy - k), top)
    return points


def draw_mark_content(draw: ImageDraw.ImageDraw, scale: float, dx: float, dy: float) -> None:
    """The TV, its stand and the two sparkles, with mark units mapped by `x * scale + dx`."""

    def box(rect):
        x0, y0, x1, y1, r = rect
        return [x0 * scale + dx, y0 * scale + dy, x1 * scale + dx, y1 * scale + dy], r * scale

    for rect in (TV_BODY, TV_STAND):
        xy, radius = box(rect)
        draw.rounded_rectangle(xy, radius=radius, fill=SCREEN)
    for star, colour in ((BIG_STAR, WHITE), (SMALL_STAR, SPARK)):
        draw.polygon([(x * scale + dx, y * scale + dy) for x, y in star_points(star)], fill=colour)


def draw_mark(size: int) -> Image.Image:
    """The full mark (blue rounded square), `size` px wide, with transparency around the square."""
    big = size * SUPERSAMPLE
    image = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    scale = big / 256
    draw.rounded_rectangle([8 * scale, 8 * scale, 248 * scale, 248 * scale], radius=60 * scale, fill=ACCENT)
    draw_mark_content(draw, scale, 0, 0)
    return image.resize((size, size), Image.LANCZOS)


# --- Play icon -------------------------------------------------------------------------------------------------------


def make_icon(path: Path) -> None:
    """
    The adaptive launcher icon (res/mipmap-anydpi-v26/ic_launcher.xml) as Google Play wants it: the visible 72 x 72 dp
    of the 108 dp canvas, full bleed and opaque (Play rounds the corners itself). The foreground maps mark units to the
    canvas with `x * 0.28 + 18.16`, `y * 0.28 + 16.2` (res/drawable/ic_launcher_foreground.xml).
    """
    size = 512
    big = size * SUPERSAMPLE
    image = Image.new("RGB", (big, big), ACCENT)
    draw = ImageDraw.Draw(image)
    unit = big / 72  # px per dp of the visible area, which starts at 18 dp
    draw_mark_content(draw, 0.28 * unit, (18.16 - 18) * unit, (16.2 - 18) * unit)
    # Google Play asks for a 32-bit PNG: RGBA, every pixel opaque.
    image.resize((size, size), Image.LANCZOS).convert("RGBA").save(path, optimize=True)


# --- Feature graphic -------------------------------------------------------------------------------------------------


def radial_glow(width: int, height: int, centre, radius: float, colour, strength: float) -> Image.Image:
    """A soft round light of `colour` (alpha up to `strength`), as an RGBA layer."""
    glow = Image.new("L", (width, height), 0)
    ImageDraw.Draw(glow).ellipse(
        [centre[0] - radius, centre[1] - radius, centre[0] + radius, centre[1] + radius], fill=int(255 * strength)
    )
    glow = glow.filter(ImageFilter.GaussianBlur(radius / 2.2))
    layer = Image.new("RGBA", (width, height), colour + (0,))
    layer.putalpha(glow)
    return layer


def fit_font(path: Path, text: str, max_width: float, start: int, minimum: int) -> ImageFont.FreeTypeFont:
    for size in range(start, minimum - 1, -1):
        font = ImageFont.truetype(str(path), size)
        if font.getlength(text) <= max_width:
            return font
    raise SystemExit(f"'{text}' does not fit in {max_width:.0f} px")


def make_feature_graphic(path: Path, tagline: str, fonts: dict[str, Path], tagline_size: int) -> None:
    width, height = 1024, 500
    s = SUPERSAMPLE
    W, H = width * s, height * s
    image = Image.new("RGBA", (W, H), BACKGROUND + (255,))

    # Light: a wide, faint blue glow behind the logo and a hint of green to the right, like the mark's spark.
    image.alpha_composite(radial_glow(W, H, (W * 0.5, H * 0.40), 330 * s, ACCENT, 0.16))
    image.alpha_composite(radial_glow(W, H, (W * 0.70, H * 0.30), 150 * s, SPARK, 0.05))

    draw = ImageDraw.Draw(image)

    # Lockup: the mark and the "Clairbox" wordmark, centred.
    mark_size = 132 * s
    gap = 34 * s
    word_font = ImageFont.truetype(str(fonts["display-semibold"]), 96 * s)
    word = "Clairbox"
    word_box = draw.textbbox((0, 0), word, font=word_font, anchor="ls")
    word_width = word_box[2] - word_box[0]
    lockup_width = mark_size + gap + word_width
    left = (W - lockup_width) / 2
    lockup_centre_y = 200 * s

    mark = draw_mark(mark_size)
    shadow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        [left + 6 * s, lockup_centre_y - mark_size / 2 + 14 * s, left + mark_size - 6 * s, lockup_centre_y + mark_size / 2 + 14 * s],
        radius=31 * s,
        fill=(0, 0, 0, 150),
    )
    image.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(16 * s)))
    image.alpha_composite(mark, (int(left), int(lockup_centre_y - mark_size / 2)))

    # Wordmark baseline: optically centred on the mark (cap height of Inter is about 0.73 em).
    cap = 0.727 * 96 * s
    baseline = lockup_centre_y + cap / 2
    draw.text((left + mark_size + gap - word_box[0], baseline), word, font=word_font, fill=TEXT + (255,), anchor="ls")

    # A short hairline, then the line.
    rule_y = 310 * s
    draw.rounded_rectangle([W / 2 - 28 * s, rule_y - 1.5 * s, W / 2 + 28 * s, rule_y + 1.5 * s], radius=1.5 * s, fill=ACCENT + (255,))

    line_font = ImageFont.truetype(str(fonts["text-medium"]), tagline_size * s)
    draw.text((W / 2, 364 * s), tagline, font=line_font, fill=MUTED_TEXT + (255,), anchor="ms")

    image.convert("RGB").resize((width, height), Image.LANCZOS).save(path, optimize=True)


# --- Fonts -----------------------------------------------------------------------------------------------------------

FONT_FILES = {
    "display-semibold": ("InterDisplay-SemiBold", "Inter Display SemiBold", "InterDisplay-Bold"),
    "text-medium": ("Inter-Medium", "Inter Medium", "Inter-Regular"),
}


def font_dirs(extra: str | None) -> list[Path]:
    dirs = [Path(extra)] if extra else []
    home = Path.home()
    dirs += [
        Path("/usr/share/fonts"),
        Path("/usr/local/share/fonts"),
        home / ".local/share/fonts",
        home / ".fonts",
        home / "Library/Fonts",
        Path("/Library/Fonts"),
        Path(os.environ.get("WINDIR", "C:/Windows")) / "Fonts",
        Path(os.environ.get("LOCALAPPDATA", str(home))) / "Microsoft/Windows/Fonts",
    ]
    return [d for d in dirs if d.is_dir()]


def find_fonts(extra: str | None) -> dict[str, Path]:
    files: dict[str, Path] = {}
    for directory in font_dirs(extra):
        for file in sorted(directory.rglob("*")):
            if file.suffix.lower() in (".otf", ".ttf"):
                files.setdefault(file.stem, file)
    found = {}
    for role, names in FONT_FILES.items():
        path = next((files[name] for name in names if name in files), None)
        if path is None:
            sys.exit(f"Inter not found ({names[0]}): install it from https://rsms.me/inter/ or pass --fonts DIR")
        found[role] = path
    return found


def main() -> None:
    here = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--fonts", help="folder with the Inter .otf or .ttf files")
    parser.add_argument("--out", default=str(here), help="output folder (default: next to this script)")
    args = parser.parse_args()

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    fonts = find_fonts(args.fonts)

    make_icon(out / "icon-512.png")

    # One size for both languages, the largest that fits the longest line in 860 px.
    longest = max(TAGLINES.values(), key=len)
    size = fit_font(fonts["text-medium"], longest, 860, start=36, minimum=24).size
    for suffix, tagline in TAGLINES.items():
        make_feature_graphic(out / f"feature-graphic-1024x500{suffix}.png", tagline, fonts, size)

    for name in sorted(p.name for p in out.glob("*.png")):
        with Image.open(out / name) as image:
            print(f"{name}: {image.size[0]} x {image.size[1]}, {image.mode}")


if __name__ == "__main__":
    main()
