# Animation rework and rescan: plan (draft, 2026-12-23)

Goal: every clip on every gun is scanned, faults are listed with evidence, and each gun is reworked to one standard
(`docs/animation-research.md`). The one-gun test (bolter reload) was accepted by the user.

Status (2026-12-24): phases 1 and 2 are done (`tools/anim_scan.py`, [animation-scan-results.md](animation-scan-results.md)); phase 4 is
running in batches. How to do the work and what is left: [animation-guide.md](animation-guide.md). The rest of this page is the original plan.

## Where things stand

65 guns, roughly 630 clips. From git history on `integrate-20261223` (`../wfntm-merge`), not from looking at them:

- **25 guns** have no edited clip at all.
- **31 guns** are partly edited: usually the reload or sprint, with draw, takedown, fire, inspect and unjam still original.
- **8 guns** use MineAssault's donor clips. **1** (pepperbox) has every clip edited.

"Edited" includes small fixes such as a toned-down sprint, so the real share of reworked animation is lower. The guns are
listed at the end.

## Gaps in what we can detect today

- `tools/anim_capture.py` never plays inspect, draw, takedown, unjam, charge, unload or inspect-empty.
- I found no check for a hand passing through the gun, for wrist or elbow bend, or for z-fighting.
- Most reviews were stills. Clipping was missed that way (MK108).

## Phase 0: one base

Do the work on `integrate-20261223` (wfntm and MineAssault), with the uncommitted bolter clips committed first. One
session owns the animation files at a time: the "WFNTM animation errors" session.

## Phase 1: the scanner

Runs on every gun and every clip. Each finding is stored as gun, clip, time, fault, size and a frame.

From the files, no game needed:

| Fault | How |
|---|---|
| Hand or arm inside the gun | Rebuild the drawn arm per frame (`forearm()` in `hand_load.py` mirrors WFLib) and test it against the gun's triangles |
| Weird bending | Wrist angle between forearm and hand past a limit; elbow jumping between frames |
| Awkward hold | Hand off its grip (`anim_audit.py`), arm out of reach, shoulder or sleeve end in view |
| Robotic or missing motion | Dead stops between keys, evenly spaced beats, nothing moving |
| In the way | Gun or arm covering the middle column of the screen; gun off screen |
| Z-fighting | Overlapping faces in the same plane in the gun's mesh |
| Broken textures | Missing images, UVs outside the image, degenerate faces |

In the game (`tools/gun_client.py`: standalone, muted, hidden workspace, never the user's instance):

- Play **every** clip and record video, not stills.
- Idle and aim: two shots with a very small camera nudge; pixels that flicker are z-fighting.
- Every scope aimed: check the lens picture, its edges and the model around it.
- Each at normal and Quake Pro FOV, and scoped guns and the coilgun with shaders on and off.

**Calibrate first.** Run the file checks on known cases: the old MK108 clips must be flagged and approved clips must
pass. Do not trust a number until both are true. The arm rebuild copies the game's arm solver and can drift from it, so
spot-check its hits against video.

## Phase 2: triage

One table, gun by clip, ranked: (1) broken (phasing, texture, arm end), (2) awkward hold or bend, (3) lifeless or
robotic, (4) fine. Fix shared causes once (a hold pose or grip anchor repairs many clips; a mesh fault repairs all).

## Phase 3: the standard every reworked clip meets

- Holding first: idle, aim and sprint are right before any action is keyed on them.
- The gun leads and the hands follow; both hands on something real, never through it.
- No dead stops at passing poses; uneven tempo; minimum-jerk hand reaches.
- The gun reacts to every insertion and yank; overshoot and a small settle; no shaky hands.
- Heavy guns move slower. The crosshair area stays clear.
- Sounds land on the contacts.
- Done means: scanner clean, video watched at full and slow speed, then the user approves it.

## Phase 4: rework in batches

One gun at a time, one before-and-after video each; a batch is finished before the next starts. Order after triage, by
default:

1. Untouched guns with the worst findings.
2. The other untouched guns, grouped so one script serves a family: pistols; shotguns; rifles and SMGs; flamers and
   energy weapons; launchers.
3. The original clips left on the partly edited guns (draw, takedown, fire, inspect, unjam).
4. MineAssault donor guns, only where the scan finds a fault.

Engine changes (elbow direction, smoother switching between clips) are separate and only if the scan shows the scripts
cannot fix a fault.

## Decisions for the user

- Are clips you already approved redone too, or only if the scan flags them? Proposed: only if flagged.
- Approve gun by gun (proposed), or a batch at a time?

## Appendix: guns by editing state


### all original 25
aberrator, autoshotgun, carbine, charge_thrower, congolake, double_barrel, double_barrel_sacred_dragon, egon, fatman, flamer, flamer_daybreaker, flamer_topaz, g3_zebra, greasegun, hangman, laser_pistol, laser_pistol_morning_glory, laser_pistol_pew_pew, lasrifle, n_i_4_n_i, spas12, star_f, stg77, tau, uzi


### partly edited 31
am180 (orig: charge, draw, fire, inspect, inspectEmpty, inspectUnloaded, loadStart, reloadEmpty, reloadTactical, takedown, unjam, unload)
autoshotgun_heretic (orig: charge, draw, fire, inspect, inspectEmpty, inspectUnloaded, sprint, takedown, unjam, unload)
autoshotgun_sexy (orig: charge, draw, fire, inspect, inspectEmpty, inspectUnloaded, sprint, takedown, unjam, unload)
autoshotgun_shredder (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)
bolter (orig: draw, fire, inspect, sprint, takedown, unjam)
chemthrower (orig: draw, fire, inspect, sprint, takedown)
coilgun (orig: draw, fire, inspect, takedown)
fireext (orig: draw, fire, inspect, sprint, takedown)
flaregun (orig: draw, takedown)
fliegerfaust (orig: draw, fire, takedown, unjam)
folly (orig: draw, fire, inspect, takedown)
henry (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)
henry_counter (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)
henry_lincoln (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)
liberator (orig: charge, draw, fire, sprint, takedown, unjam)
light_revolver (orig: draw, sprint, takedown)
light_revolver_atlas (orig: draw, sprint, takedown)
m2 (orig: draw, fire, inspect, sprint, takedown)
maresleg (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)
maresleg_broken (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)
mas36 (orig: charge, draw, fire, inspect, inspectEmpty, stab, takedown, unjam)
minigun (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)
minigun_hell (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)
minigun_lacunae (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)
missile_launcher (orig: draw, fire, takedown)
missile_launcher_laser (orig: draw, fire, reloadEmpty, reloadTactical, takedown)
mk108 (orig: charge, draw, fire, inspect, inspectEmpty, inspectUnloaded, takedown, unjam)
panzerschreck (orig: draw, fire, takedown, unjam)
quadro (orig: draw, fire, takedown, unjam)
stinger (orig: draw, fire, takedown, unjam)
tesla_cannon (orig: charge, draw, fire, inspect, inspectEmpty, sprint, takedown, unjam)


### MineAssault donor 8
amat, amat_penance, amat_subtlety, g3, heavy_revolver, heavy_revolver_lilmac, heavy_revolver_protege, lag


### all edited 1
pepperbox
