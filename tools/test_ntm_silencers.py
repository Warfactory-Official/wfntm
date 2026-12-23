#!/usr/bin/env python3
"""Check source silencers, fitted muzzle positions and regeneration."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from ntm_gun_pack import ntm_silencer
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
resources = ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main'
guns = [('gun_uzi', 'uzi', 'Uzi suppressor'), ('gun_star_f', 'uzi', 'Star F suppressor'),
        ('gun_am180', 'am180', 'AM-180 suppressor')]
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    for name in ('CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json',
                 *(f'mineassault/wfntm/guns/{gun}.json' for gun, _, _ in guns),
                 *(f'assets/wfntm/models/{gun}.glb' for gun, _, _ in guns)):
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    textures = target / 'assets/wfntm/textures/sketchfab'
    textures.mkdir(parents=True, exist_ok=True)
    for texture in (pack / 'assets/wfntm/textures/sketchfab').glob('*.png'):
        shutil.copy2(texture, textures / texture.name)
    sounds_path = target / 'assets/wfntm/sounds.json'
    sounds = json.loads(sounds_path.read_text())
    sounds.pop('ntm.weapon.fire.silenced', None)
    sounds_path.write_text(json.dumps(sounds))
    for gun, obj, title in guns:
        for i in range(2):
            ntm_silencer(target, resources, Path(work) / f'{gun}{i}', gun, obj, title)
        key = gun.removeprefix('gun_') + '_suppressor'
        gun_def = json.loads((target / f'mineassault/wfntm/guns/{gun}.json').read_text())
        assert gun_def['slots']['barrel']['accepts'].count('wfntm:' + key) == 1
        assert gun_def['sounds']['fireSuppressed']['event'] == 'wfntm:ntm.weapon.fire.silenced'
        item = json.loads((target / f'mineassault/wfntm/attachments/{key}.json').read_text())
        assert item['suppressor'] and item['hideFlash']
        scene = Scene(target / f'assets/wfntm/models/{key}.glb')
        frames = {n['extras']['mineassaultRole']: scene.world[i][:3, 3]
                  for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultRole')}
        assert frames['muzzle'][2] < frames['mount'][2]
    assert json.loads(sounds_path.read_text())['ntm.weapon.fire.silenced']['sounds'][0]['name'] == 'hbm:weapon.fire.silenced'
print('NTM silencer generation: OK')
