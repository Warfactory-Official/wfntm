#!/usr/bin/env python3
"""Gluon gun (hbm:gun_egon) -> MA gun `wfntm:gun_egon` in the wfntm_guns pack.

NTM draws the egon with a fixed ItemRenderGunEgon, not a WeaponRenderer, so `ntm_gun_pack.py` has no dump tree for it.
This assembles the same outputs by hand from `egon_hose.obj`: model in the pack frame (OBJ rotated 180 deg about Y:
muzzle -Z, OBJ units), the tau cannon's role layout, display scale from `LENGTH_M`, and a gun definition reusing the tau
family motions (draw / inspect / sprint; no reload: the inventory feed fires straight from carried tau uranium).

  ntm_egon_pack.py <Continuum>/versions/1.21.1-neoforge/build/resources/main <MineAssault>
"""
import json
import sys
import tempfile
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))
import ntm_gun_pack as ntm  # noqa: E402

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
GUN = 'gun_egon'
LENGTH_M = 0.9
UNIT = 0.09375  # MA THIRD_PERSON_UNIT: metres per model unit at display scale 1
# OBJ frame (+X gun left, +Y up, +Z muzzle); measured on egon_hose.obj
MUZZLE = (0, 0, 4.25)
BUTT = (0, 0, -4.3)            # shoulder point, a little behind the hose's end: puts the side handle in reach and in view
LENGTH = 8.0                   # muzzle to the hose's end
SIDE_GRIP = (2.88, 0, 2.0)   # Main, the thick outer half of the left arm: left hand
REAR_GRIP = (-0.8, 0.27, -2.1)  # right side of the hose, behind the view: right hand
SIGHT_Y = 1.6


def pack(v) -> list:
    """OBJ frame -> pack model frame (180 deg about Y)."""
    return [float(-v[0]), float(v[1]), float(-v[2])]


def role(name: str, at, rot=None, **extras) -> dict:
    n = {'name': name, 'translation': pack(at), 'extras': extras}
    if rot is not None:
        n['rotation'] = rot
    return n


def model(resources: Path) -> bytes:
    groups = ntm.obj_groups(resources / 'assets/hbm/models/weapons/egon_hose.obj')
    tex = resources / 'assets/hbm/textures/models/weapons'
    g = ntm.Glb([(tex / 'egon_hose.png').read_bytes(), (tex / 'egon_display.png').read_bytes()])
    flip = np.array([pack(axis) for axis in np.eye(3)])
    meshes = []
    for name, material in (('Main', 0), ('Lever', 0), ('Screen', 1)):
        p, uv, n = groups[name]
        meshes.append(g.mesh(name.lower(), p @ flip, uv, None if n is None else n @ flip, material))
    # grip frames: the tau's (MA family convention)
    right = [0.0, 0.9992, 0.0, -0.0406]
    left = [0.0, 0.9066, 0.0, 0.4221]
    roles = [
        role('ma_muzzle', MUZZLE, mineassaultRole='muzzle'),
        role('ma_breech', (0, 0, 2.0), mineassaultRole='breech'),
        role('ma_eject', (-0.6, 0.3, 2.0), mineassaultRole='eject'),
        role('ma_butt', BUTT, mineassaultRole='butt'),
        role('ma_grip_right', REAR_GRIP, right, mineassaultRole='grip_right'),
        role('ma_grip_left', SIDE_GRIP, left, mineassaultRole='grip_left'),
        role('trigger', REAR_GRIP, mineassaultRole='trigger'),
        role('ma_cheek', (0, SIGHT_Y, -3.0), mineassaultRole='cheek'),
        role('ma_sight_front', (0, SIGHT_Y, 3.5), mineassaultRole='sight_front'),
        role('ma_sight_rear', (0, SIGHT_Y, -1.5), mineassaultRole='sight_rear'),
        role('ma_mount_socket_barrel', MUZZLE, mineassaultRole='mount_socket', mineassaultInterface='barrel'),
        {'name': 'mineassault_hand_right_target', 'extras': {'mineassaultMotionTarget': 'hand_right'}},
        {'name': 'mineassault_hand_left_target', 'extras': {'mineassaultMotionTarget': 'hand_left'}},
    ]
    first = len(g.doc['nodes'])
    g.doc['nodes'].extend(roles)
    g.doc['nodes'].append({'name': 'ntm_gun_egon', 'children': meshes + list(range(first, first + len(roles))),
                           'extras': {'mineassaultRole': 'root', 'mineassaultMotionTarget': 'weapon',
                                      'credits': [{'title': 'Gluon Gun', 'credit': ntm.CREDIT}]}})
    g.doc['scenes'][0]['nodes'] = [len(g.doc['nodes']) - 1]
    from malib.sketchfab import flat_materials  # embedded images -> pack PNGs (GemRender loads by resource location)
    flat_materials(g.doc, g.bin, 'wfntm', GUN, PACK / 'assets/wfntm/textures/sketchfab')
    return g.encode()


def definition(ma: Path) -> dict:
    from grenades import third_person
    tau = json.loads((PACK / 'mineassault/wfntm/guns/gun_tau.json').read_text())
    scale = LENGTH_M / (LENGTH * UNIT)
    d = {k: v for k, v in tau.items() if k not in ('altFire', 'sounds', 'layers')}
    d['recoil'] = {k: v for k, v in d['recoil'].items() if k not in ('feel', 'visual')}  # a steady beam: no kick
    d['animationFamily'] = 'wfntm:egon'
    d.update({
        'feed': {'energy': {'accepts': ['hbm:ammo_standard_tau_uranium'], 'perSecond': 24, 'inventory': True}},
        'delivery': {'type': 'beam', 'dps': 40, 'range': 32, 'color': '#60a8ff'},
        'fireModes': ['auto'], 'rpm': 1200, 'massKg': 14.0,
        'model': f'wfntm:models/{GUN}.glb',
        'display': {'thirdPerson': third_person(pack(REAR_GRIP), scale), 'gui': {'rotate': [0, -90, 0]},
                    'ground': {'scale': [10 * scale * UNIT] * 3}, 'frame': {'scale': [20 * scale * UNIT] * 3}},
        'flash': 'none',
        'features': {'wfntm:gluon': {}},  # NTM's beam, burn, sounds and backpack (gun.NtmGluon)
        # Half-Life's: low in the middle, nozzle ahead, left hand on the side handle, the right one out of view
        'pose': {'hold': 'hip', 'hip': {'offset': [-0.04, -0.09, -0.04]}},
        'sounds': {'dryFire': tau['sounds']['dryFire']},  # beam start / loop / end: NTM's own (gun.NtmGluon)
    })
    return d


def main():
    resources, ma = Path(sys.argv[1]), Path(sys.argv[2])
    sys.path.insert(0, str(ma / 'tools'))  # glb_format, grenades
    (PACK / f'assets/wfntm/models/{GUN}.glb').write_bytes(model(resources))
    (PACK / f'mineassault/wfntm/guns/{GUN}.json').write_text(json.dumps(definition(ma), indent=2) + '\n')


if __name__ == '__main__':
    main()
