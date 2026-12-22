#!/usr/bin/env python3
"""Put the two light (top-break) revolvers on MineAssault's break-action family, as the flare gun is: barrel and drum tip about a
hinge at the front of the frame, plus a load socket and held round; the def becomes an open cylinder with the flare gun's handling
sounds. Edits the built pack (regenerating overwrites it); re-runnable. The family is already vendored.
"""
import json, sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import glb_pivot

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
GUNS = ('light_revolver', 'light_revolver_atlas')
FAMILY = 'wfntm:ma_motions_gl/break'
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


def definition(path):
    d = json.loads(path.read_text())
    flare = json.loads((PACK / 'mineassault/wfntm/guns/gun_flaregun.json').read_text())
    d['feed']['internal']['cylinder'] = True
    d.update(action='open', operations=['single_round_load', 'trigger', 'charging_handle'], animationFamily=FAMILY,
             roundNodes={'ma_round': 0}, ejectDelay=flare['ejectDelay'])
    keep = {k: v for k, v in d['sounds'].items() if k.startswith(('fire', 'dryFire', 'casing', 'modeSwitch'))}
    handling = {k: v for k, v in flare['sounds'].items() if k.startswith(('draw', 'takedown', 'inspect', 'loadStart'))}
    d['sounds'] = {**keep, **handling}
    path.write_text(json.dumps(d, indent=2) + '\n')


for gun in GUNS:
    model(str(PACK / f'assets/wfntm/models/gun_{gun}.glb'))
    definition(PACK / f'mineassault/wfntm/guns/gun_{gun}.json')
    print(gun, 'ok')
