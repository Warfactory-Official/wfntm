#!/usr/bin/env python3
"""Every scope's lens and eye point sit on the middle of its eyepiece ring, at the scope's rear end."""
import json
import struct
from pathlib import Path

import numpy as np

MODELS = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models'
checked = 0
for path in sorted(MODELS.glob('*_scope.glb')):
    raw = path.read_bytes()
    size = struct.unpack_from('<I', raw, 12)[0]
    doc, data = json.loads(raw[20:20 + size]), raw[28 + size:]
    nodes = {n.get('name'): n for n in doc['nodes']}
    points = []
    for part in doc['meshes'][nodes['body']['mesh']]['primitives']:
        a = doc['accessors'][part['attributes']['POSITION']]
        v = doc['bufferViews'][a['bufferView']]
        start = v.get('byteOffset', 0) + a.get('byteOffset', 0)
        points += [struct.unpack_from('<3f', data, start + i * v.get('byteStride', 12)) for i in range(a['count'])]
    points = np.array(points)
    lens, eye = (np.array(nodes[k]['translation']) for k in ('sight_lens', 'sight_eye'))
    assert np.allclose(lens[:2], eye[:2], atol=1e-5), f'{path.stem}: eye off the lens axis'
    points = np.unique(points.round(4), axis=0)
    near = points[np.abs(points[:, 2] - lens[2]) < 0.004]
    depths, counts = np.unique(near[:, 2], return_counts=True)
    ring = near[near[:, 2] == depths[counts.argmax()]]  # not the sights or knobs that stop beside it
    behind = points[np.hypot(*(points[:, :2] - lens[:2]).T) < 0.04][:, 2].max() - lens[2]
    assert behind < 0.0015, f'{path.stem}: scope reaches {behind * 1000:.1f} mm behind its lens'
    off = (ring.min(0) + ring.max(0))[:2] / 2 - lens[:2]
    assert np.abs(off).max() < 0.0005, f'{path.stem}: lens {np.round(off * 1000, 1)} mm off its ring'
    checked += 1
assert checked == 12, checked
print('scope lenses centred:', checked)
