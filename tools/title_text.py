"""Lettering in the style of the Warfactory 2 logo's "Factory": brushed steel, black outline, red sides."""
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy.ndimage import distance_transform_edt, gaussian_filter, map_coordinates

# Measured on factory.png; px at its size, where the font is 420 px.
FONT = 420
OUTLINE, BEVEL, SIDE = 15, 11, (23, 27)
TRACKING = 17
FINE = 3
# Bevel colour by the way it faces: right, down, left, up.
BEVELS = np.array([[126, 108, 100], [92, 97, 110], [101, 106, 117], [186, 191, 203.]])
SIDES = np.array([[142, 38, 32], [84, 28, 27], [70, 26, 26], [70, 26, 26.]])


def by_facing(table, nx, ny):
    """Blend of a right/down/left/up table by an edge's direction."""
    w = np.stack([np.clip(nx, 0, 1), np.clip(ny, 0, 1), np.clip(-nx, 0, 1), np.clip(-ny, 0, 1)], -1) ** 2
    return w @ table / np.maximum(w.sum(-1, keepdims=True), 1e-6)


def outward(mask, soft):
    """Unit direction away from the mask's inside."""
    d = gaussian_filter(distance_transform_edt(mask) - distance_transform_edt(~mask), soft)
    gy, gx = np.gradient(d)
    n = np.maximum(np.hypot(gx, gy), 1e-6)
    return -gx / n, -gy / n


def lettering(text, font_file, steel_file, size, noise, light=1.):
    """RGBA floats 0..1 of the whole letters, face mask, and where the text's own top left is in them.

    size: font px. light: brightness of the faces ("Factory" goes from 1 at the F to .62 at the y).
    """
    k = size / FONT * FINE
    # outline and sides thin out slower than the letters: still visible on small text
    k_edge = k * (FONT / size) ** .35
    font = ImageFont.truetype(str(font_file), round(size * FINE))
    x0, y0, x1, y1 = font.getbbox(text)
    gap = TRACKING * k
    x1 += round(gap * (len(text) - 1))
    pad = round((OUTLINE + max(SIDE) + 30) * k_edge)
    shape = (y1 - y0 + 2 * pad, x1 - x0 + 2 * pad)
    shape = tuple(-(-n // FINE) * FINE for n in shape)
    im = Image.new("L", shape[::-1])
    draw = ImageDraw.Draw(im)
    for i, letter in enumerate(text):
        draw.text((pad - x0 + font.getlength(text[:i]) + gap * i, pad - y0), letter, font=font, fill=255)
    face = np.asarray(im) > 127

    inside = distance_transform_edt(face)
    plate = distance_transform_edt(~face) <= OUTLINE * k_edge

    # sides: the plate swept along SIDE; every pixel takes the plate edge it slid from
    dx, dy = SIDE[0] * k_edge, SIDE[1] * k_edge
    steps = int(max(dx, dy))
    yy, xx = np.mgrid[:shape[0], :shape[1]]
    sx, sy, depth = np.zeros(shape, int), np.zeros(shape, int), np.full(shape, -1.)
    for i in range(1, steps + 1):
        t = i / steps
        ys, xs = np.clip(yy - round(dy * t), 0, shape[0] - 1), np.clip(xx - round(dx * t), 0, shape[1] - 1)
        hit = (depth < 0) & ~plate & plate[ys, xs]
        sx[hit], sy[hit], depth[hit] = xs[hit], ys[hit], t
    side = depth >= 0
    nx, ny = outward(plate, 2.5 * k)
    rgb = by_facing(SIDES, nx[sy, sx], ny[sy, sx])
    rgb *= (.80 + .25 * np.clip(depth, 0, 1))[..., None]
    rgb *= (1 + .10 * noise(shape, 60 * k, 5, 3))[..., None]
    fleck = np.clip((noise(shape, 11 * k, 6, 4) - .95) * 5, 0, .5)
    rgb += (np.array([140, 118, 112]) - rgb) * fleck[..., None]

    # outline
    rgb[plate] = (17, 17, 17)
    under = gaussian_filter(face.astype(float), 5 * k)
    rgb[plate] *= (1 - .45 * under[plate])[..., None]

    # face and bevel
    steel = np.asarray(Image.open(steel_file).convert("L")).astype(float)
    grain = steel / gaussian_filter(steel, 24, mode="wrap")
    grain = map_coordinates(grain, (yy * 2.2 / k % steel.shape[0], xx * .9 / k % steel.shape[1]), order=1, mode="grid-wrap")
    nx, ny = outward(face, .8 * k)
    width = BEVEL * k
    slope = np.clip((width - inside) / (1.2 * FINE) + .5, 0, 1)
    flat = np.array([176, 179, 191]) * light * (1 + .06 * noise(shape, 220 * k, 7, 2))[..., None]
    metal = flat + (by_facing(BEVELS, nx, ny) * (.72 + .28 * light) - flat) * slope[..., None]
    metal *= np.clip(1 + (grain - 1) * .38, .8, 1.25)[..., None]
    crest = np.exp(-((inside - width) / (.9 * FINE)) ** 2) * np.clip(-ny * .7 - nx * .5, 0, 1)
    metal += 45 * crest[..., None]
    rgb[face] = metal[face]

    solid = plate | side
    # soft shadow like the other layers'
    shadow = np.roll(gaussian_filter(solid.astype(float), 9 * k_edge), (round(8 * k_edge), round(6 * k_edge)), (0, 1)) * .55
    alpha = np.where(solid, 1, shadow)
    rgb = np.where(solid[..., None], rgb, 0)

    def shrink(a):
        return a.reshape(shape[0] // FINE, FINE, shape[1] // FINE, FINE, -1).mean((1, 3))
    alpha = shrink(alpha)
    rgb = shrink(rgb * np.where(solid, 1, shadow)[..., None]) / np.maximum(alpha, 1e-6)
    return np.dstack([np.clip(rgb / 255, 0, 1), alpha]), shrink(face.astype(float))[..., 0], pad / FINE
