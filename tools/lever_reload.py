#!/usr/bin/env python3
"""Lever gun loading on MineAssault's pump motion (NTM's per-round cycle moves only a shell bone we don't map).
Gun: MA's roll into the load pose (timing, overshoot) applied to a held pose per gun; one soft give per round. Right hand
stays on the forend; left hand feeds one round per loop where NTM does (Henry: front of the tube, sleeve swung open;
Mare's Leg: top of the open receiver). Clip lengths and sounds unchanged; the right hand throws the lever (`LEVER`) and works it
after each shot (`cycle`, LOOKS in hand_load.py).
Also seats the Henry's left grip on its forend. Rerun after ntm_gun_pack.py.
"""
import json
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

import numpy as np

from apply_hold import read, write
from ntm_gun_pack import euler, expmap, rotvec
from pepperbox_reload import keyed, Gltf, fluid_ball, scale_round, vec  # also puts MineAssault's tools on sys.path
from malib.gltf import quaternion_matrix

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
GUNS = ('henry', 'henry_counter', 'henry_lincoln', 'maresleg', 'maresleg_broken')
ROUND = 0.045  # m, cartridge length
REACH = 0.06  # m, hand centre -> fingertips
FOREARM = [0.55, 0.55, -0.62]  # left forearm while feeding, player frame
PUSH = 0.66  # fraction of the loop where the round goes in
GIVE = {'turn': [1.4, 0.7, 0.0], 'move': [0.0, -0.007, -0.004]}  # the gun yielding to that push, deg / m

# lever keys [s, deg], opened and shut by the right hand: load_start, load_end
LEVER = {'henry': ([[0, 0]], [[0.34, 0], [0.52, 62], [0.56, 62], [0.76, 0]]),
         'maresleg': ([[0.38, 0], [0.62, 62]], [[0.03, 62], [0.27, 0]])}
THROWN = {'turn': [12, 15, -17], 'move': [-0.06, 0.05, -0.06]}  # the Henry up in view for it, as in its `cycle`; late in the clip the game already fades it out
SLIP = {'henry': [0, -0.2, -0.3], 'maresleg': [-0.8, -0.2, -0.45]}  # the fist drawn into the loop as the lever opens, or it trails it; as in hand_load.py
PIVOT = {'henry': [0, 0.25, 2.32], 'maresleg': [0, 0.13, 2.87]}  # as in hand_load.py
# turn / move: held load pose, about the right grip, player frame (+x right, +y up, -z away)
# path: NTM's loading spot, gun model units (x right, y up, -z muzzle): approach, mouth, seated (hidden)
# push / let_go: hand vs shell while it goes in and once it is home, player frame m: below the port, or the hand hides or cuts it
# pouch: player frame m from the approach point; size: drawn round vs the calibre's model
HENRY = {'reach': 0.045, 'turn': [20.0, 36.0, 55.0], 'move': [0.07, 0.07, 0.0], 'size': 1.5, 'left_grip_y': 0.45,
         'path': [[0.4, -0.1, -6.9], [0.05, 0.6, -6.1], [0.0, 0.69, -4.4]], 'pouch': [-0.12, -0.22, 0.06]}
MARESLEG = {'nudge': [0.014, -0.016, -0.038],  # hand vs shell, player frame: the shell shows at the fingers
            'reach': 0.01, 'loop': 0.85,  # s per shell, and so the real loading time (NTM's clip: 0.3)
            'turn': [16.0, 34.0, 48.0], 'move': [-0.019, 0.076, -0.196], 'size': 0.4,
            'path': [[0.3, 1.7, 3.1], [0.0, 1.1, 2.6], [0.0, 0.6, 1.8]], 'pouch': [-0.11, -0.19, 0.0]}

BROKEN = {**MARESLEG, 'move': [-0.08, 0.09, 0.11], 'reach': 0.03, 'nudge': [0.026, -0.011, -0.012],
          'push': [0.0, -0.044, -0.014], 'let_go': [0.003, -0.108, 0.0], 'path': [[-1.0, 1.25, 2.9], [-0.2, 0.95, 2.6], [0.0, 0.6, 1.8]]}  # held out like a pistol: brought in to where the whole gun loads


def add_nodes(model, gun, socket, metres, cfg):
    magic, ver, jtype, doc, rest = read(model)
    have = {n.get('name'): n for n in doc['nodes']}
    root = have[f'ntm_gun_{gun}']
    at = [round(float(v) / metres, 4) for v in socket]
    half = round(ROUND / metres / 2, 4)
    for node in ({'name': 'ma_round', 'translation': at},
                 {'name': 'ma_held_round', 'translation': at, 'extras': {
                     'mineassaultRole': 'held_round', 'mineassaultRoundBase': [0.0, 0.0, half],
                     'mineassaultRoundNose': [0.0, 0.0, -half]}}):
        if node['name'] in have:
            have[node['name']].update(node)
        else:
            root['children'].append(len(doc['nodes']))
            doc['nodes'].append(node)
    if 'front' in have:  # the Henry's muzzle sleeve swings to open the tube
        have['front']['extras'] = {'mineassaultRole': 'feed_cover'}
    if 'left_grip_y' in cfg:
        have['ma_grip_left']['translation'][1] = cfg['left_grip_y']
    write(model, magic, ver, jtype, doc, rest)


def committed(path, node):
    """The committed clip's track of `node`: times, quaternions, moves (m)."""
    shipped = subprocess.check_output(['git', 'show', f'HEAD:{path.relative_to(ROOT).as_posix()}'], cwd=ROOT)
    with tempfile.NamedTemporaryFile(suffix='.glb') as f:
        f.write(shipped)
        f.flush()
        g = Gltf(f.name)
        tracks = {}
        for c in g.doc['animations'][0]['channels']:
            if g.doc['nodes'][c['target']['node']]['name'] == f'motion_{node}':
                s = g.doc['animations'][0]['samplers'][c['sampler']]
                times = np.ravel(g.accessor(s['input']))
                tracks[c['target']['path']] = times, np.reshape(g.accessor(s['output']), (len(times), -1))
    times, quats = tracks['rotation']
    mt, moves = tracks['translation']
    return times, quats, np.column_stack([np.interp(times, mt, moves[:, i]) for i in range(3)])


def committed_lever(path, node='charging_handle'):
    """The committed clip's lever (or other x-hinged part) track as keyed part keys."""
    return [[round(float(t), 6), {'turn': [round(float(np.degrees(2 * np.arctan2(q[0], q[3]))), 3), 0, 0], 'move': vec(m)}, 'linear']
            for t, q, m in zip(*committed(path, node))]


def levered(keys, end, pivot, grip, slip, hold, points, orients):
    """(lever, right hand) keys: the hand rides the lever, its wrist giving half the turn, as `Load.right` in hand_load.py."""
    lever, hand = [], []
    for t in np.linspace(0, end, int(round(end * 60)) + 1):
        a, b, f = keyed.ease([[k, np.array([float(deg)])] for k, deg in keys], t)
        deg = float((a + (b - a) * f)[0])
        r, name = keyed.rotation([deg * 0.5, 0, 0]) @ hold, f'lever{len(points)}'
        points[name] = {'role': 'grip_right', 'offset': vec(keyed.rotation([deg, 0, 0]) @ (grip + min(deg / 62, 1) * slip - pivot) + pivot - grip)}
        orients[name] = {'forearm': vec(r[:, 1]), 'palm': vec(r[:, 0])}
        lever.append([round(float(t), 6), {'turn': [round(deg, 3), 0, 0], 'about': 'lever'}, 'linear'])
        hand.append([round(float(t), 6), {'at': name, 'orient': name}, 'linear'])
    return lever, hand


def length(path):
    g = Gltf(path)
    return float(max(np.max(g.accessor(s['input'])) for s in g.doc['animations'][0]['samplers']))


def roll(path, held):
    """Committed roll into (`held` = -1) or out of (0) the load pose, MineAssault's pump timing: [(fraction, progress 0..1
    toward that pose, residual rot, residual move)]."""
    times, quats, moves = committed(path, 'weapon')
    turns = [quaternion_matrix(q)[:3, :3] for q in quats]
    rv, p = rotvec(turns[held]), moves[held]
    out = []
    for t, turn, move in zip(times, turns, moves):
        u = float(rotvec(turn) @ rv / (rv @ rv))
        out.append((t / times[-1], u, expmap(u * rv).T @ turn, move - u * p))
    return out


def weapon_keys(cfg, samples, end):
    """MA samples -> our weapon keys: its roll progress through our held pose, plus its residual."""
    rv = rotvec(keyed.rotation(cfg['turn']))
    out = []
    for f, u, res, move in samples:
        turn = euler(expmap(u * rv) @ res)
        out.append([round(float(f * end), 6),
                    {'turn': vec(turn), 'move': vec(u * np.asarray(cfg['move']) + move)}, 'linear'])
    return out


def clips(gun, ends, opened, shut, cfg, socket, metres, ma):
    back = keyed.rotation(cfg['turn']).T  # player frame -> gun frame while loading
    local = lambda v: back @ np.asarray(v, float)  # noqa: E731
    approach, mouth, seated = (np.multiply(p, metres) - socket for p in cfg['path'])
    pouch = {'move': vec(approach + local(cfg['pouch'])), 'hidden': True}
    out_of_pouch = {'move': vec(approach + local(cfg['pouch']))}
    loading = {'at': 'pinch', 'orient': 'load', 'on': 'round'}
    grip = {'at': 'grip_left'}
    start, loop, end = ends['load_start'], ends['load_loop'], ends['load_end']
    ball = [[0.0, pouch], [0.14, out_of_pouch], [0.45, {'move': vec(approach)}], [PUSH - 0.08, {'move': vec(mouth)}],
            [PUSH + 0.08, {'move': vec(seated)}], [PUSH + 0.1, {'move': vec(seated), 'hidden': True}], [1.0, pouch]]
    if 'loop' in cfg:  # slow enough to see each beat: reach, pause at the port, thumb it in, hand back
        ball = [[0.0, pouch], [0.1, out_of_pouch], [0.42, {'move': vec(approach)}], [0.52, {'move': vec(mouth)}],
                [0.62, {'move': vec(mouth)}], [0.8, {'move': vec(seated)}], [0.82, {'move': vec(seated), 'hidden': True}],
                [1.0, pouch]]
    ball = [[round(t * loop, 4), key] for t, key in ball]
    frames = [round(float(t), 6) for t in np.linspace(0, loop, int(loop * 60) + 1)]
    smooth = fluid_ball(ball, frames) if loop > 0.4 else ball  # the filter would eat a 0.3 s loop
    feeding = [[0.0, loading]]
    if 'push' in cfg:  # the fingers stay below the port as the shell goes in, or they hide it
        pushing, clear = {**loading, 'at': 'push'}, {**loading, 'at': 'let_go'}
        feeding += [[round(loop * f, 4), hand] for f, hand in ((0.44, loading), (0.54, pushing), (0.64, pushing), (0.74, clear), (0.82, clear), (1.0, loading))]
    held = {'charging_handle': opened[0][-1][1], 'hand_right': opened[1][-1][1]}  # lever and hand as load_start leaves them
    start_keys = weapon_keys(cfg, ma['load_start'], start)
    end_keys = weapon_keys(cfg, ma['load_end'], end)
    if gun.startswith('henry'):
        at = np.linspace(0, end, int(round(end * 60)) + 1)
        w = np.sin(np.pi * np.clip((at - 0.16) / 0.76, 0, 1)) ** 2
        end_keys = [[round(float(t), 6), {k: vec([np.interp(t, [key[0] for key in end_keys], [key[1][k][i] for key in end_keys]) + f * THROWN[k][i]
                                                  for i in range(3)]) for k in THROWN}, 'linear'] for t, f in zip(at, w)]
    pose = {'turn': vec(cfg['turn']), 'move': vec(cfg['move'])}
    loop_keys = []
    for t in frames:  # one bump, out and back, peaking as the round seats
        w = float(np.sin(np.pi * np.clip((t / loop - 0.6) / 0.4, 0, 1)) ** 2)
        loop_keys.append([t, {k: vec(np.asarray(pose[k]) + w * np.asarray(GIVE[k])) for k in pose}, 'linear'])
    out = {
        'idle': {'end': 0.1},
        'load_start': {'end': start, 'weapon': start_keys, 'round': [[0.0, pouch], [start, pouch]],
                       'charging_handle': opened[0], 'hand_right': opened[1],
                       'hand_left': [[0.0, grip], [round(start * 0.5, 3), grip], [start, loading]]},
        'load_loop': {'end': loop, 'weapon': loop_keys, 'round': smooth, 'hand_left': feeding,
                      **{part: [[0.0, key], [loop, key]] for part, key in held.items()}},
        'load_end': {'end': end, 'weapon': end_keys, 'round': [[0.0, pouch], [end, pouch]], 'charging_handle': shut[0], 'hand_right': shut[1],
                     'hand_left': [[0.0, loading], [round(end * 0.5, 3), grip]]},
    }
    if gun.startswith('henry'):
        def twist(*keys):
            return [[round(t, 4), {'turn': [0, 0, deg], 'about': 'bore'}] for t, deg in keys]
        out['load_start']['cover'] = twist((0, 0), (start * 0.4, 0), (start * 0.62, 90), (start, 90))
        out['load_loop']['cover'] = twist((0, 90), (loop, 90))
        out['load_end']['cover'] = twist((0, 90), (end * 0.2, 90), (end * 0.42, 0), (end, 0))
    return out


def by_hand(gun, d):
    """A manual action: `fire` ends at the trigger, the case waits for the lever (`cycle`)."""
    d['action'], d['ejectDelay'] = 'manual', 0.27  # s into `cycle`: the lever right down
    d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith('charge.')}
    if gun.startswith('henry'):  # it worked its lever in silence
        d['sounds']['loadEnd.0.0'] = {'event': 'wfntm:ntm.weapon.reload.levercock', 'range': 16, 'delay': 0.36, 'volume': 0.95}
    motions = PACK / f'mineassault/wfntm/motions/{gun}'
    fire = json.loads((motions / 'fire.json').read_text())
    fire['end'] = 0.25  # with `cycle` the 1 s a shot it always took; NTM's lever swung by itself from 0.6 s
    (motions / 'fire.json').write_text(json.dumps(fire, indent=2) + '\n')
    (motions / 'charge.json').unlink(missing_ok=True)  # no manual gun plays it
    (PACK / f'assets/wfntm/models/motions/{gun}/charge.glb').unlink(missing_ok=True)


def build(gun):
    model, definition = PACK / f'assets/wfntm/models/gun_{gun}.glb', PACK / f'mineassault/wfntm/guns/gun_{gun}.json'
    out = PACK / f'assets/wfntm/models/motions/{gun}'
    cfg = HENRY if gun.startswith('henry') else BROKEN if gun == 'maresleg_broken' else MARESLEG
    config = {'gun': {'model': str(model), 'def': str(definition)}}
    metres = keyed.metres_per_unit(keyed.load_def(definition))
    socket = keyed.Keyed({'keyed': config}).roles['load_socket'][:3, 3]
    add_nodes(model, gun, socket, metres, cfg)
    ends = {n: length(out / f'{n}.glb') for n in ('load_start', 'load_loop', 'load_end')}
    ends['load_loop'] = cfg.get('loop', ends['load_loop'])
    ma = {name: roll(out / f'{name}.glb', held) for name, held in (('load_start', -1), ('load_end', 0))}
    shipped = Gltf(out / 'inspect.glb')
    hold = {s: shipped.nodes[shipped.slot(f'contact_grip_{s}')].get('rotation', [0, 0, 0, 1]) for s in ('right', 'left')}
    back = keyed.rotation(cfg['turn']).T
    forearm = back @ FOREARM / np.linalg.norm(FOREARM)
    parts = {'round': {'role': 'load_socket'}, 'charging_handle': {'role': 'charging_handle'}}
    points = {'pinch': {'role': 'load_socket', 'offset': vec(-cfg.get('reach', REACH) * forearm + back @ cfg.get('nudge', [0, 0, 0]))}}
    if 'push' in cfg:
        for name in ('push', 'let_go'):
            points[name] = {'role': 'load_socket', 'offset': vec(-cfg['reach'] * forearm + back @ cfg[name])}
    kind, orients = 'henry' if gun.startswith('henry') else 'maresleg', {}
    pivot, grip = np.multiply(PIVOT[kind], metres), keyed.Keyed({'keyed': config}).roles['grip_right'][:3, 3]
    points['lever'] = {'role': 'grip_right', 'offset': vec(pivot - grip)}
    opened, shut = (levered(keys, ends[name], pivot, grip, np.multiply(SLIP[kind], metres), quaternion_matrix(hold['right'])[:3, :3], points, orients)
                    for keys, name in zip(LEVER[kind], ('load_start', 'load_end')))
    if gun.startswith('henry'):
        parts['cover'] = {'role': 'feed_cover'}
        points['bore'] = {'role': 'feed_cover', 'offset': [0.0, round(metres, 6), 0.0]}
    actions = {'loadStart': 'load_start', 'loadLoop': 'load_loop', 'loadEnd': 'load_end'}
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        keyed.build({
            'motion': {'pack': str(tmp), 'family': f'wfntm:{gun}'}, 'realLengthM': 1.0,
            'source': {'model': str(tmp / 'source.glb'), 'def': str(tmp / 'source.json'), 'forward': '-Z', 'up': '+Y',
                       'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                       'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'},
                       'contacts': {'grip_right': {'hand': 'hand_right'}, 'grip_left': {'hand': 'hand_left'},
                                    'load_socket': {'node': 'load_socket'}},
                       'parts': {c: c for c in parts}},
            'actions': {a: [{'clip': c, 'start': 0.0, 'end': ends[c]}] for a, c in actions.items()},
            'keyed': {**config, 'hold': hold, 'parts': parts, 'points': points,
                      'orient': {'load': {'forearm': vec(forearm), 'palm': vec(back @ [1, 0, 0])}, **orients},
                      'clips': clips(gun, ends, opened, shut, cfg, socket, metres, ma)}})
        for name in ends:
            shutil.copy(tmp / f'assets/wfntm/models/motions/{gun}/{name}.glb', out / f'{name}.glb')
            scale_round(out / f'{name}.glb', cfg['size'])
            motion = PACK / f'mineassault/wfntm/motions/{gun}/{name}.json'  # the game's action time comes from here
            d = json.loads(motion.read_text())
            d['end'] = round(ends[name], 4)
            motion.write_text(json.dumps(d, indent=2) + '\n')
    d = json.loads(definition.read_text())
    d['roundNodes'] = {'ma_round': 0}
    if 'loop' in cfg:
        d['sounds']['loadLoop.0.0'].update(event='wfntm:ntm.weapon.reload.shotgunreload', delay=round(ends['load_loop'] * 0.62, 3))  # as the thumb pushes
    if gun != 'maresleg_broken':
        by_hand(gun, d)
    definition.write_text(json.dumps(d, indent=2) + '\n')
    print(gun, ends)


if __name__ == '__main__':
    for gun in sys.argv[1:] or GUNS:
        build(gun)
