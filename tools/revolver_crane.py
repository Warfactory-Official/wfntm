#!/usr/bin/env python3
"""Put the three heavy revolvers on MineAssault's swing-out revolver family: crane (`ma_chamber`, hinged under the barrel,
on NTM's own `pivot` arm), `ma_cylinder` on the cylinder axis, load socket and held round; the def becomes an open
cylinder taking the vendored clips and handling sounds. Edits the built pack (regenerating overwrites it); re-runnable.
Needs first:  vendor_ma_family.py ma_motions_revolver revolver ma_defaults_revolvers/mineassault/ma_revolvers/guns/rhino.json
"""
import json, sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import glb_pivot
from checkouts import checkout

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
RHINO = checkout('MineAssault') / 'content/packs/ma_defaults_revolvers/mineassault/ma_revolvers/guns/rhino.json'
GUNS = ('heavy_revolver', 'heavy_revolver_lilmac', 'heavy_revolver_protege')
FAMILY = 'wfntm:ma_motions_revolver/revolver'
# model units (12.8 mm): cylinder axis, crane hinge (MA's `hinge` -0.29, -1.58 cylinder radii off it), one chamber
AXIS = [0.0, 1.75, 1.25]
HINGE = [-0.35, -0.13, 0.06]
SEAT = [0.0, 2.52, 1.25]
ROUND = 2.4     # a 33 mm cartridge


def model(path):
    doc, _ = glb_pivot.load(path)
    if any(n.get('name') == 'ma_chamber' for n in doc['nodes']):
        return
    for name in ('pivot', 'cylinder', 'casings', 'bullets'):
        glb_pivot.pivot(path, name, HINGE if name == 'pivot' else AXIS)
    doc, binary = glb_pivot.load(path)
    nodes = doc['nodes']
    slot = {n.get('name'): i for i, n in enumerate(nodes)}
    root = next(n for n in nodes if (n.get('extras') or {}).get('mineassaultRole') == 'root')

    def add(name, at, role=None, parent=None, **extras):
        node = {'name': name, 'translation': [round(v, 5) for v in at]}
        if role:
            node['extras'] = {'mineassaultRole': role, **extras}
        nodes.append(node)
        (parent or root).setdefault('children', []).append(len(nodes) - 1)
        return node

    def move(name, parent, parent_at):
        root['children'].remove(slot[name])
        parent.setdefault('children', []).append(slot[name])
        nodes[slot[name]]['translation'] = [a - b for a, b in zip(nodes[slot[name]]['translation'], parent_at)]

    def local(p, parent_at):
        return [a - b for a, b in zip(p, parent_at)]

    crane = add('ma_chamber', HINGE, 'chamber')
    cylinder = add('ma_cylinder', local(AXIS, HINGE), 'cylinder', crane)
    nodes[slot['cylinder']].pop('extras', None)
    move('pivot', crane, HINGE)
    for name in ('cylinder', 'casings', 'bullets'):
        move(name, cylinder, AXIS)
    add('ma_round', local(SEAT, AXIS), parent=cylinder)
    add('ma_load_socket', local(SEAT, HINGE), 'load_socket', crane)
    add('ma_held_round', local(SEAT, HINGE), 'held_round', crane,
        mineassaultRoundBase=[0.0, 0.0, ROUND / 2], mineassaultRoundNose=[0.0, 0.0, -ROUND / 2])
    glb_pivot.save(path, doc, binary)


def definition(path):
    d = json.loads(path.read_text())
    rhino = json.loads(RHINO.read_text().replace('@motion/ma_motions_revolver:revolver', f'@motion/{FAMILY}'))
    d['feed']['internal']['cylinder'] = True
    d.update(action='open', operations=['single_round_load', 'trigger'], animationFamily=FAMILY,
             roundNodes={'ma_round': 0}, ejectDelay=rhino['ejectDelay'],
             layers=rhino['layers'], animations=rhino['animations'])
    keep = {k: v for k, v in d['sounds'].items() if k.startswith(('fire', 'dryFire', 'casing', 'modeSwitch'))}
    handling = {k: {**v, 'event': v['event'].replace('ma_motions_revolver:', 'wfntm:ma_motions_revolver/')}
                for k, v in rhino['sounds'].items() if not k.startswith(('fire', 'dryFire'))}
    d['sounds'] = {**keep, **handling}
    path.write_text(json.dumps(d, indent=2) + '\n')


for gun in GUNS:
    model(str(PACK / f'assets/wfntm/models/gun_{gun}.glb'))
    definition(PACK / f'mineassault/wfntm/guns/gun_{gun}.json')
    print(gun, 'ok')
