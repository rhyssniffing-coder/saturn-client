#!/usr/bin/env python3
"""Generate the original transparent Saturn sprite used in the cinematic sky.

The ring colour is fixed to ARGB 0xFFD7A94A. Pure Python/Pillow: no Blender,
no stock footage, no native decoders.
"""

from __future__ import annotations

import argparse
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

RING = (215, 169, 74)  # 0xFFD7A94A


def render(size: int) -> Image.Image:
    center = size / 2
    radius = size * 0.18
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))

    glow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow, "RGBA")
    for i in range(18, 0, -1):
        r = radius * (1 + 0.055 * i)
        gd.ellipse([center - r, center - r, center + r, center + r],
                   fill=(*RING, 3 + i))
    canvas.alpha_composite(glow.filter(ImageFilter.GaussianBlur(size * 0.02)))

    rings = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    rd = ImageDraw.Draw(rings, "RGBA")
    for i in range(34):
        spread = 1.22 + i * 0.023
        alpha = 26 if i % 13 in (5, 6) else (118 if i % 2 else 158)
        rx = radius * spread
        ry = rx * 0.29
        rd.ellipse([center - rx, center - ry, center + rx, center + ry],
                   outline=(*RING, alpha), width=max(1, int(radius * 0.022)))
    rings = rings.rotate(-19, center=(center, center), resample=Image.Resampling.BICUBIC)
    canvas.alpha_composite(rings)

    planet = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    low = int(center - radius)
    high = int(center + radius)
    yy, xx = np.mgrid[low:high, low:high]
    dx = (xx - center) / radius
    dy = (yy - center) / radius
    distance = np.sqrt(dx * dx + dy * dy)
    light = np.clip((dx + dy) * 0.5 + 0.5, 0, 1)[..., None]
    color = np.array([242, 204, 210], dtype=np.float32)[None, None, :] * (1 - light) + \
            np.array([70, 78, 120], dtype=np.float32)[None, None, :] * light
    color *= (1 + 0.045 * np.sin(dy * 22))[..., None]
    alpha = np.clip((1 - distance) * radius * 0.45, 0, 1) * 255
    pixels = np.dstack((np.clip(color, 0, 255), alpha)).astype(np.uint8)
    planet.paste(Image.fromarray(pixels, "RGBA"), (low, low))
    canvas.alpha_composite(planet)

    front = rings.copy()
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rectangle([0, int(center + radius * 0.05), size, size], fill=255)
    front.putalpha(Image.composite(front.getchannel("A"), Image.new("L", (size, size), 0), mask))
    canvas.alpha_composite(front)
    return canvas


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True, help="target PNG path")
    parser.add_argument("--size", type=int, default=512)
    args = parser.parse_args()
    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    render(args.size).save(output)
    print(f"Wrote {output} ({args.size}x{args.size})")


if __name__ == "__main__":
    main()
