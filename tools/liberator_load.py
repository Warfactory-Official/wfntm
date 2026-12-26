#!/usr/bin/env python3
"""Liberator per-round load, played from MA's M79 break load (NTM's loop moves nothing we map): the gun drops a little and
tips up, the left hand leaves the front handle and cradles the receiver, the right hand brings each shell up from below
and pushes it in. M79 weapon / barrel / left-hand paths are sampled at its own times. The right hand and shell are ours at those times (the M79's
hand only meets its round through runtime fits for that gun): up from below right, then down the bore.
loadStart = M79 0..0.9 s (break, reach), loadLoop = its insert + the hand going back for the next shell, loadEnd = close.
The four modelled shells ride the barrels and show by rounds loaded; each loop feeds the next barrel (see add_nodes).
Keeps the committed break / latch tracks' end values. Rerun after ntm_gun_pack.py.
"""
import json
import shutil
import tempfile
from pathlib import Path

import numpy as np

from apply_hold import read, write
from checkouts import checkout
from lever_reload import PACK, committed_lever, euler
from pepperbox_reload import keyed, Gltf, vec
from malib.gltf import quaternion_matrix

GUN = 'liberator'
M79 = checkout('MineAssault') / 'content/packs/ma_motions_gl/assets/ma_motions_gl/models/motions/break/load_start.glb'
ENDS = {'load_start': 0.9, 'load_loop': 0.85, 'load_end': 0.5}  # s; also the real loading time
INSERT = 0.48  # s of the loop that is M79 0.9..1.38 (shell out to seated); the rest takes the hand back
LIFT = [-0.02, 0.08, -0.05]  # m added to the M79's gun path: ours sits lower than its sight ladder does, off screen
FOREARM = [-0.86, 0.5, 0.0]  # player frame: the right arm in from the lower right, clear of the receiver
NUDGE = [0.042, -0.01, -0.036]  # wrist vs shell, player frame: the shell at the arm's left edge, the arm off the gun
REACH = 0.01
POUCH = [0.06, -0.3, 0.06]  # m from seated, player frame: below right, off screen
# the insert, at the M79's times: (s from M79 0.9, shell height above seated in model units along the bore)
INSERTION = [(0.2, 2.2), (0.32, 0.9), (INSERT, 0.0)]
FORE_GRIP = [0.0, -1.05, -5.55]  # model units: the handle under the barrels' front
BREECH = [0.0, 0.5, -0.47]  # model units: centre of the four seated shells
# Inspect: MA's pump shotgun carries the gun, both hands staying on it; where its pump is checked, ours breaks open.
_PUMP = 'content/packs/ma_motions_pump/assets/ma_motions_pump/models/motions/pump/inspect.glb'  # gone from newer MineAssault
PUMP = next((p for p in (M79.parents[8] / _PUMP, Path.home() / 'Codebases/MineAssault' / _PUMP) if p.exists()), M79.parents[8] / _PUMP)
INSPECT_END = 8.4
INSPECT_TIME = [[0, 0], [1.4, 2.2], [4.4, 6.0], [6.2, 6.8], [INSPECT_END, 9.5]]  # ours -> the donor's
INSPECT_OPEN = [[0, [0]], [4.3, [0]], [4.65, [1]], [5.75, [1]], [5.98, [0]], [INSPECT_END, [0]]]  # the barrels' swing
INSPECT_ROCK = [[4.5, [0, 0, 0]], [5.0, [6, -6, -12]], [5.35, [5, -5, -10]], [5.7, [0, 0, 0]]]  # deg, while open
CHECK_TURN, CHECK_MOVE = [6, 26, 12], [-0.05, 0.05, 0.0]  # the pump's own check pose is below the screen
# MA's pump inspect set (its movement), the reload's own open / close clacks. Delay = the movement's time less the
# file's silent lead-in, so the audible start lands on it.
PUMP_SOUND = 'ma_motions_pump/m870/m870_inspect_'
SOUNDS = [(PUMP_SOUND + 'raise', 0.0),               # lift, 0.16
          (PUMP_SOUND + 'rotate', 1.5),              # first turn, 1.72
          (PUMP_SOUND + 'twist', 2.82),              # over to the other side, 3.0
          (PUMP_SOUND + 'rattle', 3.4),              # down to the check, 3.62
          ('ntm.weapon.reload.revolvercock', 4.25),  # barrels swing open, 4.32
          (PUMP_SOUND + 'rattle3', 4.9),             # shells shift while it is rocked
          ('ntm.weapon.reload.revolverclose', 5.8),  # shut, 5.92
          (PUMP_SOUND + 'rattle4', 6.16),            # swung back, 6.3
          (PUMP_SOUND + 'end', 7.5)]                 # settles, 7.92


def add_sounds():
    """Copy the donor's files into the pack and name them in its sounds.json."""
    assets = PACK / 'assets/wfntm'
    index = assets / 'sounds.json'
    events = json.loads(index.read_text())
    for name, _ in SOUNDS:
        if not name.startswith(PUMP_SOUND):
            continue
        file = assets / f'sounds/{name}.ogg'
        file.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy(PUMP.parents[3] / f'sounds/{name.split("/", 1)[1]}.ogg', file)
        events[name] = {'sounds': [{'name': f'wfntm:{name}'}]}
    index.write_text(json.dumps(events, indent=2) + '\n')


def add_nodes(model, metres):
    magic, ver, jtype, doc, rest = read(model)
    nodes = doc['nodes']
    slot = {n.get('name'): i for i, n in enumerate(nodes)}
    root, chamber = nodes[slot[f'ntm_gun_{GUN}']], nodes[slot['chamber']]
    for i in range(1, 5):  # the shells tip with the barrels
        if slot[f'shell{i}'] in root['children']:
            root['children'].remove(slot[f'shell{i}'])
            chamber.setdefault('children', []).append(slot[f'shell{i}'])
    def node(name, parent, **fields):
        if name not in slot:
            slot[name] = len(nodes)
            nodes.append({'name': name})
            parent.setdefault('children', []).append(slot[name])
        nodes[slot[name]].update(fields)
        return nodes[slot[name]]
    nodes[slot['ma_grip_left']]['translation'] = FORE_GRIP
    node('ma_load_socket', root, translation=BREECH, extras={'mineassaultRole': 'load_socket'})
    # the incoming shell: travel on the held round, barrel picked by a drum the game turns 90 deg per loaded round
    held = node('ma_held_round', root, translation=BREECH, extras={'mineassaultRole': 'held_round'})
    drum = node('ma_barrel_turn', held, extras={'mineassaultRole': 'cylinder', 'mineassaultIndex': 90})
    node('ma_held_shell', drum, mesh=nodes[slot['shell1']]['mesh'], translation=[-v for v in BREECH])
    write(model, magic, ver, jtype, doc, rest)


class Donor:
    """The M79 clip: frames in its own metres, grip_right at the origin."""

    def __init__(self, path=M79):
        self.g = Gltf(path)
        self.clip = self.g.doc['animations'][0]['name']

    def at(self, channel, t):
        """(position, rotation, scale) of motion_{channel} at t."""
        m = self.g.world(self.clip, float(t))[self.g.slot(f'motion_{channel}')]
        size = np.linalg.norm(m[:3, :3], axis=0)
        return m[:3, 3].copy(), m[:3, :3] / np.where(size > 1e-9, size, 1), float(size[0])

    def in_gun(self, channel, t):
        wp, wr, _ = self.at('weapon', t)
        p, r, _ = self.at(channel, t)
        return wr.T @ (p - wp), wr.T @ r


def inspect(open_turn, open_move, latch, breech=None):
    from mas36_load import path  # it imports Donor from here
    pump = Donor(PUMP)
    p0, r0, _ = pump.at('weapon', 0)
    knots, donor_times = zip(*INSPECT_TIME)
    u = lambda t: float(path(INSPECT_OPEN, t)[0])  # noqa: E731

    def chambered(t):
        """The round MineAssault takes out of the chamber for an inspect: left seated, riding the barrels."""
        if breech is None:
            return {'hidden': True}
        turn = np.multiply(open_turn, u(t))
        return {'turn': vec(turn), 'move': vec(keyed.rotation(turn) @ breech + open_move * u(t) - breech)}

    def weapon(t):
        p, r, _ = pump.at('weapon', float(np.interp(t, knots, donor_times)))
        turn, move = euler(r @ r0.T), p - p0
        turn[2] *= 1 - 0.55 * keyed_smooth(turn[2] / 30)  # rolled that way the left arm crosses the barrels
        w = keyed_smooth((t - 3.7) / 0.7) * (1 - keyed_smooth((t - 6.0) / 0.8))
        turn, move = (1 - w) * turn + w * np.array(CHECK_TURN), (1 - w) * move + w * np.array(CHECK_MOVE)
        return {'turn': vec(turn + path(INSPECT_ROCK, t)), 'move': vec(move)}

    keys = [round(float(t), 6) for t in np.linspace(0, INSPECT_END, int(round(INSPECT_END * 60)) + 1)]
    each = lambda f: [[t, f(t), 'linear'] for t in keys]  # noqa: E731
    return {'end': INSPECT_END, 'weapon': each(weapon),
            'chamber': each(lambda t: {'turn': vec(np.multiply(open_turn, u(t))), 'move': vec(open_move * u(t))}),
            'charging_handle': each(lambda t: {k: vec(np.multiply(v, u(t))) for k, v in latch.items()}),
            'round': each(chambered),
            'hand_right': each(lambda t: {'at': 'grip_right'}),
            'hand_left': each(lambda t: {'at': 'grip_left', 'on': 'chamber'})}


def clips(tracks, keyed_gun, hold, metres):
    opening, closing = tracks
    open_turn, open_move = opening[-1][1]['turn'], np.asarray(opening[-1][1]['move'])
    donor = Donor()
    grip = keyed_gun.roles['grip_right'][:3, 3]
    socket = keyed_gun.roles['load_socket'][:3, 3]
    ours = keyed.rotation(open_turn) @ np.multiply(BREECH, metres) + open_move - grip
    start, loop, end = ENDS['load_start'], ENDS['load_loop'], ENDS['load_end']
    rest_r = {s: donor.at(f'hand_{s}', 0)[1] for s in ('right', 'left')}
    points, orients = {}, {}

    def hand(side, tau):
        """Hand key: the donor's wrist at tau; rotation = its turn from rest on our hold."""
        p, _ = donor.in_gun(f'hand_{side}', tau)
        wr = donor.at('weapon', tau)[1]
        r = wr.T @ donor.at(f'hand_{side}', tau)[1] @ rest_r[side].T @ hold[side]
        return key(side, p, r)

    def key(side, p, r):
        name = f'{side[0]}{len(points)}'
        points[name] = {'role': 'grip_right', 'offset': vec(p)}
        orients[name] = {'forearm': vec(r[:, 1]), 'palm': vec(r[:, 0] * (1 if side == 'right' else -1))}
        return {'at': name, 'orient': name}

    pose = keyed.rotation(donor_turn(donor, 0.9 + INSERT))
    back = pose.T  # player -> gun while loading
    bore = keyed.rotation(open_turn) @ [0, 0, 1.0]
    path = [(0.0, ours + back @ POUCH)] + [(t, ours + bore * h * metres) for t, h in INSERTION]

    def shell_at(t):
        """Shell centre, grip-relative: rise from the pouch, then down the bore."""
        for (t0, a), (t1, b) in zip(path, path[1:]):
            if t <= t1:
                f = (t - t0) / (t1 - t0)
                return a + (b - a) * (keyed_smooth(f) if t0 == 0 else f)
        return path[-1][1]

    forearm = back @ FOREARM / np.linalg.norm(FOREARM)
    palm = back @ [1.0, 0, 0]
    x = palm - (palm @ forearm) * forearm
    x /= np.linalg.norm(x)
    loading = np.column_stack((x, forearm, np.cross(x, forearm)))

    def carry(p):
        return key('right', p - REACH * forearm + back @ NUDGE, loading)

    def weapon(tau):
        p, r, _ = donor.at('weapon', tau)
        lift = keyed_smooth(tau / 0.3) * (1 - keyed_smooth((tau - 1.45) / 0.3))
        return {'turn': vec(euler(r)), 'move': vec(p + np.multiply(LIFT, lift))}

    def chamber(tau):
        angle = euler(donor.at('weapon', tau)[1].T @ donor.at('chamber', tau)[1])[0]
        u = float(np.clip(angle / -51.5, 0, 1))  # the M79's barrel opens 51.5 deg
        return {'turn': vec(np.multiply(open_turn, u)), 'move': vec(open_move * u)}

    def shell(t, hidden=False):
        k = {'turn': vec(open_turn), 'move': vec(shell_at(t) + grip - socket)}
        return {**k, 'hidden': True} if hidden else k

    times = lambda length: [round(float(t), 6) for t in np.linspace(0, length, int(round(length * 60)) + 1)]  # noqa: E731
    line = lambda keys: [[t, k, 'linear'] for t, k in keys]  # noqa: E731
    fore = {'at': 'grip_left', 'on': 'chamber'}  # the front handle, riding the barrels
    out = {'idle': {'end': 0.1}}
    out['load_start'] = {
        'end': start, 'weapon': line((t, weapon(t)) for t in times(start)),
        'chamber': line((t, chamber(t)) for t in times(start)),
        'round': line((t, shell(0, hidden=True)) for t in (0.0, start)),
        'hand_right': [[0.0, {'at': 'grip_right'}], [0.6, {'at': 'grip_right'}], [start, carry(path[0][1])]],
        'hand_left': [[0.0, fore], [0.3, fore]] + line((t, hand('left', t)) for t in times(start) if t >= 0.75)}
    # up and down the bore with the shell, then away and down to fetch the next
    out['load_loop'] = {
        'end': loop, 'weapon': line((t, weapon(0.9 + min(t, INSERT))) for t in times(loop)),
        'chamber': line((t, chamber(0.9 + INSERT)) for t in (0.0, loop)),
        # stays seated to the end: the game loads the round only when this clip ends, and the barrel must not blink empty
        'round': line((t, shell(min(t, INSERT))) for t in times(loop)),
        'hand_right': line((t, carry(shell_at(t))) for t in times(loop) if t < INSERT)
        + [[INSERT, carry(ours)], [0.63, carry(ours + back @ [0.07, -0.03, 0.05])], [loop, carry(path[0][1])]],
        'hand_left': line((t, hand('left', 0.9 + min(t, INSERT))) for t in times(loop))}
    tau = lambda t: 1.4 + t * (1.8166 - 1.4) / end  # noqa: E731
    out['load_end'] = {
        'end': end, 'weapon': line((t, weapon(tau(t))) for t in times(end)),
        'chamber': line((t, chamber(tau(t))) for t in times(end)),
        'round': line((t, shell(0, hidden=True)) for t in (0.0, end)),
        'hand_right': [[0.0, carry(path[0][1])], [end - 0.1, {'at': 'grip_right'}]],
        'hand_left': [[0.0, hand('left', 1.38)], [0.15, hand('left', tau(0.15))], [end - 0.05, fore]]}
    shut = closing[-1][1]
    return out, points, orients, shut


def keyed_smooth(f):
    f = float(np.clip(f, 0, 1))
    return f * f * (3 - 2 * f)


def donor_turn(donor, tau):
    return euler(donor.at('weapon', tau)[1])


def main():
    model, definition = PACK / f'assets/wfntm/models/gun_{GUN}.glb', PACK / f'mineassault/wfntm/guns/gun_{GUN}.json'
    out = PACK / f'assets/wfntm/models/motions/{GUN}'
    metres = keyed.metres_per_unit(keyed.load_def(definition))
    add_nodes(model, metres)
    config = {'gun': {'model': str(model), 'def': str(definition)}}
    shipped = Gltf(out / 'inspect.glb')
    hold = {s: shipped.nodes[shipped.slot(f'contact_grip_{s}')].get('rotation', [0, 0, 0, 1]) for s in ('right', 'left')}
    parts = {'round': {'role': 'load_socket'}, 'chamber': {'role': 'chamber'}, 'charging_handle': {'role': 'charging_handle'}}
    turns = {side: quaternion_matrix(q)[:3, :3] for side, q in hold.items()}
    built, points, orients, _ = clips([committed_lever(out / f'{n}.glb', 'chamber') for n in ('load_start', 'load_end')],
                                      keyed.Keyed({'keyed': config}), turns, metres)
    latch = {n: committed_lever(out / f'{n}.glb') for n in ('load_start', 'load_end')}
    built['load_start']['charging_handle'] = latch['load_start']
    held = latch['load_start'][-1][1]
    built['load_loop']['charging_handle'] = [[0.0, held], [ENDS['load_loop'], held]]
    built['load_end']['charging_handle'] = ([[0.0, held]] + [[round(0.1 + t, 4), k, 'linear'] for t, k, _ in latch['load_end']
                                                             if 0.1 + t < ENDS['load_end']]
                                            + [[ENDS['load_end'], latch['load_end'][-1][1]]])
    opened = built['load_loop']['chamber'][0][1]  # the fully open barrels
    for name in ('inspect', 'inspect_empty'):
        built[name] = inspect(np.asarray(opened['turn']), np.asarray(opened['move']), held,
                              None if name == 'inspect_empty' else np.multiply(BREECH, metres))
    ends = {**ENDS, 'inspect': INSPECT_END, 'inspect_empty': INSPECT_END}
    actions = {'loadStart': 'load_start', 'loadLoop': 'load_loop', 'loadEnd': 'load_end',
               'inspect': 'inspect', 'inspectEmpty': 'inspect_empty'}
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
            'actions': {a: [{'clip': c, 'start': 0.0, 'end': ends[c]}] for a, c in actions.items()},
            'keyed': {**config, 'hold': hold, 'parts': parts,
                      'points': points, 'orient': orients,
                      'clips': built}})
        for name in ends:
            shutil.copy(tmp / f'assets/wfntm/models/motions/{GUN}/{name}.glb', out / f'{name}.glb')
            motion = PACK / f'mineassault/wfntm/motions/{GUN}/{name}.json'
            d = json.loads(motion.read_text())
            d['end'] = ends[name]
            motion.write_text(json.dumps(d, indent=2) + '\n')
    d = json.loads(definition.read_text())
    d['action'] = 'open'  # no chamber: every shell stays in the barrel it is drawn in
    d['roundNodes'] = {'shell1': 0, 'shell3': 1, 'shell4': 2, 'shell2': 3}  # the order the drum's quarter turns visit
    # each sample peaks a while after it starts (cock 0.26, insert 0.31, close 0.19 s): start that much before the moment
    d['sounds']['loadStart.0.0']['delay'] = 0.1  # peaks as the barrels open
    d['sounds'].pop('loadStart.0.1', None)  # an insert click with no shell going in
    d['sounds']['loadLoop.0.0']['delay'] = round(INSERT - 0.31, 2)  # peaks as the shell seats
    d['sounds']['loadEnd.0.0']['delay'] = 0.08  # peaks as the barrels shut
    for action in ('inspect', 'inspectEmpty'):
        d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith(f'{action}.')}
        for i, (sound, delay) in enumerate(SOUNDS):
            d['sounds'][f'{action}.0.{i}'] = {'event': f'wfntm:{sound}', 'range': 16, 'delay': delay}
    definition.write_text(json.dumps(d, indent=2) + '\n')
    add_sounds()
    print(GUN, ENDS)


if __name__ == '__main__':
    main()
