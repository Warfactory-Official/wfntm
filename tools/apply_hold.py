#!/usr/bin/env python3
"""Bake hold edits made with the in-game hold editor (MineAssault `/ma hold`, ] key) into the wfntm pack.

    apply_hold.py [hold_edits.json]      default: the instance's config/mineassault/hold_edits.json

For every gun in the file, each edited node gets its delta written into the gun's GLB (translation added, rotation
multiplied about the node's own axes in X, Y, Z order, scale multiplied; a pivot moves the node there, see glb_pivot.py) and the edit is stored under
tools/ntm_guns/hold/<gun>.json (the source of truth: re-run `apply_hold.py tools/ntm_guns/hold/<gun>.json` after the pack
is regenerated). Applying the same file twice doubles the edit: use --check to see what a file would change.
"""
import argparse, json, math, struct, sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import glb_pivot
import rig_check

WFNTM = Path(__file__).resolve().parents[1]
MODELS = WFNTM / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models'
HOLD = WFNTM / 'tools/ntm_guns/hold'
DEFAULT = Path.home() / '.local/share/PrismLauncher/instances/WFLib Continuum Test/minecraft/config/mineassault/hold_edits.json'


def qmul(a, b):
    ax, ay, az, aw = a; bx, by, bz, bw = b
    return [aw*bx + ax*bw + ay*bz - az*by, aw*by - ax*bz + ay*bw + az*bx,
            aw*bz + ax*by - ay*bx + az*bw, aw*bw - ax*bx - ay*by - az*bz]


def qeuler_xyz(rx, ry, rz):
    """joml Quaternionf.rotationXYZ: rotate about X, then Y, then Z (extrinsic) = qz * qy * qx."""
    def ax(a, i):
        q = [0, 0, 0, math.cos(a / 2)]; q[i] = math.sin(a / 2); return q
    return qmul(qmul(ax(math.radians(rz), 2), ax(math.radians(ry), 1)), ax(math.radians(rx), 0))


def read(path):
    data = path.read_bytes()
    magic, ver, _ = struct.unpack('<4sII', data[:12])
    jlen, jtype = struct.unpack('<I4s', data[12:20])
    return magic, ver, jtype, json.loads(data[20:20 + jlen]), data[20 + jlen:]


def write(path, magic, ver, jtype, doc, rest):
    js = json.dumps(doc, separators=(',', ':')).encode()
    js += b' ' * (-len(js) % 4)
    path.write_bytes(struct.pack('<4sII', magic, ver, 12 + 8 + len(js) + len(rest)) + struct.pack('<I4s', len(js), jtype) + js + rest)


def bake(gun, nodes, check):
    model = MODELS / f'{gun}.glb'
    for name, e in nodes.items():  # pivots first: tools/glb_pivot.py wants a node with no rotation / scale yet
        p = [e.get('px', 0), e.get('py', 0), e.get('pz', 0)]
        if '@' not in name and any(p):
            print(f'  {gun}: {name} pivot {p}')
            if not check:
                glb_pivot.pivot(model, name, p)
    magic, ver, jtype, doc, rest = read(model)
    by_name = {n.get('name'): n for n in doc['nodes']}
    for name, e in nodes.items():
        if '@' in name:
            print(f'  {gun}: {name} is scoped (hold / one clip): the pack format cannot carry it yet, left in the local config only')
            continue
        n = by_name.get(name)
        if n is None:
            print(f'  {gun}: no node {name!r}'); continue
        t = n.get('translation', [0, 0, 0])
        n['translation'] = [round(t[0] + e.get('tx', 0), 5), round(t[1] + e.get('ty', 0), 5), round(t[2] + e.get('tz', 0), 5)]
        if any(e.get(k, 0) for k in ('rx', 'ry', 'rz')):
            q = n.get('rotation', [0, 0, 0, 1])
            q = qmul(q, qeuler_xyz(e.get('rx', 0), e.get('ry', 0), e.get('rz', 0)))
            n['rotation'] = [round(v, 6) for v in q]
        if e.get('scale', 1) != 1:
            s = n.get('scale', [1, 1, 1])
            n['scale'] = [round(v * e['scale'], 6) for v in s]
        print(f'  {gun}: {name} {e}')
    if any(k in nodes for k in ('ma_muzzle', 'ma_breech')):
        aim_bore(doc, gun)
    if not check:
        write(model, magic, ver, jtype, doc, rest)
        bad = rig_check.problems(model)
        if bad:
            raise SystemExit(f'{gun}: the baked model would not load in MineAssault: {bad}')


def aim_bore(doc, gun):
    """MineAssault wants the breech frame's -Z along breech -> muzzle (pack check: 'does not point along the bore'). After an edit
    that moves either, turn both frames (they share the bore) by the shortest rotation taking -Z onto the new direction."""
    by_name = {n.get('name'): n for n in doc['nodes']}
    mz, br = by_name.get('ma_muzzle'), by_name.get('ma_breech')
    if not mz or not br or 'translation' not in mz or 'translation' not in br:
        return
    d = [a - b for a, b in zip(mz['translation'], br['translation'])]
    n = math.sqrt(sum(v * v for v in d))
    if n < 1e-6:
        return
    d = [v / n for v in d]
    # shortest arc from (0, 0, -1) to d: q = (axis * sin(t/2), cos(t/2)), axis = from x d
    dot = -d[2]
    if dot > 0.999999:
        return
    ax = (d[1], -d[0], 0.0)  # (0,0,-1) x d
    if dot < -0.999999:
        q = [0.0, 1.0, 0.0, 0.0]
    else:
        q = [ax[0], ax[1], ax[2], 1 + dot]
        m = math.sqrt(sum(v * v for v in q)); q = [v / m for v in q]
    for node in (mz, br):
        node['rotation'] = [round(v, 6) for v in q]
    print(f'  {gun}: bore frames turned to {[round(v, 3) for v in d]}')


def bake_pose(path):
    """pose_overrides.json (the editor's hip offsets) -> `pose` in each gun's built def and generator spec."""
    pose = json.loads(path.read_text())
    for gun_id, p in pose.items():
        gun = gun_id.split(':')[1]
        built = WFNTM / f'src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm/guns/{gun}.json'
        spec = WFNTM / f'tools/ntm_guns/{gun}.json'
        for f, key in ((built, None), (spec, 'def')):
            if not f.exists():
                continue
            d = json.loads(f.read_text())
            (d if key is None else d.setdefault(key, {}))['pose'] = p
            f.write_text(json.dumps(d, indent=2 if key is None else 1) + '\n')
        print(f'{gun}: pose {p}')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('file', nargs='?', type=Path, default=DEFAULT)
    ap.add_argument('--check', action='store_true')
    a = ap.parse_args()
    edits = json.loads(a.file.read_text())
    pose = a.file.parent / 'pose_overrides.json'
    if pose.exists() and not a.check:
        bake_pose(pose)
    for gun_id, nodes in edits.items():
        gun = gun_id.split(':')[1]
        if not nodes:
            continue
        print(gun_id)
        bake(gun, nodes, a.check)
        if not a.check and a.file.resolve().parent != HOLD.resolve():
            HOLD.mkdir(parents=True, exist_ok=True)
            (HOLD / f'{gun}.json').write_text(json.dumps({gun_id: nodes}, indent=1) + '\n')


if __name__ == '__main__':
    main()
