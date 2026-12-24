#!/usr/bin/env python3
"""Scans every clip of every gun for faults: arms through the gun, bent wrists, hands off the grip, arm ends on screen, frozen
motion, gun off screen; per model: faces in one plane (z-fighting), broken textures.

The poses are the game's: MineAssault's MotionTraceTest binds each clip and solves the arms with its own code (needs its checkout
beside this one).

    python3 tools/anim_scan.py [gun ...] [--pack DIR] [--out DIR] [--reuse]
Writes OUT/findings.json (gun, clip, time, fault, size, limit) and OUT/measures.json. GRADLE_ARGS: extra Gradle arguments.
"""
import argparse
import json
import os
import shlex
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
from scipy.spatial import cKDTree

ROOT = Path(__file__).resolve().parents[1]
SUFFIX = ROOT.name.removeprefix('wfntm')  # '-merge' for the integration worktrees
beside = lambda name: next(p for p in (ROOT.parent / f'{name}{SUFFIX}', ROOT.parent / name) if p.exists())  # noqa: E731
MA = beside('MineAssault')
ARMS = beside('WFLib') / 'src/main/resources/assets/wflib/models/arms/player_arms.glb'
sys.path.insert(0, str(MA / 'tools'))
from malib import assetcheck, preview, reference  # noqa: E402
from malib.gltf import Gltf  # noqa: E402

PACK = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
FPS = 30
TAN = np.tan(np.radians(35))  # the gun is drawn at FOV 70 whatever the setting
# drawn forearm (PlayerArms): half width elbow -> fist, m; the last stretch is the fist, which belongs on the gun
ELBOW_HALF, FIST_HALF, FIST_LENGTH, SEGMENT, UPPER = 0.061, 0.044, 0.10, 0.055, 0.26
LASTING = 6  # frames, 0.2 s
DEEP = 0.010  # m inside the arm before a piece of gun counts
JOINTS = ('lower', 'twist1', 'twist2', 'twist3', 'twist4', 'twist5')
WORKED = ('reload', 'load', 'unload', 'inspect', 'charge', 'unjam')  # clips in which the hands do something
# measure -> (limit, severity, what it says); 1 broken, 2 awkward, 3 lifeless. A limit is the worst that MineAssault's own guns
# (41 families, 607 clips; its mk19 and strela2m left out for arm ends, reach and view) or a clip the user approved reaches. The clips
# from before the hand-keyed rework (5a22e1a^, scanned with --pack) must flag: MK108, missile launcher, Folly, Panzerschreck, Stinger.
FAULTS = {
    'through': (81, 1, 'visible arm through the gun, cm2'),
    'arm_end': (0.5, 1, 'arm end on screen, frames'),
    'elbow_jump': (0.5, 1, 'elbow jumps, frames'),
    'arms_cross': (45, 1, 'arm through the other arm, cm2'),
    # cases thrown clear on purpose (m79, double barrel, Liberator) are listed too: look before calling it a fault
    'loose': (1, 2, 'part clear of the gun and of both hands, cm to the nearer hand'),
    'empty': (0, 3, 'clip does nothing, s'),
    'off_grip': (6, 2, 'hand off its grip as the clip starts or ends, cm'),
    'wrist': (145, 2, 'hand turned off the arm, deg'),
    'stretched': (50, 2, 'arm longer than an arm, cm'),
    'off_screen': (0.4, 2, 'gun out of view, share of the clip'),
    'frozen': (0.3, 3, 'pause with nothing moving, s'),
    'flat': (0.62, 3, 'gun sits still, share of the clip'),
}
LOOK = 1.0  # s: an inspect may hold the gun out to be looked at


def matrix(values):
    return np.asarray(values, float).reshape(-1, 4, 4).transpose(0, 2, 1)


def guns(pack, only):
    for f in sorted(pack.glob('mineassault/*/guns/*.json')):
        d = json.loads(f.read_text())
        name = f.stem.removeprefix('gun_')
        if 'animationFamily' in d and 'model' in d and (not only or name in only):
            yield name, Path(assetcheck.resolve(pack, d['model'])), d


def requests(pack, only, out):
    batch, meta = [], []
    for name, model, d in guns(pack, only):
        pose = d.get('pose') or {}
        for action, (owner, _, motion) in sorted(preview.motions(model, d).items()):
            glb = assetcheck.resolve(owner, motion['model'])
            if glb is None:
                meta.append({'gun': name, 'action': action, 'missing': motion['model']})
                continue
            speed, trace = motion.get('speed', 1.0), out / 'traces' / f'{name}__{action}.json'
            times = [float(t) for t in np.arange(motion['start'], motion['end'] + 1e-6, speed / FPS)]
            times = times[::-1] if motion.get('reverse') else times
            keep = {k: motion[k] for k in ('family', 'action', 'model', 'clip', 'start', 'end', 'belt') if k in motion}
            batch.append({
                'motion': {**keep, 'glb': str(glb), 'id': f"{motion['family']}/{action.lower()}", 'speed': speed},
                'target': {'glb': str(model.resolve()), 'metresPerUnit': reference.metres_per_unit(d), 'idleClip': '', 'idleTime': 0},
                'view': {'ads': 0.0,  # a sprint clip replaces the carry pose
                         'pistol': bool(preview.pistol_hold(model, d)), 'armsGlb': str(ARMS),
                         'hipOffset': (pose.get('hip') or {}).get('offset', [0, 0, 0])},
                'clipTimes': times, 'out': str(trace)})
            meta.append({'gun': name, 'action': action, 'out': str(trace), 'model': str(model), 'speed': speed,
                         'mpu': reference.metres_per_unit(d), 'glb': str(glb)})
    return batch, meta


def trace(batch, out):
    (out / 'traces').mkdir(parents=True, exist_ok=True)
    request = out / 'batch.json'
    request.write_text(json.dumps({'batch': batch}))
    done = subprocess.run([str(MA / 'gradlew'), *shlex.split(os.environ.get('GRADLE_ARGS', '')), 'test', '--tests', '*MotionTraceTest',
                           '--offline', '-q', f'-PmotionTrace={request}'],
                          cwd=MA, env=assetcheck.java_env(), capture_output=True, text=True)
    lost = [b['out'] for b in batch if not Path(b['out']).exists()]
    if lost:
        print(f'{len(lost)} of {len(batch)} clips not traced', (done.stdout + done.stderr)[-1500:])


def triangles(g, slot):
    """Node's triangles, node frame: n x 3 x 3."""
    out = []
    for p in g.doc['meshes'][g.nodes[slot]['mesh']]['primitives']:
        points = np.asarray(g.accessor(p['attributes']['POSITION']), float)
        index = np.asarray(g.accessor(p['indices'])).ravel().astype(int) if 'indices' in p else np.arange(len(points))
        out.append(points[index[:len(index) // 3 * 3].reshape(-1, 3)])
    return np.concatenate(out)


def variants(g):
    """Nodes that are another finish of a part (`gun_lincoln` beside `gun`): one of them is drawn."""
    names = {n.get('name', '') for n in g.nodes if 'mesh' in n}
    return {i for i, n in enumerate(g.nodes) if 'mesh' in n and any(n.get('name', '').startswith(f'{o}_') for o in names)}


def surface(model, mpu, count=2600, carried=False):
    """node name -> (points on its faces in its own frame, cm2 each); `carried`: the hand's own copy of the round instead of the gun."""
    g, rng, out = Gltf(model), np.random.default_rng(0), {}
    skip = {s for i in range(len(g.nodes)) if g.extras(i).get('mineassaultRole') == 'held_round' for s in g.descendants(i)}
    tris = {i: triangles(g, i) for i, n in enumerate(g.nodes) if 'mesh' in n and (i in skip) == carried and i not in variants(g)}
    world, area = g.world(), {}
    for i, t in tris.items():
        t = t @ world[i][:3, :3].T
        area[i] = np.linalg.norm(np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0]), axis=1) / 2
    total = sum(a.sum() for a in area.values()) or 1
    for i, t in tris.items():
        n = max(int(np.ceil(count * area[i].sum() / total)), 80)
        if not area[i].sum():
            continue
        pick, u = rng.choice(len(t), n, p=area[i] / area[i].sum()), np.sort(rng.random((n, 2)), axis=1)
        w = np.stack([u[:, 0], u[:, 1] - u[:, 0], 1 - u[:, 1]], axis=1)
        out[g.nodes[i]['name']] = (np.einsum('ni,nij->nj', w, t[pick]), area[i].sum() * mpu ** 2 * 1e4 / n)
    return out


def inside_arm(points, arms, side, frame, fist=False):
    """Which view-space points lie DEEP inside the drawn arm, the fist left out unless asked for."""
    hit = np.zeros(len(points), bool)
    for k, joint in enumerate(JOINTS):
        if not fist and (k + 0.5) * SEGMENT > SEGMENT * 6 - FIST_LENGTH:
            break
        m = arms[f'{side}_{joint}'][frame]
        local = (points - m[:3, 3]) @ m[:3, :3]
        half = ELBOW_HALF + (FIST_HALF - ELBOW_HALF) * (k + 0.5) / 6 - DEEP
        hit |= (local[:, 1] >= 0) & (local[:, 1] < SEGMENT) & (np.abs(local[:, 0]) < half) & (np.abs(local[:, 2]) < half)
    m = arms[f'{side}_upper'][frame]
    local = (points - m[:3, 3]) @ m[:3, :3]
    return hit | (local[:, 1] >= 0) & (local[:, 1] < UPPER) & (np.abs(local[:, [0, 2]]) < ELBOW_HALF - DEEP).all(1)


def arm_surface(arms, side, frame):
    """Points on the drawn arm, fist included, ~1 cm apart, view space; cm2 each."""
    out, ring = [], np.linspace(-1, 1, 9)
    ring = np.concatenate([np.stack(np.broadcast_arrays(*f), 1) for f in ((ring, -1.0), (ring, 1.0), (-1.0, ring), (1.0, ring))])
    for k, joint in enumerate(JOINTS):
        half = ELBOW_HALF + (FIST_HALF - ELBOW_HALF) * (k + 0.5) / 6
        m = arms[f'{side}_{joint}'][frame]
        for y in np.linspace(0, SEGMENT, 5, endpoint=False) + SEGMENT / 10:
            out.append(np.stack([ring[:, 0] * half, np.full(len(ring), y), ring[:, 1] * half], 1) @ m[:3, :3].T + m[:3, 3])
    return np.concatenate(out), 8 * (ELBOW_HALF + FIST_HALF) / 2 * SEGMENT * 6 / (len(out) * len(ring)) * 1e4


def to_fist(points, arms, side, frame):
    """Distance from the nearest of the points to the drawn fist, m."""
    m = arms[f'{side}_{JOINTS[-1]}'][frame]
    local = (points - m[:3, 3]) @ m[:3, :3]
    past = np.stack([np.abs(local[:, 0]) - FIST_HALF, np.maximum(SEGMENT - FIST_LENGTH - local[:, 1], local[:, 1] - SEGMENT),
                     np.abs(local[:, 2]) - FIST_HALF], 1)
    return float(np.linalg.norm(np.maximum(past, 0), axis=1).min())


def in_view(points):
    x, y, z = points.T
    return (z < -0.05) & (np.abs(y) < -z * TAN) & (np.abs(x) < -z * TAN * 16 / 9)


def hidden(some, points):
    """Which of `some` lie behind another part of the gun, seen from the eye (its faces are sampled ~3 cm apart)."""
    depth = np.linalg.norm(some, axis=1)
    along = (some / depth[:, None]) @ points.T
    beside = np.sqrt(np.maximum((points ** 2).sum(1) - along ** 2, 0))
    return ((beside < 0.02) & (along > 0.05) & (along < depth[:, None] - 0.03)).any(1)


def measure(meta):
    """measure -> (value, time) of one clip."""
    data = json.loads(Path(meta['out']).read_text())
    frames, names, speed = data['frames'], data['nodeNames'], meta['speed']
    times = np.array([f['clipTime'] for f in frames])
    view = matrix([f['view'] for f in frames])
    nodes = np.stack([matrix(f['nodes']) for f in frames])
    arms = {f'{s}_{j}': matrix([f['arms'][s][f'arm_{s}_{j}'] for f in frames]) for s in ('right', 'left') for j in (*JOINTS, 'upper', 'fist')}
    clouds, out, action = surface(meta['model'], meta['mpu']), {}, meta['action']
    worked = action.lower().startswith(WORKED)

    def worst(name, values):
        if name in ('through', 'wrist', 'arms_cross', 'loose'):  # a fault the eye catches lasts: the least of any LASTING frames running
            n = min(LASTING if name in ('through', 'wrist') else 2, len(values))
            values = np.lib.stride_tricks.sliding_window_view(values, n).min(1)
        k = int(np.argmax(values))
        if name not in out or values[k] > out[name][0]:
            out[name] = (round(float(values[k]), 3), round(float(times[k]), 3))

    through, seen, points, cross, loose = {'right': [], 'left': []}, [], None, [], []
    carried = surface(meta['model'], meta['mpu'], carried=True)
    g = Gltf(meta['model'])
    rest = {n.get('name'): m for n, m in zip(g.nodes, g.world())}
    home = {name: np.linalg.inv(rest['ma_grip_right']) @ rest[name] for name in clouds} if 'ma_grip_right' in rest else {}
    for i in range(len(frames)):
        cloud, weight, body, moved = [], [], [], []
        grips = {side: view[i] @ nodes[i][names.index(f'ma_grip_{side}')] for side in through if f'ma_grip_{side}' in names}
        for name, (p, a) in clouds.items():
            m = view[i] @ nodes[i][names.index(name)]
            if abs(np.linalg.det(m[:3, :3])) < 1e-12:
                continue  # hidden
            cloud.append(p @ m[:3, :3].T + m[:3, 3])
            weight.append(np.full(len(p), a))
            still = not home or np.abs(np.linalg.inv(grips['right']) @ m - home[name]).max() < 0.05  # model units
            (body if still else moved).append(cloud[-1])
        for name, (p, _) in carried.items():
            m = view[i] @ nodes[i][names.index(name)]
            if abs(np.linalg.det(m[:3, :3])) > 1e-12:
                moved.append(p @ m[:3, :3].T + m[:3, 3])
        # shortcut: 3 cm off the gun, as its faces are sampled that far apart; denser points before looking for narrower cracks
        tree = cKDTree(np.concatenate(body)) if body else None
        off = [p for p in moved if tree and in_view(p).mean() > 0.3 and tree.query(p)[0].min() > 0.03]
        loose.append(100 * max((min(to_fist(p, arms, side, i) for side in through) for p in off), default=0))
        # hands that share the grip touch: only while one is away from it
        away_from = max((np.linalg.norm(arms[f'{side}_fist'][i][:3, 3] - m[:3, 3]) for side, m in grips.items()), default=0)
        both, each = arm_surface(arms, 'left', i)
        lost = in_view(both) & inside_arm(both, arms, 'right', i, True)
        cross.append(lost.sum() * each if away_from > 0.06 else 0)
        points, weight = np.concatenate(cloud), np.concatenate(weight)
        x, y, z = points.T
        shown = (z < -0.05) & (np.abs(y) < -z * TAN) & (np.abs(x) < -z * TAN * 16 / 9)
        seen.append(shown.mean())
        for side in through:
            hit = np.where(shown & inside_arm(points, arms, side, i))[0]
            through[side].append(weight[hit[~hidden(points[hit], points)]].sum())
    for side in through:
        worst('through', np.array(through[side]))
    worst('arms_cross', np.array(cross))
    worst('loose', np.array(loose))
    away = action in ('draw', 'takedown')  # the gun comes from or goes off screen
    if not away:
        out['off_screen'] = (round(float(np.mean(np.array(seen) < 0.03)), 3), round(float(times[int(np.argmin(seen))]), 3))

    ends, moving = [0, -1], []  # clips of a chain meet away from the grip
    for k, side in enumerate(('right', 'left')):
        diag = [f['arms'][f'{side}Twist'] for f in frames]
        elbow, wrist, shoulder = (np.array([d[j] for d in diag]) for j in ('elbow', 'wrist', 'shoulder'))
        x, y, z = wrist.T
        held = (z < -0.05) & (np.abs(y) < -z * TAN) & (np.abs(x) < -z * TAN * 16 / 9)
        if not away and held.any():
            worst('wrist', np.where(held, [d['swing'] for d in diag], 0))
        x, y, z = shoulder.T
        out[f'arm_end_{side}'] = (int(((z < -0.05) & (np.abs(y) < -z * TAN) & (np.abs(x) < -z * TAN * 16 / 9)).sum()), 0)
        home = shoulder[np.argmax(z)]
        if not away and held.any():
            worst('stretched', np.where(held, np.linalg.norm(shoulder - home, axis=1) * 100, 0))
        if len(frames) > 1:
            de, dw = (np.linalg.norm(np.diff(v, axis=0), axis=1) for v in (elbow, wrist))
            out[f'jump_{side}'] = (int(((de > 0.08) & (de > 4 * dw)).sum()), round(float(times[int(np.argmax(de)) + 1]), 3))
        grip = [n for n in names if n == f'ma_grip_{side}']
        if grip:
            off = np.linalg.norm(wrist - (view @ nodes[:, names.index(grip[0])])[:, :3, 3], axis=1) * 100
            keep = {'draw': [-1], 'takedown': [0], 'loadStart': [0], 'reloadEmpty': [0], 'reloadTactical': [0], 'unload': [0], 'loadEnd': [-1], 'loadLoop': [], 'loadStartEmpty': [], 'magInEmpty': [], 'magInTactical': [],
                    'beltFeed': [-1], 'beltRemove': [0]}.get(action, ends)
            worst('off_grip', np.where(np.isin(np.arange(len(off)), np.array(keep) % len(off)), off, 0))
        moving.append(wrist)
    out['arm_end'] = max(out.pop('arm_end_right'), out.pop('arm_end_left'))
    out['elbow_jump'] = max(out.pop('jump_right', (0, 0)), out.pop('jump_left', (0, 0)))
    if len(frames) > 3 and (worked or action in ('sprint',)):
        for slot in [names.index(n) for n in clouds]:  # two points of every part, so a turn shows too
            m = view @ nodes[:, slot]
            axis = m[:, :3, 2] / np.maximum(np.linalg.norm(m[:, :3, 2], axis=1), 1e-9)[:, None]
            moving += [m[:, :3, 3], m[:, :3, 3] + axis * 0.15]
        pace = np.max([np.linalg.norm(np.diff(v, axis=0), axis=1) for v in moving], axis=0) * FPS  # m/s of whatever moves most
        still = pace < 0.015
        if still.all():
            out['empty'] = (round(len(still) / FPS, 3), 0)
        inner, run, best = np.where(~still)[0], 0, (0, 0)
        for i in range(inner[0], inner[-1]) if len(inner) else ():  # a rest before the first or after the last move is no pause
            run = run + 1 if still[i] else 0
            best = max(best, (run / FPS, float(times[i])))
        out['frozen'] = tuple(round(v, 3) for v in best)
        grip = view @ nodes[:, names.index('ma_grip_right')] if 'ma_grip_right' in names else None
        if grip is not None and action != 'sprint':
            axes = grip[:, :3, :3] / np.linalg.norm(grip[:, :3, :3], axis=1, keepdims=True)
            turn = np.degrees(np.arccos(np.clip((np.einsum('nij,nij->n', axes[1:], axes[:-1]) - 1) / 2, -1, 1))) * FPS
            slide = np.linalg.norm(np.diff(grip[:, :3, 3], axis=0), axis=1) * FPS
            out['flat'] = (round(float(((turn < 6) & (slide < 0.02)).mean()), 3), 0)
    return {'gun': meta['gun'], 'action': action, **{k: list(map(float, v)) for k, v in out.items()}}


def model_faults(model, mpu):
    """[(fault, size, where)] of one model."""
    g, out = Gltf(model), []
    world, faces, owner, skip = g.world(), [], [], variants(g)
    for i, n in enumerate(g.nodes):
        if 'mesh' in n and i not in skip and 'held' not in n['name']:  # a held copy shows while the real part is hidden
            t = triangles(g, i) @ world[i][:3, :3].T + world[i][:3, 3]
            faces.append(t)
            owner += [n['name']] * len(t)
    t, owner = np.concatenate(faces) * mpu, np.array(owner)
    normal = np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0])
    area = np.linalg.norm(normal, axis=1) / 2
    keep = area > 1e-9
    if (~keep).mean() > 0.02:
        out.append(('flat faces', int((~keep).sum()), ''))
    t, owner, area = t[keep], owner[keep], area[keep]
    normal = normal[keep] / (2 * area[:, None])
    offset, rng, lost, where = np.einsum('ij,ij->i', normal, t.mean(1)), np.random.default_rng(0), 0.0, {}
    key = np.round(normal, 2)
    order = np.lexsort((offset, key[:, 2], key[:, 1], key[:, 0]))
    u = np.sort(rng.random((8, 2)), axis=1)
    w = np.stack([u[:, 0], u[:, 1] - u[:, 0], 1 - u[:, 1]], axis=1)
    for n, i in enumerate(order):
        for j in order[n + 1:n + 60]:
            if (key[i] != key[j]).any() or offset[j] - offset[i] > 2e-4:
                break
            one, two = owner[i], owner[j]
            if one != two and one.split('_')[0] == two.split('_')[0]:
                continue  # two finishes of a part (`front_lincoln`, `front_counter`)
            small, big = (i, j) if area[i] < area[j] else (j, i)
            p = w @ t[small]
            a, b, c = t[big]
            m = np.linalg.lstsq(np.stack([b - a, c - a], axis=1), (p - a).T, rcond=None)[0]
            share = ((m[0] > 0.01) & (m[1] > 0.01) & (m.sum(0) < 0.99)).mean()
            if share > 0.2:
                lost += area[small] * share * 1e4
                pair = ' / '.join(sorted({owner[i], owner[j]}))
                where[pair] = where.get(pair, 0) + area[small] * share * 1e4
    if lost > 1:
        out.append(('faces in one plane, cm2', round(lost, 2), max(where, key=where.get)))
    for image in g.doc.get('images', []):
        if 'uri' in image and not image['uri'].startswith('data:') and ':' not in image['uri'] and not (Path(model).parent / image['uri']).exists():
            out.append(('missing texture', 1, image['uri']))
    return out


def scan(pack, only, out, reuse):
    out.mkdir(parents=True, exist_ok=True)
    batch, meta = requests(pack, only, out)
    if not reuse:
        trace(batch, out)
    ready = [m for m in meta if 'out' in m and Path(m['out']).exists()]
    with ProcessPoolExecutor(6) as pool:
        rows = list(pool.map(measure, ready, chunksize=4))
    (out / 'measures.json').write_text(json.dumps(rows))
    return rows, [m for m in meta if m not in ready]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('guns', nargs='*')
    ap.add_argument('--pack', type=Path, default=PACK)
    ap.add_argument('--out', type=Path, default=ROOT / 'run/anim_scan')
    ap.add_argument('--reuse', action='store_true', help='measure the traces already there')
    a = ap.parse_args()
    a.out = a.out.resolve()  # Gradle runs in another folder
    rows, lost = scan(a.pack, a.guns, a.out, a.reuse)
    found = [{'gun': m['gun'], 'clip': m['action'], 'time': 0, 'fault': 'clip missing or not playable', 'severity': 1, 'size': 1, 'limit': 0}
             for m in lost]
    for r in rows:
        for name, (limit, severity, text) in FAULTS.items():
            if name == 'frozen' and r['action'].startswith('inspect'):
                limit = LOOK
            if name in r and r[name][0] > limit:
                found.append({'gun': r['gun'], 'clip': r['action'], 'time': r[name][1], 'fault': text, 'severity': severity,
                              'size': r[name][0], 'limit': limit})
    for name, model, d in guns(a.pack, a.guns):
        for fault, size, where in model_faults(model, reference.metres_per_unit(d)):
            found.append({'gun': name, 'clip': 'model', 'time': 0, 'fault': fault, 'severity': 1 if 'texture' in fault else 2,
                          'size': size, 'limit': 0, 'where': where})
    found.sort(key=lambda f: (f['gun'], f['severity'], f['clip']))
    (a.out / 'findings.json').write_text(json.dumps(found, indent=1))
    print(f'{len(rows)} clips, {len(found)} findings -> {a.out / "findings.json"}')


def check():
    """A box round the forearm is through it; one a hand's width beside it is not."""
    arms = {f'right_{j}': np.eye(4)[None].copy() for j in (*JOINTS, 'upper')}
    for k, j in enumerate(JOINTS):
        arms[f'right_{j}'][0, 1, 3] = k * SEGMENT
    arms['right_upper'][0, 1, 3] = -UPPER
    assert inside_arm(np.array([[0, 0.1, 0], [0.1, 0.1, 0], [0, 0.32, 0]]), arms, 'right', 0).tolist() == [True, False, False]
    ends = np.array([[0, 0.34, 0], [0.1, 0.3, 0]])
    assert abs(to_fist(ends[:1], arms, 'right', 0) - 0.01) < 1e-6 and abs(to_fist(ends[1:], arms, 'right', 0) - 0.056) < 1e-6
    crossed = [inside_arm(arm_surface(arms, 'right', 0)[0] + [x, 0, 0], arms, 'right', 0, True).mean() for x in (0.03, 0.2)]
    assert crossed[0] > 0.1 and crossed[1] == 0  # an arm 3 cm over from the other is through it, one 20 cm over is not


if __name__ == '__main__':
    check()
    main()
