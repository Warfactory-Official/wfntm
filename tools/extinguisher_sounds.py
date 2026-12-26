#!/usr/bin/env python3
"""Cuts the fire extinguisher's sounds out of public domain recordings (all CC0, from freesound.org).

Usage: extinguisher_sounds.py <folder with the recordings as <id>.mp3, freesound's HQ previews>

  684884  Garden Hose Spraying, DrinkingPeter                     the water jet
  754321  water_hose, KenneysGarage                               it starts
  435052  Hose Sounds, JazzyBay                                   it stops; it hits concrete
  676004  Carbon dioxide fire extinguisher, long blast, craigsmith   the foam jet, start to stop
  438628  Fire Hose Spray Foam, craigsmith                        foam landing
  852533  Spraying Noise, Seth_Makes_Sounds                       the dry air that throws the sand
  627070  SAND POUR, nicoproson                                   sand in the jet and landing

For water, foam and sand each: start, loop (while it sprays), stop, land (loops where the jet comes down). Start opens on
the burst and stop on the moment the jet dies: the game plays them as the jet is seen to. All are set outdoors: treble
softened, a bounce off the ground and off things around, a faint tail. The game muffles them further with distance.
"""
import re
import subprocess
import sys
from pathlib import Path

import numpy as np

RATE = 44100
SEAM = 0.4  # seconds a loop's end is blended into its beginning
OUT = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/sounds/extinguisher'
LOUD = {'loop': -20, 'land': -25}  # LUFS
STEP = int(0.05 * RATE)
rng = np.random.default_rng(1)


def cut(name, start, end, low=100, high=18000):
    """Seconds start..end of a recording, without what lies below `low` and above `high` Hz."""
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', Path(sys.argv[1]) / f'{name}.mp3', '-af',
                          f'highpass={low},highpass={low},lowpass={high},atrim={start}:{end}', '-ac', '1', '-ar', str(RATE), '-f', 'f32le', '-'],
                         check=True, capture_output=True).stdout
    return np.frombuffer(raw, np.float32).astype(float)


def even(sound, seconds=0.25):
    """Takes the slow swells out, so a loop does not give itself away."""
    n = int(seconds * RATE)
    around = np.convolve(np.pad(sound ** 2, n, 'reflect'), np.hanning(2 * n) / n, 'same')[n:-n]
    return sound / np.sqrt(around + 1e-9)


def loop(sound):
    n = int(SEAM * RATE)
    t = np.linspace(0, np.pi / 2, n)
    out = sound[:-n].copy()
    out[:n] = out[:n] * np.sin(t) + sound[-n:] * np.cos(t)
    return out


def fade(sound, rise, fall):
    t = np.arange(len(sound)) / RATE
    return sound * np.minimum(1, t / rise) * np.minimum(1, t[::-1] / fall)


def outdoors(sound, dull, goes_round):
    """The sound heard from some steps away in the open: `dull` Hz is where its treble starts to go."""
    ring = np.zeros(int(0.9 * RATE))
    t = np.arange(len(ring)) / RATE
    ring[0] = 1
    for ms, much in ((7, 0.30), (23, 0.16), (41, -0.13), (67, 0.10), (96, -0.07), (131, 0.05)):
        ring[int(ms * RATE / 1000)] = much
    tail = rng.standard_normal(len(ring)) * np.exp(-t / 0.2) * np.minimum(1, t / 0.03)
    n = len(sound) if goes_round else len(sound) + len(ring)
    f = np.fft.rfftfreq(n, 1 / RATE)

    def soft(hz):
        return 1 / np.sqrt(1 + (f / hz) ** 2)

    late = ring.copy()
    late[0] = 0
    late += 0.42 * tail / np.sqrt(np.sum(tail ** 2))
    wrapped = np.zeros(n)
    np.add.at(wrapped, np.arange(len(late)) % n, late)
    return np.fft.irfft(np.fft.rfft(sound, n) * soft(dull) * (1 + np.fft.rfft(wrapped) * soft(2200)), n)


def loudness(sound):
    log = subprocess.run(['ffmpeg', '-hide_banner', '-nostats', '-f', 'f32le', '-ar', str(RATE), '-ac', '1', '-i', '-', '-af',
                          'ebur128', '-f', 'null', '-'], input=sound.astype(np.float32).tobytes(), check=True,
                         capture_output=True).stderr.decode()
    return max(map(float, re.findall(r' M:\s*(-?[\d.]+)', log)))


def steps(sound):
    """How strong each 50 ms is."""
    n = len(sound) // STEP
    return np.sqrt(np.mean(sound[:n * STEP].reshape(n, STEP) ** 2, 1))


def write(agent, what, sound):
    out = np.tanh(sound * 1.1) / 1.1  # rounds off the odd peak
    file = OUT / agent / f'{what}.ogg'
    file.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'f32le', '-ar', str(RATE), '-ac', '1', '-i', '-', '-map_metadata', '-1',
                    '-fflags', '+bitexact', '-flags:a', '+bitexact', '-c:a', 'libvorbis', '-q:a', '5', file],
                   input=out.astype(np.float32).tobytes(), check=True)
    f = np.fft.rfftfreq(len(out), 1 / RATE)
    power = np.abs(np.fft.rfft(out)) ** 2
    print(f'{agent:5} {what:5} {len(out) / RATE:4.2f} s  peak {np.abs(out).max():.2f}  middle {np.sum(f * power) / power.sum():5.0f} Hz  50 ms steps',
          *(round(20 * np.log10(v + 1e-6)) for v in steps(out)[:14]))


def master(agent, dull, start, jet, stop, land):
    """Loops to their loudness; start a little over the jet and stop a little under it, so they join."""
    jet = outdoors(jet, dull, True)
    jet *= 10 ** ((LOUD['loop'] - loudness(jet)) / 20)
    write(agent, 'loop', jet)
    level = np.sqrt(np.mean(jet ** 2))
    for what, sound, over in (('start', start, 1.35), ('stop', stop, 0.9)):
        sound = fade(outdoors(sound, dull, False), 0.002, 0.3)
        write(agent, what, sound * over * level / steps(sound).max())
    land = outdoors(land, dull * 0.75, True)
    write(agent, 'land', land * 10 ** ((LOUD['land'] - loudness(land)) / 20))


def main():
    # the stretches of hose without a gurgle: water must not bubble
    master('water', 4000,
           fade(even(cut(754321, 0.64, 1.4, 150), 0.1), 0.008, 0.6),
           loop(even(cut(684884, 11.8, 17.8, 150, 7000))),
           fade(cut(435052, 101.18, 101.95, 200), 0.004, 0.3),
           loop(even(cut(435052, 111.9, 116.9, 200, 6000))))

    blast = loop(even(cut(676004, 1.5, 4.2)))
    under = loop(even(cut(438628, 50, 50 + 2 * len(blast) / RATE + SEAM)))
    master('foam', 3200,
           fade(cut(676004, 1.105, 1.8), 0.004, 0.5),
           np.tile(blast, 2)[:len(under)] + 0.6 * under[:2 * len(blast)],
           fade(cut(676004, 4.32, 4.9), 0.004, 0.2),
           loop(even(cut(438628, 60, 65, 100, 1800))))

    air, grains = even(cut(852533, 11.6, 15.4, 1300)), even(cut(627070, 12, 15.8, 1300))
    puff, falls = fade(cut(852533, 16.1, 16.3, 900), 0.004, 0.03), fade(cut(627070, 16, 16.8, 900), 0.03, 0.7)
    end = 0.35 * falls * np.abs(puff).max() / np.abs(falls).max()
    end[:len(puff)] += puff
    master('sand', 4800,
           fade(cut(852533, 11.065, 11.8, 900), 0.004, 0.5),
           loop(air + 1.6 * grains[:len(air)]),
           end,
           loop(even(cut(627070, 12, 18, 900))))


if __name__ == '__main__':
    main()
