#!/usr/bin/env python3
"""Hand-keyed pepperbox reload (NTM's only stands the gun on end): gun brought in close with the barrels up and across
the view, left hand feeds a ball into each of the six muzzles, cluster indexed 60 deg between, then spun and cocked.
Built with MineAssault's keyed motion tool; loadStart plays the reloadEmpty clip. Rerun after ntm_gun_pack.py,
grip_seat.py and whole_load.py.
"""
import json
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

import numpy as np

from apply_hold import read, write
from checkouts import checkout

sys.path.insert(0, str(checkout('MineAssault') / 'tools'))
from malib import keyed  # noqa: E402
from malib.gltf import Gltf  # noqa: E402

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
MODEL = PACK / 'assets/wfntm/models/gun_pepperbox.glb'
DEF = PACK / 'mineassault/wfntm/guns/gun_pepperbox.json'
CLIPS = PACK / 'assets/wfntm/models/motions/pepperbox'

SOCKET = [0.0, 0.5, -6.4]  # just inside the top barrel, model units: the seated ball stays hidden
BALL = 1.1  # ball length, model units
KEYED_AT = 0.18962962962962962  # thirdPerson scale the generated clips were keyed at
END = 3.35  # NTM's reload time: unchanged
FIRST, EACH = 0.4, 0.37  # first hand-in, time per barrel

# world-ish (player) frame: +x right, +y up, -z away
TURN = [35.0, 40.0, 0.0]  # muzzle up and to the left
MOVE = [-0.09, 0.04, 0.17]  # in toward the face and the middle of the view
POUCH = [-0.10, -0.17, 0.08]  # from the muzzle down to the pouch
ABOVE = [-0.03, 0.06, -0.02]  # ball poised over the muzzle
ARC = [-0.09, -0.04, 0.05]  # the hand swings out on the way up
FOREARM = [0.55, 0.6, -0.55]  # left forearm direction while loading
HINGE = [0.0, 0.3, 1.87]  # hammer's pivot, model units
BIG = 0.75  # drawn size of the held ball: as wide as a bore
REACH = 0.065  # m from the hand centre to the ball at the fingertips


def nodes():
    """Load socket + ball on the gun model."""
    magic, ver, jtype, doc, rest = read(MODEL)
    have = {n.get('name') for n in doc['nodes']}
    root = next(n for n in doc['nodes'] if n.get('name') == 'ntm_gun_pepperbox')
    for node in ({'name': 'ma_load_socket', 'translation': SOCKET, 'extras': {'mineassaultRole': 'load_socket'}},
                 {'name': 'ma_round', 'translation': SOCKET, 'scale': [2.5] * 3},
                 {'name': 'ma_held_round', 'translation': SOCKET, 'extras': {
                     'mineassaultRole': 'held_round', 'mineassaultRoundBase': [0.0, 0.0, BALL / 2],
                     'mineassaultRoundNose': [0.0, 0.0, -BALL / 2]}}):
        if node['name'] in have:
            next(n for n in doc['nodes'] if n.get('name') == node['name']).update(node)
        else:
            root['children'].append(len(doc['nodes']))
            doc['nodes'].append(node)
    write(MODEL, magic, ver, jtype, doc, rest)


def rescale():
    """The other clips were keyed before grip_seat.py enlarged the gun: scale their positions and pivots with it.
    Reads the committed clips, so running twice changes nothing."""
    k = json.loads(DEF.read_text())['display']['thirdPerson']['scale'][0] / KEYED_AT
    root = PACK.parents[4]
    for path in CLIPS.glob('*.glb'):
        if path.stem.startswith('reload_'):
            continue
        shipped = subprocess.check_output(['git', 'show', f'HEAD:{path.relative_to(root).as_posix()}'], cwd=root)
        path.write_bytes(shipped)
        magic, ver, jtype, doc, rest = read(path)
        data = bytearray(rest)  # BIN chunk with its 8-byte header
        for node in doc['nodes']:
            origin = node.get('extras', {}).get('mineassaultMotionOrigin')
            if origin:
                node['extras']['mineassaultMotionOrigin'] = [v * k for v in origin]
        moves = {a['samplers'][c['sampler']]['output'] for a in doc.get('animations', []) for c in a['channels']
                 if c['target']['path'] == 'translation'}
        for i in moves:
            accessor = doc['accessors'][i]
            view = doc['bufferViews'][accessor['bufferView']]
            start = 8 + view.get('byteOffset', 0) + accessor.get('byteOffset', 0)
            floats = struct.unpack_from(f"<{accessor['count'] * 3}f", data, start)
            struct.pack_into(f'<{len(floats)}f', data, start, *(f * k for f in floats))
            accessor.pop('min', None)
            accessor.pop('max', None)
        write(path, magic, ver, jtype, doc, bytes(data))


def scale_round(path, factor):
    """Scale the drawn held round in a built clip."""
    magic, ver, jtype, doc, rest = read(path)
    data = bytearray(rest)  # BIN chunk with its 8-byte header
    animation = doc['animations'][0]
    for channel in animation['channels']:
        if channel['target']['path'] != 'scale' or doc['nodes'][channel['target']['node']]['name'] != 'motion_round':
            continue
        accessor = doc['accessors'][animation['samplers'][channel['sampler']]['output']]
        view = doc['bufferViews'][accessor['bufferView']]
        start = 8 + view.get('byteOffset', 0) + accessor.get('byteOffset', 0)
        floats = struct.unpack_from(f"<{accessor['count'] * 3}f", data, start)
        struct.pack_into(f"<{len(floats)}f", data, start, *(f * factor for f in floats))
        accessor.pop('min', None)
        accessor.pop('max', None)
    write(path, magic, ver, jtype, doc, bytes(data))


def enlarge_ball():
    """Size the held stone round to the barrels."""
    for name in ('reload_empty', 'reload_tactical'):
        scale_round(CLIPS / f'{name}.glb', BIG)


def vec(v):
    return [round(float(x), 5) for x in v]


def clip():
    back = keyed.rotation(TURN).T  # player frame -> gun frame while loading
    local = lambda v: vec(back @ np.asarray(v, float))  # noqa: E731
    rest, up = {'turn': [0, 0, 0], 'move': [0, 0, 0]}, {'turn': TURN, 'move': MOVE}
    # one slow drift across the loading: a push per barrel read as the hand shaking
    drift = {'turn': vec(np.add(TURN, [2, -3, 1.5])), 'move': vec(np.add(MOVE, [0.006, -0.006, 0]))}
    weapon = [[0.0, rest], [0.34, up]]
    cylinder = [[0.0, 0.0]]
    pouch = {'move': local(POUCH), 'hidden': True}
    ball = [[0.0, pouch], [0.12, pouch]]
    for i in range(6):
        t = FIRST + i * EACH
        ball += [[round(t - 0.14, 3), {'move': local(POUCH)}],  # out of the pouch
                 [round(t - 0.05, 3), {'move': local(ARC)}],
                 [round(t + 0.01, 3), {'move': local(ABOVE)}],
                 [round(t + 0.07, 3), {'move': [0, 0, 0.012]}],  # pressed in, and held a beat
                 [round(t + 0.15, 3), {'move': [0, 0, 0.012], 'hidden': True}],
                 [round(t + 0.23, 3), pouch]]
        cylinder += [[round(t + 0.16, 3), 60.0 * i], [round(t + 0.3, 3), 60.0 * (i + 1)]]
    weapon += [[1.55, drift], [2.65, up], [2.98, {'turn': [8, 10, -12], 'move': vec(np.multiply(MOVE, 0.55))}], [END, rest]]
    cylinder += [[2.68, 360.0], [3.1, 1080.0], [END, 1080.0]]  # the closing spin
    hammer = [[t, {'turn': [deg, 0, 0], 'about': 'hinge'}] for t, deg in
              ((0.0, 0), (3.02, 0), (3.14, -28), (3.24, -28), (END, 0))]
    loading = {'at': 'pinch', 'orient': 'load', 'on': 'round'}
    left = [[0.0, {'at': 'grip_left'}], [0.26, loading], [2.55, loading], [3.02, {'at': 'grip_left'}]]
    return {'end': END, 'weapon': fluid_weapon(weapon), 'cylinder': fluid_cylinder(cylinder), 'hammer': hammer,
            'round': fluid_ball(ball), 'hand_left': left}


# keyed stops dead at every key; these run the keys through a filter and hand it back a key per frame
TIMES = [round(i / keyed.RATE, 6) for i in range(int(round(END * keyed.RATE)) + 1)]


def track(times, values, t):
    return np.array([np.interp(t, times, column) for column in np.asarray(values, float).T]).T


def spring(times, values, hz, damping, end=END):
    """Damped spring chasing the keys (lead = its lag): momentum and follow-through; damping 1 => no wobble."""
    w, sub = 2 * np.pi * hz, 8
    dt, lead = 1 / (keyed.RATE * sub), 2 * damping / w
    x = track(times, values, 0.0)
    frames = np.round(np.arange(int(round(end * keyed.RATE)) + 1) / keyed.RATE, 6)
    v, out = np.zeros_like(x), []
    for i in range((len(frames) - 1) * sub + 1):
        if i % sub == 0:
            out.append(x.copy())
        v += dt * (w * w * (track(times, values, i * dt + lead) - x) - 2 * damping * w * v)
        x += dt * v
    out = np.array(out)
    settle = np.clip((frames - (end - 0.25)) / 0.25, 0, 1)[:, None]  # end exactly on the last key
    return out + (np.asarray(values[-1], float) - out) * (settle * settle * (3 - 2 * settle))


def fluid_weapon(keys):
    out = spring([k[0] for k in keys], [k[1]['turn'] + k[1]['move'] for k in keys], 3.0, 1.0)
    return [[t, {'turn': vec(x[:3]), 'move': vec(x[3:])}, 'linear'] for t, x in zip(TIMES, out)]


def fluid_cylinder(keys):
    out = spring([k[0] for k in keys], [[k[1]] for k in keys], 6.0, 1.0)
    return [[t, round(float(x[0]), 4), 'linear'] for t, x in zip(TIMES, out)]


def fluid_ball(keys, frames=TIMES):
    """Gaussian-rounded path (no overshoot: it has to hit the muzzle); visibility stays as keyed."""
    times, moves = [k[0] for k in keys], [k[1]['move'] for k in keys]
    offsets = np.arange(-0.105, 0.106, 0.005)
    weights = np.exp(-0.5 * (offsets / 0.035) ** 2)
    out = []
    for t in frames:
        move = weights @ track(times, moves, t + offsets) / weights.sum()
        hidden = [k for k in keys if k[0] <= t + 1e-6][-1][1].get('hidden', False)
        out.append([t, {'move': vec(move), 'hidden': hidden}, 'linear'])
    return out


def sounds():
    definition = json.loads(DEF.read_text())
    old = definition['sounds']
    for action in ('reloadTactical', 'reloadEmpty', 'loadStart'):
        for key in [k for k in old if k.startswith(action + '.')]:
            del old[key]
        cues = [('magsmallinsert', FIRST + i * EACH + 0.08, 0.7, 1.35) for i in range(6)]
        cues += [('revolverspin', 2.68, 1.0, 1.0), ('revolvercock', 3.08, 0.9, 1.0)]
        for i, (event, at, volume, pitch) in enumerate(cues):
            old[f'{action}.0.{i}'] = {'event': f'wfntm:ntm.weapon.reload.{event}', 'range': 16,
                                      'delay': round(at, 3), 'volume': volume, 'pitch': pitch}
    definition['action'] = 'open'  # no chamber, or a seventh ball fits
    definition['roundNodes'] = {'ma_round': 0}
    if 'single_round_load' not in definition['operations']:  # MineAssault refuses a load_socket without it
        definition['operations'].insert(0, 'single_round_load')
    DEF.write_text(json.dumps(definition, indent=2) + '\n')


def main():
    nodes()
    hold = {}
    shipped = Gltf(CLIPS / 'inspect.glb')
    for side in ('right', 'left'):
        hold[side] = shipped.nodes[shipped.slot(f'contact_grip_{side}')].get('rotation', [0, 0, 0, 1])
    back = keyed.rotation(TURN).T
    parts = {'cylinder': {'role': 'cylinder', 'axis': [0, 0, 1]}, 'hammer': {'role': 'hammer'},
             'round': {'role': 'load_socket'}}
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        keyed.build({
            'motion': {'pack': str(tmp), 'family': 'wfntm:pepperbox'}, 'realLengthM': 0.4,
            'source': {'model': str(tmp / 'source.glb'), 'def': str(tmp / 'source.json'), 'forward': '-Z', 'up': '+Y',
                       'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                       'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'},
                       'contacts': {'grip_right': {'hand': 'hand_right'}, 'grip_left': {'hand': 'hand_left'},
                                    'load_socket': {'node': 'load_socket'}},
                       'parts': {c: c for c in parts}},
            'actions': {a: [{'clip': 'reload', 'start': 0.0, 'end': END}] for a in ('reloadEmpty', 'reloadTactical')},
            'keyed': {'gun': {'model': str(MODEL), 'def': str(DEF)}, 'hold': hold, 'parts': parts,
                      'points': {'hinge': {'role': 'hammer', 'offset': vec(np.multiply(HINGE, keyed.metres_per_unit(
                          keyed.load_def(DEF))))}, 'pinch': {'role': 'load_socket', 'offset': vec(
                          -REACH * back @ FOREARM / np.linalg.norm(FOREARM))}},
                      'orient': {'load': {'forearm': vec(back @ FOREARM), 'palm': vec(back @ [1, 0, 0])}},
                      'clips': {'idle': {'end': 0.1}, 'reload': clip()}}})
        built = tmp / 'assets/wfntm/models/motions/pepperbox'
        for name in ('reload_empty.glb', 'reload_tactical.glb'):
            shutil.copy(built / name, CLIPS / name)
            print(name)
    rescale()
    enlarge_ball()
    sounds()


if __name__ == "__main__":
    main()
