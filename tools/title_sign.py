"""Radiation hazard sign with a word on it, in the style of the Warfactory 2 logo: red sides, brushed metal."""
import math

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy.ndimage import distance_transform_edt, gaussian_filter, map_coordinates

FINE = 2
# Sides fall this way, as on factory.png.
SIDE = (17, 21)
# Colours by the way an edge faces: right, down, left, up.
SIDES = np.array([[142, 38, 32], [84, 28, 27], [70, 26, 26], [70, 26, 26.]])
EDGE = np.array([[150, 104, 16], [104, 72, 12], [214, 170, 58], [255, 226, 120.]])
YELLOW = np.array([232, 176, 22.])
PAINT = np.array([30, 27, 24.])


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
    """RGBA floats 0..1, the flat front's mask, the word's mask, and the diamond's centre in them.

    width: px from corner to corner, if the corners were sharp. angle: degrees clockwise.
    """
    w = width * FINE
    corner = w * .075
    n = -(-round(1.25 * w) // FINE) * FINE
    c = n / 2
    t = math.radians(angle)
    cos, sin = math.cos(t), math.sin(t)

    def turn(x, y):
        return c + x * cos - y * sin, c + x * sin + y * cos

    im = Image.new("L", (n, n))
    r = w / 2 - corner * math.sqrt(2)
    ImageDraw.Draw(im).polygon([turn(0, -r), turn(r, 0), turn(0, r), turn(-r, 0)], fill=255)
    plate = distance_transform_edt(np.asarray(im) < 128) <= corner

    # word: as large as the diamond takes, so its width and height together are fixed
    x0, y0, x1, y1 = ImageFont.truetype(str(font_file), 1000).getbbox(text)
    size = 1000 * w * .815 / (x1 - x0 + y1 - y0)
    font = ImageFont.truetype(str(font_file), round(size))
    x0, y0, x1, y1 = font.getbbox(text)
    flat = Image.new("L", (n, n))
    draw = ImageDraw.Draw(flat)
    draw.text((c - (x0 + x1) / 2, c - (y0 + y1) / 2), text, font=font, fill=255)
    word = np.asarray(flat.rotate(-angle, Image.BICUBIC, center=(c, c))) > 127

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

    # yellow enamel: light falls off from the top left, grime and chips along the edge
    inside = distance_transform_edt(plate)
    into = inside / FINE
    fall = np.clip(1.06 - .30 * ((xx - c) * .5 + (yy - c)) / n, .8, 1.2)
    worn = noise((n, n), 26 * FINE, 8, 5, .6)
    dirt = np.clip(1 - into / 30, 0, 1) * np.clip(.30 + .5 * worn, 0, 1) + np.clip(worn - .75, 0, 1) * .45
    enamel = YELLOW * (fall * (1 + .13 * grain))[..., None]
    enamel += (np.array([92, 62, 20]) - enamel) * np.clip(dirt, 0, .7)[..., None]
    chip = np.clip((noise((n, n), 13 * FINE, 9, 4) + .55 * np.clip(1 - into / 12, 0, 1) - 1.12) * 9, 0, .85)
    enamel += (np.array([128, 126, 122]) * (1 + .5 * grain)[..., None] - enamel) * chip[..., None]
    # black paint, flat on the metal: sun-faded, rubbed along the brushing, flaked in spots
    line = (into > width * .026) & (into < width * .058)
    paint = gaussian_filter((word | line).astype(float), .5 * FINE)
    fade = .88 + .15 * noise((n, n), 70 * FINE, 10, 3)
    rub = 1.1 * np.clip(-grain - .05, 0, 1) + .55 * np.clip(noise((n, n), 20 * FINE, 11, 5, .65) - .15, 0, 1)
    flake = np.clip((noise((n, n), 9 * FINE, 12, 4, .6) - .78) * 6, 0, 1)
    paint *= np.clip(fade - rub, .30, .94) * (1 - .8 * flake) * (1 - chip)
    enamel += (PAINT * fall[..., None] - enamel) * paint[..., None]
    rgb[plate] = bevel(inside, 5, EDGE, px, py, enamel)[plate]

    solid = plate | side
    shadow = np.roll(gaussian_filter(solid.astype(float), 10 * FINE), (9 * FINE, 7 * FINE), (0, 1)) * .6
    alpha = np.where(solid, 1, shadow)

    def shrink(a):
        return a.reshape(n // FINE, FINE, n // FINE, FINE, -1).mean((1, 3))
    small = shrink(alpha)
    colour = shrink(np.where(solid[..., None], rgb, 0) * alpha[..., None]) / np.maximum(small, 1e-6)
    return (np.dstack([np.clip(colour / 255, 0, 1), small]), shrink(plate.astype(float))[..., 0],
            shrink(word.astype(float))[..., 0], c / FINE)
