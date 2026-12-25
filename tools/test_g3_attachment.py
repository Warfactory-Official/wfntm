#!/usr/bin/env python3
"""Check G3 attachments generated from the Zebra model."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault' / 'tools'))
from sketchfab_prepare import Scene
from malib.sketchfab_attachments import gather, points
from ntm_gun_pack import g3_furniture, g3_scope, g3_stock_removal, g3_suppressor

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    for name in ('CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json', 'assets/wfntm/models/gun_g3.glb',
                 *(str(p.relative_to(pack)) for p in pack.glob('assets/wfntm/textures/sketchfab/tier_*.png')),
                 'assets/wfntm/textures/sketchfab/gun_g3_0.png',
                 'assets/wfntm/textures/sketchfab/g3_polymer_green.png',
                 'assets/wfntm/textures/sketchfab/g3_polymer_black.png',
                 'assets/wfntm/textures/sketchfab/g3_zebra.png',
                 'mineassault/wfntm/guns/gun_g3.json'):
        path = target / name
        path.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, path)
    g3_suppressor(target, Path(work) / 'build')
    g3_scope(target, pack / 'assets/wfntm/models/gun_g3_zebra.glb', pack)
    g3_stock_removal(target, Path(work) / 'stock')
    g3_furniture(target, ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main')
    gun = json.loads((target / 'mineassault/wfntm/guns/gun_g3.json').read_text())
    slot = gun['slots']['barrel']
    assert slot['accepts'] == ['wfntm:g3_suppressor']
    assert slot['placement']['wfntm:g3_suppressor']['hide'] == ['flash_hider']
    assert gun['sounds']['fireSuppressed']['event'] == 'wfntm:ntm.weapon.fire.silenced'
    assert gun['slots']['sight']['accepts'] == ['wfntm:g3_zebra_scope']
    assert gun['slots']['stock']['placement']['wfntm:g3_stock_removal']['hide'] == ['stock_assembly']
    assert 'default' not in gun['slots']['stock']
    for color in ('green', 'black'):
        entry = gun['slots']['skin']['placement'][f'wfntm:g3_furniture_{color}']
        assert entry['hide'] == ['rifle', 'stock'] and entry['show'] == [f'rifle_{color}', f'stock_{color}']
        furniture = json.loads((target / f'mineassault/wfntm/attachments/g3_furniture_{color}.json').read_text())
        assert furniture['modifiers']['recoilPitch']['multiplier'] == 0.5
        assert furniture['modifiers']['recoilYaw']['multiplier'] == 0.5
        assert furniture['display']['gui']['scale'] == [0.75, 0.75, 0.75]
        assert (target / f'assets/wfntm/textures/sketchfab/g3_polymer_{color}.png').is_file()
        _, icon = gather(target / f'assets/wfntm/models/g3_furniture_{color}.glb')
        assert abs(points(icon)).max() < 0.02
    zebra_stock = gun['slots']['skin']['placement']['wfntm:g3_furniture_zebra']
    assert zebra_stock == {'hide': ['rifle', 'stock'], 'show': ['rifle_zebra', 'stock_zebra']}
    assert 'stock_zebra' in gun['hide'] and 'rifle_zebra' in gun['hide']
    zebra_item = json.loads((target / 'mineassault/wfntm/attachments/g3_furniture_zebra.json').read_text())
    assert not zebra_item.get('modifiers')
    assert zebra_item['display']['gui']['scale'] == [0.75, 0.75, 0.75]
    assert (target / 'assets/wfntm/textures/sketchfab/g3_zebra.png').is_file()
    assert (target / 'mineassault/wfntm/attachments/g3_stock_removal.json').is_file()
    _, cap = gather(target / 'assets/wfntm/models/g3_stock_removal.glb')
    z = points(cap)[:, 2]
    assert z.max() <= 0 and z.max() - z.min() < 0.001
    assert (target / 'mineassault/wfntm/attachments/g3_zebra_scope.json').is_file()
    gun_model = Scene(target / 'assets/wfntm/models/gun_g3.glb')
    assert any(n.get('name') == 'rifle_zebra' for n in gun_model.nodes)
    assembly = next(n for n in gun_model.nodes if n.get('name') == 'stock_assembly')
    assert {gun_model.nodes[i]['name'] for i in assembly['children']} == {'stock', 'stock_green', 'stock_black', 'stock_zebra'}
    socket = next(n for n in gun_model.nodes if n.get('extras', {}).get('mineassaultInterface') == 'sight'
                  and n.get('extras', {}).get('mineassaultRole') == 'mount_socket')
    zebra = Scene(pack / 'assets/wfntm/models/gun_g3_zebra.glb')
    original = next(n for n in zebra.nodes if n.get('extras', {}).get('mineassaultInterface') == 'sight'
                    and n.get('extras', {}).get('mineassaultRole') == 'mount_socket')
    assert all(abs(a - b) < 1e-6 for a, b in zip(socket['translation'], original['translation']))
    item = json.loads((target / 'mineassault/wfntm/attachments/g3_suppressor.json').read_text())
    assert item['suppressor'] and item['hideFlash'] and item['model'] == 'wfntm:models/g3_suppressor.glb'
    scene = Scene(target / 'assets/wfntm/models/g3_suppressor.glb')
    roles = {node.get('extras', {}).get('mineassaultRole'): node for node in scene.nodes}
    assert 'mount' in roles and 'muzzle' in roles and roles['muzzle']['translation'][2] < 0
    assert (target / 'assets/wfntm/textures/sketchfab/g3_suppressor_tex1.png').is_file()
print('G3 attachment generation: OK')
