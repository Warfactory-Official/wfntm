#!/usr/bin/env python3
"""Check finish regeneration and that animated mesh nodes remain parents."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from ntm_gun_pack import heavy_revolver_scope, same_model_skins
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
resources = ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main'
specs = [('gun_heavy_revolver', [('lilmac', 'lilmac.png', 'Lil Mac'), ('protege', 'protege.png', 'Protege')]),
         ('gun_light_revolver', [('atlas', 'bio_revolver_atlas.png', 'Atlas')]),
         ('gun_laser_pistol', [('morning_glory', 'laser_pistol_morning_glory.png', 'Morning Glory')]),
         ('gun_flamer', [('topaz', 'flamethrower_topaz.png', 'Topaz')]),
         ('gun_minigun', [('lacunae', 'minigun_lacunae.png', 'Lacunae')]),
         ('gun_missile_launcher', [('laser', 'missile_launcher_laser.png', 'Laser')])]
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    names = ['CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json']
    names += [f'{directory}/{gun}{suffix}' for gun, _ in specs for directory, suffix in
              [('assets/wfntm/models', '.glb'), ('mineassault/wfntm/guns', '.json')]]
    names += [f'assets/wfntm/textures/sketchfab/{gun}_0.png' for gun, _ in specs]
    names += (str(p.relative_to(pack)) for p in pack.glob('assets/wfntm/textures/sketchfab/tier_*.png'))
    names += [f'assets/wfntm/textures/sketchfab/{texture}' for _, vs in specs for _, texture, _ in vs]
    for name in names:
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    for gun, variants in specs:
        for i in range(2):
            same_model_skins(target, resources, Path(work) / f'{gun}_{i}', gun, variants)
        if gun == 'gun_heavy_revolver':
            heavy_revolver_scope(target)
            heavy_revolver_scope(target)
        definition = json.loads((target / f'mineassault/wfntm/guns/{gun}.json').read_text())
        scene = Scene(target / f'assets/wfntm/models/{gun}.glb')
        if gun == 'gun_heavy_revolver':
            assert definition['slots']['sight']['accepts'].count('wfntm:heavy_revolver_lilmac_scope') == 1
            assert sum(n.get('extras', {}).get('mineassaultInterface') == 'sight' for n in scene.nodes) == 1
        for variant, _, _ in variants:
            key = f'wfntm:{gun.removeprefix("gun_")}_finish_{variant}'
            assert definition['slots']['skin']['accepts'].count(key) == 1
            placement = definition['slots']['skin']['placement'][key]
            assert len(placement['hide']) == len(placement['show']) > 0
            assert all(name in definition['hide'] for name in placement['show'])
            for name in placement['hide']:
                parent = next(n for n in scene.nodes if any(scene.nodes[i].get('name') == name
                              for i in n.get('children', [])))
                assert any(scene.nodes[i].get('name') == f'{name}_{variant}' for i in parent['children'])
print('Same-model finish generation: OK')
