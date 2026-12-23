#!/usr/bin/env python3
"""Check source scopes, fitted mounts, and repeat generation."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from ntm_gun_pack import ntm_scope
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
resources = ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main'
guns = [('gun_mas36', 'mas36', 'mas36.png', 'MAS-36 scope'),
        ('gun_carbine', 'carbine', 'carbine_scope.png', 'Carbine scope'),
        ('gun_charge_thrower', 'charge_thrower', 'charge_thrower.png', 'Charge thrower scope')]
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    names = ['CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json']
    names += [f'{directory}/{gun}{suffix}' for gun, _, _, _ in guns for directory, suffix in
              [('assets/wfntm/models', '.glb'), ('mineassault/wfntm/guns', '.json')]]
    names += [f'assets/wfntm/textures/sketchfab/{gun}_0.png' for gun, _, _, _ in guns]
    for name in names:
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    for gun, obj, texture, title in guns:
        for i in range(2):
            ntm_scope(target, resources, Path(work) / f'{gun}_{i}', gun, obj, texture, title)
        key = gun.removeprefix('gun_') + '_scope'
        definition = json.loads((target / f'mineassault/wfntm/guns/{gun}.json').read_text())
        assert definition['slots']['sight']['accepts'].count('wfntm:' + key) == 1
        scene = Scene(target / f'assets/wfntm/models/{gun}.glb')
        assert sum(n.get('extras', {}).get('mineassaultInterface') == 'sight' for n in scene.nodes) == 1
        item = json.loads((target / f'mineassault/wfntm/attachments/{key}.json').read_text())
        assert item['sight']['pip'] and item['sight']['zoom'] == [3.0]
print('NTM scope generation: OK')
