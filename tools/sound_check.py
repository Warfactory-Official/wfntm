#!/usr/bin/env python3
"""Handling sounds against the clips they play in: where each sound's hit falls next to the moment a part starts, stops or is
knocked, and how loud it is. `sound_check.py [gun...]` lists what is off; `--fix` sets volumes and brings late
seatings forward (hand_load.py does so for each gun it builds)."""
import json
import re
import subprocess
import sys
from functools import lru_cache
from pathlib import Path

import numpy as np
from scipy.spatial.transform import Rotation

import glb_pivot
import gun_sounds
from checkouts import checkout

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
HBM = checkout('NTM-Continuum') / 'src/main/resources/assets/hbm'
HANDLING = re.compile(r'(inspect|reload|load|unload|draw|takedown|charge|unjam|cycle|modeSwitch|magCheck)')
FOLEY = re.compile(r'm870_inspect_|foley\.(light|rifle|heavy)\.')  # cloth, a gun shifted in the hands, put back in the shoulder
LOUDEST = {True: -30, False: -19}  # LUFS over 400 ms, foley or not: a shot is about -8, a magazine going in as NTM ships it -18
SEATED = ('magsmallinsert', 'insertcanister', 'insertrocket', 'shotgunreload', 'glreload')  # heard as the thing stops, not after
LATEST = 0.65  # s such a sound may be late; further off it is some other thing's
INSPECT, RELOAD = ('inspect', 'inspectEmpty', 'inspectUnloaded'), ('reloadTactical', 'reloadEmpty', 'loadStart')
# (guns, actions, sound): its delay, or None: nothing in the clip makes that sound
OWN = {
    (('maresleg', 'maresleg_broken'), ('loadStart',), 'shotgunreload'): None,  # a shell heard before the first one is in hand
    (('tesla_cannon',), ('charge', 'unjam'), 'shreddercycle'): None,
    (('flaregun', 'light_revolver', 'light_revolver_atlas'), INSPECT, 'maginsert'): None,
    (('fliegerfaust',), ('unjam',), 'boltopen'): None, (('fliegerfaust',), ('unjam',), 'boltclose'): 0.96,
    (('flamer', 'flamer_topaz', 'flamer_daybreaker'), RELOAD, 'pressurevalve'): 3.65, (('fireext',), RELOAD, 'pressurevalve'): 1.6,  # the hiss as the tank seats
    (('missile_launcher_laser',), RELOAD, 'insertcanister'): 1.78,
    (('lasrifle',), ('unjam',), 'magsmallremove'): 0.47, (('lasrifle',), ('unjam',), 'maginsert'): 1.36,
    (('congolake',), INSPECT, 'shotguncockopen'): 2.33, (('mas36',), RELOAD, 'boltopen'): 0.14,
}
OWN = {(gun, action, sound): delay for (guns_, actions, sound), delay in OWN.items() for gun in guns_ for action in actions}


def own(gun, key, sound):
    return gun, key.split('.')[0], sound['event'].split('.')[-1]


WINDOW = 0.13  # s between a hit and the nearest thing that moves


def sound_file(event):
    sounds = json.loads((PACK / 'assets/wfntm/sounds.json').read_text())[event.split(':')[1]]['sounds'][0]
    if isinstance(sounds, dict) and sounds.get('type') == 'event':
        sounds = json.loads((HBM / 'sounds.json').read_text())[sounds['name'].split(':')[1]]['sounds'][0]
        base = HBM / 'sounds'
    else:
        base = PACK / 'assets/wfntm/sounds'
    name, volume = (sounds, 1) if isinstance(sounds, str) else (sounds['name'], sounds.get('volume', 1))
    return base / f'{name.split(":")[-1]}.ogg', volume


@lru_cache(None)
def heard(event):
    """(LUFS of its loudest 400 ms, s from its start to its hit)."""
    file, volume = sound_file(event)
    out = subprocess.run(['ffmpeg', '-hide_banner', '-i', file, '-af', 'apad=pad_dur=1,ebur128', '-f', 'null', '-'], capture_output=True, text=True).stderr
    loud = max(float(v) for v in re.findall(r' M:\s*([-\d.]+)', out)) + 20 * np.log10(volume)
    wave = np.frombuffer(subprocess.run(['ffmpeg', '-v', 'error', '-i', file, '-ac', '1', '-ar', '8000', '-f', 'f32le', '-'], capture_output=True).stdout, '<f4')
    level = np.sqrt(np.convolve(wave ** 2, np.ones(80) / 80, 'same'))
    return loud, float(np.argmax(level > level.max() * 0.6)) / 8000


def moments(path, clip):
    """Times at which a part of the gun starts, stops or turns back, and those of the gun's own knocks."""
    doc, binary = glb_pivot.load(str(path))

    def read(i):
        a = doc['accessors'][i]
        view, width = doc['bufferViews'][a['bufferView']], {'SCALAR': 1, 'VEC3': 3, 'VEC4': 4}[a['type']]
        return np.frombuffer(bytes(binary), '<f4', a['count'] * width, view.get('byteOffset', 0) + a.get('byteOffset', 0)).reshape(-1, width)

    parts, weapon = [], []
    for animation in doc['animations']:
        if animation['name'] != clip:
            continue
        for channel in animation['channels']:
            name, kind = doc['nodes'][channel['target']['node']].get('name', ''), channel['target']['path']
            if name.startswith(('motion_hand', 'motion_pole', 'motion_trigger')) or not name.startswith('motion_'):
                continue
            sampler = animation['samplers'][channel['sampler']]
            t, v = read(sampler['input'])[:, 0].astype(float), read(sampler['output']).astype(float)
            if len(t) < 2:
                continue
            if kind == 'rotation':
                turn = Rotation.from_quat(v)
                speed = np.linalg.norm((turn[:-1].inv() * turn[1:]).as_rotvec(), axis=1) / np.diff(t) * 0.1  # m/s, 10 cm out
            elif kind == 'translation':
                speed = np.linalg.norm(np.diff(v, axis=0), axis=1) / np.diff(t)
            else:
                speed = np.any(np.diff(v, axis=0) != 0, axis=1) * 9.0  # appears or goes
            grid = np.arange(0, t[-1] + 0.01, 0.01)
            speed = np.append(speed, 0)[np.clip(np.searchsorted(t, grid, 'right') - 1, 0, len(t) - 1)]
            jump = np.abs(speed - np.concatenate((np.zeros(4), speed[:-4])))
            (weapon if name == 'motion_weapon' else parts).extend(grid[jump > (0.6 if name == 'motion_weapon' else 0.12)] - 0.02)
    return np.array(parts), np.array(weapon)


def clips(definition):
    """action -> [(glb, clip, start, end, speed)] of the gun's family."""
    folder = PACK / 'mineassault/wfntm/motions' / definition['animationFamily'].split(':')[1] if ':' in definition.get('animationFamily', '') else None
    out = {}
    for f in folder.glob('*.json') if folder and folder.exists() else ():
        d = json.loads(f.read_text())
        if 'model' in d and not d.get('reverse'):
            out[d['action']] = (PACK / 'assets' / d['model'].replace(':', '/', 1), d['clip'], d.get('start', 0), d['end'], d.get('speed', 1))
    return out


def guns(named):
    for file in sorted((PACK / 'mineassault/wfntm/guns').glob('*.json')):
        if not named or file.stem.removeprefix('gun_') in named:
            yield file, file.stem.removeprefix('gun_'), json.loads(file.read_text())


def placed(d):
    """(key, sound, hit time in the clip, part times, gun knock times) of the sounds timed by the definition itself: a key with
    one dot is timed by the clip's own cues."""
    have, seen = clips(d), {}
    for key, sound in d['sounds'].items():
        action = key.split('.')[0]
        if not HANDLING.match(key) or FOLEY.search(sound['event']) or key.count('.') == 1 or action not in have or not have[action][0].exists():
            continue
        glb, clip, start, _, speed = have[action]
        if (glb, clip) not in seen:
            seen[glb, clip] = moments(glb, clip)
        yield key, sound, sound.get('delay', 0) * speed + start + heard(sound['event'])[1], *seen[glb, clip]


def fix(named=()):
    """Volumes brought down to the ceiling and late seatings brought forward. Safe to run again."""
    for file, gun, d in guns(named):
        kept, count = {}, {}
        for key, sound in d['sounds'].items():
            delay = OWN.get(own(gun, key, sound), 0)
            if key.count('.') == 2 and delay is None:
                continue
            if key.count('.') == 2:  # the pack wants them numbered without a gap
                line = key.rsplit('.', 1)[0]
                key, count[line] = f'{line}.{count.get(line, 0)}', count.get(line, 0) + 1
                if delay:
                    sound['delay'] = delay
            kept[key] = sound
        d['sounds'] = kept
        for key, sound, hit, parts, _ in placed(d):
            before = parts[parts <= hit + 0.05]
            if sound['event'].endswith(SEATED) and len(before) and 0.05 < hit - before.max() < LATEST and own(gun, key, sound) not in OWN:
                sound['delay'] = round(max(0.0, sound['delay'] - float(hit - before.max())), 3)
        for key, sound in d['sounds'].items():
            if HANDLING.match(key):
                most = gun_sounds.HEAVY_RACK if gun_sounds.RACKING.search(sound['event']) else LOUDEST[bool(FOLEY.search(sound['event']))]
                cap = 10 ** ((most - heard(sound['event'])[0]) / 20)
                sound['volume'] = round(float(min(sound.get('volume', 1), cap)), 2)
        gun_sounds.place(gun, d)
        file.write_text(json.dumps(d, indent=2) + '\n')


def main(args):
    if '--fix' in args:
        return fix([a for a in args if a != '--fix'])
    for _, gun, d in guns(args):
        for key, sound, hit, parts, weapon in placed(d):
            near = [float(times[np.argmin(np.abs(times - hit))] - hit) if len(times) else 99.0 for times in (parts, weapon)]
            if min(map(abs, near)) > WINDOW:
                print(f'{gun:28s}{key:24s}{sound["event"].split(".")[-1].split("/")[-1]:28s}hit {hit:5.2f}  part {near[0]:+6.2f}  gun {near[1]:+6.2f}')


if __name__ == '__main__':
    main(sys.argv[1:])
