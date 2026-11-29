#!/usr/bin/env python3
"""Software-rendered rainy bus-stop loop for the Saturn Client cinematic menu.

This is an original 2.5D animation, not a ripped video and not a Blender render.
It is intended for machines where Blender is unavailable: the output is a plain
60 fps frame sequence that the Java client streams without native decoders.
"""

from __future__ import annotations

import argparse
import math
import random
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

TOP = np.array([10, 16, 32], dtype=np.float32)
HORIZON_SKY = np.array([42, 52, 68], dtype=np.float32)
ROAD_TOP = np.array([27, 31, 40], dtype=np.float32)
ROAD_BOTTOM = np.array([11, 13, 19], dtype=np.float32)
WARM = np.array([255, 186, 96], dtype=np.float32)
GOLD = np.array([255, 215, 132], dtype=np.float32)
PINK = np.array([226, 164, 178], dtype=np.float32)
FROST = np.array([198, 214, 230], dtype=np.float32)


def vertical_gradient(width: int, height: int, horizon: int) -> np.ndarray:
    frame = np.empty((height, width, 3), dtype=np.float32)
    for y in range(height):
        if y < horizon:
            t = y / max(1, horizon)
            frame[y] = TOP * (1 - t) + HORIZON_SKY * t
        else:
            t = (y - horizon) / max(1, height - horizon)
            frame[y] = ROAD_TOP * (1 - t) + ROAD_BOTTOM * t
    return frame


def radial(width: int, height: int, cx: float, cy: float, sx: float, sy: float,
           color: np.ndarray) -> np.ndarray:
    yy = (np.arange(height, dtype=np.float32)[:, None] - cy) / sy
    xx = (np.arange(width, dtype=np.float32)[None, :] - cx) / sx
    falloff = np.exp(-(xx * xx + yy * yy))[:, :, None]
    return falloff * color[None, None, :]


def polygon_mask(width: int, height: int, points: list[tuple[int, int]]) -> np.ndarray:
    mask = Image.new("L", (width, height), 0)
    ImageDraw.Draw(mask).polygon(points, fill=255)
    return np.asarray(mask, dtype=np.float32) / 255.0


def add_layer(base: np.ndarray, layer: np.ndarray, gain: float = 1.0) -> None:
    np.add(base, layer * gain, out=base, casting="unsafe")
    np.clip(base, 0, 255, out=base)


def sky_noise(width: int, height: int, horizon: int) -> np.ndarray:
    rng = np.random.default_rng(41)
    small = rng.normal(0, 1, (max(8, height // 16), max(8, width // 16))).astype(np.float32)
    cloud = Image.fromarray(np.uint8(np.clip(small * 28 + 128, 0, 255)), "L")
    cloud = cloud.resize((width, height), Image.Resampling.BICUBIC).filter(ImageFilter.GaussianBlur(24))
    noise = (np.asarray(cloud, dtype=np.float32) - 128) / 128.0
    mask = np.zeros((height, width, 1), dtype=np.float32)
    mask[:horizon] = 1.0
    return noise[:, :, None] * mask * np.array([7, 10, 17], dtype=np.float32)[None, None, :]


def static_scene(width: int, height: int) -> tuple[Image.Image, np.ndarray, dict]:
    horizon = int(height * 0.60)
    base = vertical_gradient(width, height, horizon)
    add_layer(base, sky_noise(width, height, horizon))

    lamp_x = int(width * 0.67)
    lamp_y = int(height * 0.28)
    add_layer(base, radial(width, height, lamp_x, lamp_y, width * 0.14, height * 0.22, WARM) * 0.30)
    add_layer(base, radial(width, height, width * 0.18, horizon - height * 0.03,
                           width * 0.12, height * 0.10, PINK) * 0.18)

    image = Image.fromarray(np.uint8(base), "RGB")
    draw = ImageDraw.Draw(image, "RGBA")

    rng = random.Random(7)
    x = -40
    while x < width + 40:
        bw = rng.randint(70, 150)
        bh = rng.randint(45, 155)
        top = horizon - bh
        draw.rectangle([x, top, x + bw, horizon + 6], fill=(10, 16, 30, 235))
        for _ in range(rng.randint(3, 12)):
            wx = rng.randint(x + 8, max(x + 8, x + bw - 10))
            wy = rng.randint(top + 8, horizon - 10)
            tint = rng.choice([(255, 186, 96, 90), (226, 164, 178, 70), (198, 214, 230, 45)])
            draw.rectangle([wx, wy, wx + 3, wy + 5], fill=tint)
        x += bw + rng.randint(8, 28)

    road = polygon_mask(width, height, [
        (int(width * 0.30), horizon), (int(width * 0.70), horizon),
        (width, height), (0, height),
    ])
    ground = image.copy()
    gd = ImageDraw.Draw(ground, "RGBA")
    for y in range(horizon + 18, height, max(18, (height - horizon) // 22)):
        t = (y - horizon) / max(1, height - horizon)
        center = width * 0.5 + math.sin(t * 3.1) * width * 0.012
        dash = 10 + 42 * t
        half = 2 + 13 * t
        gd.polygon([
            (center - half, y), (center + half, y),
            (center + half * 0.7, y + dash), (center - half * 0.7, y + dash),
        ], fill=(255, 215, 132, int(18 + 52 * t)))
    for edge in (0.30, 0.70):
        gd.line([(width * edge, horizon), (0 if edge < 0.5 else width, height)],
                fill=(226, 164, 178, 34), width=max(1, width // 900))
    for _ in range(16):
        py = rng.randint(int(height * 0.72), height - 12)
        px = rng.randint(int(width * 0.08), int(width * 0.92))
        pw = rng.randint(int(width * 0.03), int(width * 0.14))
        ph = rng.randint(3, 12)
        gd.ellipse([px, py, px + pw, py + ph], fill=(198, 214, 230, rng.randint(8, 22)))
    image = Image.composite(ground, image, Image.fromarray(np.uint8(road * 255), "L"))

    draw = ImageDraw.Draw(image, "RGBA")
    sx = int(width * 0.09)
    sw = int(width * 0.31)
    top = int(height * 0.39)
    bottom = int(height * 0.755)

    draw.polygon([
        (sx - 12, top + 24), (sx + sw + 18, top + 24),
        (sx + sw, top + 4), (sx + 4, top + 4),
    ], fill=(12, 18, 32, 250))
    draw.line([(sx + 4, top + 5), (sx + sw, top + 5)], fill=(255, 215, 132, 70), width=2)
    draw.rectangle([sx + 8, top + 24, sx + sw - 8, bottom], fill=(20, 30, 48, 108))
    for offset in (0.16, 0.50, 0.84):
        px = int(sx + sw * offset)
        draw.rectangle([px - 3, top + 24, px + 3, bottom], fill=(8, 12, 22, 230))
        draw.line([(px + 2, top + 26), (px + 2, bottom)], fill=(255, 215, 132, 28), width=1)
    for offset in (0.06, 0.32, 0.68):
        px = int(sx + sw * offset)
        draw.line([(px, top + 32), (px + int(sw * 0.14), bottom - 30)],
                  fill=(198, 214, 230, 16), width=max(1, width // 600))
    draw.rectangle([sx + 18, bottom - 54, sx + sw - 24, bottom - 46], fill=(9, 13, 24, 220))
    draw.rectangle([sx + 26, bottom - 46, sx + sw - 32, bottom - 34], fill=(14, 20, 34, 200))

    ax = int(sx + sw * 0.60)
    ay = int(top + 48)
    aw = int(sw * 0.30)
    ah = int((bottom - top) * 0.52)
    draw.rounded_rectangle([ax, ay, ax + aw, ay + ah], radius=10,
                           fill=(13, 18, 34, 245), outline=(226, 164, 178, 110), width=2)
    draw.ellipse([ax + aw * 0.24, ay + ah * 0.12, ax + aw * 0.76, ay + ah * 0.42],
                 fill=(226, 164, 178, 72))
    draw.polygon([
        (ax + aw * 0.42, ay + ah * 0.34), (ax + aw * 0.58, ay + ah * 0.34),
        (ax + aw * 0.70, ay + ah * 0.92), (ax + aw * 0.30, ay + ah * 0.92),
    ], fill=(9, 13, 26, 235))
    for i in range(5):
        ly = int(ay + ah * (0.48 + i * 0.085))
        draw.line([(ax + aw * 0.18, ly), (ax + aw * (0.46 + (i % 2) * 0.16), ly - 8)],
                  fill=(226, 164, 178, 46), width=2)

    draw.rectangle([sx + 22, top + 42, sx + 74, top + 96], fill=(10, 15, 28, 230),
                   outline=(255, 215, 132, 40), width=1)
    for i in range(6):
        ly = top + 50 + i * 7
        draw.line([(sx + 28, ly), (sx + 66 - (i % 3) * 8, ly)], fill=(198, 214, 230, 42), width=1)

    px = lamp_x
    draw.rectangle([px - 5, lamp_y + 12, px + 5, height], fill=(8, 12, 21, 250))
    draw.line([(px + 2, lamp_y + 14), (px + 2, height)], fill=(255, 215, 132, 28), width=1)
    draw.polygon([(px - 34, lamp_y + 14), (px + 34, lamp_y + 14),
                  (px + 20, lamp_y + 4), (px - 20, lamp_y + 4)],
                 fill=(12, 17, 29, 250))
    draw.ellipse([px - 13, lamp_y + 10, px + 13, lamp_y + 20], fill=(255, 215, 132, 210))

    reflection = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    rd = ImageDraw.Draw(reflection, "RGBA")
    for i in range(11):
        spread = 12 + i * 7
        alpha = max(4, 44 - i * 4)
        rd.ellipse([px - spread, lamp_y + 60 + i * 42,
                    px + spread, lamp_y + 118 + i * 46], fill=(255, 186, 96, alpha))
    for i in range(7):
        rd.ellipse([ax - 8 - i * 3, ay + ah - 20 + i * 56,
                    ax + aw + 8 + i * 3, ay + ah + 42 + i * 60], fill=(226, 164, 178, 24 - i * 3))
    reflection = reflection.filter(ImageFilter.GaussianBlur(max(4, width // 180)))

    vignette = np.zeros((height, width, 1), dtype=np.float32)
    yy = (np.arange(height, dtype=np.float32) / height - 0.5) * 2
    xx = (np.arange(width, dtype=np.float32) / width - 0.5) * 2
    vignette = np.clip((xx[None, :] ** 2 + yy[:, None] ** 2) * 0.20, 0, 0.32)[:, :, None]

    return image, reflection, {
        "horizon": horizon,
        "lamp": (px, lamp_y),
        "poster": (ax, ay, aw, ah),
        "shelter": (sx, sw, top, bottom),
        "vignette": vignette,
        "warm_glow": radial(width, height, px, lamp_y, width * 0.055, height * 0.10, WARM),
        "poster_glow": radial(width, height, ax + aw / 2, ay + ah / 2,
                              aw * 1.2, ah * 0.9, PINK),
    }


def rain_drops(width: int, height: int, count: int, duration: float) -> list[tuple]:
    rng = random.Random(91)
    drops = []
    for _ in range(count):
        depth = rng.random()
        loops = rng.choice((2, 3, 4))
        speed = height * loops / duration
        drops.append((
            rng.random() * width,
            rng.random() * height,
            speed,
            6 + depth * 16 + rng.random() * 8,
            0.35 + depth * 0.65,
            rng.choice((FROST, PINK, WARM)) if depth > 0.75 else FROST,
        ))
    return drops


def draw_rain(base: Image.Image, drops: list[tuple], phase: float, width: int, height: int) -> Image.Image:
    layer = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer, "RGBA")
    drift = math.sin(phase * math.tau) * width * 0.002
    for x0, y0, speed, length, depth, color in drops:
        y = (y0 + phase * speed) % height
        x = (x0 + drift) % width
        tint = tuple(int(c) for c in color)
        alpha = int(12 + depth * 28)
        draw.line([(x, y), (x - length * 0.22, y + length)], fill=(*tint, alpha), width=1)
    base.alpha_composite(layer)
    return base


def ambient_frames(args: argparse.Namespace, static: Image.Image, reflection: Image.Image,
                   meta: dict, drops: list[tuple]) -> None:
    out = Path(args.output) / "frames"
    out.mkdir(parents=True, exist_ok=True)
    width, height = static.size
    duration = args.ambient_frames / args.fps
    base = np.asarray(static, dtype=np.float32)

    for index in range(args.ambient_frames):
        phase = index / args.ambient_frames
        flicker = 1 + 0.035 * math.sin(phase * math.tau * 7) + 0.018 * math.sin(phase * math.tau * 13)
        pulse = 1 + 0.06 * math.sin(phase * math.tau * 2)
        shimmer = 1 + 0.08 * math.sin(phase * math.tau * 5)

        frame = base.copy()
        add_layer(frame, meta["warm_glow"], 0.24 * flicker)
        add_layer(frame, meta["poster_glow"], 0.13 * pulse)

        shift = int(round(math.sin(phase * math.tau) * width * 0.002))
        shifted = np.roll(reflection, shift, axis=1)
        layer = np.asarray(shifted, dtype=np.float32)
        layer[:, :, 3] *= shimmer
        rgba = np.dstack((np.clip(frame, 0, 255), np.full((height, width, 1), 255, dtype=np.float32)))
        src = layer[:, :, 3:4] / 255.0
        rgba[:, :, :3] = rgba[:, :, :3] * (1 - src) + layer[:, :, :3] * src
        rgba[:, :, :3] *= (1 - meta["vignette"])

        image = Image.fromarray(np.uint8(np.clip(rgba[:, :, :3], 0, 255)), "RGB").convert("RGBA")
        draw_rain(image, drops, phase, width, height)
        image.convert("RGB").save(out / f"frame_{index:06d}.jpg", quality=88, subsampling=0)


def clamp01(value: float) -> float:
    return max(0.0, min(1.0, value))


def draw_person(draw: ImageDraw.ImageDraw, feet_x: float, feet_y: float, body_h: float,
                stride: float, alpha: int, accent: tuple[int, int, int]) -> None:
    a = max(0, min(255, alpha))
    head_r = body_h * 0.12
    head_y = feet_y - body_h
    draw.ellipse([feet_x - head_r, head_y, feet_x + head_r, head_y + head_r * 2],
                 fill=(36, 43, 62, a), outline=(*accent, int(a * 0.55)), width=1)
    draw.rounded_rectangle([feet_x - body_h * 0.16, head_y + head_r * 2,
                            feet_x + body_h * 0.16, feet_y - body_h * 0.30],
                           radius=body_h * 0.08, fill=(45, 53, 74, a))
    draw.line([(feet_x - body_h * 0.12, head_y + head_r * 2.4),
               (feet_x - body_h * 0.22, feet_y - body_h * 0.38)],
              fill=(41, 48, 68, a), width=max(1, int(body_h * 0.055)))
    draw.line([(feet_x + body_h * 0.12, head_y + head_r * 2.4),
               (feet_x + body_h * 0.22, feet_y - body_h * 0.38)],
              fill=(41, 48, 68, a), width=max(1, int(body_h * 0.055)))
    leg_w = max(1, int(body_h * 0.06))
    draw.line([(feet_x, feet_y - body_h * 0.30),
               (feet_x - stride, feet_y)], fill=(32, 38, 55, a), width=leg_w)
    draw.line([(feet_x, feet_y - body_h * 0.30),
               (feet_x + stride, feet_y)], fill=(32, 38, 55, a), width=leg_w)


def bus_frames(args: argparse.Namespace, static: Image.Image, reflection: Image.Image,
               meta: dict, drops: list[tuple]) -> None:
    out = Path(args.output) / "bus_frames"
    out.mkdir(parents=True, exist_ok=True)
    width, height = static.size
    horizon = meta["horizon"]

    for index in range(args.bus_frames):
        t = index / max(1, args.bus_frames - 1)
        if t < 0.32:
            approach = 1 - (1 - clamp01(t / 0.32)) ** 2
            cx = width * (0.95 - 0.59 * approach)
            scale = 0.62 + 0.38 * approach
        elif t < 0.64:
            cx = width * 0.36
            scale = 1.0
        else:
            depart = clamp01((t - 0.64) / 0.36)
            cx = width * (0.36 - 0.70 * depart * depart)
            scale = 1.0 - 0.08 * depart
        bus_w = int(width * 0.40 * scale)
        bus_h = int(height * 0.21 * scale)
        cy = int(horizon + height * (0.05 + 0.11 * scale))
        x0 = cx - bus_w // 2
        y0 = cy - bus_h // 2

        door_open = clamp01((t - 0.34) / 0.05) * (1 - clamp01((t - 0.58) / 0.06))
        brake = 1.0 if 0.22 < t < 0.70 else 0.25
        fade = min(1.0, t / 0.10, (1 - t) / 0.10)
        phase = index / args.fps

        overlay = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        glow = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        gd = ImageDraw.Draw(glow, "RGBA")
        gd.ellipse([x0 - bus_w * 0.12, cy - bus_h * 0.02, x0 + bus_w * 0.10, cy + bus_h * 0.30],
                   fill=(255, 186, 96, int(70 * fade)))
        gd.ellipse([x0 + bus_w * 0.86, cy - bus_h * 0.02, x0 + bus_w * 1.08, cy + bus_h * 0.28],
                   fill=(226, 164, 178, int((30 + 44 * brake) * fade)))
        overlay.alpha_composite(glow.filter(ImageFilter.GaussianBlur(width * 0.012)))

        d = ImageDraw.Draw(overlay, "RGBA")
        d.rounded_rectangle([x0, y0, x0 + bus_w, y0 + bus_h], radius=int(bus_h * 0.22),
                            fill=(17, 23, 38, int(247 * fade)),
                            outline=(255, 215, 132, int(64 * fade)), width=max(1, int(width / 900)))
        d.rounded_rectangle([x0 + bus_w * 0.05, y0 + bus_h * 0.10,
                             x0 + bus_w * 0.94, y0 + bus_h * 0.56],
                            radius=int(bus_h * 0.10), fill=(9, 14, 26, int(245 * fade)))
        for i in range(5):
            wx0 = x0 + bus_w * (0.30 + i * 0.128)
            wx1 = wx0 + bus_w * 0.10
            tint = (255, 186, 96, int(rng_window(i) * fade)) if i % 3 else (226, 164, 178, int(70 * fade))
            d.rounded_rectangle([wx0, y0 + bus_h * 0.14, wx1, y0 + bus_h * 0.50],
                                radius=int(bus_h * 0.05), fill=tint)
        d.rectangle([x0 + bus_w * 0.05, y0 + bus_h * 0.62,
                     x0 + bus_w * 0.95, y0 + bus_h * 0.68],
                    fill=(255, 215, 132, int(38 * fade)))
        for wx in (0.24, 0.76):
            wheel_x = x0 + bus_w * wx
            d.ellipse([wheel_x - bus_h * 0.13, y0 + bus_h * 0.82,
                       wheel_x + bus_h * 0.13, y0 + bus_h * 1.10], fill=(7, 10, 16, int(255 * fade)))
            d.ellipse([wheel_x - bus_h * 0.06, y0 + bus_h * 0.89,
                       wheel_x + bus_h * 0.06, y0 + bus_h * 1.01], fill=(90, 96, 110, int(150 * fade)))
        for hx in (0.07, 0.16):
            d.ellipse([x0 + bus_w * hx - bus_h * 0.04, y0 + bus_h * 0.64,
                       x0 + bus_w * hx + bus_h * 0.04, y0 + bus_h * 0.72],
                      fill=(255, 226, 168, int(215 * fade)))
        d.ellipse([x0 + bus_w * 0.93 - bus_h * 0.03, y0 + bus_h * 0.64,
                   x0 + bus_w * 0.93 + bus_h * 0.03, y0 + bus_h * 0.72],
                  fill=(226, 108, 118, int((150 + 90 * brake) * fade)))

        door_x = x0 + bus_w * 0.08
        door_w = bus_w * 0.16
        d.rectangle([door_x, y0 + bus_h * 0.12, door_x + door_w, y0 + bus_h * 0.60],
                    fill=(8, 12, 22, int(240 * fade)))
        panel_w = door_w * 0.5
        slide = panel_w * 0.92 * door_open
        for left in (door_x - slide, door_x + panel_w + slide):
            d.rectangle([left, y0 + bus_h * 0.12, left + panel_w, y0 + bus_h * 0.60],
                        fill=(17, 23, 38, int(247 * fade)),
                        outline=(255, 215, 132, int(42 * fade)), width=1)
            d.rectangle([left + panel_w * 0.18, y0 + bus_h * 0.17,
                         left + panel_w * 0.82, y0 + bus_h * 0.46],
                        fill=(226, 164, 178, int(58 * fade)))

        for idx, start in enumerate((0.39, 0.45, 0.51)):
            p = clamp01((t - start) / 0.22)
            if p <= 0:
                continue
            person_alpha = int(255 * fade * clamp01(p / 0.08) * clamp01((1 - t) / 0.09))
            if person_alpha <= 0:
                continue
            feet_x = door_x + door_w * 0.5 - p * width * (0.085 + idx * 0.022)
            feet_y = y0 + bus_h * 1.02 + p * height * 0.12
            body_h = bus_h * (0.46 + 0.16 * p)
            stride = math.sin(p * math.tau * 4 + idx * 1.7) * body_h * 0.10
            accent = (226, 164, 178) if idx % 2 == 0 else (255, 215, 132)
            draw_person(d, feet_x, feet_y, body_h, stride, person_alpha, accent)

        refl = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        rd = ImageDraw.Draw(refl, "RGBA")
        for i in range(9):
            rd.ellipse([x0 + bus_w * 0.05 - i * 5, y0 + bus_h + i * 34,
                        x0 + bus_w * 0.28 + i * 5, y0 + bus_h + 46 + i * 38],
                       fill=(255, 186, 96, int((22 - i * 2) * fade)))
            rd.ellipse([x0 + bus_w * 0.52 - i * 4, y0 + bus_h + i * 30,
                        x0 + bus_w * 0.84 + i * 4, y0 + bus_h + 38 + i * 34],
                       fill=(226, 164, 178, int((14 - i) * fade)))
        overlay.alpha_composite(refl.filter(ImageFilter.GaussianBlur(width * 0.008)))
        draw_rain(overlay, drops, phase % 1, width, height)

        if fade < 1:
            overlay.putalpha(overlay.getchannel("A").point(lambda a: int(a * fade)))
        overlay.save(out / f"frame_{index:06d}.png")


def rng_window(index: int) -> int:
    return 80 + (index * 37) % 70


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True, help="bus_stop asset directory")
    parser.add_argument("--width", type=int, default=1920)
    parser.add_argument("--height", type=int, default=1080)
    parser.add_argument("--fps", type=int, default=60)
    parser.add_argument("--ambient-frames", type=int, default=180)
    parser.add_argument("--bus-frames", type=int, default=540)
    parser.add_argument("--rain-drops", type=int, default=170)
    return parser.parse_args()


def main() -> None:
    args = parse_args()
    if args.width < 640 or args.height < 360:
        raise SystemExit("width/height must be at least 640x360")
    static, reflection, meta = static_scene(args.width, args.height)
    drops = rain_drops(args.width, args.height, args.rain_drops, args.ambient_frames / args.fps)
    ambient_frames(args, static, reflection, meta, drops)
    bus_frames(args, static, reflection, meta, drops)
    print(f"Rendered {args.ambient_frames} ambient and {args.bus_frames} bus frames to {args.output}")


if __name__ == "__main__":
    main()
