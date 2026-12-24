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
Not a bug. The key only shows the ammo counter at the bottom right for a few seconds (`LocalGun.keys`); MineAssault has no
gun motion for it, on its own guns either. Seen in game on bolter, egon and folly.

## Key conflict
Gone: MineAssault now ships Inspect without a key (it was `H`, which also opens the WFMedical screen).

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

## Pistol handles in the fist (2026-12-21)

The handle of most NTM pistols showed above or behind the first-person hand. Fix: the right-grip anchor per gun in
`tools/grip_seat.py` (moves both grips and the third-person translate; rerun after `ntm_gun_pack.py` and
`revolver_break.py`).

- Move the anchor mostly **forward**. Up also seats the handle, but lifts the arm over the sights when aiming.
- Check rest, aim and run, not just rest. A held right-click only zooms from the hip; a tap (< 4 ticks) raises the sights.
- Reloads (real reload, old vs new anchors): same motion either way. Pre-existing: pepperbox loads with no animation;
  large arms fill the view in aberrator and heavy revolver frames. n_i_4_n_i (no battery given) and laser pistol (ammo
  not consumed) not verified.
- Running: MineAssault holds pistols at the far end of a straight arm, its own pistols included. Not changed here.
- Not done: coilgun (not on screen in the test instance, which has local hold edits for it), lag (hand-tuned), third
  person (not looked at).

## Whole-load reloads never played (2026-12-21)

MineAssault plays an internal-feed load as loadStart/loadLoop/loadEnd, never reloadTactical/reloadEmpty. 17 NTM guns with
`perRound: false` had only reload* clips, so ammo arrived with no animation or reload sounds (pepperbox, double barrels,
MAS-36, coilgun, laser pistols, lasrifle, launchers, minigun). `tools/whole_load.py` gives each a loadStart from its
reloadEmpty clip and sounds; rerun after `ntm_gun_pack.py`. Checked in game: ammo loads and the clip plays. Faint ones:
lasrifle and minigun (clips barely move). Tesla cannon has no reload clip.

Pepperbox, made visible: scale 0.19 -> 0.284 (`tools/grip_seat.py`, `SCALE`), and its reload tip cut from 90 to 50 deg and
its drop from 19 to 2 cm (`tools/pepperbox_reload.py`, rerun after `ntm_gun_pack.py`). Still small past the straight arm.
Pepperbox handle: the old anchor sat in empty space below the handle, so the gun floated above the fist. Now (-1.9, 4.2)
(y, z), by the mesh's handle; check an anchor against the model side view, not only by eye in game.

## Pepperbox reload, hand keyed (2026-12-21)

NTM's clip only stands the gun on end. `tools/pepperbox_reload.py` keys its own (3.35 s, as before) with MineAssault's
`malib.keyed`: gun in close with the barrels up and left, left hand feeding a ball to each of six muzzles, cluster turned
60 deg between, spin, cock; per-ball sounds. It adds `ma_load_socket` / `ma_round` / `ma_held_round` to the model, so the
def needs `single_round_load`: without it MineAssault refuses the whole pack and the game dies at startup (the crash
report blames a Flashback font; the real error is the PackException earlier in `latest.log`). Replaces the tip/drop
scaling above. Rerun after `grip_seat.py` and `whole_load.py`.
keyed stops dead at every key, which reads stiff: the script runs weapon and cylinder through a damped spring, rounds the
hand path. The held ball is scaled to the bore (`BIG`). Overshoot and a push per ball read as shaking: the springs are critically
damped. The hammer cocks about its own hinge (`HINGE`), not the model origin. The other pepperbox clips have their
positions scaled with the gun, or the hammer and cylinder swing off their pivots.

Recording frame by frame with `/ma hold seek`: set `[sway] scale = 0.0` in the instance's
`config/mineassault/server.toml` first (and restore it). Breathing sway runs on real time, so slow captures played back at
60 fps turn it into a 6 px shake that is not in the clip.

## Lever guns: per-round loading (2026-12-22)

The `load_loop` of henry (x3) and maresleg (x2) moved nothing: NTM's cycle moves only a shell bone no channel maps.
`tools/lever_reload.py` builds load_start / load_loop / load_end: the gun follows MineAssault's pump load clips (roll-in
timing, overshoot; in the loop one soft give per round, since MA's pump kick read as jitter) through a held pose per gun; right hand stays on the grip, left hand feeds at NTM's
spots (GunAnimations: Henry = front of the magazine tube, muzzle sleeve swung 90 deg as the `feed_cover` part; Mare's
Leg = top of the receiver, lever held open). Henry left grip anchor raised from y -0.6 to 0.45 (it sat 8 cm under the
tube). MA's own right-hand feed was tried: the arm covers the whole action on these guns. Rerun after `ntm_gun_pack.py`.
Seen in game on henry and maresleg only.
Still to do: liberator (static loop too), then the reloads with no left hand (mas36, flaregun, coilgun, launchers,
minigun, folly, autoshotgun_shredder).

## Standalone gun client (2026-12-22)

`tools/gun_client.py start|stop`: dev client (`gradlew runGunClient`, `run/guns/`), no Prism, muted, workspace 15, sway
off, sky platform at `0.5 250 0.5`. Point harness scripts at it with `WFNTM_INSTANCE=<repo>/run/guns`. It reads the pack
from `src/main/resources` at boot; restart to pick up new clips (about 80 s). Uses `-PlocalAhf`: the AHF snapshot
published 2026-12-22 has no `AhfHooks.addFlying`, so a plain build of wfntm does not compile.

Mare's Leg pace (2026-12-22): `load_loop` 0.3 -> 0.85 s. The motion JSON's `end`
(`mineassault/wfntm/motions/<gun>/load_loop.json`) is the action's real duration, so a longer clip alone does nothing,
and loading 6 shells now takes about 3.3 s longer in play.

Holding the shell (2026-12-22): the player arm is far wider than a shell this close to the camera, so a hand target at
the shell hides it or leaves it hanging beside the arm. `nudge` (player frame) puts the hand slightly behind and below
the shell. Tune in game: seek `loadLoop` with `/ma hold`; `gun_trace` gives the palm's screen position.

## Liberator loading (2026-12-22)

`load_loop` was static, and `shell1..4` were not children of `chamber`, so they hung in the air when the gun broke open.
`tools/liberator_load.py` (rerun after `ntm_gun_pack.py`) reparents them, shows them by rounds loaded (`roundNodes`),
raises the gun breech-first and has the left hand feed one shell per loop (0.85 s; load_end 0.3 -> 0.6 s). Every loop
feeds the next barrel: the incoming shell is the gun's own shell model under a `cylinder` node (90 deg per loaded round)
inside the held round, so the hand's path stays put. Checked in game: full 4-round reload. To record a real reload
smoothly: `/tick rate 4`, screenshot in a loop, play back 5x.

The load is played from MA's M79 break load (`ma_motions_gl` `break/load_start.glb`): its gun, barrel and left-hand
paths at its own timing (right hand loads, left cradles the receiver), gun lifted by `LIFT` (ours would be off screen).
The right hand is not copied: the M79's hand only meets its round through MA runtime fits, so sampled raw it floats
apart from our shell. It carries the shell up from below right and down the bore, the arm coming in from the right
(`FOREARM`, `NUDGE`): pointed any further back it passes through the receiver and hides the barrels. Two test clients on
one machine need different harness ports (this checkout's `gun_client.py` uses 25592) and tile to half width unless
floated to a fixed size.
A held round must stay seated until the end of loadLoop: the server loads it (and `roundNodes` shows it) only when the
step ends, so hiding it at the insert leaves an empty barrel. The loop-to-loop dip (crossfade of the held round + late count) is fixed in MineAssault: `Sample.loaded`,
`GunPoser.cutHeldRound`, `GunDrawState` shows seated rounds early. Until that build is in `~/.m2`, run the gun client with
`GRADLE_OPTS=-Dmaven.repo.local=<repo holding it>`. Copy a donor clip like this rather than

Sound delays: the NTM reload samples peak 0.19..0.31 s after they start, so set `delay` that much before the moment.
To check sound without speakers, `GUN_WAV=out.wav tools/gun_client.py start` (OpenAL wave writer only). Third person:
the gun is small and the held shell sits behind the forearm (the M79 looks the same; drawn, checked at 6x scale).
posing by eye; two rounds of eyeballed poses read as awkward. Left grip is the handle under the barrels (`FORE_GRIP`). Test screenshots are larger
than 1280x720: resize before pasting into a contact sheet or it is silently cropped.
Inspect (2026-12-23, `inspect()` in `tools/liberator_load.py`, sounds included, approved): NTM's clip left the gun still and
raised the left arm across the screen. Now MA's pump-shotgun inspect carries the gun, the left hand stays on the front
grip, and the barrels break open to show the shells. The pump's own check pose is off screen, so `CHECK_TURN` replaces it.

The shell that "vanished" as the barrels shut was MineAssault pinning it to the trigger hand: any hand within 12 cm of a
moving round counted as carrying it, still or not. Fixed in `MotionBinding.pinRun` (a hand that does not move carries
nothing). Sounds: MA's pump inspect set plus the reload's open / close clacks, each placed by its audible start
(`SOUNDS`); checked in a `GUN_WAV` recording, all within a tick of their cue.

## MAS-36 clip of seven (2026-12-22)

`tools/mas36_load.py` (run after `whole_load.py`): bolt open, NTM's clip seated from above, rounds thumbed down, clip
flicked off, bolt shut; 2.15 s as before. Gun path, left hand and bolt hand come from MA's Kar98k load. Clip = the
`held_round` node, rounds = a `feed_cover` node; both rest inside the receiver, because MineAssault blends from the rest
pose and a visible rest flashes as the reload starts and ends. A `load_socket` node needs `single_round_load` in
`operations` or the pack is rejected. The rifle's own `bullet` node takes the `hammer` role only so the clip can hide it
until the new rounds are in (NTM does the same).

## Flare gun (`tools/flare_load.py`, after ntm_gun_pack.py)

- Barrel was hinged at the rear; NTM hinges it in front of the grip. Re-pivoted.
- Own family `wfntm:flaregun_break`: the M79's gun path and barrel timing, but the left hand brings NTM's shell from
  below, seats it and pushes the barrel shut (a one-handed pistol cannot lend the right hand).
- M79 sprint dropped (the gun left the screen); MineAssault poses it as for its pistols.
- M79 inspect took the gun off screen for ~3 s: own 8.6 s inspect (the Glock inspect's gun motion plus a chamber check;
  its clips cannot be used as they are, they need slide and magazine roles). The light revolvers (`break_pistol`) use it too
  (`revolver_break.py`, run after flare_load.py).
- Sound check: set `enableVsync:false` in run/guns options.txt, or the hidden window renders ~1 fps and delays snap to
  whole seconds. If the client dies with "trouble handing off the window", set `earlyWindowControl = false` in
  run/guns/minecraft/config/fml.toml.

## Reloads without a hand: launchers, miniguns, Shredder, coilgun (2026-12-23)

`tools/hand_load.py` (after `ntm_gun_pack.py`, any time before `revolver_break.py`). The conversion kept only NTM's movement of
the gun and dropped the rocket / drum / shell tracks, so nothing was ever carried. One table entry per gun: where the
opening is, how the gun turns to show it, when the round slides, what the hand holds.

- Rounds are NTM's own meshes on a `held_round` node. The minigun's ammo box is cut out of the gun mesh (`split`); the
  coilgun's round, breech and cradle are modelled in the tool (NTM has none of them).
- `roundNodes` hides rounds that are not loaded: launchers now look empty when empty.
- Lengths: NTM's kept for the launchers and folly. Longer, or a hand cannot do it: coilgun 1.0 -> 2.1 s, minigun and
  hell 1.05 -> 3.6 s, lacunae -> 2.8 s, quadro 2.75 -> about 5.4 s for four rockets (each is loaded on its own), Shredder 2.2 -> 2.6 s.
- Muzzle left (`turn` y+) shows the gun's left side. Turned the other way the hand works behind the gun, out of sight.
- The clip must end with the round seated and the gun still (asserted), or both jump as it ends.
- **Arm ends in view / odd bends**: the arm is 0.59 m. A hand further than that from its shoulder drags the shoulder into
  view. The generated `butt` was the tube's tail, which pushed the gun out of reach, and the grip nodes were off the real
  handles. `butt` and `grips` in the table fix both; the tool prints `ARM END ON SCREEN` when a pose is out of reach.
- `hold` is the point the fingers close on. On the surface of the round it reads as a gap in game; put it inside.
- Long tubes pass low right of the head (`around`), or the tail sweeps through the camera.
- Minigun belt: MineAssault's live belt (`belt` in the magazine and motion defs), box and links are own models, the painted
  belt is removed. A box given empty draws no belt: test with `wflib:mag_contents` filled.
- Quadro: MineAssault's per-round load (`loadStart` / `loadLoop` / `loadEnd`); the `cylinder` role turns to the next tube.
- To rebuild a model from scratch, restore the glb from `ntm_gun_pack.py` first: `model()` skips one already done.
- Lacunae: a laser with an internal store, so no belt at all. The painted one is cut off (`bare`); a rigid cable in its place
  still read as stiff bullets.
- Missile launcher: the screen box sticks out left of the breech and hides it below about 55 degrees of yaw. Turned less, the
  missile goes in out of sight; turned more with the gun left of centre, the right arm crosses in front. So: yaw 55-60, opening
  right of centre and close (z -0.42).
- **Against MineAssault's own loads** (M79, M320, RPG, RPG-7, sampled from the clips): the gun's turn peaks at 260-370 deg/s where it
  opens and shuts, ours were 80-160; theirs hold still 0-15% of the time; all but the RPG dip 5-9 degrees first. Ours now dip
  into the move and tip with the seating push (`weapon()`).
- **A `points` name must not be a role's name.** `keyed.py` looks roles up first, so the hinge point `chamber` gave the node's origin:
  the missile launcher's tube left its housing as it swung (0.13 m aside), and folly's `bolt` had the same clash. Now `<channel>_hinge`,
  asserted.

### Coilgun after Deep Rock Galactic's (ArmsKore coil gun)

- Timeline copied from its reload (1.9 s there, 2.1 s here): muzzle up, rear cap drops open, ball brought in and let go over the
  cradle, floats while the gun rolls, cap snaps shut on it, muzzle kicks, settle. `dome` cuts NTM's rear dome off as the cap.
- Light: `gun/client/NtmCoilgunClient` + `shaders/core/coilgun.fsh`, drawn over the gun through MineAssault's
  `view/GunDrawObservers` (new). Shot: coils blue-white cooling to violet, arcs, cyan burst. Open breech: green rings and shafts, a
  bolt to the floating ball. Cap shut: a charge runs down the coils. It follows game time, so it slows with `/tick rate`.
- The matrix the observer gets is camera-relative world, for the hand too.
- MineAssault's hand layer is supersampled and its depth never reaches the screen: ask `HandLayer.supersample(1)` on glowing frames,
  after `SightFocusFx.gun` (it sets the factor), or the light shows through the gun.
- `recoil.feel` 0.16: at 1 the slug's momentum on a pistol grip flipped the gun over at every shot.

## Launcher inspects (R14, R15)
`LOOKS` in `tools/hand_load.py`: own poses, following only the rhythm of MineAssault's RPG-7 inspect (that clip is CC BY-NC-ND, no derivatives).
The `missile` node sits under `front`, so the loaded missile swings with the opened front.
A round node with its own mesh and no child gets WFLib's cartridge drawn on it as well (a stray small rocket on the open launcher): `own_rounds()` moves each loaded round's mesh to a child node.
Filming: MineAssault ships Inspect without a key, and pressing an unbound mapping does nothing; `run/guns` binds it to F13. `ma hold play <action>` + `ma hold seek <s>` shows any clip frame by frame, unjam included.
An `options.txt` without its `version:` line is read as an ancient one: named keys then fail to parse and every setting falls back to its default.
Right arm through the housing: the bar it holds is on the far side, and with the launcher side-on there is no way to it except through the housing. `right`/`pipe`/`lift` take the hand over the top to the near-side pipe for that part of the clip (0 cm inside the housing while side-on; 13-24 cm before).
A client on a hidden Hyprland workspace with vsync on draws about one frame a second: set `enableVsync:false` before filming.

## MK108 hold and reload (R13)
`GUNS['mk108']` in `tools/hand_load.py`. MineAssault's own `lmg` reload barely yaws (8 up, 1 side, 15 roll); yawed further, the drum's left face and the hand on it turn away from the camera.
Held like the minigun (`'stance': 'hip'` writes `pose.hold`), so it no longer aims. At its old 1.95 m the rear handle sat 0.52 m behind the eye and every reload hauled the gun out and back; `scale` 0.68 makes it 0.95 m (the real one is 1.06) and puts both handles in reach in front of the eye.
Third person places the gun by `ma_butt` even in the hip hold: with that point ahead of the rear handle the right arm folds backwards. Keep it behind the handle.
Belt: NTM draws a grenade belt from the drum up the left side into the breech; the conversion had dropped it. It is now MineAssault's live belt (`drum_belt()`): `feed: belt`, one NTM `Grenade` + `Belt` as the link, guides on NTM's own curve. The reload opens the cover, swaps the drum, lays the belt in and shuts the cover, with NTM's sounds. The hand carries the belt from below, or the arm hides it going in.
`motion.belt.held` on a sprint clip shakes the belt loose: only the load, reload and unload clips get it. The loose end stood straight up out of the drum and flopped from side to side: for boxes with their own `ma_belt_mouth`, MineAssault's `BeltView` now curls it over the box's outer side (mouth's -X), solved in the box's own space. From the grab to the feed it is one blended curve (`BeltStrand`), not the chain: the chain fits whole links between hand and drum, and with grenades this big it snapped at every change of count. Only the belt's end shows until the hand pulls the rest out, off to the side (`hands.pull`) so the forearm does not cover it. `reload_empty` is the plain timeline; `reload_tactical` adds `strip`: the old belt lifted off and back to its drum. A motion's `swap` is when the drum in hand becomes the new one: without it a dry gun's new drum showed the old one's zero rounds, so no belt. The miniguns' rounds are sized from each gun's scale to NTM's 0.9 unit slot (`link_size`); a fixed size also crashed `minigun_hell`, as WFLib's `BeltChain` holds only 12 links per guide + 1 on the guide path.
`loadStart` is what a gun with no drum in it plays: `first_mag()` builds it from the reload without the moves that take the old drum out.
`unload` comes from the same reload (`unload_mag()`), and `Run` swings the sprint about the front handle: the minigun sprint clip it had turns about the rear one and took the gun off screen.
`ma hold play loadStart` draws no drum, as nothing is being inserted; check that clip with a real reload key.
A magazine model hangs by its `ma_mount` on the gun's `mag_socket`; its mesh is not in gun coordinates.

## Doubled walls (z-fighting)
Thin walls modelled as an outer and an inner face in the same place flicker, since our materials draw both sides. Seen on the Stinger's antenna cage; `single_walls()` drops the inner faces.
The cage's stepped slanted corner is NTM's own pixel texture. Other models have coincident faces too (largest: fatman, mk108, autoshotgun/shredder, folly's cog); not looked at in game.

## Bolter, egon, folly, sprint (R5, H2, H6, S2), 2026-12-23
- bolter: drawn at 1.15 instead of 1.45 (`scale`), eye point 5.2 units back when aiming: 1.8 was in the player's face. Grips were
- bolter, second pass: butt point 5.95 back and hip z -0.09 (right hand 0.33 m ahead of the eye, was 0.11), right hand up under the trigger guard; reload poses sit close to the hold.
- `ma hold play` draws a magazine only when one is loaded.
- egon: held like Half-Life 1, NTM's model untouched (user: do not alter it): bore ahead, left hand on the side handle, top handle
  up right of the crosshair. That takes a hold ~0.6 m out; the right hand sits on the hose behind the view. Hip hold, so no aiming.
- folly: sight line through the square window. `NtmScanner` + `gun_screens.fsh` + `scan_body` make it Black Ops 2's millimeter
  scanner: only while aiming, one pulse every 3 s. The glass flashes white, ~0.25 s, then a front rolls over the terrain at 18 m/s to
  25 m, lighting edges and block patterns; an enemy hidden by cover or smoke shows as a pale plate from the moment it reaches him,
  ~0.6 s. Bodies are posed on contact into vertex buffers and dropped once faded (they would mask those behind); the rest is
  shaders. Smoke = finished world minus the world before see-through things. `display()` makes the glass a
  screen (scanlines, rolling band, fringe, curve); the curve is zero at the crosshair, so aim stays true. No
  crosshair until the sight is raised: off the eye it lands on the launcher's own side. Own `sprint` clip: the default bobbed it into the face.
- Sprint lowering is MineAssault's own style (numbers in `animation-issues.md` S2), estimated from model area in view.
