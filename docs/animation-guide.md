# Gun animation guide

Start here to check, fix or make a gun animation in the `wfntm_guns` pack. It holds the standard, the workflow, the traps
already paid for, and what is left. Written 2026-12-24 from the work on `integrate-20261223`.

| Doc | What it is for |
|---|---|
| this page | how to do the work |
| [animation-research.md](animation-research.md) | why motion looks right or wrong; techniques and studies |
| [animation-scan-results.md](animation-scan-results.md) | every fault found on all 65 guns, before the rework, ranked |
| [animation-crack-detection.md](animation-crack-detection.md) | design (not built) for finding parts that come off the gun |
| [animation-rework-plan.md](animation-rework-plan.md) | the original plan behind the batches |
| [animation-maresleg.md](animation-maresleg.md) | the broken Mare's Leg: open issues and what was tried |
| [animation-issues.md](animation-issues.md), [animation-findings.md](animation-findings.md), [animation-audit.md](animation-audit.md) | older lists; some entries are out of date |
| [ntm-ammo-models.md](ntm-ammo-models.md) | the round models and their scales |

## The standard

These come from review of real clips. Each one has been sent back at least once.

**Holding**
- Hands are on the handles, and the trigger hand is by the trigger. No hand floats beside the gun or holds it by thin air.
- The back or cut end of an arm is never on screen. No arm bends oddly.
- No hand or arm passes through the gun, the other arm, or a moving part. Look at the hammer, the slide and the open breech.
- The gun is not so close that it fills the screen, nor so small or far that the hands cover it.
- The aimed view shows the sights, with nothing in front of them.

**Loading**
- The round is held in the fingers until it is home. It never floats, lags behind the hand, or pops in after it.
- It goes in the way the real one does: right end first, along the bore, centred on the hole, at a size that fits the hole.
- The gun opens where the model opens (hinge side, tube, breech), and parts stay on their hinges.
- Working a slide or bolt means taking the part that moves, from where a hand could: a pistol's from behind and over the
  top, not from the side.
- An empty gun does not show rounds in it. The old magazine leaves before the new one comes.
- Loading has its own pace: a shell every 0.85 s or so reads as natural, 0.3 s does not.

**Motion**
- MineAssault's own clips are the reference. Compare with the nearest one before keying (M79 for break actions, Kar98k for bolt
  and clip, the pump family for shell by shell) and copy its gun path if it fits.
- The gun leads and the hands follow. It moves in all three axes, overshoots a little and settles. It gives when something is
  pushed in.
- No shaking hands, no jitter on contact, no dead stops at passing poses, no long freezes.
- An inspect turns the gun to show both sides and does something with the hands. A half-second wobble is not an inspect.

**Coverage.** A gun is done when all of these were looked at: idle, aim, sprint, **draw**, takedown, fire, every reload
(empty, tactical, start / loop / end, unload), charge, inspect (loaded, empty, unloaded), unjam. Draws were skipped once and were broken.

## Workflow

Work in batches: several guns, checked together, then one video for approval. Do not re-bake clips that were approved unless
the scan flags them or you are asked to.

1. **Back up** the gun's GLB, definition and both motion folders somewhere outside the repo.
2. **Look first.** Scan it and photograph it before changing anything.
3. **Edit the spec, not the clip.** Clips are generated; change the script and rebuild.
4. **Scan** the rebuilt guns.
5. **Photograph** the moments that matter: contact, seating, the hand leaving, the first 0.3 s of the draw.
6. **Real reload** with the key, not only the preview: the preview cannot show whether the round stays or the gun loads.
7. **Film** at 30 fps, look at a contact sheet of the frames yourself, then send the video.

```bash
# 65 guns take a while; name the ones you changed
python3 tools/anim_scan.py star_f aberrator --out run/anim_scan/batch
python3 tools/gun_client.py start         # hidden, muted, its own world; reboot after every rebuild
python3 tools/gun_shots.py pose /tmp/shots star_f aberrator
python3 tools/gun_shots.py clip /tmp/shots star_f:draw:0.1,0.2,0.3,0.5
python3 tools/gun_shots.py reload /tmp/shots star_f
python3 tools/gun_shots.py film /tmp/film star_f:draw:0.55 star_f:reloadEmpty:3.0
ffmpeg -framerate 30 -i /tmp/film/%04d.png -vf "scale=trunc(iw/2)*2:trunc(ih/2)*2" -c:v libx264 -crf 16 -pix_fmt yuv420p out.mp4
python3 tools/gun_client.py stop
```

Setup: `MineAssault` and `WFLib` checked out beside this repo (in a `wfntm-merge` worktree the tools look for `MineAssault-merge`
first), with `PYTHONPATH=tools:../MineAssault/tools`, and the mod versions in `gradle.properties` in the local Maven repository.
Extra Gradle arguments for the scan go in `GRADLE_ARGS`.
Checkouts elsewhere: `WFNTM_CHECKOUTS=<folder>`. `GUN_HEADLESS=1`: client in a headless gamescope. `anim_scan.py` needs scipy.

The client uses port 25592. Other worktrees have their own clients on other ports; never stop or drive one you did not start.
Filming runs at about 2 to 3 frames a second, so run it in the background.

## Which script owns which gun

Run `ntm_gun_pack.py` first if you regenerate the pack; it overwrites what the others made, so rerun them after it.

| Script | Guns |
|---|---|
| `hand_load.py` | most: launchers, miniguns, coilgun, MK108, bolter, folly, pistols, laser pistols, Fat Man, extinguisher, Congo Lake, charge thrower, double barrels, submachine guns, AM180, auto shotguns, Hangman, M2; also inspects, unjams, draws and sprints (`LOOKS`) |
| `congolake_model.py`, `m2_model.py` | meshes + sheets in NTM's style (kit: `ntm_mesh.py`); then `hand_load.py <gun>` |
| `mag_shapes.py` | ammo counter's magazine outline (`hudShape`); written for `lag`, Star F, Aberrator |
| `lever_reload.py` | loading of the three Henrys and two Mare's Legs. Rerun it for a gun after `hand_load.py` rebuilds that gun |
| `mas36_load.py`, `flare_break.py` + `flare_load.py`, `revolver_break.py`, `pepperbox_reload.py` | MAS-36, flare gun, light revolvers, pepperbox |
| `reload_dip.py`, `damp_motion.py` | stand-in dip for guns with no NTM reload; toning down NTM's wild ones. Run once, not idempotent by nature |
| `obj_ammo_glb.py` | round models from NTM's OBJ files |

Always name the guns. With no names a script rebuilds all of its guns, approved ones included.

### `hand_load.py` in short

`GUNS[gun]` is the hold and reload, `LOOKS[gun]` the other clips. Copy the nearest gun and change numbers.

- Positions are model units in the gun's frame: x right, y up, +z back. `poses` are `[time, [pitch, yaw, roll], [x, y, z]]`, metres
  from the hold. +pitch lifts the muzzle, +yaw swings it left, +roll tips the top left.
- `grips`: where each hand sits. The drawn arm runs 4.8 cm past its target and is about 8 cm thick, so a grip on the surface
  looks sunk in; use `reach`.
  Imported grips and `trigger` = guesses from proportions, often off the handle: check against the mesh before building clips.
  Rear handle at the gun's end: `butt` further back, or the hand is behind the eye.
- `carried_by`: gun mesh that belongs to the magazine (`autoshotgun` shells).
- `slide`: the round's distance from its seat over time. `grab`: where on the round the hand is. `hold`: across it.
- `hand`: what the left hand is on (`rest`, `pouch`, `round`, `old`, or a point on the gun).
- `right` + `pipe` + `pulls`: right hand leaves its grip for `pipe` and travels with the part `pulls` names.
- `whip` / `spring` (look), `damping` (reload) = Hz, damping: under 1 overshoots. Evenly spaced keys look linear even sprung: wind-up, fast middle,
  held pauses (user 2026-12-24). `whip` springs about the opening: far muzzle near the eye.
- `pistol(...)`: magazine pistols whose slide is worked by hand after an empty reload.
- `drawn(end, hand)`: a draw. `takedown` is the draw backwards.
- `scale`, `hip`: size, and offset of the hold (at most 0.1 m).
- `hand_load.py --looks <gun>` redoes only the `LOOKS` clips and leaves model, hold and reloads alone.
- `carry` (in `LOOKS`): what the left hand (`'item'`) takes to or from the gun, keyed by points of the gun or, with `None`, of the view. `part`: a
  part of the gun itself (cell, capacitor), otherwise the `toy`. Overrides a reload when the `LOOKS` name is `reloadTactical`, `reloadEmpty` or `loadStart`.
- `righty` (in `pistol(...)`): the cocking handle is on the right side, so the right hand works it from there while the left holds the gun. A left arm
  sent across goes through the receiver (carbine, grease gun). Keep the gun nearly level then, or the arm covers it.
- `toss` (in `LOOKS`): [from, to, turns, height m, point it turns about]: the gun is thrown up, turns over on its own and is caught; the right hand
  stays on its own path. Never spin a gun in the hand (user, 2026-12-25). `tossed()` makes the whole inspect.
- `toy` = (`TOYS` name, height m) + `squeeze` (Tesla cannon): a thing in the left hand during an inspect, drawn as the held round. It shows only in clips that key
  the `round` channel, needs `single_round_load` in the gun's `operations`, and its texture must be in this pack (boot is refused otherwise).

## Traps

- Recording a headless client: several sessions can each run a `gamescope`. Match the PipeWire node's client pid to this client's `client.pid`, not the first node.

**Engine**
- MineAssault lowers the gun off screen itself for the first half of a draw and takedown (`DrawLead`). A draw clip that lowers it too
  shows only its last frames. Key only the turn and the settle.
- An empty round node draws the calibre's model in metres, tail at the origin, nose +z. A round loaded backwards or off centre
  is usually the model: rebuild it with `obj_ammo_glb.py --nose +z --bore`.
- The GLB is a half-turn about y from NTM's OBJ: x and z change sign.
- `hold: pistol` puts the grip 0.42 m out, so small guns look tiny. Fix with `scale` and `hip`, not by moving the camera.
- Guns with `hold: hip` (flamers, miniguns, charge thrower) never aim. That is by design.
- `path()` in `mas36_load.py` eases to a stop at every key. Use `spline()` or a spring for new motion. Filter the gun first and
  work the hands out from it, or contacts drift.
- The scan lists a double barrel's top lever as "clear of the gun": it rides the open barrels. Not a fault
- Look for the same gun in MineAssault first and use its clips. The StG 77's charge and unjam are still its AUG's
  (`ma_motions_bullpup`), copied over; its magazine changes are keyed in `hand_load.py` since batch 9, so the magazine is seen
- Two rounds carried at once leave one floating. Load them one at a time: `each`, `rounds` (double barrels). Do not
  throw out spent shells in the same clip: it reads as two sets of shells
- A magazine must be drawn at its gun's scale: compare `display.thirdPerson.scale` in both files.
- When a gun moves to another animation family, drop its sounds for clips the new family lacks: the pack is refused at boot
- The scan needs `GRADLE_OPTS`/`GRADLE_ARGS` where the build does; without them every clip reads "missing or not playable"
- New image in a gun GLB: `extras.resourceLocation` required, else plain white in game
- `hand_load.py fireext` splits the bottle's mesh and cannot run on its own output. Put the unsplit GLB back first
  (`git show aa39681:src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models/gun_fireext.glb`).

- Breech or well over about 0.35 m from the eye: the arm stretches and the sleeve shows (cyan on the default skin). The scan misses it.
- A carried round drawn off its seat until the hand lets go, though the clip is right: MineAssault pins it where the hand comes nearest
  within one run of moves (gaps up to 0.25 s merged). Keep the breech still for longer than that after the round is home. Compare
  `ma_held_round` with the barrel in the scan's `traces/`.

**Checking**
- The scan lists the double barrels' open barrels as a loose part. They turn about NTM's hinge and touch the stock.
- A clean scan is not a good clip. It misses hands covering the action, wrong direction, wrong hinge side and bad pacing. Look.
- Limits come from MineAssault's own guns, so they are loose. A finding at 1.0 x the limit is a hint, not a fault.
- Stills miss clipping between them. Take photos every 0.05 s around a contact.
- The preview (`ma hold play`) of a gun that was never loaded shows no magazine. Reload it once first; `gun_shots.py` does.
- The game reads the pack at boot. If a photo looks the same after a change, check that you rebooted.
- After a preview (`ma hold`), real clips can stay frozen until the client restarts: the rounds count up and the gun does not move.
  Run `gun_shots.py reload` on a fresh boot, before `clip` or `film`.
- Photos of a live reload come at 4 to 5 a second, which is choppy as a video. Send `tick rate 2` first, take them, and play them back
  ten times faster (about 50 a second); then `tick rate 20`. Rounds loaded one by one need this, as `film` cannot show the count change
- Aiming is a toggle on a quick click. Holding the button only zooms. The key hints at the lower left go away while aiming.
- Photos sort by name: pad the times, or 0.2 lands after 0.26.
- Sound can be captured to a file (`GUN_WAV=out.wav gun_client.py start`), but check timing against the contacts by number: `sound_check.py [gun...]`
  lists handling sounds with nothing moving at their peak; `--fix` levels volumes, brings late seatings forward and applies its `OWN` list.
  It ends with `gun_sounds.py`, which puts our own recordings where the parts stop ([gun-sounds.md](gun-sounds.md)).
  `hand_load.py` runs the fix for the gun it builds; run it by hand after any other tool rewrites a gun's sounds.
- The game shows a part that is ever hidden (scale 0) at one constant size, unless its axes are scaled unevenly (`squeezed`). Never shrink it to
  tiny instead: it flashes up as the clip fades out.

## State, 2026-12-26

**Approved:** pepperbox, Henrys and Liberator (reload, inspect), MAS-36, flare gun reload and inspect, light revolver reload and
inspect, launchers, coilgun, miniguns, MK108, bolter reload, egon, folly, laser pistol reload.

**Approved with batch 2:** Star F and Aberrator (draw, reload), charge thrower (draw, reload), and the draws of the bolter, laser
pistols, Mare's Leg, Fat Man, extinguisher and Henrys.

**Redone and shown, no complaint but no clear yes:** batch 1's Fat Man side panel, extinguisher bottle, Congo Lake and sprints;
batch 2's bolter and laser pistol inspects and unjams.

**Batch 3, approved:** draws of the flare gun, light revolvers, N.I.4.N.I. and AMATs; both double barrels (reload,
inspect, grips, one shell at a time); the StG 77 on MineAssault's AUG reloads (upstream keyed its own versions of these two; ours were
kept in the merge of 2026-12-24); the missile launcher's reload and shoulder position after Fallout 3 (the front falls open, the launcher sinks to the lower
right, the missile drops in upright, a flick up shuts it).

**Started:** the ZOMG (IMFE-15) (`ntm_zomg_pack.py`, then `hand_load.py zomg`; always both, in that order): draw, put away, fire, sprint,
inspect, and a reload that unscrews the two left canisters and screws in new ones (`Cans`). Waiting for approval. It runs on NTM
batteries; `NtmImfe` is its charged shot and charged beam, `NtmImfeClient` draws and sounds them and throws the view about (`recoil.bipod` in the pack is what gets through on the bipod), `NtmDissolve` turns what they kill to dust, `imfe_sounds.py` mixes the sounds from
NTM's own. The side screen is `imfe()` in `gun_screens.fsh` (one ink, a picture per fire mode, the canister drawn from its own
model by `ntm_zomg_pack.py`); it flips at `NtmGunScreens.CLICK`, which must match the `modeSwitch` clip's jolt and sound. Block damage: `NtmImfe.burn` and `burst` (claims checked in both,
tested in `ClaimGameTests`); `NtmScorch` paints the marks from the terrain's depth, `NtmDissolve.blocks` takes the blocks away. The three canisters on the right never move.

**Batch 7, approved 2026-12-26** (tested at FOV 110, which `gun_client.py` now sets: MineAssault no longer fixes the hands at 70):
draws that show the whole gun coming up (`drawn()` in `hand_load.py`: Congo Lake, double barrels, SPAS-12, Liberator, StG 77, all launchers, pepperbox),
MAS-36 and pepperbox inspects, the flamethrowers' tank swap, lower revolver grips (`grip_seat.py`), the Panzerschreck's eye further
back, and the SPAS-12's front post raised over its folded stock (`raised_post`).

**Batch 7, second round (user's feedback 2026-12-26), approved the same day:**
- Revolvers (three heavy, two light): six open chambers, rounds loaded one by one, cases thrown out. `revolver_rounds.py` makes the
  chambers, then `hand_load.py`. Heavy ones have their own family `swing_revolver` (no spin in the inspect). The two light guns share
  a family: build them one after the other, not at once.
- The light revolvers' latch is a `forward_assist` part: with `charging_handle` MineAssault wants a grab point and drags the loading hand to it.
- MAS-36: right hand by the trigger, a new draw that works the bolt. Flamethrowers: the tank slides forward out of both hoops, then down.
- Stinger: own model, `stinger_model.py` (then `hand_load.py stinger`).
- Arms: `rootArm` in MineAssault's `ViewmodelRenderer` keeps the shoulder behind the eye and draws the forearm longer when the hand is
  out of reach. Without it the sleeve's cut end shows at FOV 110 on about fifteen guns.

- Rounds floated beside the hand (user: "floaty and unconnected to the hands"). Two causes, both invisible in an offline preview:
  the fist was up to 10 cm from the round, and MineAssault crossfaded the hand between loading steps (0.15 s) but not the round, so the
  round went up first. Fixed: `carryHands` in MineAssault's `GunPoser`, and a grip set per gun.
  After a scan run `tools/carry_gap.py`: up to about 1 cm is held. The scan's "part clear of the gun and of both hands" is the same fault.
- **Hands down the tube.** The scan leaves the fist out, so a palm that rides its round into the launcher is not flagged. Run
  `tools/fist_depth.py` as well, and end `grab` outside `opening`: the palm stops at the mouth and the round slides on.
- **Launchers at arm's length, or weightless.** Not tail-up (the grip ends up a metre away), and not side on at chest height either: one
  wrist holding a tube level reads as weightless (user 2026-12-26). The body carries it: `lapped()` in `hand_load.py` drops it off the
  shoulder into the lap, far end down on the knee (about 40-50 degrees), opening 25-35 cm from the eye and facing it, the gripping arm low
  at the screen's edge. A front loader goes the other way, tail under the arm. Weight is in the motion: it drops past its place and settles
  (`spring` 3-4 Hz, `damping` 0.7), sags while one hand is away, gives with the shove, dips before the heave back up.
- `gripped` (`hand_load.py`): the round keeps one place in the fist all the way from the pouch. `hold` / `grab` / `reach` set that place.
- `flare_load.py` and `liberator_load.py` rewrite the inspect and drop later sound volumes: keep only their load clips.

**Holding heavy things (research):** a launcher lies on the shoulder: tube beside the head, its rear off screen, the left hand near the sight or
the front of the gripstock. Most games draw hands and gun with their own narrower FOV (about 55 to 70), so a pose made there falls apart at 110: judge every pose at 110.
Hip-held heavies (miniguns, MK 108, chemthrower) hang low right, both forearms rising from the bottom edge.
Small guns are held up 0.17 to 0.2 m from the eye for a reload, or the arms hide them. The drawn left fist runs about 5 cm past its target.

**Parked:** the broken Mare's Leg, not approved. All its issues: [animation-maresleg.md](animation-maresleg.md).

**Next:**
1. The rest of ranks 2 and 3 in the scan results.
2. The checks in the crack-detection design.
3. M2 approved 2026-12-24. Congo Lake model approved 2026-12-24 (ladder sight stays); open: left sleeve shows in its reload.
4. `lag` (upstream's kept over ours, user 2026-12-24) approved 2026-12-24: own pistol reload; inspect = NTM's look down the barrel, left hand on the barrel (user 2026-12-24).
5. Batch 4 approved 2026-12-24: `uzi` (front hand on the ribbed handguard, not the muzzle: user), `g3_zebra`, `greasegun`, `carbine`.
   `uzi`: right arm hides most of the magazine; muzzle right shows little more and swings 50 deg to the handle.
   Moving parts keep the travel of the clip they replace: compare channels old vs new, the scan does not (zebra's bolt was lost).
6. Batch 5 approved 2026-12-24: `am180`, `autoshotgun`, `autoshotgun_heretic`, `autoshotgun_sexy`, `hangman`.
7. `g3` loadStart approved 2026-12-24 (own family, `only`; every other action = MineAssault's clip).
8. Grips moved onto the handles, approved 2026-12-25: light revolvers, flare gun, N.I.4.N.I., SPAS-12 (`grip_seat.py`, always name the guns: it would undo `hand_load.py`'s
   Star F and Aberrator), Mare's Leg, `g3_zebra`, double barrel, Congo Lake (`hand_load.py`).

9. Batch 6, approved 2026-12-26: new inspects, draws and put-aways for `tau`, `egon`, `tesla_cannon` (the infinite battery's figure, `chuddie`), `coilgun`,
   `lasrifle`, `chemthrower`, three flamers, three miniguns, `mk108`, `folly`, `autoshotgun_shredder`.
   With it: holds of `chemthrower` (left on the top bar, right on the rear lever; `hip`, so it no longer aims), `stinger`, `lasrifle`, `tesla_cannon`,
   `uzi`, `greasegun`, `g3`, `carbine` (`hand_load.py`), `stg77`, AMATs (`grip_seat.py`); reloads of `chemthrower` (canister), `tesla_cannon` (`loadStart`:
   capacitor by the wheel), `lasrifle` (cell). `n_i_4_n_i` never reloads: feed `energy {endless, round}`, which needs MineAssault with that key.
   Tossed and caught: `n_i_4_n_i`, the three laser pistols, `coilgun`. Handling sounds of the whole pack levelled. `stg77` and AMATs change their magazine out of view, MineAssault's clip.

**Known and left alone:** both Mare's Legs hold the gun still for about 0.65 of each shell loaded (just over the scan's limit). Unjams were
only previewed, no real jam was played. Quake Pro FOV needs MineAssault's fixed hip FOV (`WeaponPose.HIP_FOV`), which is a separate change
in that repo. Some reload paths follow existing MineAssault clips; check their licences before reusing them elsewhere.

**Batch 8, approved 2026-12-26** (Star F, Aberrator, Comically Long Pistol, the three miniguns, MK108, Shredder):
- The pistols load close up, and the hand pulls the back of the slide, so the gun stays in view (`PULLED`).
- The miniguns lie in the lap for the box (`LAP`) and have a real `charge` and `unjam`.
- The MK108 rests 6 cm lower (`hip`), which keeps its parts out of the right arm, and has its own `unjam`. Its `charge` still does nothing.
- The Shredder has the auto shotguns' `struck_looks`. Its left palm lies on the drum's side, in the hold and in the reload: the drum is too wide for the arm to reach the handguard past it.
- A hand on a carried part needs both checks: how deep it goes in, and the gap to it over the whole carry. Measure on the scan's
  recorded arms; the offline preview's arm is up to 3 cm off the game's.

**Batch 9, approved 2026-12-26** (SPAS-12, StG 77 reload and inspect, MAS-36 reload and bolt, flamethrower reloads, Tau inspect):
- Nothing moves by itself: a bolt, lever or handle that travels has a hand on it, and a carried round touches the hand and can be seen.
- The MAS-36 is `action: manual`: `fire` ends after the trigger, the bolt is a `cycle` clip in the right hand, and firing never jams it.
  Its rounds rest hidden in the butt (`STOWED`); `Charger` in `hand_load.py` shows them as the left hand brings the clip and thumbs them down.
  The right hand cannot carry the clip: its arm covers the action from every angle.
  `grasp` closes the hand on the bolt knob (the default, `REACH`, left it 5 cm off), and
  `ejectDelay` lets the case go when the bolt is back.
- Run `tools/test_*.py` for the offline tests. `anim_test.py` and `hold_test.py` drive a running game and clear the player's inventory.
- The StG 77 changes magazines with the butt under the arm and the muzzle up and right, so the open side faces the eye. The muzzle sags
  while the left hand is away and jumps as the magazine goes home. A gun held in one hand should always sag like this.
- `ma_held_round`'s mesh can carry its own offset (SPAS-12). Only the game's pose or `carry_gap.py` after a scan tells if a round floats.
- The SPAS-12 loads on its side, the port under the receiver to the eye. A `looks_only` gun can have `each` too. The first shell of an
  empty gun is a look, `loadStartEmpty`, with `into`: it ends in the pose the next shells start from.
- The muzzle to the left shows a gun's left side: an ejection port on the right is then behind it. Load it over the top.
- `build()` now hides the carried round in every clip that never moves it. Before, only looks defined after the reload hid it, and the
  MAS-36's empty clip stood on the rifle through its draw and inspect.
- A thing thrown off the gun leaves in the hand: `Charger` keeps the fist on the clip for `THROW` s, then lets it fly.
- A swapped tank or box goes wholly below the screen between the old and the new one, or it reads as the same one put back. Slide it out
  of its hoops along their own line and only then sideways.
- A gun with an action needs its own `unjam` and, if manual, `cycle`. A borrowed or missing clip shows as a hand that vanishes or no move.
- One shell every 0.5 s (`each`) is a good pace for a tube magazine; 1.1 s was too slow.
- A bullpup rolled away from the right arm (roll below 0) puts its stock through the forearm. Swing the muzzle right and roll toward it.
- The MK108 and the Shredder have no cocking handle: their `charge` does nothing on purpose.
- The flare gun plays `flaregun_break`, not `flaregun`. Its approved inspect stays: damped, its arms cut through each other.
- `reach` tuned for a magazine leaves the hand 3 cm short of a charging handle: give the handle its own `lid_reach`, and measure the gap
  while it is held (StG 77: -0.005, 0 cm).
- The three Henrys and the Mare's Leg are `action: manual` like the MAS-36. The right hand rides the lever in `cycle`, `unjam` and the loads.
  `slip` (`SLIP` in `lever_reload.py`) draws the fist into the loop as it opens; without it the hand trails the lever. Measure 0 cm.
- The game fades a clip out before its end: work in the last third of a load end is lost. Do it early, with the gun still up in view.
- Rebuild a lever gun with `hand_load.py --looks GUN`, then `lever_reload.py GUN`, then `sound_check.py --fix GUN`.
- `cycle` is one clip for hip and aim. Any sideways move or yaw that looks good from the hip throws an aimed gun off the screen: lift it
  up and forward instead (Mare's Leg: turn [12, 3, -14], move [0, 0.05, -0.12]), and look at both.
