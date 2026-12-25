#!/usr/bin/env python3
"""Sound of the extended title intro: WFCore's own, then sign, spray and geiger counter on title_intro.py's frames.

title_sound.py <wfcore assets dir> <hbm sounds dir> <wflib sounds dir>     writes sounds/title/intro.ogg
"""
import subprocess
import sys
from pathlib import Path

import numpy as np
from scipy.signal import butter, sosfilt

import title_intro as t

RATE = 48000
LENGTH = 5.6
OUT = t.OUT / "sounds/title/intro.ogg"


def read(path):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-ac", "2", "-ar", str(RATE), "-f", "f32le", "-"],
                         check=True, capture_output=True).stdout
    return np.frombuffer(raw, "<f4").reshape(-1, 2).astype(float)


def band(x, low, high):
    return sosfilt(butter(2, [low, high], "band", fs=RATE, output="sos"), x, axis=0)


def pitched(x, factor):
    at = np.arange(0, len(x) - 1, factor)
    return np.column_stack([np.interp(at, np.arange(len(x)), x[:, c]) for c in (0, 1)])


def shaped(x, points):
    """x under a volume curve of (seconds, gain) points."""
    s, v = zip(*points)
    return x * np.interp(np.arange(len(x)) / RATE, s, v)[:, None]


def main(assets, hbm, wflib):
    rng = np.random.default_rng(5)
    base = read(assets / "sounds/title/intro.ogg")
    mix = np.zeros((round(LENGTH * RATE), 2))

    def add(x, frame, peak, pan=0.):
        """At a frame, with this peak; pan -1 left .. 1 right."""
        i = round(frame / 60 * RATE)
        x = x[:len(mix) - i] * peak / np.abs(x).max() * [min(1, 1 - pan), min(1, 1 + pan)]
        mix[i:i + len(x)] += x

    def pan(x):
        return (min(max(x, 100), 1400) - 750) / 1300

    n = round(.3 * RATE)
    whoosh = band(rng.normal(size=(n, 2)), 250, 1800) * (np.linspace(0, 1, n) ** 3)[:, None]
    add(whoosh, t.IMPACT - 18, .16, .3)
    clang = read(hbm / "block/metalimpact1.ogg")
    add(shaped(clang, [(0, 1), (.12, .6), (.42, .16), (1, 0)]), t.IMPACT, .55, .3)
    s = np.arange(round(.4 * RATE)) / RATE
    add(np.sin(2 * np.pi * (52 * s + 28 * (1 - np.exp(-s * 25)) / 25))[:, None] * np.exp(-s * 11)[:, None] * [1, 1], t.IMPACT, .42)

    # acid spray: the hiss while the nozzle is open, sizzle on the metal until the green has settled
    spray, settled = (t.SPRAY_END - t.SPRAY) / 60, (t.SETTLED - t.SPRAY) / 60
    hiss = read(wflib / "grenade/smoke_hiss.ogg")[round(.3 * RATE):]
    add(shaped(band(hiss, 500, 9000), [(0, 0), (.06, 1), (spray - .1, .85), (spray + .25, 0)]), t.SPRAY - 2, .44, -.25)
    n = round((settled + .5) * RATE)
    pops = np.zeros((n, 2))
    for _ in range(520):
        i, k = rng.integers(0, n - 900), int(rng.integers(60, 800))
        pops[i:i + k] += rng.normal(size=(k, 1)) * np.exp(-np.arange(k) / (k / 5))[:, None] * rng.uniform(.1, 1) ** 2 * rng.uniform(.5, 1, 2)
    add(shaped(band(pops, 1800, 11000), [(0, 0), (.5, 1), (settled - .3, .8), (settled + .5, 0)]), t.SPRAY + t.FLIGHT, .22)
    splat = read(hbm / "weapon/bodysplat.ogg")[:round(.45 * RATE)]
    for x in (120, 330, 560, 820, 1080, 1330):
        add(shaped(pitched(splat, rng.uniform(.85, 1.3)), [(0, 1), (.2, .6), (.34, 0)]), t.hit_frame(x), rng.uniform(.18, .28), pan(x))

    # geiger counter: single ticks, a rush as the logo is covered, then thinning out
    clicks = [read(hbm / f"tool/geiger{i}.ogg") for i in (1, 2, 3, 4, 5, 6)]
    now, end = t.SPRAY / 60 + .15, LENGTH - .45
    while now < end:
        hot = np.interp(now, [t.SPRAY / 60, t.SPRAY_END / 60, t.SETTLED / 60, end], [0, 1, 1, .15])
        kind = clicks[int(rng.integers(0, 2 + round(4 * hot)))]
        add(kind, now * 60, .38 * rng.uniform(.75, 1), .15)
        now += max(.03, rng.exponential(.26 - .2 * hot))

    peak = np.abs(mix).max()
    if peak > .62:
        mix *= .62 / peak
    mix[:len(base)] += base
    mix[-round(.15 * RATE):] *= np.linspace(1, 0, round(.15 * RATE))[:, None]
    assert np.abs(mix).max() < .95, "clips"
    before = round(1.9 * RATE)
    assert np.allclose(mix[:before], base[:before]), "WFCore's part changed"
    OUT.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", "2", "-i", "-", "-map_metadata", "-1",
                    "-c:a", "libvorbis", "-q:a", "6", OUT], input=mix.astype("<f4").tobytes(), check=True)
    print("peak %.1f dB" % (20 * np.log10(np.abs(mix).max())))


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*map(Path, sys.argv[1:]))
