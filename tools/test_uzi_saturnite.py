#!/usr/bin/env python3
"""Check Saturnite generation and the moving charging handle."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from ntm_gun_pack import uzi_saturnite
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
resources = ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main'
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    for name in ('CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json',
                 *(str(p.relative_to(pack)) for p in pack.glob('assets/wfntm/textures/sketchfab/tier_*.png')),
                 'assets/wfntm/models/gun_uzi.glb', 'assets/wfntm/textures/sketchfab/gun_uzi_0.png',
                 'mineassault/wfntm/guns/gun_uzi.json'):
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    saturnite = pack / 'assets/wfntm/textures/sketchfab/uzi_saturnite.png'
    if saturnite.exists():
        shutil.copy2(saturnite, target / 'assets/wfntm/textures/sketchfab/uzi_saturnite.png')
    for i in range(2):
        uzi_saturnite(target, resources, Path(work) / f'build{i}')
    gun = json.loads((target / 'mineassault/wfntm/guns/gun_uzi.json').read_text())
    place = gun['slots']['skin']['placement']['wfntm:uzi_saturnite']
    assert all(n in gun['hide'] for n in place['show'])
    scene = Scene(target / 'assets/wfntm/models/gun_uzi.glb')
    handle = next(n for n in scene.nodes if n.get('name') == 'charging handle')
    assert {scene.nodes[i]['name'] for i in handle['children']} - {'tier_durability_0'} \
        == {'charging_handle_base', 'charging handle_saturnite'}
    item = json.loads((target / 'mineassault/wfntm/attachments/uzi_saturnite.json').read_text())
    assert item['modifiers']['durability']['multiplier'] == 5
    assert item['modifiers']['damage']['multiplier'] == 2
print('Uzi Saturnite generation: OK')
