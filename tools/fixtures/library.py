#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes a large library of tiny tagged MP3 files for performance tests.

Usage: library.py testdata/generated/mp3.mp3 OUTPUT.tar [COUNT]
Then:  adb push OUTPUT.tar /sdcard/ && adb shell tar xf /sdcard/OUTPUT.tar -C /sdcard/Music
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


def id3(tags):
    body = b""
    for key, value in tags.items():
        text = b"\x03" + str(value).encode()
        body += key.encode() + struct.pack(">I", len(text)) + b"\0\0" + text
    n = len(body)
    return b"ID3\x03\0\0" + bytes((n >> 21 & 127, n >> 14 & 127, n >> 7 & 127, n & 127)) + body


def main():
    audio, count = frames(sys.argv[1]), int(sys.argv[3]) if len(sys.argv) > 3 else 10_000
    rng = random.Random(1)
    with tarfile.open(sys.argv[2], "w") as tar:
        for i in range(count):
            album, artist = i // 10, i // 40
            words = ARABIC if artist % 5 == 0 else WORDS
            name = " ".join(rng.sample(words, 2))
            tags = {"TIT2": f"{name} {i}", "TPE1": f"{words[artist % len(words)]} {artist}", "TALB": f"{words[album % len(words)]} {album}",
                    "TRCK": f"{i % 10 + 1}/10", "TYER": 1970 + album % 55, "TCON": GENRES[artist % len(GENRES)]}
            data = id3(tags) + audio
            info = tarfile.TarInfo(f"Artist {artist}/Album {album}/{i % 10 + 1:02} {i}.mp3")
            info.size, info.mtime = len(data), 1_600_000_000 + i * 1000
            tar.addfile(info, io.BytesIO(data))


main()
