"""Gun parts in NTM's style: tubes, bevelled slabs and lofts, each face with its own pixels in one painted sheet.

Model units, x right, y up, +z back. A `Sheet` paints and packs; `Part` collects triangles for one node.
"""
import numpy as np
from PIL import Image, ImageDraw

import glb_pivot
from hand_load import PACK, attributes

PX = 20  # texels a unit, as on NTM's Henry
RNG = np.random.default_rng(7)


def tones(mid, step=17):
    """(outline, dark, mid, light, shine)"""
    return [tuple(int(np.clip(c + k * step, 0, 255)) for c in mid) for k in (-2.3, -1, 0, 1, 3.2)]


BLUED, STEEL, BLACK = tones((68, 70, 77), 18), tones((122, 124, 130), 21), tones((38, 38, 42), 12)
WOOD = tones((132, 66, 38), 15)
RUBBER = tones((44, 40, 38), 10)


class Sheet:
    def __init__(self, width=256):
        self.width, self.tiles = width, []

    def tile(self, w, h):
        img = Image.new('RGBA', (max(2, int(np.ceil(w - 1e-6))), max(2, int(np.ceil(h - 1e-6)))))
        self.tiles.append(img)
        return len(self.tiles) - 1, img, ImageDraw.Draw(img)

    def pack(self):
        """(sheet, corner of each tile); a texel of each tile's edge repeated around it"""
        x = y = row = 0
        at = {}
        for i in sorted(range(len(self.tiles)), key=lambda i: -self.tiles[i].height):
            w, h = self.tiles[i].width + 2, self.tiles[i].height + 2
            if x + w > self.width:
                x, y, row = 0, y + row, 0
            at[i], x, row = (x + 1, y + 1), x + w, max(row, h)
        sheet = np.zeros((int(np.ceil((y + row) / 4)) * 4, self.width, 4), np.uint8)
        for i, (x, y) in at.items():
            a = np.pad(np.asarray(self.tiles[i]), ((1, 1), (1, 1), (0, 0)), 'edge')
            sheet[y - 1:y - 1 + a.shape[0], x - 1:x - 1 + a.shape[1]] = a
        return Image.fromarray(sheet), at


def grain(img, tone):
    """Wood: long wavy streaks and a few knots along x."""
    a = np.asarray(img).copy()
    h, w = a.shape[:2]
    x, y = np.meshgrid(np.arange(w), np.arange(h))
    p = RNG.uniform(0, 9, 4)
    v = np.sin(y * 1.15 + 1.6 * np.sin(x * 0.075 + p[0]) + p[1]) + 0.7 * np.sin(y * 0.55 + x * 0.05 + p[2]) + RNG.normal(0, 0.25, a.shape[:2])
    body = (a[..., :3] == tone[2]).all(-1)
    a[body & (v > 1.0), :3] = np.add(tone[2], tone[3])[None] // 2
    a[body & (v < -1.05), :3] = np.add(tone[2], tone[1])[None] // 2
    a[body & (v < -1.5), :3] = tone[1]
    return Image.fromarray(a)


def worn(img, tone, much=0.035):
    a = np.asarray(img).copy()
    body = (a[..., :3] == tone[2]).all(-1)
    r = RNG.random(a.shape[:2])
    near = np.add(tone[2], 6)
    a[body & (r < much), :3] = near
    a[body & (r > 1 - much), :3] = np.subtract(tone[2], 6)
    return Image.fromarray(a)


class Part:
    def __init__(self, sheet):
        self.sheet, self.faces = sheet, []

    def face(self, points, uv, tile, out, normals=None):
        """A convex polygon; `uv` texels in its tile, `out` = a direction it faces."""
        p, uv = np.array(points, float), np.array(uv, float)
        n = next(c for i in range(1, len(p) - 1) if np.linalg.norm(c := np.cross(p[i] - p[0], p[i + 1] - p[0])) > 1e-9)
        flipped = n @ np.array(out, float) < 0
        if flipped:
            p, uv, n = p[::-1], uv[::-1], -n
        n = np.tile(n / np.linalg.norm(n), (len(p), 1)) if normals is None else np.array(normals, float)[::-1 if flipped else 1]
        for i in range(1, len(p) - 1):
            self.faces.append((p[[0, i, i + 1]], uv[[0, i, i + 1]], n[[0, i, i + 1]], tile))

    def tube(self, x, y, stations, tone, sides=12, bands=(), caps=(True, True), paint=None, phase=0.5, squash=1.0):
        """Along z. stations = [(z, r)]; bands = z of dark rings; strip seen unrolled, facet 0 on top."""
        z0, total = stations[0][0], stations[-1][0] - stations[0][0]
        side = 2 * max(r for _, r in stations) * np.tan(np.pi / sides) * PX
        side = max(2, round(side))
        i, img, d = self.sheet.tile(total * PX, side * sides)
        w = img.width
        light = [3 if k == 0 else 2 if c > -0.1 else 1 if c > -0.9 else 0 for k in range(sides) for c in [np.cos(2 * np.pi * k / sides)]]
        for k in range(sides):
            top = k * side
            d.rectangle([0, top, w, top + side - 1], fill=tone[2])
            if light[k] < 2:
                d.rectangle([0, top, w, top + side - 1], fill=tuple((np.add(tone[1], tone[2]) // 2).tolist()) if light[k] else tone[1])
            if light[k] == 3:  # the bright line along the top
                d.line([2, top + side // 2, w - 3, top + side // 2], fill=tone[4])
                d.line([2, top + side // 2 + 1, w - 3, top + side // 2 + 1], fill=tone[3])
        for z in bands:
            c = round((z - z0) * PX)
            d.line([c, 0, c, img.height], fill=tone[0])
            d.line([c + 1, 0, c + 1, img.height], fill=tone[3])
        for c in (0, w - 1):
            d.line([c, 0, c, img.height], fill=tone[0])
        if paint:
            paint(img, d, side)
        img.paste(worn(img, tone))
        ring = [np.pi / 2 - (k + phase - 1) * 2 * np.pi / sides for k in range(sides + 1)]
        at = lambda z, r, a: (x + r / np.cos(np.pi / sides) * np.cos(a), y + squash * r / np.cos(np.pi / sides) * np.sin(a), z)  # noqa: E731
        for (za, ra), (zb, rb) in zip(stations, stations[1:]):
            for k in range(sides):
                a, b = ring[k], ring[k + 1]
                m = (a + b) / 2
                u0, u1 = (za - z0) * PX, (zb - z0) * PX
                if abs(zb - za) < 1e-6:  # a step: the ring's own end texels
                    u0, u1 = (u0, u0 + 1) if u0 < 1 else (u0 - 1, u0)
                out = (np.cos(m), np.sin(m), 0) if abs(zb - za) > 1e-6 else (0, 0, 1 if ra > rb else -1)
                self.face([at(za, ra, a), at(zb, rb, a), at(zb, rb, b), at(za, ra, b)],
                          [(u0, k * side), (u1, k * side), (u1, (k + 1) * side), (u0, (k + 1) * side)], i, out,
                          None if out[2] else [(np.cos(t), np.sin(t), 0) for t in (a, a, b, b)])
        for cap, (z, r), out in zip(caps, (stations[0], stations[-1]), (-1, 1)):
            if cap:
                self.disc(x, y, z, r, tone, out, sides, phase, cap if isinstance(cap, float) else 0, squash)

    def disc(self, x, y, z, r, tone, out, sides=12, phase=0.5, bore=0, squash=1.0):
        size = max(4, round(2.2 * r * PX))
        i, img, d = self.sheet.tile(size, size)
        c, k = (size - 1) / 2, size / (2.2 * r)
        d.rectangle([0, 0, size, size], fill=tone[2])
        d.ellipse([c - r * k, c - r * k, c + r * k, c + r * k], fill=tone[2], outline=tone[3])
        if bore:
            b = bore * k
            d.ellipse([c - b, c - b, c + b, c + b], fill=(14, 14, 16), outline=tone[0])
        ring = [np.pi / 2 - (j + phase) * 2 * np.pi / sides for j in range(sides)]
        q = [(np.cos(a) * r / np.cos(np.pi / sides), np.sin(a) * r / np.cos(np.pi / sides)) for a in ring]
        self.face([(x + a, y + squash * b, z) for a, b in q], [(size / 2 + a * k, size / 2 - b * k) for a, b in q], i, (0, 0, out))

    def loft(self, stations, color, corner=3):
        """Rounded sections along z, one unbroken tile around them, seam underneath.

        stations = [(z, top, bottom, half width, (rx, ry) of the top corners, (rx, ry) of the bottom ones)];
        `color(position, normal)` -> rgba, n x 4, for n x 3 texel centres."""
        arc = np.linspace(0, np.pi / 2, corner + 1)
        rings = []
        for z, top, low, w, (tx, ty), (bx, by) in stations:
            right = [(0, low), *((w - bx + bx * np.sin(a), low + by - by * np.cos(a)) for a in arc),
                     *((w - tx + tx * np.cos(a), top - ty + ty * np.sin(a)) for a in arc), (0, top)]
            rings.append([(x, y, z) for x, y in right] + [(-x, y, z) for x, y in right[-2::-1]])
        g = np.array(rings)
        across = np.diff(g, axis=1)
        v = np.concatenate([[0], np.cumsum(np.linalg.norm(across, axis=2).max(0))]) * PX
        u = (g[:, 0, 2] - g[0, 0, 2]) * PX
        n = np.cross(np.gradient(g, axis=0), np.concatenate([across[:, :1] + across[:, -1:], across[:, 1:] + across[:, :-1], across[:, :1] + across[:, -1:]], 1))
        n /= np.maximum(np.linalg.norm(n, axis=2), 1e-9)[..., None]
        middle = g.mean(1, keepdims=True)
        n *= np.sign(((g - middle) * n).sum(2).sum())
        i, img, _ = self.sheet.tile(u[-1], v[-1])
        w, h = img.size
        tu, tv = np.meshgrid(np.clip(np.arange(w) + 0.5, 0, u[-1]), np.clip(np.arange(h) + 0.5, 0, v[-1]))
        a, b = (np.clip(np.searchsorted(k, t, 'right') - 1, 0, len(k) - 2) for k, t in ((u, tu), (v, tv)))
        fa, fb = ((t - k[c]) / np.maximum(k[c + 1] - k[c], 1e-9) for k, t, c in ((u, tu, a), (v, tv, b)))
        fa, fb = fa[..., None], fb[..., None]
        mix = lambda q: (1 - fa) * ((1 - fb) * q[a, b] + fb * q[a, b + 1]) + fa * ((1 - fb) * q[a + 1, b] + fb * q[a + 1, b + 1])  # noqa: E731
        at, facing = mix(g).reshape(-1, 3), mix(n).reshape(-1, 3)
        facing /= np.maximum(np.linalg.norm(facing, axis=1), 1e-9)[:, None]
        img.paste(Image.fromarray(np.asarray(color(at, facing), np.uint8).reshape(h, w, 4)))
        for j in range(len(g) - 1):
            for k in range(g.shape[1] - 1):
                c = [(j, k), (j + 1, k), (j + 1, k + 1), (j, k + 1)]
                q = np.array([g[e] for e in c])
                if np.linalg.norm(np.cross(q[2] - q[0], q[3] - q[1])) > 1e-7:
                    for t in ((0, 1, 2), (0, 2, 3)):
                        if np.linalg.norm(np.cross(q[t[1]] - q[t[0]], q[t[2]] - q[t[0]])) > 1e-8:
                            self.face(q[list(t)], [(u[c[e][0]], v[c[e][1]]) for e in t], i, sum(n[c[e]] for e in t), [n[c[e]] for e in t])
        for ring, out in ((g[0], -1), (g[-1], 1)):
            lo, hi = ring.min(0), ring.max(0)
            i, img, _ = self.sheet.tile((hi - lo)[0] * PX, (hi - lo)[1] * PX)
            x, y = np.meshgrid(lo[0] + (np.arange(img.width) + 0.5) / PX, hi[1] - (np.arange(img.height) + 0.5) / PX)
            q = np.stack([x, y, np.full_like(x, ring[0, 2])], -1).reshape(-1, 3)
            img.paste(Image.fromarray(np.asarray(color(q, np.tile([0, 0, out], (len(q), 1))), np.uint8).reshape(img.height, img.width, 4)))
            self.face(ring[:-1], [((e[0] - lo[0]) * PX, (hi[1] - e[1]) * PX) for e in ring[:-1]], i, (0, 0, out))

    def slab(self, outline, half, bevel, tone, paint=None, wood=False, x=0.0, left=None, soft=1):
        """A plate cut to `outline` [(z, y)] (any simple polygon), `half` wide each side of x, its long edges bevelled.

        `paint(draw, at, side)` draws on the flat of each side, `at(z, y)` -> texel; `left` also returns holes: boxes of (z, y) cut out."""
        o = np.array(outline, float)
        if np.sum(o[:, 0] * np.roll(o[:, 1], -1) - np.roll(o[:, 0], -1) * o[:, 1]) < 0:
            o = o[::-1]
        inner = inset(o, bevel)
        lo, hi = o.min(0), o.max(0)
        at = lambda z, y: ((z - lo[0]) * PX, (hi[1] - y) * PX)  # noqa: E731
        for side in (-1, 1):
            i, img, d = self.sheet.tile(*((hi - lo) * PX))
            d.rectangle([0, 0, *img.size], fill=tone[2])
            if wood:
                img.paste(grain(img, tone))
            else:
                img.paste(worn(img, tone))
            q = [at(*p) for p in inner]
            for a, b in zip(q, q[1:] + q[:1]):  # lit from above: light line under top edges, dark on the others
                up = (b[0] - a[0]) < -abs(b[1] - a[1]) * 0.4
                n = np.array([b[1] - a[1], a[0] - b[0]]) / max(np.hypot(b[0] - a[0], b[1] - a[1]), 1e-6)
                for depth, t in ((0.5, tone[0]), (1.5, tone[3] if up else tone[1])):
                    d.line([tuple(np.subtract(a, 0.5) - n * -depth), tuple(np.subtract(b, 0.5) - n * -depth)], fill=t)
            if paint:
                paint(d, at, side)
            for z0, y0, z1, y1 in (left or ()) if side < 0 else ():
                a, b = at(z0, y1), at(z1, y0)
                d.rectangle([a[0] - 1, a[1] - 1, b[0], b[1]], outline=tone[0])
                d.line([a[0] - 1, b[1] + 1, b[0], b[1] + 1], fill=tone[3])
                d.rectangle([a[0], a[1], b[0] - 1, b[1] - 1], fill=(0, 0, 0, 0))
            for t in ears(inner):
                self.face([(x + side * half, inner[k][1], inner[k][0]) for k in t], [at(*inner[k]) for k in t], i, (side, 0, 0))
        for a, b, c, e in zip(o, np.roll(o, -1, 0), inner, np.roll(inner, -1, 0)):
            length, n = np.linalg.norm(b - a), np.array([(b - a)[1], -(b - a)[0]]) / np.linalg.norm(b - a)
            flat, slope = half - bevel, bevel * 1.42
            i, img, d = self.sheet.tile(length * PX, 2 * (flat + slope) * PX)
            w, h = img.size
            cut = slope * PX
            base = 3 if n[1] > 0.5 and not wood else 2 if n[1] > -0.3 else 1
            d.rectangle([0, 0, w, h], fill=tone[2])
            if wood:
                img.paste(grain(img, tone))
            elif base != 2:
                d.rectangle([0, 0, w, h], fill=tuple((np.add(tone[2], tone[base]) // 2).tolist()))
            for y in (cut, h - cut - 1):
                d.line([0, y, w, y], fill=tone[3] if n[1] > -0.3 else tone[1])
            for u in (0, w - 1):
                d.line([u, 0, u, h], fill=tone[1])
            u = length * PX
            xs = [(-half, 0, c, e), (-flat, cut, a, b), (flat, h - cut, a, b), (half, h, c, e)]
            for (xa, va, pa, pb), (xb, vb, qa, qb) in zip(xs, xs[1:]):
                self.face([(x + xa, pa[1], pa[0]), (x + xa, pb[1], pb[0]), (x + xb, qb[1], qb[0]), (x + xb, qa[1], qa[0])],
                          [(0, va), (u, va), (u, vb), (0, vb)], i, (np.sign(xa + xb) * 0.7, n[1], n[0]))

    def move(self, start, turn, by=(0, 0, 0)):
        """Turns, then shifts, every face added since `start`."""
        turn = np.array(turn, float)
        for k, (p, uv, n, i) in enumerate(self.faces[start:], start):
            n = n @ turn.T
            self.faces[k] = (p @ turn.T + by, uv, n / np.linalg.norm(n, axis=1)[:, None], i)

    def box(self, lo, hi, tone, inside=False, faces='xXyYzZ'):
        lo, hi = np.array(lo, float), np.array(hi, float)
        for axis in range(3):
            for end, name in ((0, 'xyz'[axis]), (1, 'XYZ'[axis])):
                if name not in faces:
                    continue
                u, v = [(2, 1), (0, 2), (0, 1)][axis]
                i, img, d = self.sheet.tile((hi - lo)[u] * PX, (hi - lo)[v] * PX)
                w, h = img.size
                d.rectangle([0, 0, w, h], fill=tone[3 if name == 'Y' else 1 if name == 'y' else 2])
                if min(w, h) > 3:
                    d.rectangle([0, 0, w - 1, h - 1], outline=tone[0 if inside else 1])
                    if not inside:
                        d.line([1, 1, w - 2, 1], fill=tone[3])
                quad, uv = [], []
                for a, b in ((0, 0), (1, 0), (1, 1), (0, 1)):
                    p = np.zeros(3)
                    p[axis], p[u], p[v] = (lo, hi)[end][axis], (lo, hi)[a][u], (lo, hi)[b][v]
                    quad.append(p)
                    uv.append((a * w, (1 - b) * h))
                out = np.zeros(3)
                out[axis] = (1 if end else -1) * (-1 if inside else 1)
                self.face(quad, uv, i, out)

    def arrays(self, corner, size):
        p = np.array([f[0] for f in self.faces]).reshape(-1, 3)
        n = np.array([f[2] for f in self.faces]).reshape(-1, 3)
        uv = np.array([(f[1] + corner[f[3]]) / size for f in self.faces]).reshape(-1, 2)
        return {'POSITION': p.astype('<f4'), 'NORMAL': n.astype('<f4'), 'TEXCOORD_0': uv.astype('<f4')}


def smooth(keys, z):
    """A curve through (z, value) keys without overshoot."""
    k = np.array(keys, float)
    x, y = k.T
    d = np.diff(y) / np.diff(x)
    m = np.array([d[0], *(0 if a * b <= 0 else 2 * a * b / (a + b) for a, b in zip(d, d[1:])), d[-1]])
    i = np.clip(np.searchsorted(x, z, 'right') - 1, 0, len(x) - 2)
    h = x[i + 1] - x[i]
    t = (z - x[i]) / h
    return y[i] * (1 + 2 * t) * (1 - t) ** 2 + h * m[i] * t * (1 - t) ** 2 + y[i + 1] * t * t * (3 - 2 * t) + h * m[i + 1] * t * t * (t - 1)


def pick(tone, level):
    """level 0..4 -> tone, halves between two"""
    t = np.array(tone, float)
    level = np.clip(np.asarray(level, float), 0, 4)
    low = np.floor(level).astype(int)
    return np.c_[t[low] + (t[np.minimum(low + 1, 4)] - t[low]) * (level - low)[:, None], np.full(len(level), 255)]


def lit(normal):
    """Tone level of a surface lit from above, in half steps."""
    y = normal[:, 1]
    return np.select([y > 0.92, y > 0.55, y > -0.35, y > -0.8], [2.5, 3, 2, 1.5], 1)


def wood(at, normal):
    """Solid grain: a texel's colour comes from its place in the block, so it runs on over every edge."""
    x, y, z = at.T
    v = (np.sin(21 * y + 9 * np.abs(x) + 1.5 * np.sin(1.5 * z + 0.6) + 0.5 * np.sin(4.1 * z)) + 0.55 * np.sin(47 * y + 23 * np.abs(x) + 1.1 * np.sin(2.3 * z + 2))
         + RNG.normal(0, 0.12, len(x)))
    return np.select([v > 1.0, v < -1.25, v < -0.8], [0.5, -1, -0.5], 0) + np.select([normal[:, 1] > 0.6, normal[:, 1] < -0.6], [0.5, -0.5], 0) + 2


def screw(d, at, z, y, tone):
    u, v = map(int, at(z, y))
    d.rectangle([u - 1, v - 1, u + 1, v + 1], fill=tone[1], outline=tone[0])
    d.point([(u - 1, v - 1), (u, v - 1)], fill=tone[4])
    d.point([(u, v)], fill=tone[3])


def groove(d, a, b, tone):
    """A machined line: dark, lit under it."""
    d.line([*a, *b], fill=tone[0])
    k = (1, 0) if abs(a[0] - b[0]) < abs(a[1] - b[1]) else (0, 1)
    d.line([a[0] + k[0], a[1] + k[1], b[0] + k[0], b[1] + k[1]], fill=tone[3])


def inset(o, by):
    """A counterclockwise polygon moved in by `by`."""
    out = []
    for a, b, c in zip(np.roll(o, 1, 0), o, np.roll(o, -1, 0)):
        n1, n2 = (np.array([-(q - p)[1], (q - p)[0]]) / np.linalg.norm(q - p) for p, q in ((a, b), (b, c)))
        m = n1 + n2
        out.append(b + m * by * 2 / max(m @ m, 0.6))
    return np.array(out)


def ears(p):
    """Triangles of a simple counterclockwise polygon."""
    left, out = list(range(len(p))), []
    turn = lambda a, b, c: (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])  # noqa: E731
    while len(left) > 3:
        for k in range(len(left)):
            i, j, m = left[k - 1], left[k], left[(k + 1) % len(left)]
            if turn(p[i], p[j], p[m]) > 1e-12 and not any(
                    turn(p[i], p[j], p[q]) >= 0 and turn(p[j], p[m], p[q]) >= 0 and turn(p[m], p[i], p[q]) >= 0 for q in left if q not in (i, j, m)):
                out.append((i, j, m))
                left.pop(k)
                break
        else:
            raise SystemExit('outline crosses itself')
    return [*out, tuple(left)]


def compact(doc, binary):
    """Drops what no mesh uses any more."""
    kept, moved, data = [], {}, bytearray()
    for prim in (p for m in doc['meshes'] for p in m['primitives']):
        for owner, key in [*((prim['attributes'], k) for k in prim['attributes']), *([(prim, 'indices')] if 'indices' in prim else [])]:
            old = owner[key]
            if old not in moved:
                a = doc['accessors'][old]
                view = doc['bufferViews'][a['bufferView']]
                size = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3, 'VEC4': 4}[a['type']] * {5126: 4, 5125: 4, 5123: 2, 5121: 1}[a['componentType']]
                assert view.get('byteStride', size) == size
                start = view.get('byteOffset', 0) + a.get('byteOffset', 0)
                data.extend(b'\0' * (-len(data) % 4))
                kept.append(({**a, 'bufferView': len(kept), 'byteOffset': 0},
                             {**view, 'byteOffset': len(data), 'byteLength': size * a['count']}))
                data.extend(binary[start:start + size * a['count']])
                moved[old] = len(kept) - 1
            owner[key] = moved[old]
    doc['accessors'], doc['bufferViews'] = map(list, zip(*kept))
    doc['buffers'][0]['byteLength'] = len(data)
    return data


def install(out, gun, sheet, made, prepare=None):
    """Puts the parts on the gun's nodes of the same names, their sheet beside them."""
    path = f'assets/wfntm/models/{gun}.glb'
    doc, binary = glb_pivot.load(PACK / path)
    if prepare:
        prepare(doc)
    image, corner = sheet.pack()
    place = f'textures/sketchfab/{gun}_body.png'
    for file in (out / path, out / 'assets/wfntm' / place):
        file.parent.mkdir(parents=True, exist_ok=True)
    image.save(out / 'assets/wfntm' / place)
    slot = {n.get('name'): n for n in doc['nodes']}
    material = next((i for i, m in enumerate(doc['materials']) if m.get('name') == 'body'), None)
    if material is None:
        doc['images'].append({'uri': f'../{place}', 'mimeType': 'image/png', 'extras': {'resourceLocation': f'wfntm:{place}'}})
        doc['textures'].append({**doc['textures'][0], 'source': len(doc['images']) - 1})
        doc['materials'].append({'name': 'body', 'alphaMode': 'MASK', 'alphaCutoff': 0.5, 'pbrMetallicRoughness': {
            'baseColorTexture': {'index': len(doc['textures']) - 1}, 'metallicFactor': 0.0, 'roughnessFactor': 1.0}})
        material = len(doc['materials']) - 1
    for node, part in made.items():
        mesh = {'name': node, 'primitives': [{'attributes': attributes(doc, binary, part.arrays(corner, image.size)), 'material': material}]}
        if 'mesh' in slot[node]:
            doc['meshes'][slot[node]['mesh']] = mesh
        else:
            doc['meshes'].append(mesh)
            slot[node]['mesh'] = len(doc['meshes']) - 1
    glb_pivot.save(out / path, doc, compact(doc, binary))
    print(gun, image.size, {n: len(p.faces) for n, p in made.items()}, sum(len(p.faces) for p in made.values()))


def separate(out, sheet, place, models):
    """Models of their own on one sheet: name -> (part, other nodes, root's name and extras)."""
    image, corner = sheet.pack()
    file = out / f'assets/wfntm/textures/sketchfab/{place}.png'
    file.parent.mkdir(parents=True, exist_ok=True)
    image.save(file)
    where = f'textures/sketchfab/{place}.png'
    for name, (part, others, root) in models.items():
        nodes = [{'name': 'body', 'mesh': 0}, *others]
        nodes.append({**root, 'children': list(range(len(nodes)))})
        doc, binary = {
            'asset': {'version': '2.0'}, 'scene': 0, 'scenes': [{'nodes': [len(nodes) - 1]}], 'nodes': nodes, 'buffers': [{'byteLength': 0}],
            'bufferViews': [], 'accessors': [], 'samplers': [{'magFilter': 9728, 'minFilter': 9728}], 'textures': [{'source': 0, 'sampler': 0}],
            'images': [{'uri': f'../{where}', 'mimeType': 'image/png', 'extras': {'resourceLocation': f'wfntm:{where}'}}],
            'materials': [{'name': 'body', 'alphaMode': 'MASK', 'alphaCutoff': 0.5, 'pbrMetallicRoughness': {
                'baseColorTexture': {'index': 0}, 'metallicFactor': 0.0, 'roughnessFactor': 1.0}}]}, bytearray()
        doc['meshes'] = [{'name': name, 'primitives': [{'attributes': attributes(doc, binary, part.arrays(corner, image.size)), 'material': 0}]}]
        (out / 'assets/wfntm/models').mkdir(parents=True, exist_ok=True)
        glb_pivot.save(out / f'assets/wfntm/models/{name}.glb', doc, binary)
        print(name, image.size, len(part.faces))
