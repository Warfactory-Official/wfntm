#!/usr/bin/env python3
"""The MAS-36's clip and its seven rounds: NTM's OBJ parts, added to the gun model. The reload itself is `LOOKS['mas36']` in
hand_load.py. Rerun after ntm_gun_pack.py and whole_load.py.
"""
import json

import numpy as np

from apply_hold import read, write
from checkouts import checkout
from lever_reload import PACK
from ntm_gun_pack import Glb, canon, obj_groups
from pepperbox_reload import keyed

GUN = 'mas36'
OBJ = checkout('NTM-Continuum') / 'src/main/resources/assets/hbm/models/weapons/mas36.obj'
# model units (x right, y up, +z back)
CLIP = np.array([0.0, 1.62, 1.58])  # clip plate centre when seated
ROUNDS = np.array([0.0, 1.62, 0.92])  # stack centre while in the clip
STOWED = np.array([0.0, -0.95, 7.05])  # and at rest, inside the butt: the receiver is too shallow to hide them


def add_nodes(model):
    magic, ver, jtype, doc, rest = read(model)
    seat = [float(v) for v in CLIP]  # MineAssault draws a held round only while a clip moves it
    have = {n.get('name'): n for n in doc['nodes']}
    # the rifle's own chambered round: MineAssault only moves nodes with a role, and nothing else claims `hammer`
    have['bullet']['extras'] = {'mineassaultRole': 'hammer'}
    if 'ma_rounds' in have:
        have['ma_load_socket']['translation'] = have['ma_held_round']['translation'] = seat
        have['ma_rounds']['translation'] = [float(v) for v in STOWED]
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
                         node('ma_rounds', STOWED, [mesh('ma_stack', 'Bullets', ROUNDS)], 'feed_cover')]
    model.write_bytes(g.encode())


def smooth(f):
    f = float(np.clip(f, 0, 1))
    return f * f * (3 - 2 * f)


def path(keys, t):
    """Smoothstep between [t, vector] keys."""
    a, b, f = keyed.ease([[k, np.asarray(v, float)] for k, v in keys], t)
    return a + (b - a) * f


def main():
    add_nodes(PACK / f'assets/wfntm/models/gun_{GUN}.glb')
    file = PACK / f'mineassault/wfntm/guns/gun_{GUN}.json'
    d = json.loads(file.read_text())
    d['action'] = 'manual'  # the hand works the bolt after a shot (`cycle`), which is when the case comes out
    d['ejectDelay'] = 0.44  # s into `cycle`: the bolt all the way back
    if 'single_round_load' not in d['operations']:
        d['operations'].append('single_round_load')  # MineAssault demands it of any load_socket
    d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith('charge.')}  # with its clip, below
    file.write_text(json.dumps(d, indent=2) + '\n')
    motions = PACK / f'mineassault/wfntm/motions/{GUN}'
    fire = json.loads((motions / 'fire.json').read_text())
    fire['end'] = 0.25  # the trigger; NTM's bolt turned by itself from here
    (motions / 'fire.json').write_text(json.dumps(fire, indent=2) + '\n')
    (motions / 'charge.json').unlink(missing_ok=True)  # no manual gun plays it
    (PACK / f'assets/wfntm/models/motions/{GUN}/charge.glb').unlink(missing_ok=True)


if __name__ == '__main__':
    main()
