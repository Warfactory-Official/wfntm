#!/usr/bin/env python3
"""Every shipped attachment resolves: parts it hides / shows, mount sockets, textures, names, sounds."""
import json
import struct
from pathlib import Path

from PIL import Image

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
ASSETS = PACK / 'assets/wfntm'
DATA = PACK / 'mineassault/wfntm'


def glb(path):
    raw = path.read_bytes()
    return json.loads(raw[20:20 + struct.unpack_from('<I', raw, 12)[0]])


def names(doc):
    return {n.get('name') for n in doc['nodes']}


bad = []
lang = json.loads((ASSETS / 'lang/en_us.json').read_text())
sounds = json.loads((ASSETS / 'sounds.json').read_text())
attachments = {f'wfntm:{p.stem}': json.loads(p.read_text()) for p in (DATA / 'attachments').glob('*.json')}
used = set()

for key in attachments:
    stem = key.split(':')[1]
    model = ASSETS / f'models/{stem}.glb'
    if not model.exists():
        bad.append(f'{stem}: no model')
        continue
    doc = glb(model)
    if not doc.get('meshes'):
        bad.append(f'{stem}: model has no mesh')
    for image in doc.get('images', []):
        uri = image.get('uri')
        if uri and not (model.parent / uri).resolve().exists():
            bad.append(f'{stem}: missing texture {uri}')
    # a skin that is pure black is the wrong image (a reticle once took the revolver scope's place); glass may be
    for material in doc.get('materials', []):
        base = material.get('pbrMetallicRoughness', {}).get('baseColorTexture')
        if base is None or material.get('alphaMode') == 'BLEND':
            continue
        skin = model.parent / doc['images'][doc['textures'][base['index']]['source']]['uri']
        if skin.exists() and max(high for _, high in Image.open(skin).convert('RGB').getextrema()) < 16:
            bad.append(f'{stem}: black skin {skin.name}')
    # the lens sits in the eyepiece, not somewhere inside the housing (the laser rifle's was 32 mm in)
    lens = next((n for n in doc['nodes'] if n.get('name') == 'sight_lens'), None)
    if lens:
        ends = [doc['accessors'][p['attributes']['POSITION']]['max'][2] + n.get('translation', [0, 0, 0])[2]
                for n in doc['nodes'] if 'mesh' in n and n is not lens for p in doc['meshes'][n['mesh']]['primitives']]
        front = doc['accessors'][doc['meshes'][lens['mesh']]['primitives'][0]['attributes']['POSITION']]['max'][2]
        depth = max(ends) - front - lens.get('translation', [0, 0, 0])[2]
        if depth > .02:
            bad.append(f'{stem}: lens {depth * 1000:.0f} mm inside the eyepiece')
    if not any(k.endswith(f'wfntm.{stem}') for k in lang):
        bad.append(f'{stem}: no name in en_us.json')

for path in (DATA / 'guns').glob('*.json'):
    gun, stem = json.loads(path.read_text()), path.stem
    model = ASSETS / f'models/{stem}.glb'
    doc = glb(model)
    parts = names(doc)
    for image in doc.get('images', []):
        uri = image.get('uri')
        if uri and not (model.parent / uri).resolve().exists():
            bad.append(f'{stem}: missing texture {uri}')
    sockets = {n['extras'].get('mineassaultInterface') for n in doc['nodes']
               if n.get('extras', {}).get('mineassaultRole') == 'mount_socket'}
    hidden = set(gun.get('hide', []))
    bad += [f'{stem}: hides unknown part {n}' for n in hidden - parts]
    for slot, spec in gun.get('slots', {}).items():
        used.update(spec.get('accepts', []))
        if spec.get('accepts') and 'rail' not in spec and slot not in sockets:
            bad.append(f'{stem}: no {slot} mount socket in model')
        for key, place in spec.get('placement', {}).items():
            if key.startswith('wfntm:') and key not in spec.get('accepts', []):
                bad.append(f'{stem}: placement for unaccepted {key}')
            for n in place.get('hide', []) + place.get('show', []):
                if n not in parts:
                    bad.append(f'{stem}: {key} touches unknown part {n}')
            # a part an attachment reveals must be hidden without it
            bad += [f'{stem}: {key} shows {n}, which is visible anyway' for n in place.get('show', []) if n not in hidden]
    for name, sound in gun.get('sounds', {}).items():
        event = sound.get('event', '')
        if event.startswith('wfntm:') and event.split(':', 1)[1] not in sounds:
            bad.append(f'{stem}: sound {name} has no event {event}')

bad += [f'{key}: no gun accepts it' for key in attachments if key not in used]
bad += [f'{key}: accepted but not shipped' for key in used if key.startswith('wfntm:') and key not in attachments]

for line in sorted(set(bad)):
    print(line)
assert not bad, f'{len(set(bad))} problems'
print(f'{len(attachments)} attachments resolve')
