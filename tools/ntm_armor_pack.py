"""NTM armour -> MineAssault pack `wfntm_armor` (src/main/resources/mineassault_packs/wfntm_armor) + NTM value maps for
the pack's item ids (src/main/resources/data/wfntm/value_maps/patches/hbm/item).

usage: python3 tools/ntm_armor_pack.py <NTM-Continuum>/versions/1.21.1-neoforge/build/resources/main <dump.json>
dump: gametest ArmourDumpGameTests (-Dwfntm.armourDump=<file>).
"""
import json
import math
import shutil
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / "src/main/resources/mineassault_packs/wfntm_armor"
PATCHES = ROOT / "src/main/resources/data/wfntm/value_maps/patches/hbm/item"
NS = "wfntm"

SLOT = {"helmet": "head", "chestplate": "chest", "leggings": "legs", "boots": "feet"}
# Kept as NTM items: respirator hoods / masks (NTM filter mechanics, bridged by NtmRespiration), fluid-fuelled suits and
# flight gear (no wflib fluid-fuel exo / flight yet), head accessories.
KEEP = {"hazmat_helmet", "hazmat_helmet_red", "hazmat_helmet_grey", "hazmat_paa_helmet", "liquidator_helmet",
        "gas_mask", "gas_mask_m65", "gas_mask_mono", "gas_mask_olde", "mask_rag", "mask_piss", "goggles",
        "ashglasses", "nossy_hat", "no9", "mask_of_infamy", "bj_plate_jetpack"}
KEEP_PREFIX = ("jetpack_", "wings_", "steamsuit_", "dieselsuit_")

# worn model -> (obj, texture dir, head group, body group, foot suffix, piece textures, extra parts)
# extra part: (slot, group, bone, texture, mode)
OBJ = {
    "t51": ("t51", "textures/models/armor", "Helmet", "Chest", "Boot",
            ("t51_helmet", "t51_chest", "t51_arm", "t51_leg"), []),
    "bj": ("bj", "textures/armor", "Head", "Body", "Foot", ("bj_eyepatch", "bj_chest", "bj_arm", "bj_leg"), []),
    "dns": ("dnt", "textures/armor", "Head", "Body", "Boot", ("dnt_helmet", "dnt_chest", "dnt_arm", "dnt_leg"), []),
    "bismuth": ("bismuth", "textures/armor", "Head", "Body", "Foot", ("bismuth",) * 4, []),
    "ajr": ("ajr", "textures/armor", "Head", "Body", "Boot", ("ajr_helmet", "ajr_chest", "ajr_arm", "ajr_leg"), []),
    "ajro": ("ajr", "textures/armor", "Head", "Body", "Boot", ("ajro_helmet", "ajro_chest", "ajro_arm", "ajro_leg"),
             []),
    "hev": ("hev", "textures/armor", "Head", "Body", "Foot", ("hev_helmet", "hev_chest", "hev_arm", "hev_leg"), []),
    "fau": ("fau", "textures/armor", "Head", "Body", "Boot", ("fau_helmet", "fau_chest", "fau_arm", "fau_leg"),
            [("chestplate", "Cassette", "body", "fau_cassette", "blend")]),
    "trenchmaster": ("trenchmaster", "textures/armor", "Helmet", "Chest", "Boot",
                     ("trenchmaster_helmet", "trenchmaster_chest", "trenchmaster_arm", "trenchmaster_leg"),
                     [("helmet", "Light", "head", "trenchmaster_helmet", "glow")]),
    "taurun": ("taurun", "textures/armor", "Helmet", "Chest", "Boot",
               ("taurun_helmet", "taurun_chest", "taurun_arm", "taurun_leg"), []),
    "envsuit": ("envsuit", "textures/armor", "Helmet", "Chest", "Foot",
                ("envsuit_helmet", "envsuit_chest", "envsuit_arm", "envsuit_leg"),
                [("helmet", "Lamps", "head", "../models/misc/white", "glow")]),
    "rpa": ("remnant", "textures/armor", "Head", "Body", "Boot", ("rpa_helmet", "rpa_chest", "rpa_arm", "rpa_leg"),
            [("chestplate", "Glow", "body", "rpa_chest", "glow"), ("chestplate", "Fan", "body", "rpa_chest", "cut")]),
    "ncrpa": ("ncrpa", "textures/armor", "Helmet", "Chest", "Boot",
              ("ncrpa_helmet", "ncrpa_chest", "ncrpa_arm", "ncrpa_leg"),
              [("helmet", "Eyes", "head", "ncrpa_helmet", "glow")]),
}
# glass visors drawn translucent by NTM
BLEND = {"trenchmaster_helmet", "envsuit_helmet"}

# vanilla model-space bone pivots (px, y down)
PIVOT = {"head": (0, 0, 0), "body": (0, 0, 0), "right_arm": (-5, 2, 0), "left_arm": (5, 2, 0),
         "right_leg": (-1.9, 12, 0), "left_leg": (1.9, 12, 0)}

CATEGORY = {"PHYS": ("kinetic", "sharp", "impact"), "FIRE": ("thermal",), "EXPL": ("blast",),
            "EN": ("electric", "thermal")}
BLOCKABLE = ("kinetic", "sharp", "impact", "blast", "electric", "thermal", "chemical")
# NTM exact key (damage message id) -> type (wflib_protection_types.json); fall / drown bypass armour => exact only
EXACT = {"laser": "wfntm:laser", "onfire": "wfntm:burning", "fall": "wfntm:fall", "drown": "wfntm:drown"}
EXPOSURE = {"chemical", "wfntm:burning", "wfntm:fall", "wfntm:drown"}
MAX_DR = 0.95
EU_TO_FE = 4.0
# hbm chest class -> wfntm set features (NtmSuitFeatures), extra set effects (1.7 armorTick-applied)
SUIT_FEATURES = {"ArmorDNT": ["dns_flight", "dns_shield"], "ArmorTrenchmaster": ["trench_guard"],
                 "ArmorEnvsuit": ["envsuit_water"], "ArmorEuphemium": ["slow_fall"]}
SUIT_EFFECTS = {"ArmorEuphemium": [{"effect": e, "amplifier": 127} for e in (
    "minecraft:regeneration", "minecraft:resistance", "minecraft:fire_resistance", "minecraft:saturation")]}
PIECE_FEATURES = {"bj_helmet": ["bj_lunar"]}
# NTM armour-table slots per piece (NtmModules kinds); battery mods scale NTM-only charge => none
MODULE_SLOTS = {"helmet": ["helmet_only"], "chestplate": ["plate_only", "kevlar"], "leggings": ["legs_only"],
                "boots": ["boots_only"]}
SHARED_SLOTS = ["servos", "cladding", "extra"]
# helmets that also take NTM: Space's oxygen tank, a plate_only mod: data/ntmspace/tags/item/sealed_armor.json. Last, so that
# modules already installed keep their slots
SEALED = {"t51", "ajr", "ajro", "rpa", "ncrpa", "envsuit", "hev", "fau", "dns", "taurun", "trenchmaster"}
# NTM euphemium: x15M durability as "unbreakable"; MA condition = durability x100 must fit an int
UNBREAKABLE_DURABILITY = 10000


def values(path):
    d = json.loads(Path(path).read_text())
    return d.get("values", d)


def parse_obj(path):
    groups, v, vt, vn, cur = {}, [], [], [], None
    for line in path.read_text().splitlines():
        p = line.split()
        if not p:
            continue
        if p[0] in ("o", "g"):
            cur = groups.setdefault(p[1], [])
        elif p[0] == "v":
            v.append(tuple(map(float, p[1:4])))
        elif p[0] == "vt":
            vt.append((float(p[1]), float(p[2])))
        elif p[0] == "vn":
            vn.append(tuple(map(float, p[1:4])))
        elif p[0] == "f":
            idx = [tuple(int(x) - 1 if x else -1 for x in (c.split("/") + ["", ""])[:3]) for c in p[1:]]
            for i in range(1, len(idx) - 1):
                cur.append((idx[0], idx[i], idx[i + 1]))
    return groups, v, vt, vn


def sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def dot(a, b):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def norm(n):
    l = math.sqrt(dot(n, n)) or 1.0
    return (n[0] / l, n[1] / l, n[2] / l)


def frame(p, pivot):
    """model px (y down) around pivot -> frame bone-local blocks: S = diag(-1, -1, 1)."""
    return (-(p[0] - pivot[0]) / 16.0, -(p[1] - pivot[1]) / 16.0, (p[2] - pivot[2]) / 16.0)


def fnormal(n):
    return (-n[0], -n[1], n[2])


class Prim:
    """One material's triangles on one bone: positions/normals in model px, uv glTF-space."""

    def __init__(self, bone, texture, mode, double=False):
        self.bone, self.texture, self.mode, self.double = bone, texture, mode, double
        self.tris = []  # [(p, n, uv) x3]

    def add(self, tri, outward):
        e = cross(sub(tri[1][0], tri[0][0]), sub(tri[2][0], tri[0][0]))
        if dot(e, outward) < 0:
            tri = (tri[0], tri[2], tri[1])
        self.tris.append(tri)


def obj_prims(root, spec, slot):
    obj, tdir, head, body, foot, tex, extras = spec
    groups, v, vt, vn = parse_obj(root / f"assets/hbm/models/armor/{obj}.obj")
    th, tc, ta, tl = tex
    parts = {
        "helmet": [(head, "head", th)],
        "chestplate": [(body, "body", tc), ("LeftArm", "left_arm", ta), ("RightArm", "right_arm", ta)],
        "leggings": [("LeftLeg", "left_leg", tl), ("RightLeg", "right_leg", tl)],
        "boots": [("Left" + foot, "left_leg", tl), ("Right" + foot, "right_leg", tl)],
    }[slot]
    parts = [(g, b, t, "blend" if t in BLEND else "cut") for g, b, t in parts]
    parts += [(g, b, t, m) for s, g, b, t, m in extras if s == slot]
    prims = []
    for group, bone, texture, mode in parts:
        if group not in groups:
            raise SystemExit(f"{obj}.obj: no group {group}")
        prim = Prim(bone, f"{tdir}/{texture}", mode)
        for tri in groups[group]:
            pts = [v[i[0]] for i in tri]
            flat = cross(sub(pts[1], pts[0]), sub(pts[2], pts[0]))
            out = []
            for i in tri:
                n = vn[i[2]] if i[2] >= 0 else flat
                t = vt[i[1]] if i[1] >= 0 else (0.0, 0.0)
                out.append((v[i[0]], norm(n), (t[0], 1.0 - t[1])))
            avg = tuple(sum(o[1][k] for o in out) for k in range(3))
            prim.add(tuple(out), avg)
        prims.append(prim)
    return prims


def box(prim, u, vv, origin, size, grow, mirror, tw=64.0, th=32.0):
    """MC ModelPart.Cube (texOffs u,v; origin + size px; inflate grow) into prim, model px around the part pivot."""
    w, h, d = size
    x0, y0, z0 = origin[0] - grow, origin[1] - grow, origin[2] - grow
    x1, y1, z1 = origin[0] + w + grow, origin[1] + h + grow, origin[2] + d + grow
    if mirror:
        x0, x1 = x1, x0
    c = [(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)]
    f4, f5, f6, f7, f8, f9 = u, u + d, u + d + w, u + d + w + w, u + d + w + d, u + d + w + d + w
    f10, f11, f12 = vv, vv + d, vv + d + h
    faces = [((5, 4, 0, 1), f5, f10, f6, f11, (0, -1, 0)), ((2, 3, 7, 6), f6, f11, f7, f10, (0, 1, 0)),
             ((0, 4, 7, 3), f4, f11, f5, f12, (-1, 0, 0)), ((1, 0, 3, 2), f5, f11, f6, f12, (0, 0, -1)),
             ((5, 1, 2, 6), f6, f11, f8, f12, (1, 0, 0)), ((4, 5, 6, 7), f8, f11, f9, f12, (0, 0, 1))]
    for idx, a, b, e, g, n in faces:
        if mirror:
            n = (-n[0], n[1], n[2])
        uv = [(e / tw, b / th), (a / tw, b / th), (a / tw, g / th), (e / tw, g / th)]
        q = [(c[idx[k]], n, uv[k]) for k in range(4)]
        prim.add((q[0], q[1], q[2]), n)
        prim.add((q[0], q[2], q[3]), n)


def layer_prims(texture, slot):
    """HumanoidArmorModel: outer (layer_1, inflate 1) helmet / chest / boots, inner (layer_2, inflate 0.5) leggings."""
    prims = []

    def part(bone, boxes):
        p = Prim(bone, texture, "cut", double=True)  # vanilla armorCutoutNoCull
        for b in boxes:
            box(p, *b)
        prims.append(p)

    if slot == "helmet":
        part("head", [(0, 0, (-4, -8, -4), (8, 8, 8), 1.0, False), (32, 0, (-4, -8, -4), (8, 8, 8), 1.5, False)])
    elif slot == "chestplate":
        part("body", [(16, 16, (-4, 0, -2), (8, 12, 4), 1.0, False)])
        part("right_arm", [(40, 16, (-3, -2, -2), (4, 12, 4), 1.0, False)])
        part("left_arm", [(40, 16, (-1, -2, -2), (4, 12, 4), 1.0, True)])
    elif slot == "leggings":
        part("body", [(16, 16, (-4, 0, -2), (8, 12, 4), 0.5, False)])
        part("right_leg", [(0, 16, (-2, 0, -2), (4, 12, 4), 0.5, False)])
        part("left_leg", [(0, 16, (-2, 0, -2), (4, 12, 4), 0.5, True)])
    else:
        part("right_leg", [(0, 16, (-2, 0, -2), (4, 12, 4), 1.0, False)])
        part("left_leg", [(0, 16, (-2, 0, -2), (4, 12, 4), 1.0, True)])
    return prims


def write_gltf(name, prims, layer):
    """Frame glTF: bones = scene roots at the vanilla pivot; OBJ prims are absolute model px, layer prims part-local."""
    models = PACK / f"assets/{NS}/models/armor"
    models.mkdir(parents=True, exist_ok=True)
    blob = bytearray()
    views, accessors, meshes, materials, images, textures, nodes = [], [], [], [], [], [], []
    mat_index, img_index = {}, {}

    def view(data):
        while len(blob) % 4:
            blob.append(0)
        views.append({"buffer": 0, "byteOffset": len(blob), "byteLength": len(data)})
        blob.extend(data)
        return len(views) - 1

    def accessor(rows, kind):
        flat = [x for r in rows for x in r]
        acc = {"bufferView": view(struct.pack(f"<{len(flat)}f", *flat)), "componentType": 5126,
               "count": len(rows), "type": kind}
        if kind == "VEC3":
            acc["min"] = [min(r[k] for r in rows) for k in range(3)]
            acc["max"] = [max(r[k] for r in rows) for k in range(3)]
        accessors.append(acc)
        return len(accessors) - 1

    def material(texture, mode, double):
        key = (texture, mode, double)
        if key not in mat_index:
            if texture not in img_index:
                rel = f"textures/armor/{Path(texture).name}.png"
                images.append({"uri": f"../../{rel}", "extras": {"resourceLocation": f"{NS}:{rel}"}})
                textures.append({"source": len(images) - 1})
                img_index[texture] = len(textures) - 1
            m = {"name": Path(texture).name + ("" if mode == "cut" else "_" + mode),
                 "pbrMetallicRoughness": {"baseColorTexture": {"index": img_index[texture]}, "metallicFactor": 0.0},
                 "alphaMode": "BLEND" if mode == "blend" else "MASK", "doubleSided": double}
            if mode == "glow":
                m["emissiveTexture"] = {"index": img_index[texture]}
                m["emissiveFactor"] = [1.0, 1.0, 1.0]
            materials.append(m)
            mat_index[key] = len(materials) - 1
        return mat_index[key]

    by_bone = {}
    for p in prims:
        by_bone.setdefault(p.bone, []).append(p)
    for bone, ps in by_bone.items():
        pivot = PIVOT[bone]
        primitives = []
        for p in ps:
            pos, nor, uv = [], [], []
            for tri in p.tris:
                for pt, n, t in tri:
                    pos.append(frame(pt, (0, 0, 0) if layer else pivot))
                    nor.append(fnormal(n))
                    uv.append(t)
            primitives.append({"attributes": {"POSITION": accessor(pos, "VEC3"), "NORMAL": accessor(nor, "VEC3"),
                                              "TEXCOORD_0": accessor(uv, "VEC2")},
                               "material": material(p.texture, p.mode, p.double)})
        meshes.append({"name": bone, "primitives": primitives})
        nodes.append({"name": bone, "mesh": len(meshes) - 1,
                      "translation": [-pivot[0] / 16.0, -pivot[1] / 16.0, pivot[2] / 16.0]})
    (models / f"{name}.bin").write_bytes(bytes(blob))
    gltf = {"asset": {"version": "2.0", "generator": "wfntm ntm_armor_pack.py"}, "scene": 0,
            "scenes": [{"nodes": list(range(len(nodes)))}], "nodes": nodes, "meshes": meshes,
            "materials": materials, "textures": textures, "images": images, "accessors": accessors,
            "bufferViews": views,
            "buffers": [{"uri": f"{name}.bin", "byteLength": len(blob),
                         "extras": {"resourceLocation": f"{NS}:models/armor/{name}.bin"}}]}
    (models / f"{name}.gltf").write_text(json.dumps(gltf, separators=(",", ":")))
    return {p.texture for p in prims}


def stats_rows(stats):
    rows = {}
    for cat, r in stats.get("category", {}).items():
        for t in CATEGORY.get(cat, ()):
            row = rows.setdefault(t, [0.0, 0.0])
            row[0] = max(row[0], r.get("threshold", 0.0))
            row[1] = max(row[1], r.get("resistance", 0.0))
    if "other" in stats:
        for t in BLOCKABLE:
            if t not in rows:
                rows[t] = [stats["other"].get("threshold", 0.0), stats["other"].get("resistance", 0.0)]
    for key, r in stats.get("exact", {}).items():
        if key in EXACT:
            rows[EXACT[key]] = [r.get("threshold", 0.0), r.get("resistance", 0.0)]
    return rows


def effects(field):
    out = []
    if field and field not in ("[]", "null"):
        for e in field.strip("[]").split(", "):
            eid, amp, _ = e.rsplit("/", 2)
            out.append({"effect": eid, "amplifier": int(amp)} if int(amp) else {"effect": eid})
    return out


def main():
    res, dump = Path(sys.argv[1]), json.loads(Path(sys.argv[2]).read_text())
    maps = res / "data/hbm/value_maps/item"
    sets, dres = values(maps / "armor_sets.json"), values(maps / "damage_resistance.json")
    rad, prot = values(maps / "radiation_resistance.json"), values(maps / "protection_classes.json")
    for d in (PACK, PATCHES):
        if d.exists():
            shutil.rmtree(d)
    items = {o["id"][4:]: o for o in dump if o["id"][4:] not in KEEP and not o["id"][4:].startswith(KEEP_PREFIX)}

    set_of = {}
    for chest, s in sets.items():
        pieces = [p for p in (s.get("helmet"), chest, s.get("legs"), s.get("boots")) if p]
        if len(set(pieces)) != len(pieces):
            continue  # one item in several slots: NTM never completes it
        for piece in pieces:
            set_of[piece[4:]] = (chest[4:], s)
    paa = {"paa_plate": "paa_plate", "paa_legs": "paa_plate", "paa_boots": "paa_plate"}

    rows_by = {}
    for path in items:
        rows = {}
        for stats in ([set_of[path][1].get("resistance", {})] if path in set_of else []) + (
                [dres["hbm:" + path]] if "hbm:" + path in dres else []):
            for t, (dt, dr) in stats_rows(stats).items():
                row = rows.setdefault(t, [0.0, 0.0])
                row[0] += dt
                row[1] += dr
        rows_by[path] = rows

    families = {}
    for path in items:
        chest = set_of[path][0] if path in set_of else paa.get(path)
        if chest and chest in items:
            families.setdefault(chest, []).append(path)

    lang, textures, defs = {}, set(), PACK / f"mineassault/{NS}/armor"
    defs.mkdir(parents=True, exist_ok=True)
    for path, o in sorted(items.items()):
        f, slot = o["fields"], o["type"]
        model = f.get("armorModel")
        prims = obj_prims(res, OBJ[model], slot) if model in OBJ else layer_prims(
            "textures/models/armor/" + Path(o["layers"][0]).stem, slot)
        textures |= write_gltf(path, prims, model not in OBJ)
        d = {"slot": SLOT[slot], "model": f"{NS}:models/armor/{path}.gltf", "durability": o["durability"]}
        if o["unbreakable"]:
            d["unbreakable"] = True
            d["durability"] = min(o["durability"], UNBREAKABLE_DURABILITY)
        rows, prot_rows, cap = rows_by[path], {}, MAX_DR
        for t, (dt, dr) in sorted(rows.items()):
            if t in EXPOSURE:
                dr = min(1.0, dr)
                cap = max(cap, dr)
            else:
                dr = min(MAX_DR, dr)
            row = {}
            if dt:
                row["dt"] = round(dt, 4)
            if dr:
                row["dr"] = round(dr, 4)
            if row:
                prot_rows[t] = row
        if prot_rows:
            d["protection"] = prot_rows
        if cap > MAX_DR:
            d["exposureCap"] = round(cap, 4)
        if f.get("maxPower") not in (None, "None"):
            d["exo"] = {"drawPerSecond": round(int(f["drain"]) * 20 / EU_TO_FE, 4),
                        "unpowered": {"canSprint": True},
                        "cell": {"capacity": int(f["maxPower"]), "chargeRate": int(f["chargeRate"]),
                                 "perDamage": int(f["consumption"])}}
        chest = set_of[path][0] if path in set_of else paa.get(path)
        members = families.get(chest, [])
        if chest and len(members) >= 2:
            fam = chest.replace("_plate", "")
            bonus_from = items[chest]["fields"] if chest in items else f
            suit = items[chest]["classes"][0] if chest in items else None
            fx = effects(bonus_from.get("effects")) + SUIT_EFFECTS.get(suit, [])
            attrs = []
            step = int(bonus_from.get("stepSize") or 0)
            if step:
                attrs.append({"attribute": "minecraft:generic.step_height", "amount": round(step - 0.6, 4)})
            fsb = chest in items and "ArmorFSB" in items[chest]["classes"]
            if fx or attrs or fsb:
                s = {"id": f"{NS}:{fam}"}
                if path == chest:
                    s["pieces"] = len(members)
                    if fx:
                        s["effects"] = fx
                    if attrs:
                        s["attributes"] = attrs
                    if fsb:
                        s["features"] = {"wfntm:ntm_set": f"hbm:{chest}"}
                        s["features"].update({f"{NS}:{x}": {} for x in SUIT_FEATURES.get(suit, [])})
                    if "maxPower" in items[chest]["fields"] and items[chest]["fields"]["maxPower"] not in (None, "None"):
                        s.setdefault("features", {})[f"{NS}:hud"] = f"{NS}:{'hev' if fam == 'hev' else 'suit'}"
                d["set"] = s
        d["modules"] = {"slots": [{"kind": f"{NS}:{k}"} for k in MODULE_SLOTS[slot] + SHARED_SLOTS
                                   + (["plate_only"] if path.removesuffix("_helmet") in SEALED else [])]}
        if path in PIECE_FEATURES:
            d["features"] = {f"{NS}:{x}": {} for x in PIECE_FEATURES[path]}
        (defs / f"{path}.json").write_text(json.dumps(d, indent=1) + "\n")
        lang[f"item.{NS}.{path}"] = o["name"]

    for k in sorted({k for v in MODULE_SLOTS.values() for k in v} | set(SHARED_SLOTS)):
        lang[f"module.kind.{NS}.{k}"] = k.replace("_only", "").replace("_", " ").capitalize()
    tex_out = PACK / f"assets/{NS}/textures/armor"
    tex_out.mkdir(parents=True, exist_ok=True)
    for t in sorted(textures):
        shutil.copyfile(res / f"assets/hbm/{t}.png", tex_out / f"{Path(t).name}.png")
    (PACK / f"assets/{NS}/lang").mkdir(parents=True, exist_ok=True)
    (PACK / f"assets/{NS}/lang/en_us.json").write_text(json.dumps(lang, indent=1, sort_keys=True) + "\n")
    (PACK / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 34, "description": "[MA] NTM Armour"},
                                                  "mineassault": {"id": "wfntm.armor"}}, indent=1) + "\n")

    def ours(i):
        return i[4:] in items and f"{NS}:{i[4:]}" or i

    PATCHES.mkdir(parents=True, exist_ok=True)
    (PATCHES / "radiation_resistance.json").write_text(json.dumps(
        {"values": {f"{NS}:{k[4:]}": v for k, v in sorted(rad.items()) if k[4:] in items}}, indent=1) + "\n")
    (PATCHES / "protection_classes.json").write_text(json.dumps(
        {"values": {f"{NS}:{k[4:]}": v for k, v in sorted(prot.items()) if k[4:] in items}}, indent=1) + "\n")
    ntm_sets = {}
    for chest, s in sorted(sets.items()):
        if chest[4:] in items and s.get("checks"):
            e = {k: ours(s[k]) for k in ("helmet", "legs", "boots") if k in s}
            e["checks"] = s["checks"]
            ntm_sets[ours(chest)] = e
    (PATCHES / "armor_sets.json").write_text(json.dumps({"values": ntm_sets}, indent=1) + "\n")
    print(f"{len(items)} pieces, {len(families)} families, {len(textures)} textures")


if __name__ == "__main__":
    main()
