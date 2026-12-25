#!/usr/bin/env python3
"""ZOMG cannon (NTM's old EMC101, remodelled in Blender) -> MA gun `wfntm:gun_zomg` in the wfntm_guns pack.

No NTM gun to take over: the model comes from the .blend, the roles are measured on it here, and the definition borrows the
tau cannon's until the gun has a shot of its own. The scope and the bipod come off the body as fitted attachments, so the one
is looked through and the other folds. The clips are hand_load.py's (`zomg`), run after this.

  ntm_zomg_pack.py <ZOMG2txt.blend> <texture.png> <MineAssault>
"""
import io
import json
import subprocess
import sys
import tempfile
from pathlib import Path
from types import SimpleNamespace

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).parent))
import ntm_gun_pack as ntm  # noqa: E402
from ntm_egon_pack import PACK, UNIT  # noqa: E402

GUN = 'gun_zomg'
LENGTH_M = 1.1  # its pistol grip comes to 12 cm
LENGTH = 8.9
CHARGE_S = 2.0  # both modes; imfe.charge (tools/imfe_sounds.py) is as long
PARTS = ('body', 'gas tank', 'muzzle brake', 'screen', 'screen hinge', 'trigger')  # `ref ammo` floats beside it: a reference
CREDIT = 'ZOMG cannon model and texture by Glowker, supplied for wfntm'
# pack frame: +X gun right, +Y up, -Z muzzle (Blender's x, z, -y)
BORE_Y, SIGHT_Y = 0.9, 1.62  # over the bare receiver: with the scope on, its own eyepiece is used
SCOPE_AT, HINGE = [0.0, 1.49, 2.87], [0.0, -0.25, 0.15]
GRIP = [0.0, -0.45, 3.15]
ROLES = {'muzzle': [0, BORE_Y, -2.6], 'breech': [0, BORE_Y, 1.0], 'eject': [0.6, BORE_Y, 1.0], 'butt': [0, 0.3, 6.3],
         'cheek': [0, SIGHT_Y, 4.6], 'sight_front': [0, SIGHT_Y, 2.1], 'sight_rear': [0, SIGHT_Y, 3.8]}
EXPORT = """
import bpy, sys
for o in bpy.data.objects:
    o.select_set(o.name in {parts!r})
bpy.context.view_layer.objects.active = bpy.data.objects['body']
bpy.ops.object.mode_set(mode='EDIT')  # every loose piece an object of its own
bpy.ops.mesh.separate(type='LOOSE')
bpy.ops.object.mode_set(mode='OBJECT')
bpy.ops.wm.obj_export(filepath={out!r}, export_selected_objects=True, forward_axis='NEGATIVE_Z', up_axis='Y', export_materials=False, export_triangulated_mesh=True)
"""


def piece(p):
    """What a loose piece of the body, by where it is, goes with."""
    lo, hi = p.min(0), p.max(0)
    x, y, z = (lo + hi) / 2
    if lo[1] > 1.48:
        return 'scope'
    if hi[1] < 0 and -0.2 < z < 0.5:
        return 'bipod_left' if x < 0 else 'bipod_right'
    if x < -0.3 and abs(hi[1] - 1.75) < 0.02 and z < 2:
        return 'canister_front' if z < 1.1 else 'canister_rear'
    return 'body'


def bled(texture):
    """The texture with its blank ground filled from the nearest colour: a corner on a patch's edge samples no white."""
    from scipy.ndimage import distance_transform_edt
    image = np.array(Image.open(texture).convert('RGBA'))
    blank = (image[..., :3] == 255).all(-1) | (image[..., 3] < 128)
    out = io.BytesIO()
    Image.fromarray(image[tuple(distance_transform_edt(blank, return_distances=False, return_indices=True))]).save(out, 'PNG')
    return out.getvalue()


def painted(geometry, image):
    """Faces left on the texture's blank ground take the colour of the nearest painted one."""
    p, uv, n = geometry
    h, w = image.shape[:2]
    at = uv.reshape(-1, 3, 2).mean(1)
    blank = np.zeros(len(at), bool)
    for off in ((0, 0), (0.1, 0.1), (-0.1, 0.1), (0.1, -0.1), (-0.1, -0.1)):  # texels: a face on a colour's very edge counts too
        x, y = (at * [w, h] + off).T
        seen = image[np.clip((h - y).astype(int), 0, h - 1), np.clip(x.astype(int), 0, w - 1)]
        blank |= (seen[:, :3] == 255).all(1) | (seen[:, 3] < 128)
    centre, uv = p.reshape(-1, 3, 3).mean(1), uv.copy()
    for i in np.flatnonzero(blank):
        nearest = np.argmin(np.linalg.norm(centre - centre[i], axis=1) + blank * 1e9)
        uv[3 * i:3 * i + 3] = at[nearest]
    return p, uv, n


def model(blend, texture):
    with tempfile.TemporaryDirectory() as tmp:
        out = str(Path(tmp) / 'zomg.obj')
        subprocess.run(['blender', '-b', '--factory-startup', '--disable-autoexec', blend, '--python-exit-code', '1',
                        '--python-expr', EXPORT.format(parts=PARTS, out=out)], check=True, stdout=subprocess.DEVNULL)
        groups = {}
        for name, g in ntm.obj_groups(Path(out)).items():
            name = piece(g[0]) if name.startswith('body') else name.split('.')[0].replace(' ', '_')
            groups.setdefault(name, []).append(g)
    image = np.asarray(Image.open(texture).convert('RGBA'))
    groups = {name: painted(ntm.merged(gs), image) for name, gs in groups.items()}
    icon(groups['canister_rear'], image)
    scope = groups.pop('scope')
    trigger_mesh = groups.pop('trigger')
    assert sorted(groups) == ['bipod_left', 'bipod_right', 'body', 'canister_front', 'canister_rear', 'gas_tank', 'muzzle_brake',
                              'screen', 'screen_hinge'], sorted(groups)
    g = ntm.Glb([bled(texture)])
    meshes = [g.mesh(name, *geometry) for name, geometry in groups.items()] + [g.mesh('trigger mesh', *trigger_mesh)]
    tau = {n['name']: n for n in ntm_nodes('gun_tau')}  # how a hand sits on a grip (MA family convention)
    roles = [{'name': f'ma_{name}', 'translation': at, 'extras': {'mineassaultRole': name}} for name, at in ROLES.items()]
    roles += [{'name': f'ma_grip_{side}', 'translation': at, 'rotation': tau[f'ma_grip_{side}']['rotation'],
               'extras': {'mineassaultRole': f'grip_{side}'}} for side, at in (('right', GRIP), ('left', [-0.2, -0.1, 0.9]))]
    roles += [{'name': 'trigger', 'extras': {'mineassaultRole': 'trigger'}},
              {'name': 'ma_mount_socket_sight', 'translation': SCOPE_AT,
               'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'sight'}},
              {'name': 'ma_mount_socket_barrel', 'translation': ROLES['muzzle'],
               'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'barrel'}},
              *({'name': f'mineassault_hand_{s}_target', 'extras': {'mineassaultMotionTarget': f'hand_{s}'}} for s in ('right', 'left'))]
    first = len(g.doc['nodes'])
    g.doc['nodes'] += roles
    trigger = first + [r['name'] for r in roles].index('trigger')
    g.doc['nodes'][trigger]['children'] = [blade := meshes.pop()]
    g.doc['nodes'][trigger]['translation'] = at = [0.0, -0.1, 2.81]
    g.doc['nodes'][blade]['translation'] = [-v for v in at]
    g.doc['nodes'].append({'name': 'ntm_gun_zomg', 'children': meshes + list(range(first, first + len(roles))),
                           'extras': {'mineassaultRole': 'root', 'mineassaultMotionTarget': 'weapon',
                                      'credits': [{'title': 'ZOMG Cannon', 'credit': CREDIT}]}})
    g.doc['scenes'][0]['nodes'] = [len(g.doc['nodes']) - 1]
    from malib.sketchfab import flat_materials
    flat_materials(g.doc, g.bin, 'wfntm', GUN, PACK / 'assets/wfntm/textures/sketchfab')
    return g.encode(), scope


def canister():
    """The gun's own rear canister as the loose round (WFLib's frame: metres, base at the origin, nose +Z = its cap)."""
    import glb_pivot
    doc, binary = glb_pivot.load(PACK / f'assets/wfntm/models/{GUN}.glb')
    mesh = next(m for m in doc['meshes'] if m['name'] == 'canister_rear')
    part = mesh['primitives'][0]

    def read(i):
        a = doc['accessors'][i]
        v = doc['bufferViews'][a['bufferView']]
        kind, n = {5126: '<f4', 5125: '<u4', 5123: '<u2'}[a['componentType']], {'VEC3': 3, 'VEC2': 2, 'SCALAR': 1}[a['type']]
        assert 'byteStride' not in v
        return np.frombuffer(binary, kind, a['count'] * n, v.get('byteOffset', 0) + a.get('byteOffset', 0)).reshape(-1, n)

    r = 0.5 ** 0.5
    turn = np.array([[r, r, 0], [0, 0, 1], [-r, r, 0]])  # rows: its new x, y and z
    turn[1] = np.cross(turn[2], turn[0])
    p, normal = read(part['attributes']['POSITION']) @ turn.T * LENGTH_M / LENGTH, read(part['attributes']['NORMAL']) @ turn.T
    lo, hi = p.min(0), p.max(0)
    p = p - [(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, lo[2]]
    out, views, accessors = b'', [], []
    for data, kind, shape in ((p.astype('<f4'), 5126, 'VEC3'), (normal.astype('<f4'), 5126, 'VEC3'),
                              (read(part['attributes']['TEXCOORD_0']), 5126, 'VEC2'), (read(part['indices']).astype('<u4'), 5125, 'SCALAR')):
        views.append({'buffer': 0, 'byteOffset': len(out), 'byteLength': data.nbytes})
        accessors.append({'bufferView': len(views) - 1, 'componentType': kind, 'count': len(data), 'type': shape})
        out += data.tobytes()
    accessors[0] |= {'min': p.min(0).tolist(), 'max': p.max(0).tolist()}
    image = 'textures/sketchfab/gun_zomg_0.png'
    glb_pivot.save(PACK / 'assets/wfntm/models/ammo/imfe_canister.glb', {
        'asset': {'version': '2.0', 'copyright': CREDIT}, 'scene': 0, 'scenes': [{'nodes': [0]}], 'nodes': [{'name': 'imfe_canister', 'mesh': 0}],
        'meshes': [{'primitives': [{'attributes': {'POSITION': 0, 'NORMAL': 1, 'TEXCOORD_0': 2}, 'indices': 3, 'material': 0}]}],
        'accessors': accessors, 'bufferViews': views, 'buffers': [{'byteLength': len(out)}], 'textures': [{'source': 0, 'sampler': 0}],
        'images': [{'mimeType': 'image/png', 'uri': f'../../{image}', 'extras': {'resourceLocation': f'wfntm:{image}'}}],
        'samplers': [{'magFilter': 9728, 'minFilter': 9728}], 'materials': doc['materials'][:1]}, out)
    size = np.ptp(p, 0) * 1000
    print(f'canister: length {size[2]:.0f} mm, diameter {max(size[:2]):.0f} mm (NtmGunAmmo)')


def icon(geometry, image, width=216):
    """The canister seen from the side, cap to the left, in greys: NtmGunScreens shows what is left on it."""
    p, uv, _ = geometry
    axis, out = np.array([-1, 1, 0]) / 2 ** 0.5, np.array([-1, -1, 0]) / 2 ** 0.5  # its length; towards the eye
    seen = np.stack([-(p @ axis), p[:, 2], p @ out], 1).reshape(-1, 3, 3)
    lo, hi = seen.min((0, 1)), seen.max((0, 1))
    size, big = np.array([width, width * 7 // 27]), 4
    scale = (size * big / (hi - lo)[:2]).min()
    seen[..., :2] = (seen[..., :2] - (lo + hi)[:2] / 2) * scale + size * big / 2
    h, w = image.shape[:2]
    shade, near = np.zeros((size[1] * big, size[0] * big, 2)), np.full((size[1] * big, size[0] * big), -np.inf)
    for t, at in zip(seen, uv.reshape(-1, 3, 2).mean(1)):
        n = np.cross((t[1] - t[0]) / [scale, scale, 1], (t[2] - t[0]) / [scale, scale, 1])
        area = np.linalg.det(t[1:, :2] - t[0, :2])
        if abs(area) < 1e-9:
            continue
        n *= np.sign(n[2]) / np.linalg.norm(n)
        x0, y0 = np.maximum(np.floor(t[:, :2].min(0)).astype(int), 0)
        x1, y1 = np.minimum(np.ceil(t[:, :2].max(0)).astype(int) + 1, size * big)
        x, y = np.meshgrid(np.arange(x0, x1) + 0.5, np.arange(y0, y1) + 0.5)
        b = ((x - t[0, 0]) * (t[2, 1] - t[0, 1]) - (y - t[0, 1]) * (t[2, 0] - t[0, 0])) / area
        c = ((t[1, 0] - t[0, 0]) * (y - t[0, 1]) - (t[1, 1] - t[0, 1]) * (x - t[0, 0])) / area
        z = t[0, 2] + b * (t[1, 2] - t[0, 2]) + c * (t[2, 2] - t[0, 2])
        on = (b >= -1e-6) & (c >= -1e-6) & (b + c <= 1 + 1e-6) & (z > near[y0:y1, x0:x1])
        paint = image[min(int((1 - at[1]) * h), h - 1), min(int(at[0] * w), w - 1), :3].max() / 255
        near[y0:y1, x0:x1][on] = z[on]
        shade[y0:y1, x0:x1][on] = (0.35 + 0.65 * paint) * (0.45 + 0.55 * max(0, n @ [0, -0.6, 0.8])), 1
    small = shade.reshape(size[1], big, size[0], big, 2).mean((1, 3))
    grey = np.where(small[..., 1] > 0, small[..., 0] / np.maximum(small[..., 1], 1e-6), 0)
    to = PACK.parents[1] / 'assets/wfntm/textures/gui/imfe_canister.png'
    to.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray((np.dstack([grey / grey.max()] * 3 + [small[..., 1]]) * 255).astype(np.uint8), 'RGBA').save(to)
    to.with_name(to.name + '.mcmeta').write_text('{"texture": {"blur": true}}\n')


def bezel(file, size=512):
    """What frames the scope's picture: the housing's eight sides carried on inwards, each in its own shade, to a sharp lip."""
    big = size * 4
    y, x = (np.mgrid[:big, :big] + 0.5) / big * 2 - 1
    side = np.floor(np.arctan2(y, x) / (np.pi / 4)) * np.pi / 4 + np.pi / 8  # corners on the axes, as the housing's
    out = (x * np.cos(side) + y * np.sin(side)) / np.cos(np.pi / 8)  # 1 at the lens's edge
    grey = 34 + 14 * np.sin(side)  # lit from above: the lower ones face up
    grey = np.where(out < 0.915, 62 + 18 * np.sin(side), grey)  # the lip catches the light
    alpha = out > 0.90
    image = np.dstack([grey] * 3 + [alpha * 255.0]).reshape(size, 4, size, 4, 4)
    cover = image[..., 3].mean((1, 3))
    rgb = (image[..., :3] * image[..., 3:]).sum((1, 3)) / np.maximum(image[..., 3:].sum((1, 3)), 1)
    file.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(np.dstack([rgb, cover]).astype(np.uint8), 'RGBA').save(file)


def ntm_nodes(gun):
    from malib.gltf import Gltf
    return Gltf(str(PACK / f'assets/wfntm/models/{gun}.glb')).doc['nodes']


def definition():
    from grenades import third_person
    tau = json.loads((PACK / 'mineassault/wfntm/guns/gun_tau.json').read_text())
    # two canisters (NtmCells, 100 units each) swapped by hand: 10 shots or 10 s of beam
    tau['feed'] = {'energy': {'accepts': ['wfntm:cartridge_imfe'], 'perShot': 20, 'perSecond': 20, 'round': 'wfntm:ntm_energy/tau', 'count': 2}}
    tau['recoil']['bipod'] = 0.25  # the beam throws a standing man about; NtmImfeClient's recoil reads it
    tau['sounds'] |= {'fire': {'event': 'wfntm:imfe.blast', 'volume': 1.0, 'range': 160},
                      'modeSwitch': {'event': 'wfntm:imfe.mode', 'range': 16, 'delay': 0.13},
                      'heldLoop': {'event': 'wfntm:imfe.carrier', 'volume': 0.1, 'range': 96}}  # tells other clients the beam is on
    scale = LENGTH_M / (LENGTH * UNIT)
    return {**{k: v for k, v in tau.items() if k not in ('altFire', 'layers', 'pose')},
            'features': {'wfntm:imfe': {}},  # NtmImfe: what both modes hit with; its client half draws and sounds them
            'fireModes': [{'mode': 'semi', 'trigger': {'type': 'charge', 'time': CHARGE_S, 'min': 0.25}},
                          {'mode': 'auto', 'trigger': {'type': 'windup', 'spinUp': CHARGE_S, 'spinDown': 0.4},
                           'delivery': {'type': 'beam', 'dps': 200, 'range': 250, 'color': '#ff366a'}}],
            'rpm': 60, 'massKg': 16.0, 'model': f'wfntm:models/{GUN}.glb', 'animationFamily': 'wfntm:zomg',
            'display': {'thirdPerson': third_person(GRIP, scale), 'gui': {'rotate': [0, -90, 0]},
                        'ground': {'scale': [10 * scale * UNIT] * 3}, 'frame': {'scale': [20 * scale * UNIT] * 3}}}


def scope(geometry, texture):
    """The model's own scope as MineAssault's magnifying sight, where it was."""
    from malib import sketchfab_attachments
    metres = LENGTH_M / LENGTH
    sketchfab_attachments.EYEPIECE_SIDES, sketchfab_attachments.EYEPIECE_FILL = 8, 0.925  # fills its eight-sided housing
    bezel(PACK / 'assets/wfntm/textures/reticle/zomg_bezel.png')
    sight = {'zoom': [4.0], 'pip': True, 'mask': 'wfntm:textures/reticle/zomg_bezel.png', 'reticle': 'mineassault:textures/reticle/fine_cross.png', 'reticleSize': ntm.RETICLE_MOA,
             'channels': [{'id': 'main', 'zoom': [4.0]}]}
    with tempfile.TemporaryDirectory() as tmp:
        source = ntm.Glb([bled(texture)])
        source.doc['asset']['copyright'] = CREDIT
        source.doc['scenes'][0]['nodes'] = [source.mesh('scope', *geometry)]
        local = Path(tmp) / 'scope'
        local.mkdir()
        (local / 'scope.glb').write_bytes(source.encode())
        entry = {'local': str(local), 'keep': 'scope', 'kind': 'sight', 'slot': 'sight', 'name': 'IMFE-15 scope', 'scale': metres,
                 'lens': {'disc': True}, 'eyeMm': ntm.EYE_RELIEF_MM, 'frames': {'mount': [v * metres * 1000 for v in SCOPE_AT]},
                 'def': {'massKg': 0.5, 'sight': sight}}
        built, _ = sketchfab_attachments.build({'pack': PACK.name, 'namespace': 'wfntm', 'description': '',
                                                'attachments': {'zomg_scope': entry}}, Path(tmp) / 'built')
        ntm.merge_optics(built, PACK)


def main():
    blend, texture, ma = sys.argv[1:]
    sys.path.insert(0, str(Path(ma) / 'tools'))
    glb, scope_mesh = model(blend, texture)
    (PACK / f'assets/wfntm/models/{GUN}.glb').write_bytes(glb)
    canister()
    gun = definition()
    gun['slots'] = {'sight': {'accepts': ['wfntm:zomg_scope'], 'default': 'wfntm:zomg_scope'}}
    (PACK / f'mineassault/wfntm/guns/{GUN}.json').write_text(json.dumps(gun, indent=2) + '\n')
    credits = (PACK / 'CREDITS.md').read_text()
    scope(scope_mesh, texture)
    legs = {'legs': '^bipod.(left|right)$', 'hinge': HINGE, 'fold': 'forward'}
    ntm.bipods(PACK, {GUN: SimpleNamespace(g={'bipod': legs}, metres=LENGTH_M / LENGTH)})
    line = f'- `models/{{}}.glb`: {CREDIT}\n'
    (PACK / 'CREDITS.md').write_text(credits + ''.join(line.format(name) for name in ('ammo/imfe_canister', 'zomg_scope', f'bipod_{GUN}')
                                                       if f'`models/{name}.glb`' not in credits))
    takedown = PACK / 'mineassault/wfntm/motions/zomg/takedown.json'  # hand_load.py fills it: the draw run backwards
    takedown.parent.mkdir(parents=True, exist_ok=True)
    takedown.write_text('{}\n')


if __name__ == '__main__':
    main()
