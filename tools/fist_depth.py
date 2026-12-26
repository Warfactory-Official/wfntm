#!/usr/bin/env python3
"""Does the loading hand go through the gun? `anim_scan.py` leaves the fist out (it belongs on the gun), so a hand that rides its round
down the tube is not in its findings. Reads the traces of a scan and prints, per load clip, the most gun skin inside the left arm with
its fist, cm2, while a round is loaded, and when; then every moment over 60. A fist on a gun's side covers up to about 60; more is worth a look in game.
  python3 tools/fist_depth.py run/anim_scan [gun ...]"""
import json
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np

import anim_scan as A


def measure(job):
    scan, m = job
    trace = Path(scan) / 'traces' / f"{m['gun']}__{m['action']}.json"
    g = A.Gltf(m['model'])
    held = next((g.nodes[i]['name'] for i in range(len(g.nodes)) if g.extras(i).get('mineassaultRole') == 'held_round'), None)
    if not trace.exists() or held is None:
        return None
    data = json.loads(trace.read_text())
    names = data['nodeNames']
    if held not in names:
        return None
    skin = {k: v for k, v in A.surface(m['model'], m['mpu']).items() if k in names}
    out = []
    for f in data['frames']:
        view, nodes = A.matrix([f['view']])[0], A.matrix(f['nodes'])
        if abs(np.linalg.det(nodes[names.index(held)][:3, :3])) < 1e-12:
            continue  # no round out
        arms = {f'left_{j}': A.matrix([f['arms']['left'][f'arm_left_{j}']]) for j in (*A.JOINTS, 'upper')}
        area = 0
        for k, (points, each, *_) in skin.items():
            at = view @ nodes[names.index(k)]
            area += float(np.sum(A.inside_arm(points @ at[:3, :3].T + at[:3, 3], arms, 'left', 0, True) * each))
        out.append((round(area), round(f['clipTime'], 2)))
    return (*max(out), m['gun'], m['action'], '|', *(f'{t}:{a}' for a, t in out[::3] if a > 60)) if out else None


if __name__ == '__main__':
    jobs = [(sys.argv[1], m) for m in A.requests(A.PACK, sys.argv[2:], Path(sys.argv[1]).resolve())[1] if m['action'] in ('loadStart', 'loadLoop', 'loadEnd')]
    with ProcessPoolExecutor(6) as pool:
        for row in sorted(filter(None, pool.map(measure, jobs)), reverse=True):
            print(*row)
