"""Radiation hazard sign with a word on it, in the style of the Warfactory 2 logo: black rim, red sides, brushed metal."""
import math

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy.ndimage import distance_transform_edt, gaussian_filter, map_coordinates

FINE = 2
# Sides fall this way, as on factory.png.
SIDE = (17, 21)
# Colours by the way an edge faces: right, down, left, up.
SIDES = np.array([[142, 38, 32], [84, 28, 27], [70, 26, 26], [70, 26, 26.]])
RIM = np.array([[40, 36, 35], [22, 22, 24], [58, 60, 64], [104, 107, 114.]])
INK = np.array([[52, 44, 38], [30, 28, 28], [72, 72, 74], [150, 146, 138.]])
YELLOW = np.array([232, 176, 22.])
BLACK = np.array([21, 21, 22.])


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


def sign(text, font_file, steel_file, width, angle, noise):
    """RGBA floats 0..1, the flat front's mask, the word's mask, and the triangle's centre in them.

    width: px of the yellow triangle's base. angle: degrees clockwise.
    """
    w = width * FINE
    tall, border = w * .93, w * .092
    n = -(-round(1.62 * w) // FINE) * FINE
    c = n / 2
    t = math.radians(angle)
    cos, sin = math.cos(t), math.sin(t)

    def turn(x, y):
        return c + x * cos - y * sin, c + x * sin + y * cos

    im = Image.new("L", (n, n))
    base = tall * .38
    ImageDraw.Draw(im).polygon([turn(0, base - tall), turn(w / 2, base), turn(-w / 2, base)], fill=255)
    panel = np.asarray(im) > 127

    # word: fills the triangle's wide lower part
    font = ImageFont.truetype(str(font_file), round(w * .37))
    gap = w * .018
    x0, y0, x1, y1 = font.getbbox(text)
    x1 += gap * (len(text) - 1)
    flat = Image.new("L", (n, n))
    draw = ImageDraw.Draw(flat)
    for i, letter in enumerate(text):
        draw.text((c - (x0 + x1) / 2 + font.getlength(text[:i]) + gap * i, c + base - w * .058 - y1), letter, font=font,
                  fill=255, stroke_width=round(w * .0035), stroke_fill=255)
    word = np.asarray(flat.rotate(-angle, Image.BICUBIC, center=(c, c))) > 127

    away = distance_transform_edt(~panel)
    plate = away <= border
    yy, xx = np.mgrid[:n, :n]

    # sides: the plate swept along SIDE; every pixel takes the plate edge it slid from
    dx, dy = SIDE[0] * FINE, SIDE[1] * FINE
    sx, sy, depth = np.zeros((n, n), int), np.zeros((n, n), int), np.full((n, n), -1.)
    for i in range(1, max(dx, dy) + 1):
        k = i / max(dx, dy)
        ys, xs = np.clip(yy - round(dy * k), 0, n - 1), np.clip(xx - round(dx * k), 0, n - 1)
        hit = (depth < 0) & ~plate & plate[ys, xs]
        sx[hit], sy[hit], depth[hit] = xs[hit], ys[hit], k
    side = depth >= 0
    px, py = outward(plate, 2 * FINE)
    rgb = by_facing(SIDES, px[sy, sx], py[sy, sx]) * (.80 + .25 * np.clip(depth, 0, 1))[..., None]
    rgb *= (1 + .10 * noise((n, n), 60 * FINE, 5, 3))[..., None]
    fleck = np.clip((noise((n, n), 11 * FINE, 6, 4) - .95) * 5, 0, .5)
    rgb += (np.array([140, 118, 112]) - rgb) * fleck[..., None]

    # brushed grain along the sign's own base
    steel = np.asarray(Image.open(steel_file).convert("L")).astype(float)
    grain = steel / gaussian_filter(steel, 24, mode="wrap")
    u, v = ((xx - c) * cos + (yy - c) * sin) / FINE, ((yy - c) * cos - (xx - c) * sin) / FINE
    grain = map_coordinates(grain, (v * 2.4 % steel.shape[0], u * .9 % steel.shape[1]), order=1, mode="grid-wrap") - 1

    def bevel(inside, size, table, nx, ny, flat_colour):
        slope = np.clip((size * FINE - inside) / (1.2 * FINE) + .5, 0, 1)
        return flat_colour + (by_facing(table, nx, ny) - flat_colour) * slope[..., None]

    # black rim, lit on its outer edge
    rim = bevel(distance_transform_edt(plate), 6, RIM, px, py, BLACK + 5)
    rim *= (1 + .28 * grain)[..., None]
    # yellow enamel: light falls off from the top left, grime and chips along the rim
    into = distance_transform_edt(panel) / FINE
    fall = np.clip(1.06 - .30 * ((xx - c) * .5 + (yy - c)) / n, .8, 1.2)
    worn = noise((n, n), 26 * FINE, 8, 5, .6)
    dirt = np.clip(1 - into / 34, 0, 1) * np.clip(.45 + .5 * worn, 0, 1) + np.clip(worn - .75, 0, 1) * .45
    enamel = YELLOW * (fall * (1 + .17 * grain))[..., None]
    enamel += (np.array([92, 62, 20]) - enamel) * np.clip(dirt, 0, .75)[..., None]
    chip = np.clip((noise((n, n), 13 * FINE, 9, 4) + .55 * np.clip(1 - into / 12, 0, 1) - 1.12) * 9, 0, .85)
    enamel += (np.array([128, 126, 122]) * (1 + .5 * grain)[..., None] - enamel) * chip[..., None]
    # the rim stands over the panel: shadow from the top left
    cast = gaussian_filter(np.roll(~panel, (4 * FINE, 3 * FINE), (0, 1)).astype(float), 2.5 * FINE)
    lettershade = gaussian_filter(np.roll(word, (4 * FINE, 3 * FINE), (0, 1)).astype(float), 2 * FINE)
    enamel *= (1 - .55 * np.maximum(cast, lettershade))[..., None]
    # raised black word
    nx, ny = outward(word, .8 * FINE)
    ink = bevel(distance_transform_edt(word), 4, INK, nx, ny, BLACK) * (1 + .3 * grain)[..., None]

    rgb[plate] = rim[plate]
    rgb[panel] = enamel[panel]
    rgb[word] = ink[word]

    solid = plate | side
    shadow = np.roll(gaussian_filter(solid.astype(float), 10 * FINE), (9 * FINE, 7 * FINE), (0, 1)) * .6
    alpha = np.where(solid, 1, shadow)

    def shrink(a):
        return a.reshape(n // FINE, FINE, n // FINE, FINE, -1).mean((1, 3))
    small = shrink(alpha)
    colour = shrink(np.where(solid[..., None], rgb, 0) * alpha[..., None]) / np.maximum(small, 1e-6)
    return (np.dstack([np.clip(colour / 255, 0, 1), small]), shrink(plate.astype(float))[..., 0],
            shrink(word.astype(float))[..., 0], c / FINE)
