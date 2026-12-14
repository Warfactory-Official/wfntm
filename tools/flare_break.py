#!/usr/bin/env python3
"""Fit the flare gun to MineAssault's break-action family (ma_motions_gl:break): hinge on the barrel, a load socket at the breech and a held
round, so the reload shows the flare shell going into the open barrel (the generator cannot build this one: its reference model is missing).

    flare_break.py [hinge x,y,z] [socket x,y,z]      model units (1 unit = 12.8 mm)
Re-runnable on the pre-edit model (keeps /tmp/claude-1000/gun_flaregun.before.glb style backups to the caller).
"""
import json, struct, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MODEL = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models/gun_flaregun.glb'
sys.path.insert(0, str(Path(__file__).parent))
import glb_pivot

HINGE = [float(v) for v in (sys.argv[1] if len(sys.argv) > 1 else '0,1.84,-2.4').split(',')]
SOCKET = [float(v) for v in (sys.argv[2] if len(sys.argv) > 2 else '0,3.54,3.2').split(',')]
SHELL = 5.5     # model units: a 70 mm shell


def main():
    glb_pivot.pivot(str(MODEL), 'chamber', HINGE)
    doc, binary = glb_pivot.load(str(MODEL))
    nodes = doc['nodes']
    root = next(i for i, n in enumerate(nodes) if n.get('name') == 'ntm_gun_flaregun')
    names = {n.get('name') for n in nodes}
    add = []
    if 'ma_load_socket' not in names:
        add.append({'name': 'ma_load_socket', 'translation': SOCKET, 'extras': {'mineassaultRole': 'load_socket'}})
        add.append({'name': 'ma_round', 'translation': SOCKET})
        add.append({'name': 'ma_held_round', 'translation': SOCKET, 'extras': {
            'mineassaultRole': 'held_round', 'mineassaultRoundBase': [0.0, 0.0, SHELL / 2], 'mineassaultRoundNose': [0.0, 0.0, -SHELL / 2]}})
    for n in add:
        nodes.append(n)
        nodes[root].setdefault('children', []).append(len(nodes) - 1)
    glb_pivot.save(str(MODEL), doc, binary)
    print('chamber pivoted at', HINGE, '; added', [n['name'] for n in add])


main()
