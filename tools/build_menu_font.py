#!/usr/bin/env python3
"""Build the cinematic menu's display font atlas from the bundled TTF.

The generated atlas uses the same MSDF-layout JSON/PNG pair as the existing
Inter fonts, so the pure-Java TextRenderer can load it without any runtime
font decoding. The distance field is generated with OpenCV; each channel holds
the same signed distance, which the median-of-RGB text shader accepts.
"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import cv2
import numpy as np
from fontTools.ttLib import TTFont
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_TTF = ROOT / "src/main/resources/assets/saturnclient/fc27/fonts/HitmarkerNormal-Bold.ttf"
DEFAULT_OUT = ROOT / "src/main/resources/assets/saturnclient/fonts"

FONT_SIZE = 64
DISTANCE_RANGE = 4
CELL = 128
COLUMNS = 16
SUPERSAMPLE = 4
BASELINE_Y = 88
PADDING = 16

EXTRA_CODEPOINTS = (0x2026, 0x2018, 0x2019, 0x201C, 0x201D)


def metrics(font: TTFont) -> tuple[float, float, float]:
    units = font["head"].unitsPerEm
    hhea = font["hhea"]
    ascender = -hhea.ascent / units
    descender = -hhea.descent / units
    line_height = (hhea.ascent - hhea.descent + hhea.lineGap) / units
    return ascender, descender, line_height


def distance_field(glyph: Image.Image) -> np.ndarray:
    mask = np.asarray(glyph, dtype=np.float32) / 255.0
    inside = (mask >= 0.5).astype(np.uint8)
    outside_dist = cv2.distanceTransform(inside, cv2.DIST_L2, 5)
    inside_dist = cv2.distanceTransform(1 - inside, cv2.DIST_L2, 5)
    signed = (outside_dist - inside_dist) / SUPERSAMPLE
    field = np.clip(0.5 + signed / (2 * DISTANCE_RANGE), 0.0, 1.0)
    return cv2.resize(field, (CELL, CELL), interpolation=cv2.INTER_AREA)


def build(ttf_path: Path, output_dir: Path, name: str) -> tuple[Path, Path]:
    font_tools = TTFont(str(ttf_path))
    ascender, descender, line_height = metrics(font_tools)
    pil_font = ImageFont.truetype(str(ttf_path), FONT_SIZE)
    hi_font = ImageFont.truetype(str(ttf_path), FONT_SIZE * SUPERSAMPLE)

    codepoints = [cp for cp in range(32, 127)] + list(EXTRA_CODEPOINTS)
    rows = math.ceil(len(codepoints) / COLUMNS)
    atlas_w = COLUMNS * CELL
    atlas_h = rows * CELL
    atlas = np.full((atlas_h, atlas_w, 4), 255, dtype=np.uint8)
    glyph_data: list[dict] = []

    for index, codepoint in enumerate(codepoints):
        character = chr(codepoint)
        box = pil_font.getbbox(character, anchor="ls")
        advance = pil_font.getlength(character) / FONT_SIZE
        glyph: dict = {"unicode": codepoint, "advance": advance}

        if box[2] > box[0] and box[3] > box[1]:
            col = index % COLUMNS
            row = index // COLUMNS
            # The high-resolution mask is one cell wide. Draw in cell-local
            # coordinates; atlas column offsets are applied only to the bounds.
            local_x = PADDING - box[0]
            local_y = BASELINE_Y

            high = Image.new("L", (CELL * SUPERSAMPLE, CELL * SUPERSAMPLE), 0)
            ImageDraw.Draw(high).text(
                (local_x * SUPERSAMPLE, local_y * SUPERSAMPLE),
                character,
                font=hi_font,
                fill=255,
                anchor="ls",
            )
            field = distance_field(high)
            channel = np.rint(field * 255).astype(np.uint8)
            tile = atlas[row * CELL:(row + 1) * CELL, col * CELL:(col + 1) * CELL]
            tile[:, :, 0] = channel
            tile[:, :, 1] = channel
            tile[:, :, 2] = channel

            left = col * CELL + local_x + box[0]
            right = col * CELL + local_x + box[2]
            top = row * CELL + local_y + box[1]
            bottom = row * CELL + local_y + box[3]
            glyph["planeBounds"] = {
                "left": box[0] / FONT_SIZE,
                "top": box[1] / FONT_SIZE,
                "right": box[2] / FONT_SIZE,
                "bottom": box[3] / FONT_SIZE,
            }
            glyph["atlasBounds"] = {
                "left": left + 0.5,
                "top": top + 0.5,
                "right": right + 0.5,
                "bottom": bottom + 0.5,
            }

        glyph_data.append(glyph)

    output_dir.mkdir(parents=True, exist_ok=True)
    png_path = output_dir / f"{name}-msdf.png"
    json_path = output_dir / f"{name}-msdf.json"
    Image.fromarray(atlas, "RGBA").save(png_path, optimize=True)
    document = {
        "atlas": {
            "type": "msdf",
            "distanceRange": DISTANCE_RANGE,
            "distanceRangeMiddle": 0,
            "size": FONT_SIZE,
            "width": atlas_w,
            "height": atlas_h,
            "yOrigin": "top",
        },
        "metrics": {
            "emSize": 1,
            "lineHeight": line_height,
            "ascender": ascender,
            "descender": descender,
            "underlineY": descender * 0.5,
            "underlineThickness": 0.07,
        },
        "glyphs": glyph_data,
        "kerning": [],
    }
    json_path.write_text(json.dumps(document, separators=(",", ":")), encoding="utf-8")
    return png_path, json_path


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--font", type=Path, default=DEFAULT_TTF)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--name", default="hitmarker-bold")
    args = parser.parse_args()
    png, json_file = build(args.font, args.output, args.name)
    print(f"Wrote {png} and {json_file}")


if __name__ == "__main__":
    main()
