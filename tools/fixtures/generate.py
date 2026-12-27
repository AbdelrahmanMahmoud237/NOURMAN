#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Generates one small audio file per supported format, all synthetic, plus manifest.json.

Usage: generate.py OUTPUT_DIR   (needs ffmpeg, ffprobe, mpcenc and Monkey's Audio `mac` on PATH)

Every file carries a sine tone, so a test can check that decoding produced the right sound.
"""
import json
import math
import struct
import subprocess
import sys
from pathlib import Path

RATE, SECONDS, TONE = 44100, 3.0, 1000.0
manifest = []
problems = []


# Mixed scripts on purpose: tag readers often get encodings wrong.
TAGS = {"title": "Tëst نور", "artist": "فرقة القمر", "album": "Fixtures 試験", "album_artist": "NOURMAN",
        "track": "3/12", "disc": "2/2", "date": "2024", "genre": "Electronic"}
# These containers cannot hold tags, or their encoder cannot write them.
UNTAGGED = {"wav_16.wav", "mp2.mp2", "aac_adts.aac", "w64.w64", "au.au", "ac3.ac3", "eac3.eac3", "dts.dts", "amr_nb.amr",
            "amr_wb.amr", "dsd.dsf", "dsd.dff", "mod.mod", "s3m.s3m", "it.it", "xm.xm"}


def add(name, seconds=SECONDS, tone=TONE):
    manifest.append({"file": name, "seconds": seconds, "tone": tone, "tagged": name not in UNTAGGED})


def run(*command):
    """Collects failures so that one run reports all of them."""
    result = subprocess.run(list(map(str, command)), capture_output=True, text=True)
    if result.returncode:
        problems.append(f"{command[-1]}: {(result.stderr or result.stdout).strip()[-600:]}")


def ffmpeg(*args):
    run("ffmpeg", "-v", "error", "-y", *args)


def sine(path, seconds=SECONDS, start=0.0, rate=RATE):
    """16-bit stereo WAV. Generated here so split files join at the exact sample."""
    first, count = round(start * rate), round(seconds * rate)
    data = bytearray()
    for i in range(first, first + count):
        v = round(16000 * math.sin(2 * math.pi * TONE * i / rate))
        data += struct.pack("<hh", v, v)
    path.write_bytes(b"RIFF" + struct.pack("<I", 36 + len(data)) + b"WAVEfmt " +
                     struct.pack("<IHHIIHH", 16, 1, 2, rate, rate * 4, 4, 16) + b"data" +
                     struct.pack("<I", len(data)) + data)


ENCODED = {
    "mp3.mp3": ["-c:a", "libmp3lame", "-b:a", "192k"],
    "mp2.mp2": ["-c:a", "mp2", "-b:a", "192k"],
    "aac.m4a": ["-c:a", "aac", "-b:a", "160k"],
    "aac_adts.aac": ["-c:a", "aac", "-b:a", "160k"],
    "alac.m4a": ["-c:a", "alac"],
    "alac.caf": ["-c:a", "alac"],
    "flac.flac": ["-c:a", "flac"],
    "flac_24.flac": ["-c:a", "flac", "-sample_fmt", "s32"],
    "wav_24.wav": ["-c:a", "pcm_s24le"],
    "wav_float.wav": ["-c:a", "pcm_f32le"],
    "wav_adpcm.wav": ["-c:a", "adpcm_ms"],
    "w64.w64": ["-c:a", "pcm_s16le"],
    "aiff.aiff": ["-c:a", "pcm_s16be", "-write_id3v2", "1"],
    "au.au": ["-c:a", "pcm_s16be"],
    "vorbis.ogg": ["-c:a", "libvorbis", "-q:a", "5"],
    "flac.oga": ["-c:a", "flac", "-f", "ogg"],
    "opus.opus": ["-c:a", "libopus", "-b:a", "128k", "-ar", "48000"],
    "wma1.wma": ["-c:a", "wmav1", "-b:a", "128k"],
    "wma2.wma": ["-c:a", "wmav2", "-b:a", "128k"],
    "wavpack.wv": ["-c:a", "wavpack"],
    "tta.tta": ["-c:a", "tta"],
    "ac3.ac3": ["-c:a", "ac3", "-b:a", "192k"],
    "eac3.eac3": ["-c:a", "eac3", "-b:a", "192k"],
    "dts.dts": ["-c:a", "dca", "-strict", "-2", "-b:a", "768k", "-ar", "48000"],
    "amr_nb.amr": ["-c:a", "libopencore_amrnb", "-ar", "8000", "-ac", "1", "-b:a", "12.2k"],
    "amr_wb.amr": ["-c:a", "libvo_amrwbenc", "-ar", "16000", "-ac", "1", "-b:a", "23.85k"],
    "flac.mka": ["-c:a", "flac"],
    "opus.mka": ["-c:a", "libopus", "-ar", "48000"],
}


def ape_tag(tags):
    """APEv2 tag, for encoders that cannot write one."""
    names = {"album_artist": "Album Artist", "date": "Year"}
    items = b""
    for key, value in tags.items():
        data = value.encode()
        items += struct.pack("<II", len(data), 0) + names.get(key, key.title()).encode() + b"\0" + data

    def block(flags):
        return b"APETAGEX" + struct.pack("<IIII", 2000, len(items) + 32, len(tags), flags) + bytes(8)
    return block(0xA0000000) + items + block(0x80000000)


def cue_album(out):
    """One file, two songs with different tones, and the sheet that splits it."""
    data = bytearray()
    for i in range(RATE * 4):
        v = round(16000 * math.sin(2 * math.pi * (1000 if i < RATE * 2 else 500) * i / RATE))
        data += struct.pack("<hh", v, v)
    (out / "cue_album.wav").write_bytes(b"RIFF" + struct.pack("<I", 36 + len(data)) + b"WAVEfmt " + struct.pack(
        "<IHHIIHH", 16, 1, 2, RATE, RATE * 4, 4, 16) + b"data" + struct.pack("<I", len(data)) + data)
    (out / "cue_album.cue").write_text("""REM GENRE Electronic
REM DATE 2024
PERFORMER "فرقة القمر"
TITLE "Two Tones"
FILE "cue_album.wav" WAVE
  TRACK 01 AUDIO
    TITLE "High"
    INDEX 01 00:00:00
  TRACK 02 AUDIO
    TITLE "Low"
    PERFORMER "Someone Else"
    INDEX 00 00:01:70
    INDEX 01 00:02:00
""", encoding="utf-8")


def dsd_bits(seconds, rate=2822400):
    """Second-order sigma-delta modulator: a 1-bit stream, one int per sample."""
    a = b = 0.0
    step = 2 * math.pi * TONE / rate
    for i in range(int(seconds * rate)):
        out = 1.0 if b >= 0 else -1.0
        a += 0.4 * math.sin(step * i) - out
        b += a - 2 * out
        yield 1 if out > 0 else 0


def dsd(out):
    seconds = 1.5
    bits = list(dsd_bits(seconds))
    bits += [0] * (-len(bits) % 8)
    msb = bytearray()
    for i in range(0, len(bits), 8):
        v = 0
        for bit in bits[i:i + 8]:
            v = v << 1 | bit
        msb.append(v)
    reverse = bytes(int(f"{i:08b}"[::-1], 2) for i in range(256))
    lsb = bytes(msb).translate(reverse)
    padded = lsb + b"\x69" * (-len(lsb) % 4096)
    fmt = b"fmt " + struct.pack("<QIIIIIIQII", 52, 1, 0, 1, 1, 2822400, 1, len(bits), 4096, 0)
    data = b"data" + struct.pack("<Q", 12 + len(padded)) + padded
    (out / "dsd.dsf").write_bytes(b"DSD " + struct.pack("<QQQ", 28, 28 + len(fmt) + len(data), 0) + fmt + data)

    def chunk(tag, body):
        return tag + struct.pack(">Q", len(body)) + body + b"\0" * (len(body) % 2)
    name = b"not compressed"
    prop = b"SND " + chunk(b"FS  ", struct.pack(">I", 2822400)) + \
        chunk(b"CHNL", struct.pack(">H", 1) + b"C   ") + chunk(b"CMPR", b"DSD " + bytes([len(name)]) + name)
    body = b"DSD " + chunk(b"FVER", struct.pack(">I", 0x01050000)) + chunk(b"PROP", prop) + chunk(b"DSD ", bytes(msb))
    (out / "dsd.dff").write_bytes(chunk(b"FRM8", body))
    add("dsd.dsf", seconds)
    add("dsd.dff", seconds)


# Trackers: one pattern of 64 rows at 6 ticks and 125 BPM lasts 7.68 s. The instrument is a looped 16-sample sine.
CYCLE = [round(120 * math.sin(2 * math.pi * i / 16)) for i in range(16)]
SIGNED = bytes(v & 0xFF for v in CYCLE * 16)
PATTERN_SECONDS = 64 * 6 * 2.5 / 125


def mod():
    sample = b"sine".ljust(22, b"\0") + struct.pack(">HBBHH", len(SIGNED) // 2, 0, 64, 0, len(SIGNED) // 2)
    empty = bytes(22) + struct.pack(">HBBHH", 0, 0, 0, 0, 1)
    period = 214
    cell = bytes([period >> 8, period & 0xFF, 1 << 4, 0])
    return b"NOURMAN".ljust(20, b"\0") + sample + empty * 30 + bytes([1, 127]) + bytes(128) + b"M.K." + \
        cell + bytes(1024 - 4) + SIGNED


def s3m():
    header = b"NOURMAN".ljust(28, b"\0") + bytes([0x1A, 16, 0, 0]) + \
        struct.pack("<HHHHHH", 2, 1, 1, 0, 0x1320, 2) + b"SCRM" + bytes([64, 6, 125, 0xB0, 0, 0]) + bytes(8) + \
        bytes(2) + bytes([0]) + b"\xff" * 31
    head_len = len(header) + 2 + 4
    ins_para = (head_len + 15) // 16
    pat_para = ins_para + 5
    rows = bytes([0x20, 0x40, 1, 0]) + bytes(63)
    pattern = struct.pack("<H", len(rows) + 2) + rows
    smp_para = pat_para + (len(pattern) + 15) // 16
    ins = bytes([1]) + b"SINE.SMP".ljust(12, b"\0") + bytes([smp_para >> 16]) + struct.pack("<H", smp_para & 0xFFFF) + \
        struct.pack("<III", len(SIGNED), 0, len(SIGNED)) + bytes([64, 0, 0, 1]) + struct.pack("<I", 16000) + \
        bytes(12) + b"sine".ljust(28, b"\0") + b"SCRS"
    out = header + bytes([0, 255]) + struct.pack("<HH", ins_para, pat_para)
    out = out.ljust(ins_para * 16, b"\0") + ins
    out = out.ljust(pat_para * 16, b"\0") + pattern
    return out.ljust(smp_para * 16, b"\0") + bytes(b ^ 0x80 for b in SIGNED)


def it():
    header = b"IMPM" + b"NOURMAN".ljust(26, b"\0") + struct.pack("<HHHHHHHHH", 0x1004, 2, 0, 1, 1, 0x0214, 0x0200, 9, 0) + \
        bytes([128, 48, 6, 125, 128, 0]) + struct.pack("<HII", 0, 0, 0) + bytes([32]) + bytes([32 | 128]) * 63 + bytes([64]) * 64
    smp_off = len(header) + 2 + 8
    pat_off = smp_off + 80
    rows = bytes([1 | 128, 3, 60, 1, 0]) + bytes(63)
    pattern = struct.pack("<HHI", len(rows), 64, 0) + rows
    data_off = pat_off + len(pattern)
    sample = b"IMPS" + b"SINE.SMP".ljust(12, b"\0") + bytes([0, 64, 1 | 16, 64]) + b"sine".ljust(26, b"\0") + \
        bytes([1, 0]) + struct.pack("<IIIIIII", len(SIGNED), 0, len(SIGNED), 16000, 0, 0, data_off) + bytes(4)
    return header + bytes([0, 255]) + struct.pack("<II", smp_off, pat_off) + sample + pattern + SIGNED


def xm():
    head = b"Extended Module: " + b"NOURMAN".ljust(20, b"\0") + b"\x1a" + b"NOURMAN".ljust(20, b"\0") + \
        struct.pack("<HIHHHHHHHH", 0x0104, 276, 1, 0, 2, 1, 1, 1, 6, 125) + bytes(256)
    cells = bytes([0x83, 49, 1, 0x80]) + bytes([0x80]) * 126
    pattern = struct.pack("<IBHH", 9, 0, 64, len(cells)) + cells
    instrument = struct.pack("<I", 263) + b"sine".ljust(22, b"\0") + bytes([0]) + struct.pack("<H", 1) + \
        struct.pack("<I", 40) + bytes(96 + 48 + 48 + 14 + 2 + 22)
    sample = struct.pack("<IIIBbBBbB", len(SIGNED), 0, len(SIGNED), 64, 0, 1, 128, 12, 0) + b"sine".ljust(22, b"\0")
    delta, last = bytearray(), 0
    for b in SIGNED:
        delta.append((b - last) & 0xFF)
        last = b
    return head + pattern + instrument + sample + bytes(delta)


def main():
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    wav = out / "wav_16.wav"
    sine(wav)
    add("wav_16.wav")
    for name, args in ENCODED.items():
        tags = [] if name in UNTAGGED else [x for k, v in TAGS.items() for x in ("-metadata", f"{k}={v}")]
        if name.endswith(".wma"):
            tags += ["-metadata", "WM/Year=" + TAGS["date"]]  # where Windows programs put it
        ffmpeg("-i", wav, *args, *tags, "-bitexact", out / name)
        add(name)
    for name, command in {"ape.ape": ["mac", wav, out / "ape.ape", "-c2000"],
                          "musepack.mpc": ["mpcenc", "--overwrite", wav, out / "musepack.mpc"]}.items():
        run(*command)
        with open(out / name, "ab") as file:
            file.write(ape_tag(TAGS))
        add(name)
    dsd(out)
    cue_album(out)
    for name, data, tone in (("mod.mod", mod(), 7093789.2 / (2 * 214) / 16), ("s3m.s3m", s3m(), 1000),
                             ("it.it", it(), 1000), ("xm.xm", xm(), 2 * 8363 / 16)):
        (out / name).write_bytes(data)
        add(name, PATTERN_SECONDS, tone)

    # Two halves of one tone. Played back to back they must join without a gap.
    for i, ext in ((0, "a"), (1, "b")):
        half = out / f"half_{ext}.wav"
        sine(half, 1.5, start=1.5 * i)
        ffmpeg("-i", half, "-c:a", "flac", out / f"gapless_{ext}.flac")
        ffmpeg("-i", half, "-c:a", "libmp3lame", "-b:a", "192k", out / f"gapless_{ext}.mp3")
        half.unlink()
    (out / "corrupt.mp3").write_bytes(bytes((i * 7919 >> 3) & 0x7F for i in range(20000)))
    (out / "empty.flac").write_bytes(b"")
    # Purchased iTunes files mark their audio as `drms`. This one is only marked, not encrypted.
    plain = (out / "aac.m4a").read_bytes()
    entry = plain.index(b"mp4a", plain.index(b"stsd"))
    (out / "drm.m4p").write_bytes(plain[:entry] + b"drms" + plain[entry + 4:])

    for entry in manifest:
        probe = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "stream=codec_name", "-of", "csv=p=0",
                                str(out / entry["file"])], capture_output=True, text=True)
        print(f"{entry['file']:16} {probe.stdout.split()[0] if probe.stdout.split() else 'NOT RECOGNIZED: ' + probe.stderr.strip()}")
        if not probe.stdout.strip():
            problems.append(f"{entry['file']} is not recognized")
    if problems:
        sys.exit("\n\n".join(problems))
    (out / "manifest.json").write_text(json.dumps(manifest, indent=1))


main()
