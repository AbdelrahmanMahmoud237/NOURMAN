#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Draws the full moon the app shows, with its dark seas roughly where they are. No photograph is used.

    tools/branding/moon.py theme/src/main/res/drawable-nodpi/moon.webp

Needs numpy and Pillow. The same versions give the same picture.
"""
import sys

import numpy as np
from PIL import Image

SIZE, FINE = 720, 2
N = SIZE * FINE

# The dark seas: selenographic longitude and latitude, half their width and height in degrees, and how dark they are.
SEAS = [
    ("Imbrium", -16, 33, 20, 17, 1.0), ("Serenitatis", 18, 28, 12, 11, 1.0), ("Tranquillitatis", 31, 8, 15, 11, 1.1), ("Crisium", 59, 17, 8, 6.5, 1.15),
    ("Fecunditatis", 51, -7, 9, 14, 0.9), ("Nectaris", 35, -15, 6.5, 6.5, 0.9), ("Nubium", -16, -21, 12, 10, 0.8), ("Humorum", -39, -24, 7, 7, 1.0),
    ("Procellarum north", -56, 32, 15, 17, 0.8), ("Procellarum", -55, 8, 17, 17, 0.95), ("Procellarum south", -42, -7, 13, 9, 0.8), ("Insularum", -28, 6, 12, 9, 0.7),
    ("Cognitum", -23, -10, 8, 6, 0.75), ("Vaporum", 4, 13, 6, 5, 0.7), ("Frigoris", -10, 57, 26, 3.6, 0.6), ("Frigoris east", 24, 55, 14, 3.6, 0.55),
    ("Sinus Medii", 1, 1, 5, 4, 0.5), ("Sinus Roris", -52, 50, 9, 5, 0.6), ("Grimaldi", -68, -5, 2.6, 3, 1.0), ("Plato", -9, 51.5, 1.9, 1.4, 1.0),
    ("Humboldtianum", 78, 56, 5, 4, 0.6), ("Marginis", 84, 13, 4, 7, 0.5), ("Smythii", 86, -2, 4, 6, 0.5),
]

# Young craters with bright rays: longitude, latitude, radius in degrees, how far the rays go, how bright they are.
YOUNG = [
    ("Tycho", -11, -43, 1.6, 62, 1.0), ("Copernicus", -20, 10, 1.7, 17, 0.9), ("Kepler", -38, 8, 0.9, 11, 0.85), ("Aristarchus", -47.5, 23.7, 0.9, 9, 1.3),
    ("Proclus", 47, 16, 0.8, 11, 0.8), ("Langrenus", 61, -9, 1.9, 8, 0.4), ("Stevinus", 54, -32, 1.1, 14, 0.6), ("Thales", 50, 62, 0.8, 12, 0.5),
    ("Anaxagoras", -10, 73, 1.0, 14, 0.5), ("Byrgius", -64, -25, 0.8, 9, 0.6), ("Menelaus", 16, 16, 0.6, 5, 0.6), ("Manilius", 9, 14.5, 0.7, 4, 0.5),
]


def noise(p, cells, seed):
    """Smooth noise from -1 to 1 at the points p, which lie on a ball of radius 1."""
    lattice = np.random.default_rng(seed).uniform(-1, 1, (64, 64, 64)).astype(np.float32)
    q = p * cells + 31.7
    i = np.floor(q).astype(np.int32)
    f = q - i
    f = f * f * f * (f * (f * 6 - 15) + 10)
    out = np.zeros(p.shape[:-1], np.float32)
    for dx in (0, 1):
        for dy in (0, 1):
            for dz in (0, 1):
                weight = (f[..., 0] if dx else 1 - f[..., 0]) * (f[..., 1] if dy else 1 - f[..., 1]) * (f[..., 2] if dz else 1 - f[..., 2])
                out += weight * lattice[(i[..., 0] + dx) & 63, (i[..., 1] + dy) & 63, (i[..., 2] + dz) & 63]
    return out


def layers(p, cells, count, seed, rough=0.5):
    out, strength, total = 0, 1.0, 0.0
    for k in range(count):
        out = out + strength * noise(p, cells * 2 ** k, seed + k)
        total += strength
        strength *= rough
    return out / total


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def place(lon, lat):
    lon, lat = np.radians(lon), np.radians(lat)
    return np.array([np.cos(lat) * np.sin(lon), -np.sin(lat), np.cos(lat) * np.cos(lon)], np.float32)


def draw():
    axis = (np.arange(N, dtype=np.float32) + 0.5) / N * 2 - 1
    x, y = np.meshgrid(axis, axis)
    r = np.hypot(x, y)
    p = np.stack([x, y, np.sqrt(np.clip(1 - r * r, 0, 1))], -1)
    p /= np.linalg.norm(p, axis=-1, keepdims=True)

    def window(c, angle):
        """The part of the picture that is within an angle around c."""
        half = np.sin(min(angle, np.pi / 2)) + 2 / N
        i, j = [slice(max(0, int((m - half + 1) * N / 2)), min(N, int((m + half + 1) * N / 2) + 1)) for m in (c[1], c[0])]
        return i, j

    def compass(c):
        east = np.cross(np.array([0, -1, 0], np.float32), c)
        east /= np.linalg.norm(east)
        return east, np.cross(c, east)

    fine = layers(p, 9, 5, 41, 0.62)
    q = p + np.stack([0.17 * layers(p, 2.8, 5, s, 0.6) for s in (11, 21, 31)], -1)
    q /= np.linalg.norm(q, axis=-1, keepdims=True)

    # The seas. Neighbors flow together, and their shores are ragged.
    flood, depth = np.zeros((N, N), np.float32), np.zeros((N, N), np.float32)
    for _, lon, lat, w, h, dark in SEAS:
        c = place(lon, lat)
        east, north = compass(c)
        d = np.hypot(q @ east / np.sin(np.radians(w)), q @ north / np.sin(np.radians(h)))
        part = np.where(q @ c > 0, 1 - smooth(0.45, 1.5, d), 0)
        flood += part
        depth += part * dark
    shore = flood + 0.13 * fine
    sea = smooth(0.31, 0.66, shore) * depth / np.maximum(flood, 1e-3)
    sea *= 0.90 + 0.30 * layers(p, 4, 5, 61, 0.6) + 0.10 * smooth(0.7, 1.3, flood)
    sea = np.clip(sea, 0, 1.2)

    high = 0.79 + 0.17 * layers(p, 3.5, 7, 71, 0.68) + 0.07 * fine
    light = high * (1 - 0.46 * sea)

    # Craters: many small ones, mostly in the bright land. Each has a floor in the shade and a rim in the light.
    random = np.random.default_rng(1969)
    sun = np.array([-0.62, -0.60, 0.5], np.float32)
    sun /= np.linalg.norm(sun)
    for _ in range(5200):
        c = random.normal(size=3).astype(np.float32)
        c /= np.linalg.norm(c)
        size, strength, keep = np.radians(0.40 * random.pareto(1.75) + 0.24), random.uniform(0.4, 1.0), random.random()
        if c[2] < 0.03 or size > np.radians(4.6):
            continue
        at = window(c, size * 1.9)
        flat = sea[at].mean()
        if flat > 0.3 and keep < 0.86:
            continue
        away = p[at] - c
        long = np.linalg.norm(away, axis=-1)
        d = long / size
        side = (away @ sun) / (long + 1e-6)
        wall = smooth(0.45, 0.86, d) * (1 - smooth(0.90, 1.22, d))
        outside = smooth(0.95, 1.1, d) * (1 - smooth(1.15, 1.8, d))
        light[at] += strength * (1 - 0.35 * min(flat, 1)) * (-0.12 * wall * side + 0.05 * outside * side - 0.024 * (1 - smooth(0.4, 0.8, d)))

    # The young ones have thrown bright dust far over the ground.
    for k, (_, lon, lat, size, reach, bright) in enumerate(YOUNG):
        c = place(lon, lat)
        at = window(c, np.radians(reach))
        near = p[at]
        d = np.degrees(np.arccos(np.clip(near @ c, -1, 1)))
        east, north = compass(c)
        way = np.arctan2(near @ north, near @ east) + 0.10 * layers(near, 6, 2, 700 + k)
        random = np.random.default_rng(300 + k)
        rays = np.zeros_like(d)
        for _ in range(23):
            angle, wide, far = random.uniform(-np.pi, np.pi), random.uniform(0.02, 0.10), random.uniform(0.3, 1.0)
            turn = np.abs((way - angle + np.pi) % (2 * np.pi) - np.pi)
            rays = np.maximum(rays, np.exp(-(turn / wide) ** 2) * (1 - smooth(0.12 * reach * far, reach * far, d)) * random.uniform(0.4, 1))
        rays *= np.clip(0.62 + 0.9 * layers(near, 16, 4, 500 + k, 0.7), 0, 1.3)
        halo = 1 - smooth(size * 0.9, size * 4.2, d)
        ring = smooth(size * 0.55, size * 0.95, d) * (1 - smooth(size, size * 1.6, d))
        light[at] += bright * (0.15 * np.clip(rays, 0, 1) * smooth(size, size * 2.5, d) + 0.14 * halo + 0.09 * ring)

    # A full moon is almost as bright at its edge as in the middle, because its ground is so rough.
    light *= 0.70 + 0.30 * p[..., 2] ** 0.55
    light = np.clip(light, 0, 1.08) / 1.08
    light = np.clip(0.5 + (light - 0.5) * 1.18, 0, 1) ** 1.04
    cover = np.clip((1 - r) * N / 2 + 0.5, 0, 1)

    def small(a):
        return a.reshape(SIZE, FINE, SIZE, FINE).mean((1, 3))

    alpha = small(cover)
    gray = small(light * cover) / np.maximum(alpha, 1e-3)
    out = np.stack([gray, gray * 0.995, gray * 0.98, alpha], -1)
    return Image.fromarray((np.clip(out, 0, 1) * 255 + 0.5).astype(np.uint8))


if __name__ == "__main__":
    draw().save(sys.argv[1], quality=88, alpha_quality=90, method=6, exact=False)
