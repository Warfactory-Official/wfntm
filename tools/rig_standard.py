#!/usr/bin/env python3
"""The parts of MineAssault's rig standard the pack builders do not write themselves (`ma.py check` reports both):
a `feed_cover` is a meshless frame, and a motion that moves the weapon has both hand channels.

rig_standard.py [pack]   in place, unchanged files left alone
"""
import json
import struct
import sys
from pathlib import Path

import glb_pivot

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
CHANNEL, CONTACT = 'mineassaultMotionChannel', 'mineassaultMotionContact'


def covers(doc):
    """The mesh of a `feed_cover` node -> a child of it."""
    changed = False
    for node in list(doc['nodes']):
        if (node.get('extras') or {}).get('mineassaultRole') == 'feed_cover' and 'mesh' in node:
            node['children'] = [*node.get('children', []), len(doc['nodes'])]
            doc['nodes'].append({'name': f"{node['name']}_mesh", 'mesh': node.pop('mesh')})
            changed = True
    return changed


def held(doc, binary, clip, node, contact):
    """`node` keyed on `contact` for the whole of `clip` (the game wants the hand node itself at identity)."""
    end = max(doc['accessors'][s['input']]['max'][0] for s in clip['samplers'])

    def accessor(kind, rows, **extra):
        binary.extend(b'\0' * (-len(binary) % 4))
        doc['bufferViews'].append({'buffer': 0, 'byteOffset': len(binary), 'byteLength': 4 * sum(map(len, rows))})
        binary.extend(b''.join(struct.pack(f'<{len(r)}f', *r) for r in rows))
        doc['accessors'].append({'bufferView': len(doc['bufferViews']) - 1, 'componentType': 5126, 'count': len(rows), 'type': kind, **extra})
        return len(doc['accessors']) - 1

    times = accessor('SCALAR', [[0.0], [end]], min=[0.0], max=[end])
    for path, kind, rest in (('translation', 'VEC3', [0, 0, 0]), ('rotation', 'VEC4', [0, 0, 0, 1]), ('scale', 'VEC3', [1, 1, 1])):
        clip['channels'].append({'sampler': len(clip['samplers']), 'target': {'node': node, 'path': path}})
        clip['samplers'].append({'input': times, 'output': accessor(kind, [contact.get(path, rest)] * 2)})
    doc['buffers'][0]['byteLength'] = len(binary)


def hands(doc, binary):
    """A weapon-only motion -> hands kept on its grip contacts, where the game leaves them anyway."""
    by = {key: {(n.get('extras') or {}).get(key): i for i, n in enumerate(doc['nodes'])} for key in (CHANNEL, CONTACT)}
    clip = next((a for a in doc.get('animations', []) for c in a['channels'] if c['target'].get('node') == by[CHANNEL].get('weapon', -1)), None)
    if clip is None or {'hand_left', 'hand_right'} <= by[CHANNEL].keys():
        return False
    for side in ('left', 'right'):
        node = next(i for i, n in enumerate(doc['nodes']) if n.get('name') == f'motion_hand_{side}')
        doc['nodes'][node].setdefault('extras', {})[CHANNEL] = f'hand_{side}'
        held(doc, binary, clip, node, doc['nodes'][by[CONTACT][f'grip_{side}']])
    return True


def standard(pack=PACK):
    done = []
    for file in sorted(Path(pack).glob('assets/*/models/**/*.glb')):
        doc, binary = glb_pivot.load(file)
        if hands(doc, binary) if 'motions' in file.parts else covers(doc):
            glb_pivot.save(file, doc, binary)
            done.append(file.relative_to(pack).as_posix())
    return done


if __name__ == '__main__':
    print(json.dumps(standard(*sys.argv[1:]), indent=1))
