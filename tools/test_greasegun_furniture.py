#!/usr/bin/env python3
"""Check refurbished furniture generation and moving model parts."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from ntm_gun_pack import greasegun_furniture
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
resources = ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main'
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    for name in ('CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json',
                 *(str(p.relative_to(pack)) for p in pack.glob('assets/wfntm/textures/sketchfab/tier_*.png')),
                 'assets/wfntm/models/gun_greasegun.glb', 'assets/wfntm/textures/sketchfab/gun_greasegun_0.png',
                 'assets/wfntm/textures/sketchfab/greasegun_clean.png', 'mineassault/wfntm/guns/gun_greasegun.json'):
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    for i in range(2):
        greasegun_furniture(target, resources, Path(work) / f'build{i}')
    gun = json.loads((target / 'mineassault/wfntm/guns/gun_greasegun.json').read_text())
    placement = gun['slots']['skin']['placement']['wfntm:greasegun_furniture']
    assert all(name in gun['hide'] for name in placement['show'])
    scene = Scene(target / 'assets/wfntm/models/gun_greasegun.glb')
    for name in ('stock', 'charging handle'):
        node = next(n for n in scene.nodes if n.get('name') == name)
        assert {n for i in node['children'] if not (n := scene.nodes[i]['name']).startswith('tier_')} \
            == {name + '_base', name + '_clean'}
    item = json.loads((target / 'mineassault/wfntm/attachments/greasegun_furniture.json').read_text())
    assert {k: v['multiplier'] for k, v in item['modifiers'].items()} == {
        'damage': 5 / 3, 'durability': 3, 'rpm': 2, 'spread': 0.625}
print('Grease Gun furniture generation: OK')
