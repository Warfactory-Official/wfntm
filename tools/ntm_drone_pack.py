#!/usr/bin/env python3
"""NTM delivery drones -> CombinedAssault multirotor pack `wfntm_drones` (models, textures, script, vehicle defs).

  ntm_drone_pack.py <NTM-Continuum>/src/main/resources

One model per NTM texture. The four jet pods are the four rotor units; the crate / barrel hang in the frame, shown by
the synced `cargo` lever. Main collider = NTM's own 0.75 box (delivery routes are laid out for it), up at the feet:
NTM's origin is the underside of the slung crate.
"""
import json
import shutil
import sys
from pathlib import Path

import numpy as np

import ntm_turret_pack as base

PACK = base.WFNTM / 'src/main/resources/combinedassault_packs/wfntm_drones'
SIGHT = 'sighting_system'
FEET = 0.375
# id: (NTM texture, name, NTM speed blocks/tick, max tilt, quadratic drag, tab index)
KINDS = {'drone_patrol': ('drone', 'Transport Drone', 0.375, 45, 0.0145, 910),
         'drone_express': ('drone_express', 'Express Transport Drone', 1.125, 60, 0.006, 911),
         'drone_request': ('drone_request', 'Logistics Drone', 0.625, 55, 0.0145, 912)}


def box(r, y0, y1):
    ring = [(r, r), (-r, r), (-r, -r), (r, -r)]
    faces = [[(x, y1, z) for x, z in reversed(ring)], [(x, y0, z) for x, z in ring]]
    for k in range(4):
        (x0, z0), (x1, z1) = ring[k], ring[(k + 1) % 4]
        faces.append([(x0, y0, z0), (x0, y1, z0), (x1, y1, z1), (x1, y0, z1)])
    return faces


def build(kid, obj):
    g, eye, tex = base.Gltf(), np.eye(3), '../drones/' + kid
    root = g.node(kid, extras={'asset': 'NTM drone', 'combinedassaultRole': 'body',
                               'source': 'HBM NTM (Continuum) drone.obj'})
    frame = []
    for tris in obj.components('Drone'):
        at = obj.mesh('Drone', eye, (0, 0, 0), tris)[0]
        mid = (at.min(axis=0) + at.max(axis=0)) / 2
        if len(tris) != 92:
            frame += tris
            continue
        unit = {(0, 1): 'F', (0, -1): 'B', (1, 0): 'L', (-1, 0): 'R'}[tuple(int(np.sign(round(c, 2))) for c in mid[[0, 2]])]
        # not `swept`: a jet pod is no disc for walls to break
        g.mesh_node('jet_' + unit, root, obj, 'Drone', tex, eye, mid, mid, {'combinedassault': {
            'system': 'rotor', 'unit': unit, 'spin': 'cw' if unit in 'FB' else 'ccw', 'swept': False}}, tris)
    g.mesh_node('frame', root, obj, 'Drone', tex, eye, (0, 0, 0), tris=sorted(frame))
    for cargo in ('Crate', 'Barrel'):
        g.mesh_node(cargo.lower(), root, obj, cargo, tex, eye, (0, 0, 0), extras={'combinedassault': {'skip': True}})
    g.collider('collider_body', root, box(0.375, FEET, FEET + 0.75), {'main': True, 'name': 'body'})
    # reach of the drawn hull for shots and the probe, never collided
    g.collider('collider_reach', root, box(1.375, FEET, 1.875), {'solid': False, 'name': 'hull'})
    seat = {'combinedassaultInterface': SIGHT}
    eye_at = g.node(SIGHT, root, (0, 0.9, 1.4), {'combinedassaultRole': 'part', **seat, 'combinedassault': {
        'x_rot_min': -35, 'x_rot_max': 90, 'y_rot_min': -45, 'y_rot_max': 45}})
    base.socket(g, 'sight_' + SIGHT, eye_at, (0, 0, 0.1), 'sight', seat)
    base.socket(g, 'socket_seat_' + SIGHT, root, None, 'seat', seat)
    base.socket(g, 'socket_camera', root, (0, 1.0, 0), 'camera')
    base.socket(g, 'socket_center_of_mass', root, (0, 0.8, 0), 'center_of_mass')
    return g


def vehicle(kid):
    _, _, speed, tilt, drag, tab = KINDS[kid]
    return {
        'type': 'combinedassault:rotary_wing_vehicle',
        'towing': {'towable': {'cable': False}},
        'attributes': {'main_rotor_force': 216, 'multirotor': {
            'thrust': 470, 'max_tilt': tilt, 'tilt_rate': 10, 'linear_drag': 0.006, 'quadratic_drag': drag,
            'max_climb': 1.2, 'max_descent': 1.2, 'max_speed': speed, 'climb_speed': 0.3, 'mode': 'stabilized',
            'acro': {'pitch_rate': 6, 'roll_rate': 7, 'yaw_rate': 4, 'camera_tilt': 10}}},
        'physics_info': {'mass': 12, 'friction': 16},
        # m/s: above the express drone's top speed, so a wall on a route is climbed, not a crash
        'defense_stats': {'damage_threshold': 1, 'impact_speed_threshold': 26, 'impact_multiplier': 50},
        'max_health': 40,
        # NTM's hold weighs nothing: 18 stacks have to fly
        'storage': {'slots': 0 if kid == 'drone_request' else 18, 'cargo_mass_per_kg': 0},
        'view_info': {'third_person_distance': 8},
        # NTM's drones need no charging, and nothing in its network could charge them
        'energy_info': {'energy_type': 'electric', 'energy_capacity': 1, 'energy_consumption_per_tick': 0},
        'pickup': True,
        'remote': {'autonomy': {'tasks': ['moveto', 'loiter', 'exfil'], 'cruise_speed': speed,
                                'release_speed': speed, 'cruise_altitude': 20}},
        'parts': [{'id': SIGHT, 'name': SIGHT, 'type': 'combinedassault:weapon', 'operator_on_weapon_unit': False,
                   'rot_info': {'x_rot_speed': 9, 'y_rot_speed': 9}, 'optical_sight_type': 'crt', 'zoom_max': 4,
                   'weapons': []}],
        'model': f'wfntm:models/drone/{kid}.glb',
        'display': {'controller': 'wfntm:ntm_drone_controller', 'tab_index': tab, 'engine': {'loops': [{
            'sound': {'event': 'combinedassault:quadcopter_engine_run', 'range': 64}, 'input': 'power',
            'volume': [[0.2, 0], [0.5, 1]], 'pitch': [[0.5, 0.6], [1, 0.75]]}]}},
    }


SCRIPT = '''// NTM delivery drones (tools/ntm_drone_pack.py): what hangs in the frame. 0 nothing, 1 crate, 2 barrel.
function updateBones(context) {
    var cargo = context.getLever("cargo");
    context.setBoneVisible("crate", cargo == 1);
    context.setBoneVisible("barrel", cargo == 2);
    return createPoseBuilder();
}
'''


def dump(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=4) + '\n')


def main():
    res = Path(sys.argv[1]) / 'assets/hbm'
    obj, assets = base.Obj(res / 'models/machines/drone.obj'), PACK / 'assets/wfntm'
    lang = {}
    for kid, (tex, name, *_) in KINDS.items():
        (assets / 'models/drone').mkdir(parents=True, exist_ok=True)
        (assets / 'textures/models/drones').mkdir(parents=True, exist_ok=True)
        build(kid, obj).write(assets / f'models/drone/{kid}.glb')
        shutil.copyfile(res / f'textures/models/machines/{tex}.png', assets / f'textures/models/drones/{kid}.png')
        dump(PACK / f'combinedassault/wfntm/vehicles/{kid}.json', vehicle(kid))
        lang[f'entity.wfntm.{kid}'] = lang[f'wfntm.{kid}'] = name
    dump(assets / 'lang/en_us.json', lang)
    dump(assets / 'animation_controllers/ntm_drone_controller.json', {
        'name': 'ntm_drone_controller', 'script': 'wfntm:ntm_drone', 'parameters': {},
        'graph': {'type': 'script', 'function': 'updateBones'}})
    (assets / 'scripts').mkdir(exist_ok=True)
    (assets / 'scripts/ntm_drone.js').write_text(SCRIPT)
    dump(PACK / 'pack.mcmeta', {'pack': {'pack_format': 34, 'description': '[CA] NTM Drones'}, 'combinedassault': {
        'id': 'wfntm_drones', 'authors': ['HBM (NTM models)', 'Warfactory']}})


if __name__ == '__main__':
    main()
