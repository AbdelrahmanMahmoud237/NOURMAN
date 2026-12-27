#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes the pictures that launchers show where widgets are chosen.

The test WidgetTest.picturesForChoosing draws them with the code of the real widgets. Give this script the folder with its
pictures, for example ui/build/outputs/connected_android_test_additional_output/debugAndroidTest/connected/<device>.
Needs Pillow."""

import sys
from pathlib import Path

from PIL import Image

NAMES = ("player", "eclipse", "tonight", "week", "recents")
TARGET = Path(__file__).resolve().parents[2] / "ui/src/main/res/drawable-xxhdpi"


def main() -> None:
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    TARGET.mkdir(exist_ok=True)
    for name in NAMES:
        picture = Image.open(Path(sys.argv[1]) / f"widget-preview-{name}.png")
        file = TARGET / f"widget_preview_{name}.webp"
        picture.save(file, "WEBP", quality=88, method=6, exact=False)
        print(f"{file.name}: {picture.width} x {picture.height}, {file.stat().st_size / 1024:.0f} KB")


if __name__ == "__main__":
    main()
