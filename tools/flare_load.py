#!/usr/bin/env python3
"""Flare gun reload: MineAssault's M79 break load keeps its gun path and barrel timing, but that clip loads with the right
hand, which a one-handed pistol cannot spare. Here the left hand brings NTM's own shell from below, pushes it down the
open bore and flicks the barrel shut. Also hinges the barrel where NTM does (in front of the grip, not at the breech) and
drops the launcher's sprint and inspect for a inspect of its own. Rerun after ntm_gun_pack.py.
"""
import json
import shutil
import tempfile
from pathlib import Path

import numpy as np

import glb_pivot
from lever_reload import PACK, euler
from liberator_load import Donor
from mas36_load import path, smooth
from pepperbox_reload import keyed, Gltf, vec
from malib.gltf import quaternion_matrix

GUN = 'flaregun'
FAMILY = f'wfntm:{GUN}_break'
BREAK = PACK / 'assets/wfntm/models/ma_motions_gl/motions/break'
END = 1.816633  # s, the M79 load's: unchanged
OPEN = 45.0  # NTM's barrel angle, deg muzzle down
# model units (x right, y up, +z back)
HINGE = [0.0, 2.156, -1.78]  # NTM's
SHELL = [0.0, 4.081, 0.134]  # seated shell centre: on the bore
HALF = 2.33  # shell half length
UNDER = [0.0, 0.3, -6.0]  # under the barrel, where the hand pushes it shut
# player frame (+x right, +y up, -z away)
MOVE = [-0.098, 0.113, 0.076]  # m: added to the M79's gun path, a pistol sits far lower than a launcher
TURN = [0.0, 30.0, 8.0]  # deg: muzzle left, so the breech shows its side
FOREARM = [0.22, 0.92, -0.32]
POUCH = [-0.1, -0.3, 0.06]
# Inspect: MineAssault's Glock inspect carries the gun (whip up, one side, the other, muzzle up, settle), with a chamber
# check of our own where the pistol's magazine check would be.
PISTOL_INSPECT = PACK / 'assets/wfntm/models/ma_motions_pistol/motions/pistol/inspect.glb'
INSPECT_END = 8.6
CENTRE = [-0.08, -0.02, 0]  # m: a flare gun is short, so the pistol's swings leave it at the screen's edge
INSPECT_TIME = [[0, 0], [2.0, 2.5], [3.5, 4.0], [4.6, 5.5], [6.9, 10.0], [INSPECT_END, 11.25]]  # ours -> the donor's
# chamber check: t, turn (deg) on top of the idle pose; the barrel's swing 0..1; shell drawn out along the bore (m)
CHECK_TURN = [[4.4, [0, 55, 6]], [5.2, [0, 58, 6]], [5.8, [4, 68, 2]], [6.2, [2, 65, 4]], [6.6, [0, 55, 6]],
              [6.95, [-6, 45, 14]], [7.2, [0, 35, 8]]]
BEHIND = [-0.008, -0.012, -0.038]  # m: the hand beyond the shell, so the arm does not hide it
# nothing to draw out of an empty chamber: rock the open gun instead of holding it still
EMPTY_ROCK = [[5.15, [0, 0, 0]], [5.6, [8, -10, -20]], [5.95, [7, -8, -17]], [6.35, [-3, 6, 12]], [6.65, [0, 0, 0]]]
CHECK_OPEN = [[0, [0]], [4.75, [0]], [5.05, [1]], [6.75, [1]], [6.98, [0]], [INSPECT_END, [0]]]
CHECK_PULL = [[0, [0]], [5.35, [0]], [5.75, [0.036]], [5.95, [0.042]], [6.2, [0.034]], [6.5, [0]], [INSPECT_END, [0]]]
SOUNDS = [('pistol', 'glock17_inspect_raise', 0.0), ('pistol', 'glock17_inspect_turn', 1.95),
          ('pistol', 'glock17_inspect_tilt', 3.55), ('break', 'a0', 4.45), ('ntm', 'maginsert', 6.28),
          ('break', 'a1', 6.7), ('pistol', 'glock17_inspect_end', 7.5)]
REACH = 0.048  # m, what the hand holds -> arm target (the drawn arm runs past its target)
NUDGE = [0.012, -0.008, 0.0]  # just under it, so the arm hides neither shell nor breech


def model(target):
    doc, _ = glb_pivot.load(target)
    slot = {n.get('name'): n for n in doc['nodes']}
    if 'mesh' in slot['ma_held_round']:
        return
    delta = [float(h - v) for h, v in zip(HINGE, slot['chamber']['translation'])]
    glb_pivot.pivot(target, 'chamber', delta)
    doc, binary = glb_pivot.load(target)
    slot = {n.get('name'): n for n in doc['nodes']}
    held = slot['ma_held_round']
    held.update(mesh=slot['flare'].pop('mesh'), translation=[0.0, 0.0, 0.0],
                extras={'mineassaultRole': 'held_round'})  # its own mesh: MineAssault draws no calibre model
    glb_pivot.save(target, doc, binary)
    glb_pivot.pivot(target, 'ma_held_round', SHELL)
    doc, binary = glb_pivot.load(target)
    for n in doc['nodes']:
        if n.get('name') in ('ma_load_socket', 'ma_round'):
            n['translation'] = SHELL
    glb_pivot.save(target, doc, binary)


def family():
    """Own family: the vendored break clips bar the sprint (the launcher's drops a pistol off screen; without one
    MineAssault poses the sprint itself, as for its pistols), with our load."""
    motions = PACK / 'mineassault/wfntm/motions'
    own = motions / f'{GUN}_break'
    own.mkdir(exist_ok=True)
    for f in sorted((motions / 'ma_motions_gl/break').glob('*.json')):
        if f.stem == 'sprint':
            continue
        d = json.loads(f.read_text())
        d['family'] = FAMILY
        if f.stem == 'load_start' or f.stem.startswith('inspect'):
            d['model'] = f'wfntm:models/motions/{GUN}_break/{f.stem}.glb'
        if f.stem.startswith('inspect'):
            d['end'] = INSPECT_END
        (own / f.name).write_text(json.dumps(d, indent=2) + '\n')


def clips(k, hold):
    m = k.metres
    grip = k.roles['grip_right'][:3, 3]
    donor = Donor(BREAK / 'load_start.glb')
    rel = lambda units: np.multiply(units, m) - grip  # noqa: E731
    hinge, shell0 = np.multiply(HINGE, m), np.multiply(SHELL, m)

    def opened(t):
        """0..1 of the barrel's swing, on the M79's timing."""
        turned = euler(donor.at('weapon', t)[1].T @ donor.at('chamber', t)[1])[0]
        return float(np.clip(turned / -51.5, 0, 1))

    envelope = lambda t: smooth(t / 0.3) * (1 - smooth((t - 1.45) / 0.35))  # noqa: E731

    def weapon(t):
        p, r, _ = donor.at('weapon', t)
        e = envelope(t)
        return {'turn': vec(euler(r) + np.multiply(TURN, e)), 'move': vec(p + np.multiply(MOVE, e))}

    def back(t):  # player -> gun
        return keyed.rotation(weapon(t)['turn']).T

    def swing(u, point):
        """A point of the closed barrel with the barrel u of the way open, and the barrel's rotation."""
        r = keyed.rotation([-OPEN * u, 0, 0])
        return r @ (point - hinge) + hinge, r

    seated, bore_r = swing(1, shell0)
    bore = bore_r @ [0, 0, 1.0]  # out of the open breech

    def carried(t):
        """Shell centre offset from seated-open, gun frame: from the pouch, lined up, then down the bore."""
        pouch = back(t) @ POUCH
        return path([[0.5, pouch], [0.95, bore * 0.085 + [-0.012, 0.012, 0]], [1.08, bore * 0.06],
                     [1.27, [0, 0, 0]]], t)

    def shell(t):
        """(centre, rotation) of the shell in the gun frame."""
        if t <= 1.27:
            return seated + carried(t), bore_r
        return swing(opened(t), shell0)

    def frame(p, r):
        out = np.eye(4)
        out[:3, :3], out[:3, 3] = r, p
        return out

    def loading(t, point):
        """Left hand with its fingertips on `point` (grip-relative)."""
        y = back(t) @ FOREARM / np.linalg.norm(FOREARM)
        x = -(back(t) @ [1.0, 0, 0])
        x -= (x @ y) * y
        x /= np.linalg.norm(x)
        return frame(point - REACH * y + back(t) @ NUDGE, np.column_stack((x, y, np.cross(x, y))))

    rest = frame(k.roles['grip_left'][:3, 3] - grip, hold['left'])

    def fingers(t):
        """On the shell's rear end."""
        centre, r = shell(t)
        return loading(t, centre + r @ [0, 0, HALF * m] - grip)

    def under(t):
        return loading(t, swing(opened(t), np.multiply(UNDER, m))[0] - grip)

    def left(t):
        if t <= 0.45:
            return keyed.blend(rest, fingers(0.5), smooth((t - 0.08) / 0.37))
        if t <= 1.3:
            return fingers(max(t, 0.5))
        if t <= 1.68:
            return keyed.blend(fingers(1.3), under(t), smooth((t - 1.3) / 0.2))
        return keyed.blend(under(1.68), rest, smooth((t - 1.68) / (END - 1.68)))

    points, orients = {}, {}

    def hand_key(f):
        name = f'l{len(points)}'
        points[name] = {'role': 'grip_right', 'offset': vec(f[:3, 3])}
        orients[name] = {'forearm': vec(f[:3, 1]), 'palm': vec(-f[:3, 0])}
        return {'at': name, 'orient': name}

    def round_key(t):
        if t < 0.55:
            return {'hidden': True}
        centre, r = shell(t)
        return {'turn': vec([-OPEN * (1 if t <= 1.27 else opened(t)), 0, 0]), 'move': vec(centre - shell0)}

    times = [round(float(t), 6) for t in np.linspace(0, END, int(round(END * 60)) + 1)]
    line = lambda f: [[t, f(t), 'linear'] for t in times]  # noqa: E731
    clip = {'end': END, 'weapon': line(weapon),
            'chamber': line(lambda t: {'turn': [round(-OPEN * opened(t), 3), 0, 0]}),
            'round': line(round_key),
            'hand_left': line(lambda t: hand_key(left(t)))}
    def inspect(loaded):
        pistol = Donor(PISTOL_INSPECT)
        p, r, _ = donor.at('weapon', 0)
        p0, r0, _ = pistol.at('weapon', 0)
        knots, donor_times = zip(*INSPECT_TIME)
        u = lambda t: float(path(CHECK_OPEN, t)[0])  # noqa: E731
        out = lambda t: float(path(CHECK_PULL, t)[0])  # noqa: E731
        close_up = lambda t: smooth((t - 4.35) / 0.6) * (1 - smooth((t - 7.05) / 0.6))  # noqa: E731

        def weapon(t):
            pd, rd, _ = pistol.at('weapon', float(np.interp(t, knots, donor_times)))
            turn, move, w = euler(rd @ r0.T @ r), p + pd - p0, close_up(t)
            move = move + np.multiply(CENTRE, smooth(t / 0.5) * (1 - smooth((t - 7.6) / 0.9)))
            if w:
                turn = (1 - w) * turn + w * (euler(r) + path(CHECK_TURN, t))
                move = (1 - w) * move + w * (p + MOVE)
            if not loaded:
                turn = turn + path(EMPTY_ROCK, t)
            return {'turn': vec(turn), 'move': vec(move)}

        def back(t):
            return keyed.rotation(weapon(t)['turn']).T

        def shell(t):
            centre, barrel = swing(u(t), shell0)
            return centre + barrel @ [0, 0, out(t)], barrel

        def hand(t, point):
            y = back(t) @ FOREARM / np.linalg.norm(FOREARM)
            x = -(back(t) @ [1.0, 0, 0])
            x -= (x @ y) * y
            x /= np.linalg.norm(x)
            return frame(point - REACH * y + back(t) @ NUDGE, np.column_stack((x, y, np.cross(x, y))))

        def fingers(t):
            centre, barrel = shell(t)
            return hand(t, centre + barrel @ [0, 0, HALF * m] - grip + back(t) @ BEHIND)

        def push(t):
            return hand(t, swing(u(t), np.multiply(UNDER, m))[0] - grip)

        def left(t):
            # loaded: up to the shell, draw it half out, seat it, then under the barrel to shut it; empty: only shut it
            if loaded and 4.8 <= t <= 6.55:
                return keyed.blend(rest, fingers(t), smooth((t - 4.8) / 0.5))
            start = fingers(6.55) if loaded else rest
            if 6.55 < t <= 7.05:
                return keyed.blend(start, push(t), smooth((t - 6.55) / 0.22))
            if 7.05 < t < 7.6:
                return keyed.blend(push(7.05), rest, smooth((t - 7.05) / 0.55))
            return rest

        def shown(t):
            if not loaded:
                return {'hidden': True}
            return {'turn': [-OPEN * u(t), 0, 0], 'move': vec(shell(t)[0] - shell0)}

        keys = [round(float(t), 6) for t in np.linspace(0, INSPECT_END, int(round(INSPECT_END * 60)) + 1)]
        each = lambda f: [[t, f(t), 'linear'] for t in keys]  # noqa: E731
        return {'end': INSPECT_END, 'weapon': each(weapon),
                'chamber': each(lambda t: {'turn': [round(-OPEN * u(t), 3), 0, 0]}),
                'round': each(shown),
                'hand_left': each(lambda t: hand_key(left(t)))}

    return {'idle': {'end': 0.1}, 'load_start': clip, 'inspect': inspect(True),
            'inspect_empty': inspect(False)}, points, orients


def main():
    target, definition = PACK / f'assets/wfntm/models/gun_{GUN}.glb', PACK / f'mineassault/wfntm/guns/gun_{GUN}.json'
    out = PACK / f'assets/wfntm/models/motions/{GUN}_break'
    model(str(target))
    family()
    config = {'gun': {'model': str(target), 'def': str(definition)}}
    donor = Gltf(BREAK / 'load_start.glb')
    hold = {s: donor.nodes[donor.slot(f'contact_grip_{s}')].get('rotation', [0, 0, 0, 1]) for s in ('right', 'left')}
    parts = {'round': {'role': 'load_socket'}, 'chamber': {'role': 'chamber'}}
    built, points, orients = clips(keyed.Keyed({'keyed': config}),
                                   {s: quaternion_matrix(q)[:3, :3] for s, q in hold.items()})
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        keyed.build({
            'motion': {'pack': str(tmp), 'family': FAMILY}, 'realLengthM': 1.0,
            'source': {'model': str(tmp / 'source.glb'), 'def': str(tmp / 'source.json'), 'forward': '-Z', 'up': '+Y',
                       'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                       'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'},
                       'contacts': {'grip_right': {'hand': 'hand_right'}, 'grip_left': {'hand': 'hand_left'},
                                    'load_socket': {'node': 'load_socket'}},
                       'parts': {c: c for c in parts}},
            'actions': {'loadStart': [{'clip': 'load_start', 'start': 0.0, 'end': END}],
                        'inspect': [{'clip': 'inspect', 'start': 0.0, 'end': INSPECT_END}],
                        'inspectEmpty': [{'clip': 'inspect_empty', 'start': 0.0, 'end': INSPECT_END}]},
            'keyed': {**config, 'hold': hold, 'parts': parts, 'points': points, 'orient': orients, 'clips': built}})
        out.mkdir(parents=True, exist_ok=True)
        for f in (tmp / f'assets/wfntm/models/motions/{GUN}_break').glob('*.glb'):
            if f.stem != 'idle':
                shutil.copy(f, out / f.name)
    d = json.loads(definition.read_text())
    d['animationFamily'] = FAMILY
    # NTM's insert clunk peaks 0.22 s in, as the shell seats; the donor's close click moves to the barrel shutting.
    d['sounds']['loadStart.0.1']['delay'] = 1.4
    d['sounds']['loadStart.0.2'] = {'event': 'wfntm:ntm.weapon.reload.maginsert', 'range': 16, 'delay': 1.05}
    d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith('inspect')}
    event = {'pistol': 'ma_motions_pistol/glock_17/', 'break': 'ma_motions_gl/db_short/db_short_reload_empty.',
             'ntm': 'ntm.weapon.reload.'}
    for action in ('inspect', 'inspectEmpty'):
        for i, (kind, sound, delay) in enumerate(SOUNDS):
            d['sounds'][f'{action}.0.{i}'] = {'event': f'wfntm:{event[kind]}{sound}', 'range': 16, 'delay': delay}
    definition.write_text(json.dumps(d, indent=2) + '\n')
    print(GUN, END)


if __name__ == '__main__':
    main()
