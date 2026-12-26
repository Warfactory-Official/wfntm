#!/usr/bin/env python3
"""Seat NTM pistol handles in the first-person fist: move both grip anchors (mostly forward; too far up and the arm
hides the sights when aiming) and the third-person
translate with them. Values were chosen by eye per gun (docs/animation-findings.md). Edits the built pack: rerun after
ntm_gun_pack.py. Targets are absolute, so running twice changes nothing.

    python3 tools/grip_seat.py gun ...
"""
import json
import sys
from pathlib import Path

from apply_hold import read, write

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
HAND = (-0.0625, 0.625, 0.0)
# gun: right grip anchor, model units (y, z)
SEAT = {
    'heavy_revolver': (-0.763, 4.675),
    'heavy_revolver_lilmac': (-0.762, 4.675),
    'heavy_revolver_protege': (-0.762, 4.675),
    'light_revolver': (-2.5, 6.0),
    'light_revolver_atlas': (-2.5, 6.0),
    'flaregun': (-1.2, 6.3),
    'aberrator': (0.806, 2.263),
    'n_i_4_n_i': (-0.2, 2.6),
    'laser_pistol': (0.008, -0.606),
    'laser_pistol_morning_glory': (0.008, -0.606),
    'laser_pistol_pew_pew': (0.008, -0.606),
    'star_f': (-0.005, 3.476),
    'pepperbox': (-1.9, 4.2),
    'spas12': (0.05, -0.2),
    'stg77': (-1.8, 0.92),
    'amat': (-0.87, 6.92),
    'amat_penance': (-0.86, 6.92),
    'amat_subtlety': (-0.87, 6.92),
}
PUMPED = ('spas12', 'stg77', 'amat', 'amat_penance', 'amat_subtlety')  # left hand stays on its own handle
# third-person scale (also sizes first person) for guns too small to see past the arm
SCALE = {'pepperbox': 0.2844}

if len(sys.argv) < 2:
    sys.exit(__doc__)
for gun in sys.argv[1:]:
    y, z = SEAT[gun]
    model = PACK / f'assets/wfntm/models/gun_{gun}.glb'
    magic, ver, jtype, doc, rest = read(model)
    node = {(n.get('extras') or {}).get('mineassaultRole'): n for n in doc['nodes']}
    right, left = node['grip_right']['translation'], node['grip_left']['translation']
    dy, dz = y - right[1], z - right[2]
    node['grip_right']['translation'] = [right[0], y, z]
    if gun not in PUMPED:
        node['grip_left']['translation'] = [left[0], round(left[1] + dy, 5), round(left[2] + dz, 5)]
    write(model, magic, ver, jtype, doc, rest)
    path = PACK / f'mineassault/wfntm/guns/gun_{gun}.json'
    definition = json.loads(path.read_text())
    third = definition['display']['thirdPerson']
    if gun in SCALE:
        third['scale'] = [SCALE[gun]] * 3
    unit = third['scale'][0] * 0.1
    gx, gy, gz = node['grip_right']['translation']
    third['translate'] = [round(h - v * unit, 5) for h, v in zip(HAND, (-gx, -gz, -gy))]
    path.write_text(json.dumps(definition, indent=2) + '\n')
    print(gun, node['grip_right']['translation'])
