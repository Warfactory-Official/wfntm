#!/usr/bin/env python3
"""Check that the SPAS-12 choke is generated with a muzzle and pellet modifier."""
import json
import shutil
import tempfile
from pathlib import Path

from ntm_gun_pack import shotgun_choke
from sketchfab_prepare import Scene

pack = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    for name in ('CREDITS.md', 'assets/wfntm/lang/en_us.json', 'mineassault/wfntm/guns/gun_spas12.json',
                 'assets/wfntm/models/gun_spas12.glb'):
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    shotgun_choke(target, Path(work) / 'build', ['gun_spas12'], 'spas_choke', 'SPAS-12 choke', 0.022)
    gun = json.loads((target / 'mineassault/wfntm/guns/gun_spas12.json').read_text())
    choke = json.loads((target / 'mineassault/wfntm/attachments/spas_choke.json').read_text())
    assert 'wfntm:spas_choke' in gun['slots']['barrel']['accepts']
    assert choke['modifiers']['pattern']['multiplier'] == 0.5
    scene = Scene(target / 'assets/wfntm/models/spas_choke.glb')
    muzzle = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultRole') == 'muzzle')
    assert abs(scene.world[muzzle][2, 3] + 0.034) < 1e-6
print('SPAS-12 choke checks passed')
