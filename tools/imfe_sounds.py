#!/usr/bin/env python3
"""The ZOMG's (IMFE-15) sounds, mixed from NTM's own recordings into the wfntm_guns pack.

charge   an electric hum driven up in pitch over the railgun winding up, CHARGE_S long    ready    that hum held at the top (loops)
start, beam (loops), end   the gluon gun's own three, a little deeper                     carrier  a scrap of the beam, see ntm_zomg_pack.py
blast    the railgun's shot over the coilgun's thump, the old ZOMG's shot, the tau's crack and the tesla's arcing
unscrew, seat, screw, valve   the reload                                                 mode     the switch, NTM's two in one

LOUD sets how loud each is, SPEED how high: change those and run
  imfe_sounds.py <Hbm-s-Nuclear-Tech-CE> <NTM-Continuum>
"""
import json
import re
import subprocess
import sys
from pathlib import Path

import numpy as np

from ntm_egon_pack import PACK
from ntm_zomg_pack import CHARGE_S

RATE = 44100
# loudest 0.4 s, LUFS. NTM's own at full volume: gluon beam -8, tau shot -4, tau charging -14, reload clicks -16
LOUD = {'charge': -14, 'ready': -19, 'start': -11, 'beam': -9, 'end': -13, 'carrier': -20, 'blast': -5,
        'unscrew': -27, 'seat': -19, 'screw': -27, 'valve': -23, 'mode': -17}
# 1 = as recorded, less = deeper; charge: from, to
SPEED = {'charge': (0.8, 3.0), 'beam': 0.9, 'blast': 0.8, 'unscrew': 0.7, 'seat': 0.75, 'screw': 0.8, 'valve': 0.85, 'mode': 0.8}


def read(path, *filters):
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', path, '-af', ','.join((*filters, 'aformat=channel_layouts=mono')), '-ar', str(RATE),
                          '-f', 'f32le', '-'], check=True, capture_output=True).stdout
    return np.frombuffer(raw, np.float32).astype(float)


def played(sound, speed):
    """`sound` run round and round at `speed` (one value a sample): pitch follows it, as on tape."""
    return np.interp(np.cumsum(speed) % (len(sound) - 1), np.arange(len(sound)), sound)


def once(sound, speed):
    return np.interp(np.arange(0, len(sound) - 1, speed), np.arange(len(sound)), sound)


def looped(sound, fade=0.25):
    """Its end crossfaded over its start, so it runs round without a seam."""
    n = int(fade * RATE)
    up = np.sqrt(np.linspace(0, 1, n))
    out = sound[:-n].copy()
    out[:n] = out[:n] * up + sound[-n:] * up[::-1]
    return out


def level(sound, rms):
    return sound * rms / np.sqrt(np.mean(sound ** 2))


def struck(sound):
    """From where it starts to sound."""
    return sound[np.argmax(np.abs(sound) > 0.05):]


def cut(sound, seconds, fade):
    out = sound[:int(seconds * RATE)].copy()
    n = min(len(out), int(fade * RATE))
    out[-n:] *= np.linspace(1, 0, n) ** 2
    return out


def loudness(sound):
    log = subprocess.run(['ffmpeg', '-hide_banner', '-nostats', '-f', 'f32le', '-ar', str(RATE), '-ac', '1', '-i', '-', '-af',
                          'apad=pad_dur=1,ebur128', '-f', 'null', '-'], input=sound.astype(np.float32).tobytes(), check=True,
                         capture_output=True).stderr.decode()
    return max(map(float, re.findall(r' M:\s*(-?[\d.]+)', log)))


def write(name, sound):
    sound = sound / np.abs(sound).max()
    gain = 1
    for _ in range(5):  # what passes full scale is rounded off, which takes some of the gain back
        out = np.tanh(sound * gain) if gain > 1 else sound * gain
        gain *= 10 ** ((LOUD[name] - loudness(out)) / 20)
    out = (np.tanh(sound * gain) if gain > 1 else sound * gain) * 0.95
    print(f'{name:8} {len(out) / RATE:5.2f} s  {loudness(out):6.1f} LUFS  driven x{gain:.2f}')
    file = PACK / f'assets/wfntm/sounds/imfe/{name}.ogg'
    file.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'f32le', '-ar', str(RATE), '-ac', '1', '-i', '-', '-map_metadata', '-1',
                    '-fflags', '+bitexact', '-flags:a', '+bitexact', '-c:a', 'libvorbis', '-q:a', '6', file],
                   input=out.astype(np.float32).tobytes(), check=True)


def main():
    ce, continuum = (Path(a) / 'src/main/resources/assets/hbm/sounds' for a in sys.argv[1:])
    gluon, reload = continuum / 'weapon/gluon', continuum / 'weapon/reload'

    hum = looped(read(continuum / 'block/electrichum.ogg'))
    n = int(CHARGE_S * RATE)
    t = np.linspace(0, 1, n)
    low, top = SPEED['charge']
    wind = read(ce / 'block/railguncharge.ogg', f'aresample={RATE}', f'atempo={5.005 / CHARGE_S}')
    wind = np.pad(wind, (0, max(0, n - len(wind))))[:n]
    write('charge', (level(played(hum, low * (top / low) ** t), 0.30) + level(wind, 0.10)) * (0.3 + 0.7 * t)
          * np.minimum(1, np.minimum(t * 12, (1 - t) * 40)))
    write('ready', looped(played(hum, np.full(4 * RATE, top))))

    write('start', once(read(gluon / 'start.ogg'), SPEED['beam']))
    beam = read(gluon / 'loop.ogg')
    beam = looped(played(beam, np.full(int(len(beam) / SPEED['beam']), SPEED['beam'])))
    write('beam', beam)
    write('end', once(read(gluon / 'end.ogg'), SPEED['beam']))
    write('carrier', cut(beam, 0.5, 0.2) * np.minimum(1, np.arange(int(0.5 * RATE)) / (0.1 * RATE)))

    shot = np.zeros(int(3.5 * RATE))
    for file, much in ((ce / 'block/railgunfire.ogg', 1), (ce / 'weapon/zomgshoot.ogg', 0.6), (continuum / 'weapon/coilgunshoot.ogg', 0.9),
                       (continuum / 'weapon/fire/tau.ogg', 0.5), (continuum / 'weapon/fire/tesla.ogg', 0.7)):
        part = once(struck(read(file)), SPEED['blast'])[:len(shot)]
        shot[:len(part)] += much * part / np.abs(part).max()
    write('blast', cut(shot, 3.5, 1.5))

    # a hand turning on metal, with the thread only just heard under it: the thread alone creaks
    twist = read(PACK / 'assets/wfntm/sounds/ma_motions_pump/m870/m870_inspect_twist.ogg')
    for name in ('unscrew', 'screw'):
        thread = once(read(reload / 'screw.ogg', 'lowpass=f=1400', 'lowpass=f=1400'), SPEED[name])
        turn = level(once(twist, SPEED[name]), 0.1)
        both = np.zeros(max(len(thread), len(turn)))
        both[:len(turn)] += turn
        both[:len(thread)] += level(thread, 0.035)
        write(name, cut(both, 1.0, 0.3))
    write('seat', once(read(reload / 'insertcanister.ogg'), SPEED['seat']))
    write('valve', cut(once(read(reload / 'pressurevalve.ogg'), SPEED['valve']), 1.2, 0.6))

    click, clunk = (once(read(continuum / f'weapon/switchmode{i}.ogg'), SPEED['mode']) for i in (1, 2))
    clunk[:len(click)] += click[:len(clunk)]
    write('mode', clunk)

    for old in (PACK / 'assets/wfntm/sounds/imfe').glob('*.ogg'):
        if old.stem not in LOUD:
            old.unlink()
    index = PACK / 'assets/wfntm/sounds.json'
    events = {k: v for k, v in json.loads(index.read_text()).items() if not k.startswith('imfe.')}
    events |= {f'imfe.{name}': {'sounds': [{'name': f'wfntm:imfe/{name}'}]} for name in LOUD}
    index.write_text(json.dumps(events, indent=2) + '\n')
    credits = PACK / 'CREDITS.md'
    lines = [x for x in credits.read_text().splitlines() if not x.startswith('- `sounds/imfe/')]
    lines.append("- `sounds/imfe/*.ogg`: mixed by `tools/imfe_sounds.py` from Hbm's Nuclear Tech recordings (gluon, railgun, coilgun, ZOMG, tau and tesla"
                 ' guns, electric hum, reload clicks, mode switches). License: GPL-3.0 / LGPL-3.0, as NTM. `screw` and `unscrew` also hold `m870_inspect_twist`, credited with `ma_motions_pump`.')
    credits.write_text('\n'.join(lines) + '\n')


if __name__ == '__main__':
    main()
