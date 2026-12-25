#!/usr/bin/env python3
"""
Pack ``wfntm_grenades``: one MineAssault hand grenade per NTM shell + filling, and the two dynamite sticks.

Shell models = NTM's ``grenades.obj`` parts at real-world size; textures = NTM's skin with the filling's body and
label colours composited over its masks (ItemRenderGrenade). The fuze band keeps the skin's own colour: one model per
filling, fuze and extra are on the stack.
"""
import json
import shutil
import sys
from pathlib import Path

import numpy as np
from PIL import Image

from checkouts import checkout

sys.path.insert(0, str(checkout('MineAssault') / 'tools'))
from grenades import Doc, Mesh, GRIP_ROT, cylinder, display, quat_axis, swatch_png  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'src/main/resources/mineassault_packs/wfntm_grenades'
HBM = checkout('NTM-Continuum') / 'src/main/resources/assets/hbm'
NS = 'wfntm'

# shell: obj body, pin part, spoon part, texture stem, label mask, scale (metres per obj unit: real grenade sizes), mass, bounce, stack, grip height (0..1)
SHELLS = {
    'frag': ('Frag', 'FragRing', 'FragSpoon', 'frag', 'label', 0.030, 0.4, 0.5, 4, 0.2),
    'stick': ('Stick', 'StickCap', None, 'stick', 'label', 0.040, 0.6, 0.25, 4, 0.25),
    'tech': ('Tech', 'TechRing', None, 'tech', 'lights', 0.030, 0.4, 0.5, 2, 0.2),
    'nuke': ('Nuka', 'NukaRing', 'NukaSpoon', 'nuka', 'label', 0.032, 1.5, 0.25, 1, 0.35),
}
# filling: body colour, label colour, shells, name (EnumGrenadeFilling)
FILLINGS = {
    'powder': (0x424242, 0x939176, ('frag', 'stick'), 'Black Powder'),
    'he': (0x595533, 0xA49D62, ('frag', 'stick'), 'HE'),
    'demo': (0x595533, 0xDD4029, ('frag', 'stick'), 'Demolition'),
    'inc': (0x5A5A5A, 0xFF5F21, ('frag', 'stick'), 'Incendiary'),
    'wp': (0xDCDCDC, 0xFF5F21, ('frag', 'stick'), 'White Phosphorus'),
    'cluster': (0x5A5A5A, 0xFFC711, ('frag', 'stick'), 'Cluster'),
    'emp': (0x93A1AC, 0x00FFFF, ('tech',), 'EMP'),
    'plasma': (0x655B2C, 0x4CFF00, ('tech',), 'Plasma'),
    'laser': (0x493A3A, 0xFF0000, ('tech',), 'Laser'),
    'cluster_heavy': (0x5A5A5A, 0xFF5F21, ('nuke',), 'Heavy Cluster'),
    'nuclear': (0xDFD7A8, 0xA49D62, ('nuke',), 'Nuclear'),
    'nuclear_demo': (0xDFD7A8, 0xDD4029, ('nuke',), 'Nuclear Demolition'),
    'schrab': (0x00BDBD, 0x000000, ('nuke',), 'Schrabidium'),
}
SHELL_NAMES = {'frag': 'Frag Grenade', 'stick': 'Stick Grenade', 'tech': 'Tech Grenade', 'nuke': 'Nuke Grenade'}


def groups(path):
    pos, uv, nrm, faces, cur = [], [], [], {}, None
    for line in open(path):
        t = line.split()
        if not t:
            continue
        if t[0] == 'o':
            cur = faces.setdefault(t[1], [])
        elif t[0] == 'v':
            pos.append([float(x) for x in t[1:4]])
        elif t[0] == 'vt':
            uv.append([float(t[1]), 1 - float(t[2])])
        elif t[0] == 'vn':
            nrm.append([float(x) for x in t[1:4]])
        elif t[0] == 'f':
            cur.append([tuple(int(i) - 1 for i in v.split('/')) for v in t[1:]])
    out = {}
    for name, fs in faces.items():
        p, u, n, idx = [], [], [], []
        for f in fs:
            base = len(p)
            for a, b, c in f:
                p.append(pos[a]); u.append(uv[b]); n.append(nrm[c])
            for k in range(1, len(f) - 1):
                idx += [base, base + k, base + k + 1]
        out[name] = (np.array(p), np.array(n), np.array(u), np.array(idx))
    return out


def texture(stem, label, body_rgb, label_rgb):
    tex = HBM / 'textures/models/grenades'
    img = Image.open(tex / f'{stem}.png').convert('RGBA')
    for mask, rgb in (('body', body_rgb), (label, label_rgb)):
        m = np.array(Image.open(tex / f'{stem}_{mask}.png').convert('RGBA'), np.float32)
        m[..., :3] *= np.array([(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255], np.float32) / 255
        img.alpha_composite(Image.fromarray(m.astype(np.uint8), 'RGBA').resize(img.size, Image.NEAREST))
    return img


def part(doc, mat, data, scale, origin, name):
    p, n, uv, idx = data
    m = Mesh()
    m.add(p * scale - origin, n, uv, idx)
    return doc.mesh(m, mat, name)


def bounds(data, scale):
    return data[0].min(0) * scale, data[0].max(0) * scale


def shell_model(name, shell, obj):
    body, pin, spoon, _, _, scale, *_, grip_at = SHELLS[shell]
    lo, hi = bounds(obj[body], scale)
    origin = (lo + hi) / 2
    doc = Doc('wfntm tools/ntm_grenade_pack.py')
    rl = f'textures/grenades/{name}.png'
    mat = doc.material(f'{NS}:{rl}', f'../../{rl}')
    root = doc.node(name, role='root')
    doc.node('body', root, mesh=part(doc, mat, obj[body], scale, origin, 'body'))
    doc.node('grip_right', root, t=[0, (hi[1] - lo[1]) * (grip_at - 0.5), 0], r=GRIP_ROT, role='grip_right')
    plo, phi = bounds(obj[pin], scale)
    pin_at = (plo + phi) / 2 - origin
    holder = doc.node('pin', root, t=pin_at, role='pin')
    doc.node('pin_mesh', holder, mesh=part(doc, mat, obj[pin], scale, origin + pin_at, 'pin'))
    if spoon:
        slo, shi = bounds(obj[spoon], scale)
        centre = (slo + shi) / 2 - origin
        out = np.array([centre[0], 0, centre[2]])
        # a lever centred over the body (nuke) swings to +X
        out = out / np.linalg.norm(out) if np.linalg.norm(out) > 1e-3 else np.array([1, 0, 0])
        hinge = np.array([centre[0], shi[1] - origin[1], centre[2]])
        holder = doc.node('spoon', root, t=hinge, role='spoon')
        doc.node('spoon_released', root, t=hinge, r=quat_axis(np.cross([0, -1, 0], out), 110), role='spoon_released')
        doc.node('spoon_mesh', holder, mesh=part(doc, mat, obj[spoon], scale, origin + hinge, 'spoon'))
    doc.write(OUT / 'assets' / NS / 'models/grenades' / f'{name}.glb')
    return float(max(hi - lo)) / 2


def dynamite_model(name, colours):
    swatch_png(OUT / 'assets' / NS / f'textures/grenades/{name}.png', colours)
    doc = Doc('wfntm tools/ntm_grenade_pack.py')
    rl = f'textures/grenades/{name}.png'
    mat = doc.material(f'{NS}:{rl}', f'../../{rl}')
    root = doc.node(name, role='root')
    stick = Mesh()
    cylinder(stick, 0.018, -0.1, 0.1, 0)
    cylinder(stick, 0.0185, -0.015, 0.015, 1)
    doc.node('body', root, mesh=doc.mesh(stick, mat, 'body'))
    doc.node('grip_right', root, t=[0, -0.04, 0], r=GRIP_ROT, role='grip_right')
    holder = doc.node('pin', root, t=[0, 0.1, 0], role='pin')
    fuse = Mesh()
    cylinder(fuse, 0.002, 0.0, 0.035, 2, seg=6)
    doc.node('pin_mesh', holder, mesh=doc.mesh(fuse, mat, 'pin'))
    doc.write(OUT / 'assets' / NS / 'models/grenades' / f'{name}.glb')


def definition(name, radius, weight, bounce, stack, warhead):
    f = OUT / 'mineassault' / NS / 'grenades' / f'{name}.json'
    f.parent.mkdir(parents=True, exist_ok=True)
    f.write_text(json.dumps({'model': f'{NS}:models/grenades/{name}.glb', 'display': display(radius), 'weight': weight,
                             'bounce': bounce, 'warhead': warhead, 'fuse': '3s', 'stack': stack}, indent=2) + '\n')


def main():
    if OUT.exists():
        shutil.rmtree(OUT)
    (OUT / 'assets' / NS / 'textures/grenades').mkdir(parents=True)
    obj = groups(HBM / 'models/weapons/grenades.obj')
    lang = {}
    for filling, (body_rgb, label_rgb, shells, title) in FILLINGS.items():
        for shell in shells:
            name = f'grenade_{shell}_{filling}'
            *_, stem, label, _, mass, bounce, stack, _ = SHELLS[shell]
            texture(stem, label, body_rgb, label_rgb).save(OUT / 'assets' / NS / f'textures/grenades/{name}.png')
            definition(name, shell_model(name, shell, obj), mass, bounce, stack, 'wfntm:grenade_universal')
            lang[f'item.{NS}.{name}'] = f'{SHELL_NAMES[shell]} ({title})'
    for name, title, colours in (('grenade_dynamite', 'Dynamite', [0xA8261E, 0xD8C9A0, 0x3A2F22, 0x3A2F22]),
                                 ('grenade_dynamite_fishing', 'Fishing Dynamite', [0xA8261E, 0x2F5FA8, 0x3A2F22, 0x3A2F22])):
        dynamite_model(name, colours)
        definition(name, 0.1, 0.25, 0.5, 16, 'wfntm:grenade_stick')
        lang[f'item.{NS}.{name}'] = title
    (OUT / 'assets' / NS / 'lang').mkdir(parents=True)
    (OUT / 'assets' / NS / 'lang/en_us.json').write_text(json.dumps(lang, indent=1) + '\n')
    (OUT / 'CREDITS.md').write_text("# Credit required\n\nGrenade shell models and textures: HBM's Nuclear Tech Mod (NTM Continuum port).\n")
    (OUT / 'pack.mcmeta').write_text(json.dumps({'pack': {'pack_format': 34, 'description': '[MA] NTM grenades'},
                                                 'mineassault': {'id': 'wfntm_grenades', 'tab': '[MA] NTM'}}, indent=2) + '\n')
    print(len(lang), 'grenades')


if __name__ == '__main__':
    main()
