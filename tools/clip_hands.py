#!/usr/bin/env python3
"""Strip the hand channels (motion_hand_left / motion_hand_right) from a gun's own motion clips, so the hands stay on the model's
grips through every clip.

Clips written by the generator author the hands at the grip positions the model had then. A hold baked into the model afterwards
(tools/apply_hold.py) moves the grips, and every clip that keys the hands still pulls them to the old spot: the hands fly off
screen while a clip blends in (sprint, draw, inspect). Without hand channels the hands follow the grips and the clip still moves
the weapon.

    clip_hands.py <gun> [clip ...]      no clips = every clip in motions/<gun>/ that keys a hand
"""
import json, struct, sys
from pathlib import Path

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models/motions'


def strip(path):
    b = path.read_bytes()
    n = struct.unpack('<I', b[12:16])[0]
    doc = json.loads(b[20:20 + n])
    hands = {i for i, nd in enumerate(doc['nodes']) if nd.get('name') in ('motion_hand_left', 'motion_hand_right')}
    removed = 0
    for anim in doc.get('animations', []):
        keep = [c for c in anim['channels'] if c['target']['node'] not in hands]
        removed += len(anim['channels']) - len(keep)
        anim['channels'] = keep
    for i in hands:  # the loader asks whether a clip has the channel by this tag, not by its animation channels
        if doc['nodes'][i].pop('extras', None) is not None:
            removed += 1
    if not removed:
        return 0
    js = json.dumps(doc, separators=(',', ':')).encode()
    js += b' ' * (-len(js) % 4)
    rest = b[20 + n:]
    path.write_bytes(struct.pack('<4sII', b'glTF', 2, 12 + 8 + len(js) + len(rest)) + struct.pack('<I4s', len(js), b'JSON') + js + rest)
    return removed


if __name__ == '__main__':
    gun = sys.argv[1]
    names = sys.argv[2:] or sorted(p.stem for p in (PACK / gun).glob('*.glb'))
    for c in names:
        k = strip(PACK / gun / f'{c}.glb')
        if k:
            print(f'{gun}/{c}: {k} hand channel(s) / tag(s) removed')
