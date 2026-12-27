#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Finds single wrong frames in films of the screen.

A frame is suspicious if it differs from the one before and from the one after, although these two are alike. The eye sees
such a frame as a flicker, but hardly anybody can say what it was. Scrolling and other steady movements are not reported.

    adb shell settings put global animator_duration_scale 5     # so that an emulator draws every frame
    adb shell screenrecord --bit-rate 24000000 --size 720x1280 /data/local/tmp/film.mp4
    adb pull /data/local/tmp/film.mp4
    tools/motion/flashes.py film.mp4 --pictures flashes.png

Needs numpy, OpenCV and Pillow. The exit code is 1 if anything was found.
"""
import argparse
import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw

SIZE = (180, 320)
VISIBLE = 14        # how much brighter or darker a point must be, of 255
AREA = 0.004        # the part of the screen that must be wrong


def frames(film):
    """The time and a small, slightly blurred picture of every frame. Films of the screen have no steady rate."""
    video = cv2.VideoCapture(str(film))
    while True:
        there, frame = video.read()
        if not there:
            return
        small = cv2.GaussianBlur(cv2.resize(frame, SIZE, interpolation=cv2.INTER_AREA), (5, 5), 0)
        yield video.get(cv2.CAP_PROP_POS_MSEC) / 1000, small.astype(np.int16)


def flashes(film):
    """The time, the part of the screen that is wrong, and the three frames around each flash."""
    def differ(a, b):
        return np.abs(a[1] - b[1]).max(axis=2)
    before = now = None
    for after in frames(film):
        if before is not None:
            around = differ(before, after)
            wrong = (np.minimum(differ(before, now), differ(now, after)) - around > VISIBLE).mean()
            if wrong > AREA and wrong > 1.5 * (around > VISIBLE).mean():
                yield now[0], wrong, (before[1], now[1], after[1])
        before, now = now, after


def main():
    arguments = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    arguments.add_argument("films", nargs="+", type=Path)
    arguments.add_argument("--pictures", type=Path, help="write the frames around each flash to this file")
    arguments = arguments.parse_args()
    found = [(film.name, *flash) for film in arguments.films for flash in flashes(film)]
    for name, time, wrong, _ in found:
        print(f"{name} at {time:.3f} s: {wrong:.1%} of the screen")
    print(f"{len(found)} suspicious frames in {len(arguments.films)} films")
    if arguments.pictures and found:
        width, height = SIZE
        sheet = Image.new("RGB", (3 * (width + 4), len(found) * (height + 16)), (90, 90, 90))
        for row, (name, time, _, three) in enumerate(found):
            ImageDraw.Draw(sheet).text((4, row * (height + 16) + 2), f"{name} {time:.3f} s", (255, 255, 0))
            for column, frame in enumerate(three):
                picture = Image.fromarray(np.ascontiguousarray(frame.astype(np.uint8)[:, :, ::-1]))
                sheet.paste(picture, (column * (width + 4), row * (height + 16) + 14))
        sheet.save(arguments.pictures)
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
