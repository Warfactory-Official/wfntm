# Animation findings (live capture, 2026-12-12)

Source: `tools/anim_capture.py` over all 65 guns (ammo given per feed type, reload before fire), contact sheets in
`build/anim_capture/<gun>.png`, per-step numbers in `build/anim_capture/motion.json` (fraction of the lower view that
changed vs idle; camera sway alone is about 0.03, so < 0.06 = nothing moved). Static clip numbers: `docs/animation-audit.md`
(`tools/anim_audit.py`).

## Reload does not animate (19)
The reload runs (ammo is consumed) but the first-person view never changes:
- revolvers: heavy_revolver, heavy_revolver_lilmac, heavy_revolver_protege, light_revolver, light_revolver_atlas
- pistols / small: pepperbox, flaregun, double_barrel, double_barrel_sacred_dragon, mas36
- laser pistols: laser_pistol, laser_pistol_morning_glory, laser_pistol_pew_pew
- coilgun, n_i_4_n_i, egon, tau (cell guns: may be nothing to animate, decide per gun)
- chemthrower, fireext (canister swap)

Revolvers also hold the gun almost out of frame: only the barrel tip shows above a very long right arm.

## Hold / pose
- sprint pose changes on 63 of 65; coilgun and fireext do not move.
- ADS barely changes on bolter, coilgun, fireext, greasegun, maresleg_broken. (tau: right mouse fires the alt, no ADS.)
- autoshotgun: after the reload the gun stays tilted with the drum exposed instead of returning to the idle hold.

## Check mag (G)
No visible change on 39 of 65 guns in the captured frames. Not yet checked whether the clip plays or the capture window misses it.

## Key conflict
`H` is MineAssault inspect and the WFMedical screen: inspect opens the medical UI.

## G3
Now on MineAssault's own G3 clips + sounds (animationFamily `wfntm:ma_motions_g3/g3`, vendored from MA); reload,
ADS, sprint all play. Other candidates for the same swap: carbine, stg77, mas36, greasegun, uzi, congolake (already MA).

## Visual review of every gun (idle | peak reload | sprint), 2026-12-12
Pages: scratchpad `pages/p00..p12.png` (rebuild from `build/anim_capture/<gun>/`).

**A. Arm end visible (nearly every gun):** the light-blue cut face of the sleeve shows as a big flat block beside or
below the weapon (pistols, revolvers, shotguns, carbine, minigun, flamers, fliegerfaust, panzerschreck, stinger, ...).

**B. Pistol on a pole:** one very long arm pointing forward with a tiny pistol perched on the tip, so the gun is barely
visible: aberrator, heavy_revolver (x3), light_revolver (x2), pepperbox, flaregun, laser_pistol (x3), lag, star_f, n_i_4_n_i.

**C. Hands not on the handles / floating:** folly (left hand floats beside the tube), stinger (hand clump behind the
tube), missile_launcher + _laser (left hand clump left of the tube), panzerschreck (left hand at the tail end),
fliegerfaust (left hand detached at far left), mk108 (white block floating mid-reload and on sprint), m2 (no hand on a
handle), maresleg_broken (no left hand, right hand a black cube), flamers (right arm only).

**D. No arms drawn at all:** coilgun, egon, fireext (gun floats; coilgun and fireext vanish on sprint).

**E. Reload glitches:**
- view-filling black / red polygons: autoshotgun_heretic, bolter, greasegun
- drum model fills half the screen: autoshotgun_sexy
- gun drops out of frame, only the barrel tip shows: maresleg, maresleg_broken, henry, henry_counter, henry_lincoln
- stg77: gun crooked at idle (muzzle ring toward the camera); arm clips through the gun on reload
- am180: gun nearly vertical on sprint; charge_thrower nearly gone on sprint
- g3 (MA clips): the left hand carrying the magazine is a detached black cuboid mid-reload

**F. Fine:** lasrifle, tesla_cannon, tau, shredder, uzi (apart from the arm-end block), spas12, chemthrower, liberator.

## Capture issue
n_i_4_n_i got a red give error (item not found for `hbm:battery_pack`): no battery was loaded for that gun.

## Pistol pass (2026-12-13)
Applied to 14 pistol-hold guns (aberrator, 3 heavy + 2 light revolvers, pepperbox, flaregun, 3 laser pistols, lag, star_f,
n_i_4_n_i): `pose.hip.offset` in the built defs and in `tools/ntm_guns/gun_*.json` (`def.pose`), and the first-person model
scale (`display.thirdPerson.scale`, built defs only: regenerating overwrites it) raised.
- short models (light_revolver, flaregun, lag, pepperbox, star_f): scale x1.35, offset [-0.04, -0.02, 0.10]
- long models (aberrator, heavy revolvers, laser pistols, n_i_4_n_i): scale x1.2, offset [-0.03, -0.02, 0.03]. At x1.35 / z 0.10
  their rear end runs into the camera and the gun fills the bottom of the screen.
Verified in the harness (idle / peak reload / sprint): all 14 now show the gun, bigger, on the hand, with less of the sleeve
block. The sleeve cut face still shows on sprint. n_i_4_n_i was re-tuned after the last capture (not yet seen).
Cap: `pose.hip.offset` is limited to 0.1 m per axis by MineAssault.

## Correction (2026-12-13): pistol changes reverted
The pistol scale / hip-offset pass above was wrong and is reverted (all 14 guns are back to their original defs and specs;
only flaregun differs from git HEAD, which is the jar's own `ads` fix). Scaling `display.thirdPerson.scale` without
recomputing `translate` moves the model away from the hand (grip floats above the fist, trigger away from the fingers).
What was learned:
- First-person grip lands at a fixed arm-frame point (-0.0625, 0.625, 0) for every pistol: `translate = H - 0.1 * scale * R * grip`.
  Scaling about the grip (translate recomputed) keeps it in the fist; tested on `lag` at x1.4 and with the hand seated 1.2
  units lower on the handle: no visible change in the level first-person view.
- The fist covers a real-size pistol's grip and most of the slide; MineAssault's own G17 looks the same. This is the MA
  pistol pose, not an NTM-only fault.
- `tools/anim_capture.py` now looks level (`tp @s ~ ~ ~ ~ 0`); earlier captures were pitched ~35 degrees down and hid pistols.
- The tuner (`/ma pose ...`) writes `config/mineassault/pose_overrides.json`; remove it after testing.

## Comically Long Pistol (`lag`), 2026-12-13
Done (built files only; regenerating the pack would overwrite these, `tools/ntm_guns/gun_lag.json` records `motions: ma`,
`soundsFrom: ma_defaults_pistols/g17` and `tools/glb_nodes.py` edits GLB nodes):
- animations/sounds: `animationFamily ma_motions_pistol:pistol` (MA's Glock set, vendored under `ma_motions_pistol`), non-fire sounds
  from the G17; fire / casing / dry fire / mode switch stay NTM's.
- model `gun_lag.glb`: moving part renamed `slide` with `mineassaultRole: slide` (operations `slide`, `trigger`),
  `ma_charging_grab` disabled, `ma_grip_right` -> (0.3, -2.7, 2.4), `ma_grip_left` -> (-1.2, -2.9, 2.0) so the hands sit lower
  on the handle and apart (they were both on x = 0); original in the scratchpad `gun_lag.orig.glb`.
- size: `display.thirdPerson.scale` x1.8 (0.2737).
Still different from the Glock: its slide runs flat along the forearms, the long pistol's points more upward.

## Hold editor (2026-12-13, built, not yet run in game)
In-game tool for moving / rotating / scaling any model node of the held gun live (hand anchors, trigger, slide, root):
- MineAssault worktree `~/Codebases/MineAssault-hold` (branch `hold-editor`, off the commit the instance jar was built from,
  plus the alt-fire HUD prompt): `anim/HoldEdits.java` (edit layer applied in `GunPoser.blendState` and the reference pose,
  rigs rebuilt on change), `anim/debug/HoldEditorScreen.java` (GUI), `/ma hold` or the `]` key. Edits live in
  `config/mineassault/hold_edits.json` (saved on close or Save).
- `tools/apply_hold.py` bakes an edits file into the pack GLBs and keeps it in `tools/ntm_guns/hold/<gun>.json`.
- Why `lag` ended up held too high: the model is seated so `ma_grip_right` sits in the fist. Moving that anchor LOWER on the
  model moves the gun UP in the hand (and exposes the trigger). The anchor belongs at the trigger / handle top.

## Pivot and anchor checks (2026-12-13)
- `tools/clip_pivot.py`: for guns on MineAssault donor clips, flags parts a clip turns about a point the part is not at
  (the G3 charging handle: centre travel 8 model units). No other donor-clip gun is flagged (awp family, lag).
- `tools/hold_anchor_check.py`: where grip_right / grip_left land in the arm frame. Right grips are within 3 cm of the
  hand point on every gun except lag (5 cm, hand-tuned with a hip offset); no gun lacks anchors. So the floating hands and
  missing arms in the visual review are not a right-grip placement error: the left anchor against the real handle, and the
  arm solve, need looking at in game (hold editor, clip motion panel).

## Heavy revolvers on MineAssault's revolver family (2026-12-21)
The three heavy revolvers play `ma_motions_revolver:revolver` (vendored) with the Rhino's handling sounds; NTM's own draw / inspect /
fire clips and reload sounds no longer play on them. `tools/revolver_crane.py` adds the crane, cylinder pivot and round nodes (edits
the built pack: regenerating overwrites it). Seen in the harness: reload loads and animates on all three. Firing not checked (the
harness attack key fired no revolver, the untouched light one included). The arm / hold pose faults are unchanged.
`tools/anim_audit.py` still reads the unused `motions/heavy_revolver*` clips for them.

## Light revolvers on MineAssault's break-action family (2026-12-21)
Both play `ma_motions_gl:break`, like the flare gun, with its handling sounds (`tools/revolver_break.py`, edits the built pack).
Barrel and drum tip down, one cartridge is shown going in, all rounds load at once. NTM's draw / inspect / fire clips and reload
sounds no longer play; the break family has no fire clip. Seen in the harness: `light_revolver` frames; the Atlas only by its feed
count. Firing not checked.
