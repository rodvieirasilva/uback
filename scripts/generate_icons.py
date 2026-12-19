#!/usr/bin/env python3
"""Generate Android launcher mipmap PNGs and Flutter/docs logo assets from a source square image."""

from __future__ import annotations

from pathlib import Path
import sys
from PIL import Image, ImageChops, ImageDraw


ANDROID_MIPMAPS = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}

# Adaptive icons use a 108dp canvas; the artwork must stay inside the ~66dp safe zone.
ADAPTIVE_MIPMAPS = {
    "mipmap-mdpi": 108,
    "mipmap-hdpi": 162,
    "mipmap-xhdpi": 216,
    "mipmap-xxhdpi": 324,
    "mipmap-xxxhdpi": 432,
}
SAFE_ZONE_RATIO = 0.62
BACKGROUND_RGBA = (18, 33, 64, 255)  # UBack navy (#122140)
BACKGROUND_HEX = "#122140"

ADAPTIVE_ICON_XML = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
</adaptive-icon>
"""

ADAPTIVE_ICON_MONOCHROME_XML = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
    <monochrome android:drawable="@mipmap/ic_launcher_monochrome" />
</adaptive-icon>
"""

COLORS_XML = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">""" + BACKGROUND_HEX + """</color>
</resources>
"""


def make_rounded_icon(img: Image.Image, size: int, radius_ratio: float = 0.22) -> Image.Image:
    resized = img.resize((size, size), Image.Resampling.LANCZOS).convert("RGBA")
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    radius = max(1, int(size * radius_ratio))
    draw.rounded_rectangle((0, 0, size - 1, size - 1), radius=radius, fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(resized, (0, 0), mask)
    return out


def make_adaptive_layer(img: Image.Image, size: int, monochrome: bool = False) -> Image.Image:
    """Centers the artwork in the adaptive-icon safe zone on a transparent canvas."""
    inner = max(1, int(size * SAFE_ZONE_RATIO))
    if monochrome:
        rgb = img.convert("RGB")
        diff = ImageChops.difference(
            rgb, Image.new("RGB", rgb.size, BACKGROUND_RGBA[:3])
        ).convert("L")
        mask = diff.point(lambda value: 255 if value > 40 else 0)
        layer = Image.new("RGBA", img.size, (255, 255, 255, 0))
        layer.putalpha(mask)
    else:
        layer = img
    scaled = layer.resize((inner, inner), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.paste(scaled, ((size - inner) // 2, (size - inner) // 2), scaled)
    return canvas


def main() -> int:
    if len(sys.argv) != 2:
        print(f"Usage: {sys.argv[0]} <source_logo_image>", file=sys.stderr)
        return 2

    repo_root = Path(__file__).resolve().parent.parent
    src_path = Path(sys.argv[1])
    img = Image.open(src_path).convert("RGBA")

    # 1. Docs & Flutter assets (512x512 rounded PNG)
    docs_logo = repo_root / "docs" / "logo.png"
    docs_logo.parent.mkdir(parents=True, exist_ok=True)
    make_rounded_icon(img, 512).save(docs_logo, format="PNG", optimize=True)

    flutter_logo = repo_root / "android" / "assets" / "icon" / "uback_logo.png"
    flutter_logo.parent.mkdir(parents=True, exist_ok=True)
    make_rounded_icon(img, 256).save(flutter_logo, format="PNG", optimize=True)

    # 2. Android mipmap launcher icons (full-bleed square for adaptive masks + crisp legacy rounded)
    res_dir = repo_root / "android" / "android" / "app" / "src" / "main" / "res"
    for folder, px in ANDROID_MIPMAPS.items():
        out_dir = res_dir / folder
        out_dir.mkdir(parents=True, exist_ok=True)
        rounded = make_rounded_icon(img, px)
        rounded.save(out_dir / "ic_launcher.png", format="PNG", optimize=True)
        rounded.save(out_dir / "ic_launcher_round.png", format="PNG", optimize=True)

    # 3. Adaptive icon layers + XML (API 26, monochrome on API 33+)
    for folder, px in ADAPTIVE_MIPMAPS.items():
        out_dir = res_dir / folder
        out_dir.mkdir(parents=True, exist_ok=True)
        make_adaptive_layer(img, px).save(
            out_dir / "ic_launcher_foreground.png", format="PNG", optimize=True
        )
        make_adaptive_layer(img, px, monochrome=True).save(
            out_dir / "ic_launcher_monochrome.png", format="PNG", optimize=True
        )

    for qualifier, xml in (("mipmap-anydpi-v26", ADAPTIVE_ICON_XML),
                          ("mipmap-anydpi-v33", ADAPTIVE_ICON_MONOCHROME_XML)):
        out_dir = res_dir / qualifier
        out_dir.mkdir(parents=True, exist_ok=True)
        (out_dir / "ic_launcher.xml").write_text(xml, encoding="utf-8")
        (out_dir / "ic_launcher_round.xml").write_text(xml, encoding="utf-8")

    values_dir = res_dir / "values"
    values_dir.mkdir(parents=True, exist_ok=True)
    (values_dir / "colors.xml").write_text(COLORS_XML, encoding="utf-8")

    print(
        "Generated docs/logo.png, android/assets/icon/uback_logo.png, "
        f"{len(ANDROID_MIPMAPS)} legacy mipmaps and {len(ADAPTIVE_MIPMAPS)} adaptive icon layers."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
