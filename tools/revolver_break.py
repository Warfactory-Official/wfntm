#!/usr/bin/env python3
"""Put the two light (top-break) revolvers on MineAssault's break-action family, as the flare gun is: barrel and drum tip about a
hinge at the front of the frame, plus a load socket and held round; the def becomes an open cylinder with the flare gun's handling
sounds. Edits the built pack (regenerating overwrites it); re-runnable. The break family is already vendored.
"""
import json, sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))
import glb_pivot

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
GUNS = ('light_revolver', 'light_revolver_atlas')
FAMILY = 'wfntm:break_pistol'
# The break family is a long launcher's: the left hand holds its fore-end, so on a revolver nothing holds the gun while the right hand
# loads. This copy moves the left hand onto the grip for that stretch (s): ramps in over the first pair, out over the second.
SUPPORT = (0.5, 0.75, 1.55, 1.75)
# model units (12.8 mm)
HINGE = [0.0, -0.2, 0.3]        # under the barrel, ahead of the drum
ROUND = 2.6                     # a 33 mm cartridge
SEAT = [0.12, 1.56, 2.07]       # the top chamber, closed: socket and rounds ride the barrel


def model(path):
    doc, _ = glb_pivot.load(path)
    if any(n.get('name') == 'ma_load_socket' for n in doc['nodes']):
        return
    for name in ('chamber', 'drum'):
        glb_pivot.pivot(path, name, HINGE)
    doc, binary = glb_pivot.load(path)
    nodes = doc['nodes']
    slot = {n.get('name'): i for i, n in enumerate(nodes)}
    root = next(n for n in nodes if (n.get('extras') or {}).get('mineassaultRole') == 'root')
    root['children'].remove(slot['drum'])
    nodes[slot['chamber']].setdefault('children', []).append(slot['drum'])
    nodes[slot['drum']]['translation'] = [0.0, 0.0, 0.0]
    seat = [round(a - b, 5) for a, b in zip(SEAT, HINGE)]
    for node in ({'name': 'ma_load_socket', 'extras': {'mineassaultRole': 'load_socket'}}, {'name': 'ma_round'},
                 {'name': 'ma_held_round', 'extras': {'mineassaultRole': 'held_round',
                  'mineassaultRoundBase': [0.0, 0.0, ROUND / 2], 'mineassaultRoundNose': [0.0, 0.0, -ROUND / 2]}}):
        nodes.append({**node, 'translation': seat})
        nodes[slot['chamber']]['children'].append(len(nodes) - 1)
    glb_pivot.save(path, doc, binary)


def family():
    """`break_pistol` = the vendored break family, its load_start left hand taking the grip while the right hand loads."""
    motions = PACK / 'mineassault/wfntm/motions'
    models = PACK / 'assets/wfntm/models'
    source = models / 'ma_motions_gl/motions/break/load_start.glb'
    target = models / 'motions/break_pistol/load_start.glb'
    target.parent.mkdir(parents=True, exist_ok=True)
    (motions / 'break_pistol').mkdir(exist_ok=True)
    # The launcher's inspect takes a pistol off screen for 3 s: use the flare gun's (flare_load.py), without its loose shell.
    own = json.loads((motions / 'flaregun_break/inspect_empty.json').read_text())
    for f in sorted((motions / 'ma_motions_gl/break').glob('*.json')):
        if f.stem == 'sprint':  # drops a pistol off screen; without one MineAssault poses the run itself
            continue
        motion = json.loads(f.read_text())
        motion['family'] = FAMILY
        if f.stem.startswith('inspect'):
            motion.update({k: own[k] for k in ('model', 'clip', 'end')})
        if f.stem == 'load_start':
            motion['model'] = 'wfntm:models/motions/break_pistol/load_start.glb'
        (motions / 'break_pistol' / f.name).write_text(json.dumps(motion, indent=2) + '\n')

    doc, binary = glb_pivot.load(str(source))
    animation = doc['animations'][0]
    hand = next(i for i, n in enumerate(doc['nodes']) if n.get('name') == 'motion_hand_left')

    def data(index):
        accessor = doc['accessors'][index]
        view = doc['bufferViews'][accessor['bufferView']]
        width = {'SCALAR': 1, 'VEC3': 3, 'VEC4': 4}[accessor['type']]
        return np.frombuffer(binary, '<f4', accessor['count'] * width,
                             view.get('byteOffset', 0) + accessor.get('byteOffset', 0)).reshape(-1, width)

    for channel in animation['channels']:
        kind = channel['target']['path']
        if channel['target']['node'] != hand or kind == 'scale':
            continue
        sampler = animation['samplers'][channel['sampler']]
        out = data(sampler['output'])
        held = out[0].copy()                    # the hand is the weapon's child: its first key is "on the grip" throughout
        for i, t in enumerate(data(sampler['input'])[:, 0]):
            weight = float(np.interp(t, SUPPORT, (0, 1, 1, 0)))
            value = -held if kind == 'rotation' and np.dot(held, out[i]) < 0 else held
            mixed = (1 - weight) * out[i] + weight * value
            out[i] = mixed / np.linalg.norm(mixed) if kind == 'rotation' else mixed
    glb_pivot.save(str(target), doc, binary)


def definition(path):
    d = json.loads(path.read_text())
    flare = json.loads((PACK / 'mineassault/wfntm/guns/gun_flaregun.json').read_text())
    d['feed']['internal']['cylinder'] = True
    d.update(action='open', operations=['single_round_load', 'trigger', 'charging_handle'], animationFamily=FAMILY,
             roundNodes={'ma_round': 0}, ejectDelay=flare['ejectDelay'])
    keep = {k: v for k, v in d['sounds'].items() if k.startswith(('fire', 'dryFire', 'casing', 'modeSwitch'))}
    handling = {k: v for k, v in flare['sounds'].items() if k.startswith(('draw', 'takedown', 'inspect'))}
    for i, (sound, delay) in enumerate((('a0', 0.11), ('a1', 1.33))):
        handling[f'loadStart.0.{i}'] = {'event': f'wfntm:ma_motions_gl/db_short/db_short_reload_empty.{sound}',
                                        'range': 16, 'delay': delay}
    d['sounds'] = {**keep, **handling}
    path.write_text(json.dumps(d, indent=2) + '\n')


family()
for gun in GUNS:
    model(str(PACK / f'assets/wfntm/models/gun_{gun}.glb'))
    definition(PACK / f'mineassault/wfntm/guns/gun_{gun}.json')
    print(gun, 'ok')
