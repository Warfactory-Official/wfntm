#!/usr/bin/env python3
"""The extended title intro as Fusion comps for a video: title_intro.py's layers with their keyframes, laid out in rows.

title_video.py <wfcore assets dir> <project folder>
Writes <folder>/Images/*.png, <folder>/Comps/<track>.comp (imported onto Images/blank.mov on that track) and prints the tracks.
"""
import math
import shutil
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image

import title_intro as t

SCALE = 1400 / 1610                 # of the media kit's 1080p version
SIZE = (1920, 1080)
FRAMES = 336
CENTRE = (t.CANVAS[0] / 2, t.CANVAS[1] / 2)
NUM = "%.7g"


class ChainOnly(t.Player):
    """The resting chain on clear canvas."""
    def __init__(self, assets):
        super().__init__(assets)
        self.scale, self.left, self.top = 1, 0, 0

    def still(self, below):
        w, h, ground = t.W, t.H, t.g.GROUND
        (t.W, t.H), layers = t.CANVAS, self.logo["layers"]
        try:
            shots = []
            for t.g.GROUND in ((0, 0, 0), (255, 255, 255)):       # alpha from what shows through
                self.logo["layers"] = []
                under = self.chain["under"]
                n = len(self.chain["beads"][0])
                self.chain["under"] = under if not below else [i for i in range(n) if i not in under]
                shots.append(np.asarray(self.frame(10 ** 6)).astype(float))
                self.chain["under"] = under
        finally:
            t.W, t.H, t.g.GROUND, self.logo["layers"] = w, h, ground, layers
        alpha = 1 - (shots[1] - shots[0]).mean(-1) / 255
        rgb = shots[0] / np.maximum(alpha, 1e-3)[..., None]
        return Image.fromarray(np.dstack([rgb.clip(0, 255), alpha * 255]).round().astype("uint8"), "RGBA")


def thinned(values):
    """{frame: value} without the keys a straight line between their neighbours already gives."""
    keys, start = {0: values[0]}, 0
    for f in range(1, len(values) - 1):
        a, b = values[start], values[f + 1]
        if any(abs(a + (b - a) * (k - start) / (f + 1 - start) - values[k]) > 1e-6 for k in range(start + 1, f + 1)):
            keys[f] = values[f]
            start = f
    keys[len(values) - 1] = values[-1]
    return keys


class Comp:
    def __init__(self, length):
        self.length, self.tools, self.column = length, [], 0
        self.add("Empty", "Background", (0, 0), {"Width": SIZE[0], "Height": SIZE[1], "UseFrameFormatSettings": 0,
                                                 "TopLeftAlpha": 0, "GlobalOut": length - 1})
        self.last = "Empty"

    def add(self, name, kind, at, inputs, extra=""):
        body = " ".join(f'["{k}"] = Input {{ {v if isinstance(v, str) else "Value = " + NUM % v} }},' for k, v in inputs.items())
        self.tools.append(f"{name} = {kind} {{ {extra} NameSet = true, Inputs = {{ {body} }}, "
                          f"ViewInfo = OperatorInfo {{ Pos = {{ {at[0] * 110}, {at[1] * 49.5} }} }} }},")

    def value(self, name, values):
        """Input for a value per frame."""
        if max(values) - min(values) < 1e-7:
            return values[0]
        keys = " ".join(f"[{f}] = {{ {NUM % v}, Flags = {{ Linear = true }} }}," for f, v in thinned(values).items())
        self.tools.append(f"{name} = BezierSpline {{ NameSet = true, KeyFrames = {{ {keys} }} }},")
        return f'SourceOp = "{name}", Source = "Value"'

    def layer(self, name, image, centre, angle, size, blend):
        """size: per frame (x, y) scale of the image."""
        self.column += 1
        at = self.column
        self.add(name + "Image", "Loader", (at, -4 if at % 2 else -3), {"Clip1.PNGFormat.PostMultiply": 1.}, extra=
                 f'Clips = {{ Clip {{ ID = "Clip1", Filename = "{image}", FormatID = "PNGFormat", StartFrame = -1, '
                 f'LengthSetManually = true, TrimIn = 0, TrimOut = 0, ExtendFirst = 0, ExtendLast = 0, Loop = 1, AspectMode = 0, '
                 f'Depth = 0, TimeCode = 0, GlobalStart = 0, GlobalEnd = {self.length - 1} }} }},')
        source, inputs = name + "Image", {}
        x, y = zip(*size)
        if max(abs(a - b) for a, b in size) < 2e-3:
            inputs["Size"] = self.value(name + "Size", x)
        else:
            source = name + "Shape"
            self.add(source, "Transform", (at, -2), {"UseSizeAndAspect": 0, "XSize": self.value(name + "Width", x),
                     "YSize": self.value(name + "Height", y), "Input": f'SourceOp = "{name}Image", Source = "Output"'})
        px, py = [c[0] / SIZE[0] for c in centre], [1 - c[1] / SIZE[1] for c in centre]
        if max(px) - min(px) < 1e-7 and max(py) - min(py) < 1e-7:
            inputs["Center"] = f"Value = {{ {NUM % px[0]}, {NUM % py[0]} }}"
        else:
            def part(v):
                return v if isinstance(v, str) else "Value = " + NUM % v
            self.tools.append(f"{name}Path = XYPath {{ ShowKeyPoints = false, NameSet = true, Inputs = {{ X = Input {{ "
                              f"{part(self.value(name + 'X', px))} }}, Y = Input {{ {part(self.value(name + 'Y', py))} }} }} }},")
            inputs["Center"] = f'SourceOp = "{name}Path", Source = "Value"'
        self.add(name, "Merge", (at, 0), {"Background": f'SourceOp = "{self.last}", Source = "Output"',
                 "Foreground": f'SourceOp = "{source}", Source = "Output"', **inputs, "Angle": self.value(name + "Turn", angle),
                 "Blend": self.value(name + "Fade", blend), "PerformDepthMerge": 0})
        self.last = name

    def write(self, path):
        self.add("MediaOut1", "MediaOut", (self.column + 1, 0), {"Index": 'Value = "0"',
                 "Input": f'SourceOp = "{self.last}", Source = "Output"'})
        path.write_text(f"Composition {{ CurrentTime = 0, RenderRange = {{ 0, {self.length - 1} }}, GlobalRange = {{ 0, "
                        f"{self.length - 1} }}, HiQ = true, Tools = ordered() {{\n" + "\n".join(self.tools) + "\n}, }\n")


def main(assets, folder):
    images, comps = folder / "Images", folder / "Comps"
    images.mkdir(parents=True, exist_ok=True)
    comps.mkdir(exist_ok=True)
    player = ChainOnly(assets)
    logo = player.logo
    px, py = logo["pivot"]
    for layer in logo["layers"]:                      # as in the menu: gears go on past the last frame
        ride = layer.get("orbit"), layer.get("turn")
        for f in range(t.FRAMES, FRAMES):
            turned = logo["carrier_deg_per_s"] / logo["fps"]
            x, y = layer["pos"][-1]
            c, s = math.cos(math.radians(turned)), math.sin(math.radians(turned))
            layer["pos"] = layer["pos"] + [[px + (x - px) * c - (y - py) * s, py + (x - px) * s + (y - py) * c] if ride[0] else [x, y]]
            layer["rot"] = layer["rot"] + [layer["rot"][-1] + turned * (ride[1] or 0)]
            layer["scale"] = layer["scale"] + [layer["scale"][-1]]
            layer["opacity"] = layer["opacity"] + [layer["opacity"][-1]]
    for name, below in (("chain_under", True), ("chain_over", False)):
        player.still(below).save(images / f"{name}.png")
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", f"color=black@0:s={SIZE[0]}x{SIZE[1]}:r=60,format=yuva444p10le",
                    "-frames:v", str(FRAMES), "-c:v", "prores_ks", "-profile:v", "4444", images / "blank.mov"], check=True)

    def place(x, y):
        return SIZE[0] / 2 + (x - CENTRE[0]) * SCALE, SIZE[1] / 2 + (y - CENTRE[1]) * SCALE

    def chain(comp, name, first):
        comp.layer(name.title().replace("_", ""), images / f"{name}.png",
                   [place(CENTRE[0] + t.jolt(f)[0], CENTRE[1] + t.jolt(f)[1]) for f in range(first, first + comp.length)],
                   [0] * comp.length, [(SCALE, SCALE)] * comp.length, [1] * comp.length)

    kinds = {"ntm_spark": "Sparks", "ntm_mist": "Mist", "ntm_splash": "Splashes", "ntm_drop": "Drops"}
    tracks = {}
    for layer in logo["layers"]:
        name = layer["texture"]
        track = kinds.get(name) or ("Sign" if name.startswith(("ntm_sign", "ntm_goo_sign")) else "Logo")
        tracks.setdefault(track, []).append(layer)
    order = ["Logo", "Sign", "Sparks", "Mist", "Splashes", "Drops"]
    for track in order:
        layers = tracks[track]
        shown = [f for l in layers for f in range(t.BASE, FRAMES) if l["opacity"][f] > 0]
        first, end = max(t.BASE, min(shown) - 1), min(FRAMES, max(shown) + 2)
        comp = Comp(end - first)
        for i, l in enumerate(layers, 1):
            name = l["texture"]
            source = images / f"{name}.png"
            if not source.exists() or track not in kinds.values():
                own = t.OUT / f"textures/gui/title/intro/{name}.png"
                shutil.copy(own if own.exists() else assets / f"textures/gui/title/{'logo' if name.startswith('gear') else 'intro'}/{name}.png", source)
            w, h = Image.open(source).size
            centre, angle, size = [], [], []
            for f in range(first, end):
                (x, y), (sx, sy), rot = l["pos"][f], l["scale"][f], l["rot"][f]
                c, s = math.cos(math.radians(rot)), math.sin(math.radians(rot))
                dx, dy = (CENTRE[0] - l["anchor"][0]) * sx, (CENTRE[1] - l["anchor"][1]) * sy
                centre.append(place(x + dx * c - dy * s, y + dx * s + dy * c))
                angle.append(-rot)
                size.append((t.CANVAS[0] * sx * SCALE / w, t.CANVAS[1] * sy * SCALE / h))
            if name == "tag":
                chain(comp, "chain_under", first)
            label = f"{track.rstrip('s').replace('Splashe', 'Splash')}{i}" if track in kinds.values() else name.removeprefix("ntm_").title().replace("_", "")
            comp.layer(label, source, centre, angle, size, l["opacity"][first:end])
        comp.write(comps / f"{track}.comp")
        print(track, first, end, len(layers))
    comp = Comp(FRAMES - t.BASE)
    chain(comp, "chain_over", t.BASE)
    comp.write(comps / "Chain.comp")
    print("Chain", t.BASE, FRAMES, 1)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*map(Path, sys.argv[1:]))
