# Crack detection for gun animations (design, 2026-12-24)

Design only. Nothing here is built.

## What "crack" means here

A visible break while a clip plays. Primary reading: **a part comes apart from the gun** (floats, leaves its hinge or
housing, the camera cuts it open). Hands off grips, arms through the gun and arm ends on screen are also breaks; the
existing scanner already covers those.

## Start from what exists

`tools/anim_scan.py` (branch `integrate-20261223`) already is most of this system. Extend it; do not write a second tool.

- **Inputs:** built pack (gun defs, GLBs, motion JSONs); poses from MineAssault's `MotionTraceTest`, so the arms are the
  game's own solve. Needs MineAssault and WFLib checkouts beside it.
- **Run:** `python3 tools/anim_scan.py [gun ...] [--pack DIR] [--out DIR] [--reuse]`. No gun names = all guns, all clips,
  30 fps, hip view.
- **Output:** `run/anim_scan/findings.json` (gun, clip, time, fault, severity 1 broken / 2 awkward / 3 lifeless, size,
  limit) and `measures.json`.
- **Already checked:** arm through gun, arm end on screen, elbow jump, hand off grip at clip ends, wrist turn, arm
  stretched, gun off screen, empty / frozen / flat motion, coplanar faces, missing textures.
- **Calibration:** limits are the worst of MineAssault's own guns or of an approved clip. Last runs in `run/anim_scan/`:
  old pack (`5a22e1a^`) 423 findings, current 297, MineAssault yardstick 1.

**Gap:** nothing checks that the gun's own parts stay together.

## New checks

All run inside `measure()` on the traces already written (per frame: every node's matrix, view matrix, arm joints).

| Fault (severity) | Measure | Provisional limit |
|---|---|---|
| `detached` (1) | Parts whose surfaces are within 3 mm at rest are linked. Per frame, rebuild the links with the posed parts. A group of visible parts with no link path to the gun body and no hand near it is floating. Size = gap to the nearest part. | gap > 1 cm for 6 frames (0.2 s) |
| `pop` (1) | A part moves in one frame far more than in the frames around it; or its pose at a clip's end differs from the start of the clip that follows (draw → idle, loadStart → loadLoop → loadEnd → idle, every other action → idle). | inside clip: > 8 cm and > 4× neighbours; at joins: > 1 cm or > 5° |
| `near_cut` (1) | Gun or arm surface inside the view cone but nearer than the near plane (0.05 m): the camera slices it and shows the inside. | > 1 cm² for 6 frames |
| `covers_view` (2) | Share of the screen, and of the middle column, covered by the projected arms and gun. | set from the yardstick run |

Details that decide whether `detached` is usable:

- **Sampling.** The current `surface()` spreads 2600 points over the whole gun (about 3 cm apart), too coarse for a 1 cm
  gap. Sample each part at 4 mm and use `scipy.spatial.cKDTree` (already installed) for nearest distance.
- **Use distance between surfaces, not fixed contact points.** A hinge or slide keeps touching somewhere, so intended
  break-actions, bolts and slides stay quiet.
- **Exempt:** parts meant to leave the gun (roles `magazine`, `held_round`, round / link / belt nodes), anything within
  6 cm of a hand, and a short per-gun allow list in the script.
- **Visibility.** The trace does not apply `roundNodes`, so rounds the game hides still appear. Apply the def's
  `roundNodes` in the scanner before linking, or they give false findings.

Not proposed: a mesh seam / open-edge check (parts move rigidly, so a single mesh cannot open while animating, and the
converted models are full of open edges), and partial-gap detection at hinges (intended motion opens them). Wrong pivots
on donor clips stay with `tools/clip_pivot.py`; call it from the scanner so its results land in the same report.

## Report

Keep `findings.json`; add `where` (the two parts) for the new faults. Add `findings.md`, sorted by severity, then grouped
by gun, so a shared cause shows as one block. `--diff OLD.json` lists new and fixed findings after a change.

## Confirming with frames

Frames confirm findings; they do not detect. For each severity 1 finding, play that clip in `tools/gun_client.py` with
`/ma hold play` + `seek` at the reported time and screenshot it (standalone, muted, hidden workspace, `enableVsync:false`,
sway 0). One contact sheet per gun. `tools/anim_capture.py` and `anim_test.py` stay for whether clips and reloads play.

## Past issues it would have caught

"Verified" = present in the existing old-pack run. "Expected" = predicted for a new check, not run.

| Issue | Caught by | Status |
|---|---|---|
| MK108 arm through drum, shoulder in view (R13) | through, arm end, stretched | verified |
| Panzerschreck, Stinger, Fliegerfaust arm ends (R15) | arm end | verified |
| Henry / Mare's Leg elbow jumps | elbow jump | verified |
| Light revolver, flare gun inspect off screen (R12) | off screen | verified |
| Coilgun off screen (H1) | off screen | verified |
| Bolter arm stretched (R5) | stretched | verified |
| Liberator inspect, left arm across screen (R11) | only as "hand off grip"; `covers_view` names it | verified / expected |
| Missile launcher barrel swings, front stays (R14) | **missed today** (no findings for the gun); `detached` | expected |
| Liberator shells hanging in air when broken open | `detached` (fixed before the old-pack baseline) | expected |
| G3 charging handle turning about the wrong point | `detached`, `clip_pivot.py` | expected |
| Huge arm filling the right side, Sexy / Heretic (R4) | `covers_view` (fixed before the baseline) | expected |
| Stinger cage z-fighting | coplanar faces | expected (fixed, not rechecked) |

## Not covered

Aiming pose (traces use `ads` 0), third person, sway, crossfade between clips in the engine, live belts, effects and
shaders, FOV other than the gun's 70, and gaps between the segments of the drawn arm (engine side). The bend at those
joints is only judged through wrist and elbow numbers.

## Before trusting it

1. Calibrate as the scanner already does: the yardstick run and approved clips give no new findings; the old pack flags R14.
2. Rebuild the old Liberator shell parenting in a scratch pack and confirm `detached` flags it.
3. Spot-check five findings against frames.
