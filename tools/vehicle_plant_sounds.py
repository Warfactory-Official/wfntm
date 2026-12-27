"""Cuts, layers and masters the Vehicle Assembly Plant's sounds: sounds/vehicle_plant/*.ogg + sounds.json.

usage: python3 tools/vehicle_plant_sounds.py <folder with SOURCES as <key>.wav>

Sources: Sonniss #GameAudioGDC bundles (royalty-free for games, no credit needed; not to be passed on as a sound library,
not for training AI), https://archive.org/download/sonniss-gdc-<year>-game-audio-bundle-normalized/<path>
"""
import json
import pathlib
import subprocess
import sys

import numpy as np
from scipy import signal

ASSETS = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/wfntm"
RATE = 48000
PEAK = 10 ** (-1.5 / 20)
SQUASH = 10 ** (3 / 20)  # most a peak is limited by; spikier takes stay quieter instead

SOURCES = {
    "axis_pole": "2017 Pole Position - Hydraulics & Pneumatics Library/Robot_1_axle_1_speed_-1_MKH8060.wav",
    "crane": "2020 Ivo Vicic - Industrial hall/03 Industrial hall overhead crane_ lifting crane hook operation_fast_crane departure.wav",
    "motorlong": "2019 3maze - Electric Motors/motor_long_006.wav",
    "hum": "2024 BluezoneCorp - High Voltage/Bluezone_BC0299_electricity_transformer_hum_low_003.wav",
    "weldmicro": "2018 Wakerone - Electric Deluxe/70-Welding-Electric-Micro1.wav",
    "arc": "2018 Hear and Now Sound - High Voltage Electricity - The Essential Collection/Arc Weld Electrical Sparks 3.wav",
    "blower": "2020 Pole Position - The Ironwork Machinery Library/Compressed_Air_Blower_On_Run_Air_Release_Sustained_Off_CO100k.wav",
    "spurt": "2017 Fascinated Sound - Scene Shop Tool Box/Compressed Air 06 Hiss and Spurt.wav",
    "hydrel": "2023 Justsoundeffects - Industrial Robot/MECHHydr_Hydraulic Pressure Releasing_JSE_IR_01_Stereo.wav",
    "snap": "2023 Justsoundeffects - Industrial Robot/MECHClik_Tools Metal Snapping_JSE_IR_01_Mono.wav",
    "mach2": "2017 Pole Position - Hydraulics & Pneumatics Library/Machine_2_mono_02.wav",
    "drill": "2024 Jake Fielding - Drill - Foley & Bursts/TOOLPowr_Drill Burst, Rev, Mechanical Tool, Electric,_Jake Fielding_Drill_09.wav",
    "demimpact": "2023 BluezoneCorp - Demolisher - Robot/Bluezone_BC0290_demolisher_metal_impact_002.wav",
    "plate": "2019 BlueZone - Heavy Metal Impact Sound Effects/Bluezone_BC0251_heavy_metal_impact_metal_plate_medium.wav",
    "platehit": "2017 SoundBits - The Blacksmith/Metal_Plate_Hit_02_06.wav",
    "tank": "2019 BlueZone - Heavy Metal Impact Sound Effects/Bluezone_BC0251_heavy_metal_impact_large_tank_01_03.wav",
    "fdoor": "2019 BlueZone - Heavy Metal Impact Sound Effects/Bluezone_BC0251_heavy_metal_impact_factory_door_vibrating_02_03.wav",
    "hood": "2020 Soundholder - Car Foley 2/Nissan Qashqai I 1.6 Foley EXT - hood close mono.wav",
    "lever14": "2024 BluezoneCorp - Industrial Lever Switch/Bluezone_BC0302_industrial_lever_switch_014.wav",
    "lever39": "2024 BluezoneCorp - Industrial Lever Switch/Bluezone_BC0302_industrial_lever_switch_039.wav",
    "levers": "2024 BluezoneCorp - Industrial Lever Switch/Bluezone_BC0302_industrial_lever_switch_small_003.wav",
    "chain": "2017 Soundopolis - Heavy Metal!/Chain Movement_On Metal_Variety_Fienup_001.wav",
    "hall": "2017 Double Trouble Audio - Machine Hall/Medium Distance - Machine Hall, Ambiance, Air Compressor, Hydraulics 01.wav",
    "alarm5": "2020 David Dumais Audio - Alarms Sound Fx Pack 1/LargeAlarm5.2_Single_Slow_DDM_Loop.wav",
}
folder = pathlib.Path(sys.argv[1])
cache = {}


def take(key, start=0.0, end=None):
    """Mono, 48 kHz."""
    if key not in cache:
        raw = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", str(folder / f"{key}.wav"), "-af",
                              "aresample=48000:resampler=soxr:precision=28", "-ac", "1", "-f", "f32le", "-"],
                             capture_output=True, check=True).stdout
        cache[key] = np.frombuffer(raw, np.float32).astype(float)
    return cache[key][int(start * RATE):None if end is None else int(end * RATE)].copy()


def cut(x, low=45, high=17000):
    """Rumble out below, fizz above."""
    return signal.sosfiltfilt(signal.butter(2, [low, high], "band", fs=RATE, output="sos"), x)


def bell(x, at, gain, q=1.0):
    a, w = 10 ** (gain / 40), 2 * np.pi * at / RATE
    alpha = np.sin(w) / 2 / q
    b = np.array([1 + alpha * a, -2 * np.cos(w), 1 - alpha * a])
    return signal.lfilter(b, [1 + alpha / a, -2 * np.cos(w), 1 - alpha / a], x) if gain else x


def fade(x, rise=0.002, fall=0.05):
    a, b = min(len(x), int(rise * RATE)), min(len(x), int(fall * RATE))
    x = x.copy()
    x[:a] *= np.sin(np.linspace(0, np.pi / 2, a)) ** 2
    x[len(x) - b:] *= np.cos(np.linspace(0, np.pi / 2, b)) ** 2
    return x


def mix(*layers):
    """(seconds in, decibels, sound)"""
    out = np.zeros(max(int(at * RATE) + len(x) for at, _, x in layers))
    for at, level, x in layers:
        out[int(at * RATE):int(at * RATE) + len(x)] += x * 10 ** (level / 20)
    return out


def loop(x, cross=0.5):
    """Its end laid over its start at equal power; starts on a rising zero."""
    n = int(cross * RATE)
    t = np.linspace(0, np.pi / 2, n)
    body = x[:-n].copy()
    body[:n] = body[:n] * np.sin(t) + x[-n:] * np.cos(t)
    rising = np.flatnonzero((body[:-1] <= 0) & (body[1:] > 0))
    return np.roll(body, -rising[0] - 1)


def even(x, window=0.4):
    """Slow level swings of a take halved, so that its loop does not pump."""
    level = np.sqrt(signal.fftconvolve(np.pad(x ** 2, int(window * RATE), "reflect"), np.hanning(int(window * RATE)) / (window * RATE / 2),
                                       "same")[int(window * RATE):-int(window * RATE)].clip(1e-12))
    return x * (np.median(level) / level) ** 0.7


def loudness(x):
    """Loudest 400 ms, K-weighted (BS.1770)."""
    x = signal.lfilter([1.53512485958697, -2.69169618940638, 1.19839281085285], [1, -1.69065929318241, 0.73248077421585], x)
    x = signal.lfilter([1, -2, 1], [1, -1.99004745483398, 0.99007225036621], x)
    n = int(0.4 * RATE)
    power = np.convolve(np.pad(x ** 2, (0, max(0, n - len(x)))), np.ones(n) / n, "valid") if len(x) < 4 * n \
        else np.array([np.mean(x[i:i + n] ** 2) for i in range(0, len(x) - n + 1, n // 4)])
    return -0.691 + 10 * np.log10(power.max() + 1e-12)


def true_peak(x):
    return np.abs(signal.resample_poly(np.pad(x, 64), 4, 1)).max()


def norm(x):
    return x / np.abs(x).max()


def strikes():
    """Air impact wrench: motor, air, and hammer blows at 24 a second that slow as the nut seats."""
    for shift, seconds in ((0.0, 0.62), (0.12, 0.5), (0.24, 0.74)):
        n = int(seconds * RATE)
        motor = fade(norm(cut(take("drill", 0.24 + shift, 0.24 + shift + seconds), 250, 9000)), 0.02, 0.08)[:n]
        air = fade(norm(cut(take("blower", 2 + shift, 2 + shift + seconds), 900, 9000)), 0.01, 0.12)
        blow = fade(norm(cut(take("snap", 2.29, 2.36), 180, 10000)), 0.0005, 0.04)
        layers, at, k = [(0, -13, motor), (0, -17, air)], 0.09, 0
        while at < seconds - 0.05:
            layers.append((at, -3 - 2.5 * (k % 2) - 1.2 * (k % 3), blow))
            at += 0.041 + 0.012 * (at / seconds) ** 2
            k += 1
        layers.append((seconds - 0.06, -14, fade(norm(cut(take("hydrel", 1.02, 1.3), 700, 12000)), 0.005, 0.2)))
        yield mix(*layers)


def grips():
    """Suction cups landing: valve click, thump, air drawn in."""
    for click, air in ((0.01, 1.05), (4.05, 2.66), (6.05, 4.45)):
        drawn = fade(norm(cut(take("hydrel", air, air + 0.32), 500, 9000))[::-1], 0.12, 0.05)
        yield mix((0, -5, fade(norm(cut(take("snap", click, click + 0.24), 120, 9000)), 0.001, 0.12)), (0.04, -13, drawn))


def releases():
    for start, end in ((1.02, 1.62), (2.62, 3.24), (6.16, 6.62)):
        x = norm(cut(take("hydrel", start, end), 160, 11000))
        yield fade(x * np.exp(-np.arange(len(x)) / RATE * 4.5), 0.003, 0.2)


def panels():
    """Sheet metal meeting the hull: short, the hull holds it."""
    for key, start, long, click in (("demimpact", 0.05, 0.55, 2.29), ("platehit", 0.03, 0.6, 2.68), ("plate", 0.0, 0.55, 5.01)):
        x = norm(cut(take(key, start, start + long), 70, 9000))
        yield mix((0, -3, fade(x * np.exp(-np.arange(len(x)) / RATE * 7), 0.001, 0.2)),
                  (0.006, -10, fade(norm(cut(take("snap", click, click + 0.09), 200, 10000)), 0.001, 0.05)))


def loads():
    """What the crane sets down."""
    for key, bonnet, long in (("tank", 0.61, 1.5), ("fdoor", 3.70, 1.6)):
        x = norm(cut(take(key, 0, long), 35, 6000))
        yield mix((0, -4, fade(x * np.exp(-np.arange(len(x)) / RATE * 3.2), 0.001, 0.6)),
                  (0.004, -5, fade(norm(cut(take("hood", bonnet, bonnet + 0.4), 40, 9000)), 0.001, 0.2)))


def horn(notes):
    x = signal.resample_poly(take("alarm5", 0, 0.75), 5, 4)
    x = norm(cut(x, 150, 3800))
    return mix(*((at, level, fade(x[:int(long * RATE)], 0.012, 0.1)) for at, long, level in notes))


# name: (loudest 400 ms in LUFS, loops, takes)
SOUNDS = {
    # one real robot axis at its steady speed; played faster and louder the faster the arm goes
    "servo": (-17, True, lambda: [loop(even(bell(cut(take("axis_pole", 1.55, 4.15), 60, 12000), 300, -2)), 0.4)]),
    "crane": (-18, True, lambda: [loop(even(cut(take("crane", 43, 51), 40, 9000)), 1)]),
    "hoist": (-18, True, lambda: [loop(even(cut(take("motorlong", 1.4, 4.7), 70, 8000)), 0.5)]),
    "magnet": (-20, True, lambda: [loop(bell(cut(take("hum", 6, 11), 45, 1800), 200, 4), 1)]),
    "weld": (-17, True, lambda: [loop(mix((0, 0, norm(even(bell(cut(take("weldmicro", 0.4, 6.4), 110, 11000), 5500, -3)))),
                                          (0, -11, norm(cut(take("arc", 0.5, 6.5), 200, 10000)))), 0.6)]),
    "spray": (-20, True, lambda: [loop(bell(cut(take("blower", 1.6, 5.6), 350, 8500), 5000, -4, 0.7), 0.5)]),
    "tracks": (-18, True, lambda: [loop(even(cut(take("chain", 0.3, 7.3), 60, 10000), 0.8), 0.8)]),
    "hall": (-24, True, lambda: [loop(even(cut(take("hall", 17.4, 30.4), 45, 7000), 1.5), 2)]),
    "wrench": (-16, False, lambda: list(strikes())),
    "grip": (-19, False, lambda: list(grips())),
    "release": (-20, False, lambda: list(releases())),
    "panel": (-15, False, lambda: list(panels())),
    "load": (-13, False, lambda: list(loads())),
    "tool": (-20, False, lambda: [fade(cut(take("lever14", 0.24, 0.8), 80, 10000), 0.002, 0.25),
                                  fade(cut(take("lever39", 0, 0.6), 80, 10000), 0.002, 0.25),
                                  fade(cut(take("levers", 0.06, 0.36), 80, 10000), 0.002, 0.12)]),
    "strike": (-18, False, lambda: list(strikes_of_arc())),
    "valve": (-21, False, lambda: [fade(cut(take("spurt", 0.01, 0.45), 250, 10000), 0.004, 0.2),
                                   fade(cut(take("hydrel", 4.42, 4.9), 250, 10000), 0.004, 0.25)]),
    "stands": (-17, False, lambda: [fade(cut(take("mach2", 0.08, 1.75), 45, 11000), 0.03, 0.3)]),
    "start": (-17, False, lambda: [horn(((0, 0.42, 0), (0.62, 0.42, 0)))]),
    "done": (-17, False, lambda: [mix((0, 0, horn(((0, 0.8, 0),))), (0.55, -9, fade(norm(cut(take("mach2", 0.08, 1.75), 45, 11000)), 0.05, 0.4)))]),
}
ONCE = 28  # blocks heard; loops the same


def strikes_of_arc():
    """An arc catching: its snap, then a burst that settles into the weld loop."""
    for i, at in enumerate(arcs()):
        burst = norm(cut(take("weldmicro", 2 + i, 2.35 + i), 110, 11000))
        yield fade(mix((0, 0, burst * np.exp(-np.arange(len(burst)) / RATE * 7)), (0, -4, norm(cut(take("arc", at, at + 0.3), 150, 11000)))),
                   0.001, 0.15)


def arcs():
    """The three hardest strikes of the arc recording, apart from each other."""
    x = np.abs(cut(take("arc"), 150, 11000))[:-RATE]
    hop = RATE // 100
    rise = np.diff(x[:len(x) // hop * hop].reshape(-1, hop).max(1))
    found = []
    for i in np.argsort(-rise):
        if all(abs(i - f) > 100 for f in found):
            found.append(i)
        if len(found) == 3:
            return [f / 100 for f in found]


def main():
    out = ASSETS / "sounds/vehicle_plant"
    out.mkdir(parents=True, exist_ok=True)
    for old in out.glob("*.ogg"):
        old.unlink()
    index = {}
    for name, (target, loops, takes) in SOUNDS.items():
        files = []
        for i, x in enumerate(takes()):
            x -= x.mean()
            x *= 10 ** ((target - loudness(x)) / 20)
            over = true_peak(x) / PEAK
            most = SQUASH * (2 if name in ("tracks", "weld") else 1)  # crackle and rattle: dense enough to hide more
            if over > most:
                x *= most / over
                over = most
            if over > 1:  # only blows get here: rounds off their very tips, then turns down what is left
                knee = PEAK * 0.6
                big = np.abs(x) > knee
                x[big] = np.sign(x[big]) * (knee + (PEAK - knee) * np.tanh((np.abs(x[big]) - knee) / (PEAK - knee)))
                x *= min(1, PEAK / true_peak(x))
            file = name if loops or i == 0 and len(files) == 0 and name in ("stands", "start", "done") else f"{name}_{i + 1}"
            subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-f", "f32le", "-ar", str(RATE), "-ac", "1", "-i", "-", "-c:a", "libvorbis",
                            "-q:a", "7", "-map_metadata", "-1", str(out / f"{file}.ogg")], input=x.astype(np.float32).tobytes(), check=True)
            seam = abs(x[0] - x[-1]) if loops else max(abs(x[0]), abs(x[-1]))
            print(f"{file:10} {len(x) / RATE:6.2f} s  {loudness(x):6.1f} LUFS  {20 * np.log10(true_peak(x)):6.1f} dBTP  seam {seam:.4f}"
                  f"  limited {20 * np.log10(max(1, over)):.1f} dB")
            files.append({"name": f"wfntm:vehicle_plant/{file}", "attenuation_distance": ONCE})
        index[f"vehicle_plant.{name}"] = {"subtitle": f"subtitles.wfntm.vehicle_plant.{name}", "sounds": files}
    (ASSETS / "sounds.json").write_text(json.dumps(index, indent=2) + "\n")


if __name__ == "__main__":
    main()
