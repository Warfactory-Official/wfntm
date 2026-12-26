#!/usr/bin/env python3
"""MAS-36 reload: open the bolt, seat a clip of seven from above, thumb the rounds down, flick the clip off, close.
NTM's timeline on MineAssault's Kar98k load: the gun path, left hand and bolt hand are sampled from its load_start /
load_end, the clip hand holds the clip as its hand holds a round. The clip and rounds are NTM's OBJ parts, added to the
gun model. Rerun after ntm_gun_pack.py and whole_load.py.
"""
import json
import shutil
import tempfile
from pathlib import Path

import numpy as np

from apply_hold import read, write
from checkouts import checkout
from lever_reload import PACK, euler
from liberator_load import Donor
from ntm_gun_pack import Glb, canon, obj_groups
from pepperbox_reload import keyed, Gltf, vec
from malib.gltf import quaternion_matrix

GUN = 'mas36'
OBJ = checkout('NTM-Continuum') / 'src/main/resources/assets/hbm/models/weapons/mas36.obj'
_BOLT = 'content/packs/ma_motions_bolt/assets/ma_motions_bolt/models/motions/bolt'  # gone from newer MineAssault; it is in 3106f52d
KAR = next((p for p in (checkout('MineAssault') / _BOLT, Path.home() / 'Codebases/MineAssault' / _BOLT) if p.exists()), checkout('MineAssault') / _BOLT)
END = 2.15  # s, NTM's reload time: unchanged
FLICK = 1.44  # the empty clip leaves the rifle
# model units (x right, y up, +z back)
CLIP = np.array([0.0, 1.62, 1.58])  # clip plate centre when seated
ROUNDS = np.array([0.0, 1.62, 0.92])  # stack centre while in the clip
DOWN = 1.5  # NTM's push: the stack ends inside the receiver, its rest
AXIS = 1.15625  # bolt axis height
TRAVEL = 1.5  # bolt pull
KNOB = [0.7, 0.8, 3.0]
CLIP_TOP, STACK_TOP = [0.0, 2.1, 1.58], [0.0, 2.28, 1.2]  # where the hand holds, then pushes


def add_nodes(model):
    magic, ver, jtype, doc, rest = read(model)
    # both parts rest pushed down, out of sight in the receiver: MineAssault blends from the rest pose into the clip
    seat = [float(v) for v in CLIP - [0, DOWN, 0]]
    have = {n.get('name'): n for n in doc['nodes']}
    # the rifle's own chambered round: MineAssault only moves nodes with a role, and nothing else claims `hammer`
    have['bullet']['extras'] = {'mineassaultRole': 'hammer'}
    if 'ma_rounds' in have:
        have['ma_load_socket']['translation'] = have['ma_held_round']['translation'] = seat
        write(model, magic, ver, jtype, doc, rest)
        return
    g = Glb.__new__(Glb)
    g.doc, g.bin = doc, bytearray(rest[8:])
    parts = obj_groups(OBJ)

    def mesh(name, key, at):
        p, uv, n = parts[key]
        slot = g.mesh(name, canon(p), uv, None if n is None else canon(n))
        doc['nodes'][slot]['translation'] = [float(-v) for v in at]
        return slot

    def node(name, at, children=(), role=None):
        n = {'name': name, 'translation': [float(v) for v in at], 'children': list(children)}
        if role:
            n['extras'] = {'mineassaultRole': role}
        return g.node(**n)

    root = next(n for n in doc['nodes'] if n.get('name') == f'ntm_gun_{GUN}')
    root['children'] += [node('ma_load_socket', seat, role='load_socket'),
                         node('ma_held_round', seat, [mesh('ma_clip', 'Clip', CLIP)], 'held_round'),
                         node('ma_rounds', ROUNDS - [0, DOWN, 0], [mesh('ma_stack', 'Bullets', ROUNDS)], 'feed_cover')]
    model.write_bytes(g.encode())


def smooth(f):
    f = float(np.clip(f, 0, 1))
    return f * f * (3 - 2 * f)


def path(keys, t):
    """Smoothstep between [t, vector] keys."""
    a, b, f = keyed.ease([[k, np.asarray(v, float)] for k, v in keys], t)
    return a + (b - a) * f


def clips(k, hold):
    m = k.metres
    grip = k.roles['grip_right'][:3, 3]
    start, loop, end = (Donor(KAR / f'{n}.glb') for n in ('load_start', 'load_loop', 'load_end'))
    rest_r = {s: start.at(f'hand_{s}', 0)[1] for s in ('right', 'left')}
    left0 = start.in_gun('hand_left', 0)[0]
    rel = lambda units: np.multiply(units, m) - grip  # noqa: E731  model units -> m from the right grip
    contact = lambda name: start.g.world(start.clip, 0.0)[start.g.slot(f'contact_{name}')][:3, 3]  # noqa: E731
    knob = rel(KNOB) - contact('bolt_grab') + [-0.018, 0.028, 0]  # up onto the raised knob, checked in game
    back = lambda t: path([[0.32, [0]], [0.46, [TRAVEL]], [1.73, [TRAVEL]], [1.87, [0]]], t)[0]  # noqa: E731
    turn = lambda t: path([[0.17, [0]], [0.28, [90]], [1.88, [90]], [1.98, [0]]], t)[0]  # noqa: E731
    # the clip from seated, m: up from the right hip, over the action, in
    carry = lambda t: path([[0.62, [0.14, -0.22, 0.1]], [0.85, [0.0, 0.05, 0.0]], [1.02, [0, 0, 0]]], t)  # noqa: E731

    def toss(t):
        """The empty clip once flicked: (offset m, tumble deg), a thrown body under gravity."""
        s = max(t - FLICK, 0.0)
        return np.array([0.55, 1.1, 0.12]) * s - [0, 4.9 * s * s, 0], np.array([-260, 90, -520]) * s
    push = lambda t: DOWN * smooth((t - 1.17) / 0.25)  # noqa: E731
    # MineAssault's hand on a round, from its socket
    held_at = loop.in_gun('hand_right', 0.35)[0] - contact('load_socket')

    def frame(p, r):
        out = np.eye(4)
        out[:3, :3], out[:3, 3] = r, p
        return out

    def donor_hand(d, side, tau):
        p, _ = d.in_gun(f'hand_{side}', tau)
        r = d.at('weapon', tau)[1].T @ d.at(f'hand_{side}', tau)[1] @ rest_r[side].T @ hold[side]
        return p, r

    def bolt_hand(d, tau, t):
        p, r = donor_hand(d, 'right', tau)
        travel = d.in_gun('bolt', tau)[0][2]
        return frame(p + knob + [0, 0, back(t) * m - travel], r)

    def clip_hand(t):
        top = path([[1.04, rel(CLIP_TOP)], [1.17, rel(STACK_TOP)]], t) - [0, push(t) * m * 0.8, 0]
        return frame(top + carry(t) + held_at, donor_hand(loop, 'right', 0.35)[1])

    def right(t):
        if t <= 0.46:
            return keyed.blend(frame(np.zeros(3), hold['right']), bolt_hand(start, t, t), smooth(t / 0.15))
        if t <= 0.68:
            return keyed.blend(bolt_hand(start, 0.46, 0.46), clip_hand(t), smooth((t - 0.46) / 0.22))
        if t <= 1.46:
            return clip_hand(t)
        tau = t - (END - 0.6)
        if t <= 1.73:
            return keyed.blend(clip_hand(1.46), bolt_hand(end, tau, t), smooth((t - 1.46) / 0.24))
        out = bolt_hand(end, tau, t)
        return keyed.blend(out, frame(np.zeros(3), hold['right']), smooth((t - 2.0) / 0.15))

    def left(t):
        d, tau = (start, min(t, 0.75)) if t < END - 0.6 else (end, t - (END - 0.6))
        _, r = donor_hand(d, 'left', tau)
        slide = start.in_gun('hand_left', min(t, 0.75))[0] - left0
        return frame(k.roles['grip_left'][:3, 3] - grip + slide * (1 - smooth((t - 1.75) / 0.35)), r)

    def weapon(t):
        d, tau = (start, min(t, 0.75)) if t < END - 0.6 else (end, t - (END - 0.6))
        p, r, _ = d.at('weapon', tau)
        dip = -0.012 * np.sin(np.pi * np.clip((t - 1.0) / 0.45, 0, 1))  # the gun giving under the clip and the thumb
        return {'turn': vec(euler(r)), 'move': vec(p + [0, dip, 0])}

    points, orients = {}, {}

    def hand_key(side, f):
        name = f'{side[0]}{len(points)}'
        points[name] = {'role': 'grip_right', 'offset': vec(f[:3, 3])}
        orients[name] = {'forearm': vec(f[:3, 1]), 'palm': vec(f[:3, 0] * (1 if side == 'right' else -1))}
        return {'at': name, 'orient': name}

    times = [round(float(t), 6) for t in np.linspace(0, END, int(round(END * 60)) + 1)]
    line = lambda f: [[t, f(t), 'linear'] for t in times]  # noqa: E731
    clip = {'end': END, 'weapon': line(weapon),
            'bolt': line(lambda t: {'about': 'bolt_axis', 'turn': [0, 0, round(float(turn(t)), 3)],
                                    'move': [0, 0, round(float(back(t) * m), 5)]}),
            'round': line(lambda t: {'turn': vec(toss(t)[1]), 'move': vec(carry(t) + toss(t)[0] + [0, DOWN * m, 0])}
                          if 0.6 < t < FLICK + 0.5 else {'hidden': True}),
            'cover': line(lambda t: {'move': vec(carry(min(t, 1.02)) + [0, (DOWN - push(t)) * m, 0])}
                          if t > 0.6 else {'hidden': True}),
            # NTM shows no round in the rifle until the clip's are in
            'hammer': line(lambda t: {'hidden': True} if t < 1.42 else {}),
            'hand_right': line(lambda t: hand_key('right', right(t))),
            'hand_left': line(lambda t: hand_key('left', left(t)))}
    points['bolt_axis'] = {'role': 'grip_right', 'offset': vec(rel([0, AXIS, 0]))}
    return {'idle': {'end': 0.1}, 'reload_empty': clip}, points, orients


def main():
    model, definition = PACK / f'assets/wfntm/models/gun_{GUN}.glb', PACK / f'mineassault/wfntm/guns/gun_{GUN}.json'
    out = PACK / f'assets/wfntm/models/motions/{GUN}'
    add_nodes(model)
    config = {'gun': {'model': str(model), 'def': str(definition)}}
    shipped = Gltf(out / 'inspect.glb')
    hold = {s: shipped.nodes[shipped.slot(f'contact_grip_{s}')].get('rotation', [0, 0, 0, 1]) for s in ('right', 'left')}
    parts = {'bolt': {'role': 'bolt'}, 'round': {'role': 'load_socket'}, 'cover': {'role': 'feed_cover'},
             'hammer': {'role': 'hammer'}}
    built, points, orients = clips(keyed.Keyed({'keyed': config}), {s: quaternion_matrix(q)[:3, :3] for s, q in hold.items()})
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        keyed.build({
            'motion': {'pack': str(tmp), 'family': f'wfntm:{GUN}'}, 'realLengthM': 1.0,
            'source': {'model': str(tmp / 'source.glb'), 'def': str(tmp / 'source.json'), 'forward': '-Z', 'up': '+Y',
                       'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                       'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'},
                       'contacts': {'grip_right': {'hand': 'hand_right'}, 'grip_left': {'hand': 'hand_left'},
                                    'load_socket': {'node': 'load_socket'}},
                       'parts': {c: c for c in parts}},
            'actions': {a: [{'clip': 'reload_empty', 'start': 0.0, 'end': END}]
                        for a in ('reloadEmpty', 'reloadTactical')},
            'keyed': {**config, 'hold': hold, 'parts': parts, 'points': points, 'orient': orients, 'clips': built}})
        for name in ('reload_empty', 'reload_tactical'):
            shutil.copy(tmp / f'assets/wfntm/models/motions/{GUN}/{name}.glb', out / f'{name}.glb')
    motions = PACK / f'mineassault/wfntm/motions/{GUN}'
    for name in ('reload_empty', 'reload_tactical', 'load_start'):
        d = json.loads((motions / f'{name}.json').read_text())
        d['end'] = END
        d.pop('cuts', None)
        (motions / f'{name}.json').write_text(json.dumps(d, indent=2) + '\n')
    d = json.loads(definition.read_text())
    if 'single_round_load' not in d['operations']:
        d['operations'].append('single_round_load')  # MineAssault demands it of any load_socket
    for action in ('loadStart', 'reloadEmpty', 'reloadTactical'):
        d['sounds'][f'{action}.0.2']['delay'] = 1.75  # peaks as the bolt shuts
    definition.write_text(json.dumps(d, indent=2) + '\n')
    print(GUN, END)


if __name__ == '__main__':
    main()
