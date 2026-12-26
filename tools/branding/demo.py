#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes the invented collection that the screenshots show. Names, covers and history are made up here, so nothing needs a license.

Usage: demo.py music FOLDER         writes albums with drawn covers and silent songs of real length
       demo.py history library.db   puts listens, estimates, favorites and playlists into a copy of the app's database
Needs numpy and Pillow.
"""
import datetime
import math
import random
import sqlite3
import struct
import sys
import time
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

# Artist, album, year, genre, cover, songs. A file format other than FLAC stands before the songs.
ALBUMS = [
    ("Lune Atlas", "Slow Tides", 2024, "Ambient", "tides", "Paper Moons|Penumbra|Tidal Lock|While You Were Counting|Harbor Glass|Neap|Low Water Mark|The Long Way to Shore"),
    ("Lune Atlas", "Far Side", 2021, "Ambient", "eclipse", "First Quarter|Mare Cognitum|Dust Hours|Regolith|Earthrise, Twice|Soft Landing|No Wind Here"),
    ("Velvet Cartography", "Night Ferry", 2023, "Electronic", "ferry", "Departures|Lanterns on Deck|Engine Room|3 a.m. Crossing|Salt and Neon|Buoy|Mainland"),
    ("Velvet Cartography", "Rooftop Weather", 2020, "Electronic", "roofs", "Antenna|Warm Front|Pigeons|Static Sky|Ladder|Heat Lightning|Fire Escape"),
    ("The Paper Engines", "Second Wind", 2022, "Rock", "kite", "Kindling|Runaway Kite|Half a Mile|Tin Roof|Open Throttle|Telegraph Hill|Embers"),
    ("The Paper Engines", "Hold the Wire", 2019, "Rock", "wires", "mp3:Switchboard|Party Line|Copper Heart|Long Distance|Operator|Dial Tone"),
    ("Ostrava Blue", "Rooms Without Clocks", 2023, "Jazz", "doors", "Corridor|The Tuner's Daughter|Blue Door|Eleven Chairs|Lamp Black|Last Train but One|Encore for Nobody"),
    ("Ostrava Blue", "Quartet in the Rain", 2018, "Jazz", "rain", "Umbrella Stand|Gutter Song|Drizzle in Five|Puddle|Overcoat|Clearing"),
    ("Juniper & the Satellites", "Small Planets", 2024, "Pop", "planets", "mp3:Orbit Me|Gravity Boots|Telescope|Satellite Town|Milk Teeth|Countdown|Home by Monday"),
    ("Juniper & the Satellites", "Postcards", 2021, "Pop", "sunset", "mp3:Wish You Were|Seaside Radio|Ferris Wheel|Sunburn|Return to Sender|Ink"),
    ("Marrow & Pine", "Winter Kitchen", 2020, "Folk", "window", "Kettle|Snow on the Sill|Two Spoons|Woodsmoke|Grandmother's Radio|Thaw"),
    ("Marrow & Pine", "Field Notes", 2023, "Folk", "furrows", "Swallow|Dry Stone Wall|Barley|Map of the Creek|Gate Song|Evening Primrose"),
    ("Kilo Dusk", "Concrete Garden", 2022, "Hip-Hop", "tiles", "mp3:Seeds|Bricklayer|Corner Light|Payphone|Weeds|Rooftop Tomatoes|Harvest"),
    ("Kilo Dusk", "Overpass", 2024, "Hip-Hop", "trails", "mp3:Toll|Headlights|Exit 9|Rain Check|Guardrail|Dawn Shift"),
    ("The Understudy Quartet", "Études for Empty Halls", 2017, "Classical", "seats", "Dust|Echo|Velvet Ropes|Understudy|House Lights|Exit Music"),
    ("The Understudy Quartet", "Nocturnes", 2022, "Classical", "crescent", "Nocturne in Ash|Nocturne in Silver|Nocturne in Rust|Nocturne in Salt|Nocturne in Smoke"),
    ("فرقة القمر", "مدّ وجزر", 2023, "World", "stars", "قمر من ورق|نافذة البحر|ليل المدينة|ظل النخيل|رسالة|فجر"),
    ("فرقة القمر", "ضوء بعيد", 2020, "World", "dunes", "أول الضوء|طريق الرمل|حكاية نجمة|مطر|عودة"),
    ("Glass Monsoon", "Undertow", 2021, "Alternative", "swirl", "Riptide|Pearl|Drown Slowly, Dance|Coral Static|Undertow|Foam"),
    ("Glass Monsoon", "Humid", 2024, "Alternative", "blobs", "Condensation|August|Mango Season|Thunderhead|The Cool Side of the Pillow"),
    ("North of Nowhere", "Cartographers", 2019, "Electronic", "contours", "Compass|Blank Spaces|Contour|Meridian|Here Be Dragons|Legend"),
    ("North of Nowhere", "Signal Fires", 2022, "Electronic", "ridges", "Beacon|Relay|Smoke Code|Ridge to Ridge|Answer|Ash"),
    ("Tin Lantern", "Carousel Hours", 2018, "Pop", "tent", "mp3:Brass Ring|Painted Horses|Sugar|Closing Time at the Fair|Calliope|Strings of Bulbs"),
    ("Mono Harbor", "Stillwater", 2024, "Ambient", "mirror", "Dock|Moorings|Fog Signal|Heron|Slack Tide|Night Watch"),
]

LYRICS = """Streetlights fold into the river
Every window keeps a tide
I was counting paper moons
While you were learning how to hide
Hold the wire, hold the weather
Let the quiet turn us round
Half the sky is only silver
Half the sea is only sound
Paper moons on a paper morning
Nothing heavier than light
If you lose me, look above you
I'll be folding up the night"""

# Covers ---------------------------------------------------------------------------------------------------------------

SIDE = 1000
Y, X = (np.mgrid[0:SIDE, 0:SIDE] + 0.5) / SIDE


def color(text):
    return np.array([int(text[i:i + 2], 16) for i in (0, 2, 4)]) / 255


def ramp(where, *stops):
    """Colors from the first stop (0) to the last one (1)."""
    colors = np.array([color(s) for s in stops])
    at = np.linspace(0, 1, len(stops))
    return np.stack([np.interp(np.clip(where, 0, 1), at, colors[:, i]) for i in range(3)], -1)


def edge(distance, soft=1 / SIDE):
    """1 inside (negative distances), 0 outside, with a smooth border."""
    return np.clip(0.5 - distance / soft, 0, 1)


def lay(picture, mask, paint):
    paint = color(paint) if isinstance(paint, str) else paint
    return picture * (1 - mask[..., None]) + paint * mask[..., None]


def disc(x, y, r):
    return np.hypot(X - x, Y - y) - r


def noise(rng, cells):
    grid = Image.fromarray(rng.random((cells, cells)).astype(np.float32))
    return np.asarray(grid.resize((SIDE, SIDE), Image.BICUBIC))


def drawn(draw):
    """A mask drawn with Pillow in four times the size."""
    image = Image.new("L", (SIDE * 2, SIDE * 2))
    draw(ImageDraw.Draw(image), SIDE * 2)
    return np.asarray(image.resize((SIDE, SIDE), Image.LANCZOS)) / 255


def tides(rng):
    p = ramp(Y * 1.7, "0b1f33", "1f5a66", "8fb8a2", "f0d9a8")
    p = lay(p, edge(disc(0.62, 0.3, 0.15)), "fff3d8")
    for i in range(8):
        line = 0.5 + 0.07 * i + 0.022 * np.sin(2 * np.pi * (X * (1.1 + 0.13 * i) + 0.37 * i * i))
        p = lay(p, edge(line - Y), ramp(np.full_like(X, i / 7), "2f7f86", "17505f", "0c2b3f", "071421"))
    return p


def eclipse(rng):
    p = ramp(np.hypot(X - 0.5, Y - 0.52) * 1.5, "1a1420", "0a090f", "050508")
    d = disc(0.5, 0.52, 0.33)
    glow = np.exp(-np.maximum(d, 0) * 22) * np.clip(0.55 - (X - 0.5) * 1.6 - (Y - 0.52) * 0.9, 0, 1)
    p = p + glow[..., None] * color("ff7a5c")
    ground = 0.6 * noise(rng, 9) + 0.4 * noise(rng, 34)
    p = lay(p, edge(d), ramp(ground * 0.5 + (0.5 - X) * 0.5, "0b0a10", "1d1820", "4a3a3d"))
    p = lay(p, edge(np.abs(d + 0.003) - 0.003) * np.clip(0.75 - (X - 0.5) * 2.4 - (Y - 0.52), 0, 1), "ffd9c8")
    return lay(p, edge(disc(0.86, 0.15, 0.035)), "9cc4e8")


def ferry(rng):
    coast = 0.52
    p = ramp(Y / coast, "0a1024", "1a2150", "4b356f", "c9657c")
    left = 0
    while left < SIDE:
        wide, high = int(rng.integers(22, 74)), int((0.02 + rng.random() ** 2 * 0.2) * SIDE)
        top, foot = int(coast * SIDE) - high, int(coast * SIDE)
        p[top:foot, left:left + wide] = color("0d0f22")
        for y in range(top + 8, foot - 6, 13):
            for x in range(left + 6, min(left + wide, SIDE) - 7, 11):
                if rng.random() < 0.34:
                    p[y:y + 5, x:x + 4] = color(rng.choice(["ffd27a", "ff9a6b", "fff1cf", "8fd0ff"]))
        left += wide + int(rng.integers(-6, 5))
    rows = np.clip((2 * coast - Y[:, 0]) * SIDE, 0, SIDE - 1).astype(int)
    sway = (np.arange(SIDE)[None] + (np.sin(Y * 230 + np.sin(Y * 40) * 3) * (Y - coast) * 70)).astype(int) % SIDE
    water = p[np.repeat(rows[:, None], SIDE, 1), sway]
    water = sum(np.roll(water, k, 0) for k in range(-24, 25, 4)) / 13 * 1.25
    water[-25:] = water[-26]
    p = lay(p, edge(coast - Y), water * 0.8 + color("0a1230") * 0.2)
    x, y, w = 0.6, 0.71, 0.11
    hull = np.maximum(np.abs(Y - y) - 0.014, np.abs(X - x) - w + (Y - y) * 0.9)
    p = lay(p, edge(np.minimum(hull, np.maximum(np.abs(Y - y + 0.028) - 0.016, np.abs(X - x + 0.012) - w * 0.62))), "05070f")
    for k in range(7):
        d = np.hypot(X - x + 0.06 - 0.018 * k, Y - y + 0.028)
        p = p + (np.exp(-(d / 0.0032) ** 2) + 0.25 * np.exp(-d / 0.012))[..., None] * color("ffcf7d")
    return p


def roofs(rng):
    p = ramp(Y * 1.2, "f7b267", "f4845f", "c8553d", "5b2333")
    p = lay(p, edge(disc(0.3, 0.42, 0.11)), "ffe8c2")

    def shapes(d, s):
        for left, top, right in ((0, 0.74, 0.27), (0.24, 0.66, 0.5), (0.47, 0.8, 0.72), (0.69, 0.7, 1)):
            d.rectangle((left * s, top * s, right * s, s), fill=255)
        for x, y, h in ((0.12, 0.74, 0.2), (0.36, 0.66, 0.3), (0.83, 0.7, 0.24)):
            d.line((x * s, y * s, x * s, (y - h) * s), fill=255, width=s // 260)
            for k in range(4):
                w = 0.05 - 0.008 * k
                d.line(((x - w) * s, (y - h + 0.022 * k) * s, (x + w) * s, (y - h + 0.022 * k) * s), fill=255, width=s // 330)
    return lay(p, drawn(shapes), "24101c")


def kite(rng):
    p = ramp(X * 0.4 + Y * 0.6, "0f4c3a", "1c6b4f", "2f8a63")
    top, right, bottom, left, mid = (0.6, 0.12), (0.83, 0.36), (0.5, 0.7), (0.37, 0.3), (0.585, 0.33)
    for a, b, paint in ((top, right, "ffd166"), (right, bottom, "ef6f53"), (bottom, left, "c44536"), (left, top, "fff0c9")):
        p = lay(p, drawn(lambda d, s: d.polygon([(x * s, y * s) for x, y in (a, b, mid)], fill=255)), paint)
    t = np.linspace(0, 1, 90)
    tail = [(0.5 - 0.42 * k + 0.05 * math.sin(k * 11), 0.7 + 0.26 * k + 0.035 * math.sin(k * 9)) for k in t]
    p = lay(p, drawn(lambda d, s: d.line([(x * s, y * s) for x, y in tail], fill=255, width=s // 280)), "fff0c9")
    for x, y in tail[14::15]:
        p = lay(p, drawn(lambda d, s: d.polygon([((x + u) * s, (y + v) * s) for u, v in ((-0.022, -0.014), (0.022, 0.014), (0.022, -0.014), (-0.022, 0.014))], fill=255)), "ffd166")
    return p


def wires(rng):
    p = ramp(Y, "ece4d2", "e3d7bd")
    for i in range(5):
        sag = 0.24 + 0.115 * i + 0.09 * (4 * (X - 0.5) ** 2 - 1) * -(0.5 + 0.1 * i)
        p = lay(p, edge(np.abs(Y - sag) - 0.0022), "2a2522")
    for i, x in ((0, 0.22), (0, 0.29), (1, 0.62), (2, 0.4), (2, 0.71), (3, 0.18), (3, 0.55)):
        y = 0.24 + 0.115 * i + 0.09 * (4 * (x - 0.5) ** 2 - 1) * -(0.5 + 0.1 * i) - 0.024
        p = lay(p, edge(np.hypot((X - x) / 1.35, Y - y) - 0.018), "d8432f" if (i, x) == (1, 0.62) else "2a2522")
    return p


def doors(rng):
    p = ramp(Y, "0b1d3a", "0a1730")
    for k in range(8):
        size = 0.86 ** k
        x, y = 0.5 + 0.11 * (1 - size), 0.55 + 0.03 * (1 - size)
        d = np.maximum(np.abs(X - x) - 0.4 * size, np.abs(Y - y) - 0.52 * size)
        p = lay(p, edge(d), ramp(np.full_like(X, k / 7), "12305c", "1f4f8b", "3c7dc0", "8fc1ea", "ffe9a8"))
        p = lay(p, edge(np.abs(d) - 0.0014) * 0.5, "050b18")
    return p


def rain(rng):
    p = ramp(Y, "123c44", "0d2a33")
    for paint in ("5fb3b3", "f2c14e", "e4572e", "d7e7e4"):
        strokes = [(rng.random() * 1.2 - 0.1, rng.random() * 1.2 - 0.1, 0.02 + rng.random() * 0.07) for _ in range(46)]
        p = lay(p, drawn(lambda d, s: [d.line((x * s, y * s, (x - n * 0.45) * s, (y + n) * s), fill=255, width=s // 170) for x, y, n in strokes]) * 0.9, paint)
    top = np.maximum(disc(0.54, 0.62, 0.25), Y - 0.62)
    for k in range(4):
        top = np.maximum(top, -(np.hypot((X - 0.354 - 0.124 * k) / 0.062, (Y - 0.62) / 0.045) - 1) * 0.05)
    p = lay(p, edge(top), "e4572e")
    return lay(p, edge(np.maximum(np.abs(X - 0.54) - 0.004, np.abs(Y - 0.73) - 0.12)), "f4ede0")


def planets(rng):
    p = ramp(X * 0.5 + Y * 0.5, "2b1a4a", "1b1035")
    for _ in range(90):
        p = lay(p, edge(disc(rng.random(), rng.random(), 0.001 + rng.random() * 0.0018)) * 0.8, "fdf2ff")
    for x, y, r, light, dark, ring in ((0.34, 0.36, 0.17, "ff8a6b", "c9485b", False), (0.7, 0.62, 0.12, "ffd57e", "e08e45", True), (0.26, 0.76, 0.07, "7fe0c3", "3a9c8d", False), (0.78, 0.2, 0.05, "b9a5ff", "7558c9", False)):
        d = disc(x, y, r)
        back = np.abs(np.hypot((X - x) * 0.94 + (Y - y) * 0.34, ((Y - y) * 0.94 - (X - x) * 0.34) * 3.6) - r * 1.62) - 0.008
        if ring:
            p = lay(p, edge(back, 0.004), "fff0c9")
        p = lay(p, edge(d), ramp(((X - x) * 0.7 + (Y - y) * 0.7) / r * 0.5 + 0.5 + 0.06 * np.sin((Y - y + (X - x) * 0.3) / r * 14), light, light, dark))
        if ring:
            p = lay(p, edge(back, 0.004) * ((Y - y) * 0.94 - (X - x) * 0.34 > 0), "fff0c9")
    return p


def sunset(rng):
    p = ramp(Y / 0.66, "3a1c5a", "a13a78", "f2716b", "ffc46b")
    sun = np.maximum(disc(0.5, 0.5, 0.24), Y - 0.66)
    for k in range(6):
        sun = np.maximum(sun, 0.004 + 0.0022 * k - np.abs(Y - (0.47 + 0.036 * k)))
    p = lay(p, edge(sun), ramp((Y - 0.26) / 0.4, "fff2b8", "ffb55a", "ff6f61"))
    p = lay(p, edge(0.66 - Y), ramp((Y - 0.66) / 0.34, "5a2a6b", "1f1238"))
    shine = np.sin(Y * 420 + np.sin(X * 14) * 2) > 0.35 + np.abs(X - 0.5) * 2.4
    return lay(p, edge(0.665 - Y) * shine * 0.75, "ff9d76")


def window(rng):
    p = ramp(np.hypot(X - 0.5, Y - 1.05), "a4572c", "6b321d", "2c1512", "190d0d")
    inside = np.maximum(np.abs(X - 0.5) - 0.27, np.abs(Y - 0.42) - 0.3)
    p = lay(p, edge(inside - 0.022), "e8c79a")
    night = ramp((Y - 0.12) / 0.6, "0f2444", "2c4f7c", "7d9cc0")
    night = lay(night, edge(disc(0.62, 0.28, 0.055)), "fdf6e3")
    night = lay(night, edge(0.6 + 0.03 * np.sin(X * 9) - Y), "e9eef6")
    for _ in range(170):
        night = lay(night, edge(disc(0.2 + rng.random() * 0.6, 0.1 + rng.random() * 0.62, 0.0018 + rng.random() * 0.0035)) * 0.9, "ffffff")
    p = lay(p, edge(inside), night)
    p = lay(p, edge(np.maximum(np.minimum(np.abs(X - 0.5), np.abs(Y - 0.42)) - 0.009, inside)), "e8c79a")
    return lay(p, edge(np.maximum(np.abs(X - 0.5) - 0.34, np.abs(Y - 0.765) - 0.02)), "f1d7b0")


def furrows(rng):
    p = ramp(Y / 0.4, "f3d9a4", "f0b76b", "e98f5a")
    p = lay(p, edge(disc(0.68, 0.27, 0.07)), "fff5dc")
    land = 0.38 + 0.02 * np.sin(X * 7)
    deep = np.maximum(Y - 0.34, 0.01)
    rows = np.sin((X - 0.42) / deep * 9 + 0.9 * np.sin(deep * 7))
    ground = ramp(0.5 + 0.5 * np.clip(rows * deep * 60, -1, 1), "4d5a2a", "9a9a3f") * (0.65 + 0.5 * deep[..., None])
    return lay(p, edge(land - Y), ground)


def tiles(rng):
    p, n = np.zeros((SIDE, SIDE, 3)), 5
    paints = ["c9c3b8", "2e4a3a", "7fa36b", "e8b9a8", "3a3a3c", "d9674e"]
    for i in range(n):
        for j in range(n):
            back, front = rng.choice(6, 2, replace=False)
            u, v = X * n - i, Y * n - j
            here = (u >= 0) & (u < 1) & (v >= 0) & (v < 1)
            cx, cy = rng.integers(0, 2, 2)
            shape = np.hypot(u - cx, v - cy) - 1 if rng.random() < 0.72 else np.hypot(u - 0.5, v - 0.5) - 0.34
            tile = lay(np.broadcast_to(color(paints[back]), (SIDE, SIDE, 3)), edge(shape, n / SIDE), paints[front])
            p[here] = tile[here]
    return p


def trails(rng):
    p = ramp(Y, "0a0c14", "141526", "0c0d16")
    for k in range(13):
        r, shift = 0.55 + 0.055 * k, rng.random() * 0.012
        d = np.abs(np.hypot(X - 1.12, (Y - 1.02) * 1.15) - r - shift)
        paint = color(["ff3b30", "ff7a45", "ffd9a0", "fdfdfd"][min(3, k // 3)])
        p = p + (np.exp(-(d / 0.004) ** 2) + 0.28 * np.exp(-d / 0.018))[..., None] * paint * (0.45 + 0.55 * np.clip(1.3 - X, 0, 1))[..., None]
    for k in range(5):
        p = lay(p, edge(np.maximum(np.abs(X - 0.1 - 0.075 * k) - 0.026, 0.62 + 0.05 * ((k * 7) % 4) - Y)), "07080d")
    return p


def seats(rng):
    p = ramp(np.hypot(X - 0.5, Y - 0.1) * 1.1, "ffe2b0", "7a2b2b", "2b0d14", "14060b")
    for row in range(11):
        r = 0.36 + 0.064 * row
        for k in range(-16, 17):
            a = k * 0.052 / r + (0.026 / r if row % 2 else 0)
            x, y = 0.5 + r * math.sin(a), 0.03 + r * math.cos(a)
            if -0.05 < x < 1.05 and y < 1.05:
                box = (slice(max(0, int((y - 0.04) * SIDE)), int((y + 0.04) * SIDE)), slice(max(0, int((x - 0.04) * SIDE)), int((x + 0.04) * SIDE)))
                shape = np.maximum(np.hypot(X[box] - x, Y[box] - y) - 0.022, Y[box] - y - 0.012)
                p[box] = lay(p[box], edge(shape), "f0c36a" if (row, k) == (6, 2) else ["b53a3a", "9c2f33", "83262d"][row % 3])
    return p


def crescent(rng):
    p = ramp(Y, "0b0d13", "12151f", "1b2030")
    moon = np.maximum(disc(0.5, 0.42, 0.2), -disc(0.565, 0.385, 0.185))
    p = lay(p, edge(moon), "e9e4d6")
    for k in range(9):
        p = lay(p, edge(np.maximum(np.abs(Y - 0.76 - 0.018 * k) - 0.0011, np.abs(X - 0.5) - 0.2 + 0.02 * k)), "7d8296")
    return p


def stars(rng):
    n = 4
    u, v = (X * n) % 1 * 2 - 1, (Y * n) % 1 * 2 - 1
    star = np.minimum(np.maximum(np.abs(u), np.abs(v)), (np.abs(u) + np.abs(v)) / math.sqrt(2)) - 0.62
    p = ramp(X * 0.4 + Y * 0.6, "0d3b4a", "115e67", "0b2c46")
    p = lay(p, edge(star, 2 * n / SIDE), ramp(Y * 0.8 + 0.2 * X, "f2c14e", "e08e45", "b24c3b"))
    p = lay(p, edge(star + 0.2, 2 * n / SIDE), ramp(Y, "0f4a58", "0b2c46"))
    p = lay(p, edge(np.abs(star + 0.09) - 0.012, 2 * n / SIDE), "fff0c9")
    return lay(p, edge(np.minimum(np.abs(np.abs(u) - 1), np.abs(np.abs(v) - 1)) - 0.012, 2 * n / SIDE), "f2c14e")


def dunes(rng):
    a = np.arctan2(Y - 0.56, X - 0.36)
    p = ramp(Y / 0.6, "f9d8a7", "f6a96c", "ea6a47")
    p = lay(p, edge(-np.sin(a * 22) * 0.02) * np.clip(1 - np.hypot(X - 0.36, Y - 0.56) * 1.3, 0, 1) * 0.5, "fff1d0")
    p = lay(p, edge(disc(0.36, 0.56, 0.12)), "fff7e0")
    for i, (base, high, wave, light, dark) in enumerate(((0.6, 0.05, 5, "c9573a", "93392f"), (0.7, 0.07, 3.6, "a33f33", "6e2830"), (0.83, 0.06, 4.4, "6e2830", "3a1524"))):
        line = base - high * np.abs(np.sin(X * wave + i * 1.9)) ** 1.6
        p = lay(p, edge(line - Y), ramp((Y - line) * 4 + X * 0.3, light, dark))
    return p


def swirl(rng):
    a, b = X * 3 + 1.4 * noise(rng, 5), Y * 3 + 1.4 * noise(rng, 5)
    where = np.sin(5.2 * b + 2.3 * np.sin(1.7 * a + 0.8 * b) + 1.5 * np.sin(2.9 * a)) * 0.5 + 0.5
    p = ramp(where, "160f38", "3b1d6e", "b0357f", "ff7f8a", "ffd9c2")
    return lay(p, edge(np.abs(where - 0.55) - 0.012, 0.02) * 0.5, "fff4ec")


def blobs(rng):
    p = ramp(Y, "26123a", "3b1547")
    for x, y, r, paint in ((0.2, 0.25, 0.34, "ff5f6d"), (0.78, 0.3, 0.3, "ffc371"), (0.5, 0.75, 0.4, "19a08d"), (0.9, 0.85, 0.28, "7b2ff7"), (0.1, 0.9, 0.26, "ff9966"), (0.5, 0.42, 0.16, "ffe0a3")):
        p = lay(p, np.exp(-(np.hypot(X - x, Y - y) / r) ** 2 * 1.8), paint)
    return p


def contours(rng):
    high = 0.7 * noise(rng, 5) + 0.3 * noise(rng, 9)
    p = ramp(high, "10243b", "17395a", "2a5f7a", "e9dcc0")
    steps = high * 17
    p = lay(p, edge((0.5 - np.abs(steps % 1 - 0.5)) - 0.045, 0.05) * 0.85, "f2ead6")
    route = [(0.14 + 0.72 * k, 0.8 - 0.55 * k + 0.09 * math.sin(k * 8)) for k in np.linspace(0, 1, 40)]
    p = lay(p, drawn(lambda d, s: [d.line((route[i][0] * s, route[i][1] * s, route[i + 1][0] * s, route[i + 1][1] * s), fill=255, width=s // 130) for i in range(0, 38, 2)]), "ff6b57")
    p = lay(p, edge(disc(*route[0], 0.017)), "ff6b57")
    return lay(p, edge(np.abs(disc(*route[-1], 0.026)) - 0.006), "ff6b57")


def ridges(rng):
    p = ramp(Y / 0.6, "1c1f4a", "4a3a7a", "a05a8a", "f29a7a")
    for i in range(6):
        rough = np.interp(X[0], np.linspace(0, 1, 9 + 5 * i), rng.random(9 + 5 * i))
        fine = np.interp(X[0], np.linspace(0, 1, 60), rng.random(60))
        line = 0.4 + 0.1 * i - 0.13 * rough - 0.012 * fine
        p = lay(p, edge(line[None] - Y), ramp(np.full_like(X, i / 5) - (Y - line[None]) * 0.5, "8a5a90", "4e3f7c", "26244f", "0c0d22"))
        x = 0.12 + 0.76 * ((i * 0.381) % 1)
        y = line[int(x * SIDE)] - 0.004
        glow = np.hypot(X - x, Y - y)
        p = p + (0.9 * np.exp(-(glow / 0.007) ** 2) + 0.35 * np.exp(-glow / 0.03))[..., None] * color("ffb35c")
    return p


def tent(rng):
    a = np.arctan2(X - 0.5, Y + 0.08)
    part = a / 0.105
    p = np.where((np.floor(part) % 2 == 0)[..., None], ramp(Y, "d23c3c", "a3242f"), ramp(Y, "fbeed3", "efcf9f"))
    p = p * (0.82 + 0.18 * np.cos((part % 1 - 0.5) * math.pi))[..., None]
    for k in range(3):
        for x in np.linspace(-0.02, 1.02, 15):
            y = 0.36 + 0.2 * k - 0.3 * (x - 0.5) ** 2 * (1 + 0.4 * k)
            d = np.hypot(X - x, Y - y)
            p = lay(p, np.exp(-(d / 0.022) ** 2) * 0.7, "ffd27a")
            p = lay(p, edge(d - 0.0085), "fff8e4")
    return p


def mirror(rng):
    p = ramp(Y / 0.52, "2b3440", "67707a", "d9b8a0", "f3d9c0")
    p = lay(p, edge(disc(0.5, 0.44, 0.17)), "fbf3e6")
    p = lay(p, edge(0.52 - Y), ramp((Y - 0.52) / 0.48, "a98f84", "4b5562", "1c232d"))
    sway = 0.012 * np.sin(Y * 190) + 0.02 * np.sin(Y * 61)
    glimmer = edge(np.hypot(X - 0.5 + sway, (Y - 0.6) * 0.8) - 0.17 + 0.1 * (Y - 0.52)) * (np.sin(Y * 300) > -0.2 + (Y - 0.52) * 2)
    p = lay(p, edge(0.523 - Y) * glimmer * 0.85, "fbf3e6")
    return lay(p, edge(np.maximum(np.abs(X - 0.17) - 0.0035, np.abs(Y - 0.5) - 0.13)), "161b22")


def cover(name, seed):
    rng = np.random.default_rng(seed)
    picture = np.clip(globals()[name](rng), 0, 1)
    picture = picture * (1 - 0.22 * np.clip(np.hypot(X - 0.5, Y - 0.5) - 0.35, 0, 1))[..., None] + rng.normal(0, 0.016, (SIDE, SIDE, 1))
    return Image.fromarray((np.clip(picture, 0, 1) * 255).astype(np.uint8))


# Songs ----------------------------------------------------------------------------------------------------------------

def table(bits, poly):
    out = []
    for n in range(256):
        value = n << (bits - 8)
        for _ in range(8):
            value = (value << 1 ^ (poly if value >> (bits - 1) & 1 else 0)) & (1 << bits) - 1
        out.append(value)
    return out


CRC8, CRC16 = table(8, 0x07), table(16, 0x8005)
BLOCK = 4096
silence = []


def flac_frame(number):
    """A frame in which nothing sounds takes 16 bytes."""
    if number < 0x80:
        count = bytes([number])
    elif number < 0x800:
        count = bytes([0xC0 | number >> 6, 0x80 | number & 63])
    else:
        count = bytes([0xE0 | number >> 12, 0x80 | number >> 6 & 63, 0x80 | number & 63])
    head = b"\xff\xf8\xc9\x18" + count
    check = 0
    for byte in head:
        check = CRC8[check ^ byte]
    frame = head + bytes([check]) + b"\0\0\0" * 2
    check = 0
    for byte in frame:
        check = (check << 8 ^ CRC16[check >> 8 ^ byte]) & 0xFFFF
    return frame + struct.pack(">H", check)


def flac(seconds, tags):
    frames = round(seconds * 44100 / BLOCK)
    while len(silence) < frames:
        silence.append(flac_frame(len(silence)))
    info = struct.pack(">HH", BLOCK, BLOCK) + bytes(6) + (44100 << 44 | 1 << 41 | 15 << 36 | frames * BLOCK).to_bytes(8, "big") + bytes(16)
    texts = [f"{key}={value}".encode() for key, value in tags.items()]
    comment = struct.pack("<I", 7) + b"nourman" + struct.pack("<I", len(texts)) + b"".join(struct.pack("<I", len(t)) + t for t in texts)
    return b"fLaC\0" + len(info).to_bytes(3, "big") + info + b"\x84" + len(comment).to_bytes(3, "big") + comment + b"".join(silence[:frames])


def mp3(seconds, tags):
    names = {"TITLE": "TIT2", "ARTIST": "TPE1", "ALBUM": "TALB", "TRACKNUMBER": "TRCK", "DATE": "TDRC", "GENRE": "TCON"}
    body = b""
    for key, value in tags.items():
        if key in names:
            text = b"\3" + str(value).encode()
            body += names[key].encode() + bytes(len(text) >> s & 127 for s in (21, 14, 7, 0)) + b"\0\0" + text
    head = b"ID3\4\0\0" + bytes(len(body) >> s & 127 for s in (21, 14, 7, 0))
    return head + body + (b"\xff\xfb\x10\xc0" + bytes(100)) * round(seconds * 44100 / 1152)


def lyrics():
    """Lines spread over the song, with a time for each word."""
    def stamp(seconds):
        return f"{int(seconds // 60):02}:{seconds % 60:05.2f}"

    text = []
    for number, line in enumerate(LYRICS.split("\n")):
        start = 12 + 15 * number
        text.append(f"[{stamp(start)}]" + " ".join(f"<{stamp(start + 0.8 * k)}>{word}" for k, word in enumerate(line.split())))
    return "\n".join(text)


def music(folder):
    rng = random.Random(3)
    for number, (artist, album, year, genre, picture, songs) in enumerate(ALBUMS):
        place = Path(folder, artist, album)
        place.mkdir(parents=True, exist_ok=True)
        cover(picture, number).save(place / "cover.jpg", quality=92)
        kind, songs = ("mp3", songs[4:]) if songs.startswith("mp3:") else ("flac", songs)
        for track, title in enumerate(songs.split("|"), 1):
            seconds = 326 if title == "Paper Moons" else rng.triangular(130, 400, 225)
            tags = {"TITLE": title, "ARTIST": artist, "ALBUM": album, "TRACKNUMBER": track, "DATE": year, "GENRE": genre}
            name = f"{track:02} {title}".replace("?", "")
            (place / f"{name}.{kind}").write_bytes(globals()[kind](seconds, tags))
            if title == "Paper Moons":
                (place / f"{name}.lrc").write_text(lyrics(), encoding="utf-8")


# History --------------------------------------------------------------------------------------------------------------

# For each genre: energy, tempo, brightness.
SOUND = {
    "Ambient": (20, 78, 30), "Classical": (28, 88, 38), "Folk": (38, 98, 42), "Jazz": (45, 116, 44), "World": (50, 104, 48),
    "Pop": (68, 118, 62), "Alternative": (72, 126, 58), "Electronic": (76, 124, 64), "Rock": (82, 138, 66), "Hip-Hop": (74, 92, 52),
}
HOURS = [2, 1, .4, .2, .1, .2, .8, 2, 3, 2, 1.5, 1.5, 2, 2, 1.5, 1.5, 2, 3, 4, 5, 6, 8, 7, 4]
PLAYLISTS = {"Rain on Sunday": (("Jazz", "Folk", "Classical"), 14), "Long drives": (("Rock", "Electronic", "Alternative"), 22), "Kitchen": (("Pop", "World", "Hip-Hop"), 12), "Before sleep": (("Ambient", "Classical"), 11)}


def history(path):
    rng = random.Random(11)
    db = sqlite3.connect(path)
    songs = db.execute(
        "SELECT t.id, t.durationMs, t.title, a.name, g.name, f.hash, t.albumId, t.albumArtistId FROM tracks t JOIN files f ON f.id = t.fileId JOIN albums a ON a.id = t.albumId "
        "JOIN track_genres x ON x.trackId = t.id JOIN genres g ON g.id = x.genreId WHERE t.available AND t.durationMs > 0 ORDER BY a.name, t.track").fetchall()
    now, zone = int(time.time() * 1000), int(datetime.datetime.now().astimezone().utcoffset().total_seconds() // 60)
    db.execute("DELETE FROM listens")
    db.execute("DELETE FROM analysis")
    for song, _, _, _, genre, content, _, _ in songs:
        energy, tempo, bright = SOUND[genre]
        db.execute("INSERT INTO analysis (trackId, hash, version, tempo, energy, loudness, brightness, dynamics) VALUES (?, ?, 1, ?, ?, ?, ?, ?)", (
            song, content, int(rng.gauss(tempo, 9)), min(99, max(3, int(rng.gauss(energy, 9)))), int(rng.gauss(-12, 2)), min(95, max(5, int(rng.gauss(bright, 8)))), int(rng.uniform(5, 13))))
    # A few albums are loved for a while each, and some of them again and again.
    albums = sorted({s[3] for s in songs})
    rng.shuffle(albums)
    always = [s for s in songs if s[3] in ("Slow Tides", "Night Ferry")]
    for back in range(430):
        day = now - back * 86_400_000
        date = datetime.datetime.fromtimestamp(day / 1000)
        if rng.random() < 0.1 and back > 6:
            continue
        few = [s for s in songs if s[3] in (albums[date.month * 2 % len(albums)], albums[(date.month * 2 + 5) % len(albums)])]
        count = max(1, int(rng.gauss(13 * (1.5 if date.weekday() > 4 else 1) * (1 + 0.4 * math.sin(back / 58)), 5)))
        for _ in range(count):
            hour = rng.choices(range(24), HOURS)[0]
            song = rng.choice(always if rng.random() < 0.3 else few if rng.random() < 0.6 else songs)
            at = int(date.replace(hour=hour, minute=rng.randrange(60), second=rng.randrange(60)).timestamp() * 1000)
            whole = rng.random() < 0.88
            if at < now - 600_000:
                db.execute("INSERT OR IGNORE INTO listens (startedAt, trackId, zone, heardMs, counted) VALUES (?, ?, ?, ?, ?)", (at, song[0], zone, int(song[1] * (1 if whole else rng.uniform(.05, .4))), int(whole)))
    db.execute("UPDATE tracks SET plays = (SELECT IFNULL(SUM(counted), 0) FROM listens WHERE trackId = tracks.id), lastPlayed = (SELECT MAX(startedAt) FROM listens WHERE trackId = tracks.id)")
    db.execute("UPDATE tracks SET favorite = 0")
    db.executemany("UPDATE tracks SET favorite = 1 WHERE id = ?", [(s[0],) for s in rng.sample(songs, 16) + [s for s in songs if s[2] in ("Paper Moons", "Salt and Neon")]])
    db.execute("DELETE FROM playlist_entries")
    db.execute("DELETE FROM playlists")
    for name, (genres, count) in PLAYLISTS.items():
        row = db.execute("INSERT INTO playlists (parentId, kind, name, nameKey, rules) VALUES (NULL, 1, ?, ?, NULL)", (name, name.lower())).lastrowid
        fitting = [s for s in songs if s[4] in genres]
        for place, song in enumerate(rng.sample(fitting, count), 1):
            db.execute("INSERT INTO playlist_entries (playlistId, trackId, position) VALUES (?, ?, ?)", (row, song[0], place * 1024))
    db.execute("DELETE FROM recents")
    of = {s[3]: s for s in songs}
    lists = [f"in:ALBUM:{of['Night Ferry'][6]}", f"in:ARTIST:{of['Slow Tides'][7]}", f"playlist:{db.execute('SELECT id FROM playlists WHERE name = ?', ('Long drives',)).fetchone()[0]}"]
    lists += [f"in:ALBUM:{of[a][6]}" for a in ("Small Planets", "مدّ وجزر", "Rooms Without Clocks", "Field Notes")]
    db.executemany("INSERT INTO recents (scope, at) VALUES (?, ?)", [(scope, now - (i + 1) * 7_000_000) for i, scope in enumerate(lists)])
    db.commit()
    print(len(songs), "songs,", db.execute("SELECT COUNT(*) FROM listens").fetchone()[0], "listens")
    db.execute("PRAGMA wal_checkpoint(TRUNCATE)")
    db.close()


if __name__ == "__main__":
    {"music": music, "history": history}[sys.argv[1]](sys.argv[2])
