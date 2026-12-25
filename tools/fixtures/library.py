#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes a large library of tiny tagged MP3 files for performance tests.

Usage: library.py testdata/generated/mp3.mp3 OUTPUT.tar [COUNT] [--covers]
Then:  adb push OUTPUT.tar /sdcard/ && adb shell tar xf /sdcard/OUTPUT.tar -C /sdcard/Music

With --covers (needs Pillow), 3 of 5 albums get a cover.jpg, 1 of 5 has pictures inside its files, and 1 of 5 has none.
"""
import io
import random
import struct
import sys
import tarfile

WORDS = "Night River Glass Signal Echo Harbor Velvet Static Orbit Dust Copper Winter Paper Neon Hollow Tide".split()
ARABIC = "قمر ليل نور بحر صوت ريح ظل مطر حلم نجم".split()
GENRES = "Electronic Rock Jazz Pop Ambient Folk Classical Hip-Hop".split()


def frames(source, count=10):
    data = source.read_bytes() if hasattr(source, "read_bytes") else open(source, "rb").read()
    if data[:3] == b"ID3":
        data = data[10 + sum(b << shift for b, shift in zip(data[6:10], (21, 14, 7, 0))):]
    size = 144 * 192000 // 44100  # 192 kbit/s at 44.1 kHz, plus padding on some frames
    end = 0
    for _ in range(count):
        end += size + (data[end + 2] >> 1 & 1)
    return data[:end]


def id3(tags, picture=None):
    body = b""
    for key, value in tags.items():
        text = b"\x03" + str(value).encode()
        body += key.encode() + struct.pack(">I", len(text)) + b"\0\0" + text
    if picture:
        frame = b"\0image/jpeg\0\x03\0" + picture
        body += b"APIC" + struct.pack(">I", len(frame)) + b"\0\0" + frame
    n = len(body)
    return b"ID3\x03\0\0" + bytes((n >> 21 & 127, n >> 14 & 127, n >> 7 & 127, n & 127)) + body


def covers(count=40, size=1000):
    """Draws abstract landscapes with a moon. Every picture is made here, so nothing needs a license."""
    from PIL import Image, ImageDraw

    rng, out = random.Random(2), []
    for _ in range(count):
        dark, light = [[rng.randrange(lo, hi) for _ in range(3)] for lo, hi in ((10, 90), (110, 235))]
        ramp = Image.linear_gradient("L").resize((size, size))
        picture = Image.composite(Image.new("RGB", (size, size), tuple(light)), Image.new("RGB", (size, size), tuple(dark)), ramp)
        draw = ImageDraw.Draw(picture)
        x, y, r = rng.randrange(250, 750), rng.randrange(200, 500), rng.randrange(90, 300)
        draw.ellipse((x - r, y - r, x + r, y + r), fill=tuple(min(255, c + 60) for c in light))
        ridge = [(i * size // 8, rng.randrange(620, 860)) for i in range(9)]
        draw.polygon([(0, size), *ridge, (size, size)], fill=tuple(c // 3 for c in dark))
        data = io.BytesIO()
        picture.save(data, "JPEG", quality=88)
        out.append(data.getvalue())
    return out


def main():
    args = [a for a in sys.argv[1:] if a != "--covers"]
    audio, count = frames(args[0]), int(args[2]) if len(args) > 2 else 10_000
    pictures = covers() if "--covers" in sys.argv else []
    rng = random.Random(1)
    with tarfile.open(args[1], "w") as tar:
        for i in range(count):
            album, artist = i // 10, i // 40
            words = ARABIC if artist % 5 == 0 else WORDS
            name = " ".join(rng.sample(words, 2))
            tags = {"TIT2": f"{name} {i}", "TPE1": f"{words[artist % len(words)]} {artist}", "TALB": f"{words[album % len(words)]} {album}",
                    "TRCK": f"{i % 10 + 1}/10", "TYER": 1970 + album % 55, "TCON": GENRES[artist % len(GENRES)]}
            picture = pictures[album % len(pictures)] if pictures else None
            if picture and album % 5 < 3 and i % 10 == 0:
                info = tarfile.TarInfo(f"Artist {artist}/Album {album}/cover.jpg")
                info.size, info.mtime = len(picture), 1_600_000_000
                tar.addfile(info, io.BytesIO(picture))
            data = id3(tags, picture if album % 5 == 3 else None) + audio
            info = tarfile.TarInfo(f"Artist {artist}/Album {album}/{i % 10 + 1:02} {i}.mp3")
            info.size, info.mtime = len(data), 1_600_000_000 + i * 1000
            tar.addfile(info, io.BytesIO(data))


main()
