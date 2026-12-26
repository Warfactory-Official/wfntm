"""Survival recipes of the gun pack, written into src/main/resources/data. Reads NTM's own recipe data.

usage: python3 tools/ntm_recipes.py [<NTM data dir>]

- NTM's recipes that use up a gun take ours too (tag wfntm:guns/<gun>): NTM guns turn into ours in the inventory.
- NTM's weapon mods become the attachment for one gun on NTM's anvil. NtmGuns reads the same recipes to fit the mods of a
  converted gun, so this table is the only list of which mod is which attachment.
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
DATA = ROOT / "src/main/resources/data"
PACK = ROOT / "src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm"
NTM = ROOT.parent / "NTM-Continuum/versions/1.21.1-neoforge/build/resources/main/data"

# NTM weapon mod -> our parts
MODS = {
    "silencer": ["am180_suppressor", "amat_suppressor", "g3_suppressor", "star_f_suppressor", "uzi_suppressor"],
    "scope": ["amat_penance_scope", "amat_scope", "amat_subtlety_scope", "carbine_scope", "charge_thrower_scope",
              "g3_zebra_scope", "heavy_revolver_lilmac_scope", "lasrifle_scope", "mas36_scope", "stg77_scope",
              "stinger_scope", "zomg_scope"],
    "saw": ["double_barrel_sawn_off", "g3_stock_removal", "maresleg_sawn_off", "panzerschreck_shield_removal"],
    "choke": ["autoshotgun_choke", "double_barrel_choke", "liberator_choke", "maresleg_choke", "pepperbox_choke",
              "spas_choke"],
    "bayonet": ["carbine_bayonet", "mas36_bayonet"],
    "speedup": ["drive_speedup", "minigun_speedup"],
    "slowdown": ["minigun_slowdown"],
    "greasegun": ["greasegun_furniture"],
    "furniture_black": ["g3_furniture_black"],
    "furniture_green": ["g3_furniture_green"],
    "skin_saturnite": ["uzi_saturnite"],
    "stack_mag": ["mag/aberrator_7", "mag/greasegun_45", "mag/uzi_45"],
}
# NTM's tier parts: <material>_damage and <material>_dura
MATERIALS = ["iron", "steel", "dura", "desh", "wsteel", "ferro", "tcalloy", "bigmt", "bronze"]
# looks of a special variant without its stats: plastic and dye, like NTM's own furniture
FINISHES = {
    "amat_skin_penance": ["black", "red"],
    "amat_skin_subtlety": ["white", "gray"],
    "flamer_finish_topaz": ["orange", "yellow"],
    "g3_furniture_zebra": ["black", "white"],
    "heavy_revolver_finish_lilmac": ["pink", "white"],
    "heavy_revolver_finish_protege": ["black", "gray"],
    "henry_skin_counter": ["black", "yellow"],
    "henry_skin_lincoln": ["yellow", "brown"],
    "laser_pistol_finish_morning_glory": ["purple", "green"],
    "light_revolver_finish_atlas": ["white", "yellow"],
    "minigun_finish_lacunae": ["purple", "black"],
    "missile_launcher_finish_laser": ["red", "white"],
}
PARTS = {
    # NTM: double barrel + selenium steel
    "double_barrel_sacred_dragon_conversion": [("hbm:item_secret_selenium_steel", 1)],
    **{f"bipod_gun_{g}": [("#c:plates/steel", 2), ("#c:bolts/steel", 4)]
       for g in ("amat", "amat_penance", "amat_subtlety", "zomg")},
    **{rail: [("#c:plates/steel", 1), ("#c:bolts/steel", 2)] for rail in ("top_rail", "under_rail")},
}


def anvil(inputs, output):
    return {"type": "hbm:anvil_construction",
            "inputs": [{"ingredient": i, "count": n} for i, n in inputs],
            "outputs": [{"id": f"wfntm:{output}"}], "tier": 1}


def parts():
    """our item -> anvil recipe"""
    out = {}
    for mod, items in MODS.items():
        for item in items:
            out[item] = anvil([(f"hbm:weapon_mod_special_{mod}", 1)], item)
    for m in MATERIALS:
        for mod, part in (("damage", "damage"), ("dura", "durability")):
            out[f"{m}_{part}"] = anvil([(f"hbm:weapon_mod_generic_{m}_{mod}", 1)], f"{m}_{part}")
    for item, dyes in FINISHES.items():
        out[item] = anvil([("#c:ingots/any_plastic", 2)] + [(f"#c:dyes/{d}", 1) for d in dyes], item)
    for item, inputs in PARTS.items():
        out[item] = anvil(inputs, item)
    for f in sorted((PACK / "magazines/mag").glob("*.json")):
        item = f"mag/{f.stem}"
        if item not in out:
            plates = min(8, 1 + json.loads(f.read_text())["capacity"] // 25)
            out[item] = anvil([("#c:plates/steel", plates), ("#c:bolts/steel", 1)], item)
    return out


def swap(node, ours, used):
    """An NTM recipe with every ingredient that is one of our guns replaced by the gun's tag."""
    if isinstance(node, dict):
        gun = re.fullmatch(r"hbm:(gun_\w+)", str(node.get("item", "")))
        if gun and gun[1] in ours:
            used.add(gun[1])
            return {"tag": f"wfntm:guns/{gun[1]}"}
        return {k: v if k in ("result", "output") else swap(v, ours, used) for k, v in node.items()}
    if isinstance(node, list):
        return [swap(v, ours, used) for v in node]
    gun = re.fullmatch(r"hbm:(gun_\w+)", node) if isinstance(node, str) else None
    if gun and gun[1] in ours:
        used.add(gun[1])
        return f"#wfntm:guns/{gun[1]}"
    return node


def upgrades(ntm):
    """(NTM recipe path -> recipe taking our guns, guns used up)"""
    ours = {f.stem for f in (PACK / "guns").glob("*.json")}
    out, used = {}, set()
    for folder in ("", "pedestal"):
        for f in sorted((ntm / "hbm/recipe" / folder).glob("*.json")):
            text = f.read_text()
            if "hbm:gun_" in text:
                old = json.loads(text)
                new = swap(old, ours, used)
                if new != old:
                    out[f.relative_to(ntm / "hbm/recipe").as_posix()] = new
    return out, used


def files(ntm):
    recipes, used = upgrades(ntm)
    out = {f"hbm/recipe/{path}": r for path, r in recipes.items()}
    out |= {f"wfntm/tags/item/guns/{g}.json": {"values": [f"hbm:{g}", f"wfntm:{g}"]} for g in used}
    out |= {f"wfntm/recipe/anvil_construction/{item.replace('/', '_')}.json": r for item, r in parts().items()}
    return out


def main(ntm):
    for path, value in files(ntm).items():
        f = DATA / path
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(json.dumps(value, indent=2) + "\n")
        print(path)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else NTM)
