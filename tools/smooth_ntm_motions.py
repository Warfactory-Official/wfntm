"""Soften sampled NTM weapon motions without moving their timing or visibility changes."""
from pathlib import Path
import json
import sys
import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / 'MineAssault' / 'tools'))
from malib.gltf import Gltf
from malib.glbedit import Glb

# Keep fast cycling and firing crisp. These actions are the long hand and weapon motions.
ACTIONS = {'draw', 'inspect', 'inspect_empty', 'inspect_unloaded', 'reload_empty', 'reload_tactical', 'unjam', 'unload'}
WEIGHTS = np.array([1, 4, 6, 4, 1], dtype=float) / 16


def soften(values, locked, rotation=False):
    result = values.copy()
    for i in range(2, len(values) - 2):
        if np.any(locked[i-2:i+3]):
            continue
        window = values[i-2:i+3].copy()
        if rotation:
            window[np.sum(window * window[2], axis=1) < 0] *= -1
        result[i] = WEIGHTS @ window
        if rotation:
            result[i] /= np.linalg.norm(result[i])
    return result


def smooth(path, anchors=()):
    source = Gltf(path)
    model = Glb(path)
    if model.doc['asset'].get('extras', {}).get('wfntmMotionSmoothing'):
        return False
    for animation in model.doc.get('animations', []):
        # Discrete hide/show samples are boundaries for every moving part and hand.
        scale_times = []
        for channel in animation['channels']:
            if channel['target']['path'] != 'scale':
                continue
            sampler = animation['samplers'][channel['sampler']]
            times = source.accessor(sampler['input'])[:, 0]
            values = source.accessor(sampler['output'])
            scale_times.extend(times[1:][np.any(np.abs(np.diff(values, axis=0)) > 0.5, axis=1)])
        for channel in animation['channels']:
            kind = channel['target']['path']
            if kind not in ('translation', 'rotation'):
                continue
            sampler = animation['samplers'][channel['sampler']]
            if sampler.get('interpolation', 'LINEAR') != 'LINEAR':
                continue
            times = source.accessor(sampler['input'])[:, 0]
            values = source.accessor(sampler['output'])
            locked = np.zeros(len(times), dtype=bool)
            for t in [*anchors, *scale_times]:
                locked[np.argmin(np.abs(times - t))] = True
            output = soften(values, locked, kind == 'rotation')
            sampler['output'] = model.accessor(output, 'VEC4' if kind == 'rotation' else 'VEC3')
    model.doc['asset'].setdefault('extras', {})['wfntmMotionSmoothing'] = 1
    path.write_bytes(model.encode())
    return True


def smooth_family(pack, family):
    models = {}
    for definition in (pack / 'mineassault/wfntm/motions' / family).glob('*.json'):
        if definition.stem not in ACTIONS:
            continue
        data = json.loads(definition.read_text())
        namespace, relative = data['model'].split(':', 1)
        if namespace != 'wfntm':
            continue
        anchors = models.setdefault(pack / 'assets' / namespace / relative, [])
        if 'commit' in data:
            anchors.append(data['commit'])
    return [path for path, anchors in models.items() if smooth(path, anchors)]
