#!/usr/bin/env python3
"""Lever gun loading on MineAssault's pump motion (NTM's per-round cycle moves only a shell bone we don't map).
Gun: MA's roll into the load pose (timing, overshoot) applied to a held pose per gun; one soft give per round. Right hand
stays on the forend; left hand feeds one round per loop where NTM does (Henry: front of the tube, sleeve swung open;
Mare's Leg: top of the open receiver). Lever tracks, clip lengths and sounds unchanged.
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
from checkouts import checkout
from ntm_gun_pack import euler, expmap, rotvec
from pepperbox_reload import keyed, Gltf, fluid_ball, scale_round, vec  # also puts MineAssault's tools on sys.path

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
MA = checkout('MineAssault') / 'content/packs/ma_motions_pump/assets/ma_motions_pump/models/motions/pump'
GUNS = ('henry', 'henry_counter', 'henry_lincoln', 'maresleg', 'maresleg_broken')
ROUND = 0.045  # m, cartridge length
REACH = 0.06  # m, hand centre -> fingertips
FOREARM = [0.55, 0.55, -0.62]  # left forearm while feeding, player frame
PUSH = 0.66  # fraction of the loop where the round goes in
GIVE = {'turn': [1.4, 0.7, 0.0], 'move': [0.0, -0.007, -0.004]}  # the gun yielding to that push, deg / m

# turn / move: held load pose, about the right grip, player frame (+x right, +y up, -z away)
# path: NTM's loading spot, gun model units (x right, y up, -z muzzle): approach, mouth, seated (hidden)
# push / let_go: hand vs shell while it goes in and once it is home, player frame m: below the port, or the hand hides or cuts it
# pouch: player frame m from the approach point; size: drawn round vs the calibre's model
HENRY = {'turn': [20.0, 36.0, 55.0], 'move': [0.07, 0.07, 0.0], 'size': 1.5, 'left_grip_y': 0.45,
         'path': [[0.4, -0.1, -6.9], [0.05, 0.6, -6.1], [0.0, 0.69, -4.4]], 'pouch': [-0.12, -0.22, 0.06]}
MARESLEG = {'nudge': [0.014, -0.016, -0.038],  # hand vs shell, player frame: the shell shows at the fingers
            'reach': 0.01, 'loop': 0.85,  # s per shell, and so the real loading time (NTM's clip: 0.3)
            'turn': [16.0, 34.0, 48.0], 'move': [-0.05, 0.08, -0.18], 'size': 0.4,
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


def committed_lever(path, node='charging_handle'):
    """The committed clip's lever (or other x-hinged part) track as keyed part keys."""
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
    return [[round(float(t), 6), {'turn': [round(float(np.degrees(2 * np.arctan2(q[0], q[3]))), 3), 0, 0],
                                  'move': vec([np.interp(t, mt, moves[:, i]) for i in range(3)])}, 'linear']
            for t, q in zip(times, quats)]


def length(path):
    g = Gltf(path)
    return float(max(np.max(g.accessor(s['input'])) for s in g.doc['animations'][0]['samplers']))


def ma_motion(name):
    """MA pump clip: [(fraction, roll progress 0..1 toward its load pose, residual rot, residual move)]."""
    def weapon(g, action, t):
        m = g.world(action, float(t))[g.slot('motion_weapon')].copy()
        m[:3, :3] /= np.linalg.norm(m[:3, :3], axis=0)
        return m

    loop = Gltf(MA / 'load_loop.glb')
    loop_name = loop.doc['animations'][0]['name']
    held = weapon(loop, loop_name, 0)
    rv, p = rotvec(held[:3, :3]), held[:3, 3]
    g = Gltf(MA / f'{name}.glb')
    action, end = g.doc['animations'][0]['name'], length(MA / f'{name}.glb')
    out = []
    for t in np.linspace(0, end, int(end * 60) + 1):
        m = weapon(g, action, t)
        u = float(rotvec(m[:3, :3]) @ rv / (rv @ rv))
        out.append((t / end, u, expmap(u * rv).T @ m[:3, :3], m[:3, 3] - u * p))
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


def clips(gun, ends, open_lever, lever, cfg, socket, metres, ma):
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
    held = open_lever[-1][1]  # lever as load_start leaves it
    start_keys = weapon_keys(cfg, ma['load_start'], start)
    end_keys = weapon_keys(cfg, ma['load_end'], end)
    # one pose at the joins, and rest at both ends
    pose = {'turn': vec(cfg['turn']), 'move': vec(cfg['move'])}
    rest = {'turn': [0, 0, 0], 'move': [0, 0, 0]}
    for keys, first, last in ((start_keys, rest, pose), (end_keys, pose, rest)):
        total = keys[-1][0]
        for t, key, _ in keys:
            for target, w in ((first, 1 - t / (total * 0.2)), (last, (t / total - 0.8) / 0.2)):
                w = float(np.clip(w, 0, 1))
                w = w * w * (3 - 2 * w)
                for k in ('turn', 'move'):
                    key[k] = vec(np.asarray(key[k]) * (1 - w) + np.asarray(target[k]) * w)
    loop_keys = []
    for t in frames:  # one bump, out and back, peaking as the round seats
        w = float(np.sin(np.pi * np.clip((t / loop - 0.6) / 0.4, 0, 1)) ** 2)
        loop_keys.append([t, {k: vec(np.asarray(pose[k]) + w * np.asarray(GIVE[k])) for k in pose}, 'linear'])
    out = {
        'idle': {'end': 0.1},
        'load_start': {'end': start, 'weapon': start_keys, 'round': [[0.0, pouch], [start, pouch]],
                       'charging_handle': open_lever,
                       'hand_left': [[0.0, grip], [round(start * 0.5, 3), grip], [start, loading]]},
        'load_loop': {'end': loop, 'weapon': loop_keys, 'round': smooth, 'hand_left': feeding,
                      'charging_handle': [[0.0, held], [loop, held]]},
        'load_end': {'end': end, 'weapon': end_keys, 'round': [[0.0, pouch], [end, pouch]], 'charging_handle': lever,
                     'hand_left': [[0.0, loading], [round(end * 0.5, 3), grip]]},
    }
    if gun.startswith('henry'):
        def twist(*keys):
            return [[round(t, 4), {'turn': [0, 0, deg], 'about': 'bore'}] for t, deg in keys]
        out['load_start']['cover'] = twist((0, 0), (start * 0.4, 0), (start * 0.62, 90), (start, 90))
        out['load_loop']['cover'] = twist((0, 90), (loop, 90))
        out['load_end']['cover'] = twist((0, 90), (end * 0.2, 90), (end * 0.42, 0), (end, 0))
    return out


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
    ma = {name: ma_motion(name) for name in ('load_start', 'load_end')}
    open_lever, lever = committed_lever(out / 'load_start.glb'), committed_lever(out / 'load_end.glb')
    shipped = Gltf(out / 'inspect.glb')
    hold = {s: shipped.nodes[shipped.slot(f'contact_grip_{s}')].get('rotation', [0, 0, 0, 1]) for s in ('right', 'left')}
    back = keyed.rotation(cfg['turn']).T
    forearm = back @ FOREARM / np.linalg.norm(FOREARM)
    parts = {'round': {'role': 'load_socket'}, 'charging_handle': {'role': 'charging_handle'}}
    points = {'pinch': {'role': 'load_socket', 'offset': vec(-cfg.get('reach', REACH) * forearm + back @ cfg.get('nudge', [0, 0, 0]))}}
    if 'push' in cfg:
        for name in ('push', 'let_go'):
            points[name] = {'role': 'load_socket', 'offset': vec(-cfg['reach'] * forearm + back @ cfg[name])}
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
                      'orient': {'load': {'forearm': vec(forearm), 'palm': vec(back @ [1, 0, 0])}},
                      'clips': clips(gun, ends, open_lever, lever, cfg, socket, metres, ma)}})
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
        d['sounds']['loadLoop.0.0']['delay'] = round(ends['load_loop'] * 0.62, 3)  # as the thumb pushes
    definition.write_text(json.dumps(d, indent=2) + '\n')
    print(gun, ends)


if __name__ == '__main__':
    for gun in sys.argv[1:] or GUNS:
        build(gun)
