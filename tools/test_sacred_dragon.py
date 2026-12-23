#!/usr/bin/env python3
"""Check the Sacred Dragon conversion, short muzzle, and moving barrel."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from ntm_gun_pack import sacred_dragon
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
resources = ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main'
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    for name in ('CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json',
                 'assets/wfntm/models/gun_double_barrel.glb', 'assets/wfntm/textures/sketchfab/gun_double_barrel_0.png',
                 'assets/wfntm/textures/sketchfab/double_barrel_sacred_dragon.png',
                 'mineassault/wfntm/guns/gun_double_barrel.json'):
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    for i in range(2):
        sacred_dragon(target, resources, Path(work) / f'build{i}')
    gun = json.loads((target / 'mineassault/wfntm/guns/gun_double_barrel.json').read_text())
    key = 'wfntm:double_barrel_sacred_dragon_conversion'
    slot = gun['slots']['barrel']
    assert slot['accepts'].count(key) == 1
    assert {'barrelshort', 'chamber_sacred_base'} <= set(slot['placement'][key]['hide'])
    assert all(n in gun['hide'] for n in slot['placement'][key]['show'])
    scene = Scene(target / 'assets/wfntm/models/gun_double_barrel.glb')
    chamber = next(n for n in scene.nodes if n.get('name') == 'chamber')
    assert any(scene.nodes[i].get('extras', {}).get('mineassaultInterface') == 'barrel' for i in chamber['children'])
    item = json.loads((target / 'mineassault/wfntm/attachments/double_barrel_sacred_dragon_conversion.json').read_text())
    assert {k: v['multiplier'] for k, v in item['modifiers'].items()} == {
        'damage': 1.5, 'durability': 6, 'pattern': 1.35}
    model = Scene(target / 'assets/wfntm/models/double_barrel_sacred_dragon_conversion.glb')
    frames = {n['extras']['mineassaultRole']: model.world[i][:3, 3] for i, n in enumerate(model.nodes)
              if n.get('extras', {}).get('mineassaultRole')}
    assert frames['muzzle'][2] < frames['mount'][2]
print('Sacred Dragon generation: OK')
