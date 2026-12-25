"""Shipped recipes = what tools/ntm_recipes.py writes from NTM's data; every part of the pack has one."""
import json
import ntm_recipes as r

made = r.parts()
items = {f.stem for f in (r.PACK / "attachments").glob("*.json")} \
    | {f"mag/{f.stem}" for f in (r.PACK / "magazines/mag").glob("*.json")}
assert set(made) == items, set(made) ^ items
if r.NTM.is_dir():
    for path, want in r.files(r.NTM).items():
        assert json.loads((r.DATA / path).read_text()) == want, path
print("ok", len(made), "parts")
