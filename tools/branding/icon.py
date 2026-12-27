#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Draws the icon for stores with the numbers of app/src/main/res/drawable/ic_launcher_foreground.xml.

Usage: icon.py fastlane/metadata/android/en-US/images/icon.png
Needs numpy and Pillow.
"""
import sys

import numpy as np
from PIL import Image

SIDE = 512
FINE = 4  # points per pixel and direction
SURFACE, SHADE, LINE, LIT, RIM = ((0x08, 0x09, 0x0A), (0x14, 0x15, 0x18), (0x5A, 0x5E, 0x63), (255, 255, 255), (0xFF, 0x6B, 0x57))
MOON, SHADOW = (54, 54, 27), (36, 54, 28)  # x, y and radius on a square of 108, of which launchers show the middle 72


def main() -> None:
    y, x = (np.mgrid[0:SIDE * FINE, 0:SIDE * FINE] + 0.5) * 72 / (SIDE * FINE) + 18
    moon = np.hypot(x - MOON[0], y - MOON[1])
    deep = SHADOW[2] - np.hypot(x - SHADOW[0], y - SHADOW[1])  # how far inside of the shadow
    out = np.empty(x.shape + (3,))
    out[:] = SURFACE
    inside = moon < MOON[2]
    out[inside] = LIT
    dark = inside & (deep > 0)
    out[dark] = SHADE
    glow = np.where(dark, np.clip(1 - deep / 13, 0, 1) ** 2 * 0.55, 0)[..., None]
    out = out * (1 - glow) + np.array(RIM) * glow
    out[dark & (moon > MOON[2] - 1)] = LINE
    out[inside & (abs(deep) < 1.3)] = RIM
    out = out.reshape(SIDE, FINE, SIDE, FINE, 3).mean((1, 3))
    Image.fromarray(out.round().astype("uint8")).save(sys.argv[1], optimize=True)


if __name__ == "__main__":
    main()
