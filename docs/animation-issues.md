# Reload and hold animation issues (2026-12-23)

From a level-view capture of all 65 guns (mid-action frames, so quick motions can be missed), the reload/hand checker,
and the notes in `animation-findings.md`. Frames: `~/Codebases/wfntm-attach/build/anim_pass/`. The capture used the
animation session's uncommitted work as of 2026-12-22.

Owner: **anim** = the "WFNTM animation errors" session, **attach** = the attachments session, blank = unclaimed.

## Reload
| # | Guns | Issue | Owner | Status |
|---|------|-------|-------|--------|
| R1 | flaregun | reload did not show the break / no left hand | anim | done (user approved) (`tools/flare_load.py`; own inspect too) |
| R2 | mas36 | no left hand | anim | done (user approved) |
| R3 | launchers, minigun x3, folly, autoshotgun_shredder, coilgun | reload with no left hand | anim | third version done (`tools/hand_load.py`: coilgun after Deep Rock with shaders, missile launcher in sight, lacunae belt gone, livelier), user approved 2026-12-23 |
| R4 | autoshotgun_sexy, autoshotgun_heretic | huge arm filled the right side; stray spikes on Sexy | attach | **fixed** (9d2d307) (`tools/damp_motion.py`: gun lift cut to 60%) |
| R5 | bolter, greasegun | gun filled the view mid-reload | anim | greasegun looked fine on re-check. bolter: hold and magazine clips **redone, uncommitted, not approved yet** (`GUNS['bolter']` in `tools/hand_load.py`); replaces the 9d2d307 bolter clips, do not merge those over it |
| R6 | chemthrower, fireext, m2, tesla_cannon (lasrifle, minigun: with anim) | nothing visibly moves | attach | fixed (9d2d307) (tools/reload_dip.py); chemthrower checked in preview only |
| R7 | egon, tau, missile_launcher_laser | no reload: they fire from the inventory. Expected | | not a bug |
| R8 | n_i_4_n_i | 4 battery ids in the tag do not exist in the game (optional entries, harmless); the rest were given empty (assumed, not checked) | | not a bug |
| R9 | maresleg x2 | arms fill much of the view. Keyed by the anim session | anim | judge in game |
| R10 | henry x3 | left hand at the muzzle end. NTM loads the Henry there: intended | | not a bug |
| R11 | liberator | `inspect` fills the screen with the left arm | anim | done (user approved) |
| R12 | light revolvers (`break_pistol`) | the M79 inspect took the gun off screen for ~3 s | anim | done (user approved) (`tools/revolver_break.py`) |
| R13 | mk108 | reload filled the top right; hands in the model; shoulder dragged into view (grips out of reach) | anim | **redone**, uncommitted, not approved yet (`GUNS['mk108']` in `tools/hand_load.py`; replaces `tools/mk108_reload.py` of `../wfntm-attach`): held by its two wooden handles; new reload, empty-gun load, unload and sprint; now a hip hold at 0.95 m, no aiming. All seen in game 2026-12-23 |
| R14 | missile_launcher | `inspect` / `unjam` swing the barrel while the front part stays put (seen in the clips, not yet in game) | anim | new clips (missile_launcher_laser too), all seen in game 2026-12-23; not approved yet |
| R15 | panzerschreck, stinger, quadro, fliegerfaust | `inspect` swings the gun out of view for most of a second; arm end shows on the fliegerfaust | anim | new clips, all seen in game 2026-12-23; not approved yet |

## Holding (idle)
| # | Guns | Issue | Owner | Status |
|---|------|-------|-------|--------|
| H1 | coilgun | almost off screen | attach | **fixed** (37d7c0f on attachments-20261222) |
| H2 | egon | only the nozzle and arm show. The nozzle model points straight up, so moving the hold does not help | anim | **redone, uncommitted, not approved yet**: held like Half-Life 1 with NTM's model unaltered (`tools/ntm_egon_pack.py`); live screen and lamp (`NtmGunScreens`) |
| H3 | flamer x3 | only the nozzle tip and fuel plates showed | attach | **fixed** (88638f0, hip offset) |
| H4 | minigun x3 | mostly below the screen | attach | **fixed** (88638f0, hip offset) |
| H5 | missile_launcher x2, panzerschreck, fliegerfaust, mk108 (stinger, m2) | left hand point hung in mid-air beside the gun | attach | **fixed** (9d2d307) (`grip_left` in `tools/ntm_guns/`). Stinger and m2 points were already on the model. The sleeve block still shows: it is the player arm |
| H6 | quadro, maresleg_broken (folly) | hand floating or missing | anim | quadro and maresleg_broken **fixed** (9d2d307). folly **redone, uncommitted, not approved yet**: hold moved, aims through its square window, now a millimeter scanner (`NtmScanner`), own sprint clip (`GUNS['folly']`); replaces the 9d2d307 folly files |
| H7 | pistols and revolvers | small gun at the end of a long straight arm. MineAssault's own pistol pose does the same | | engine |

## Sprint and aiming
| # | Guns | Issue | Owner | Status |
|---|------|-------|-------|--------|
| S1 | am180, mas36 | gun stands nearly vertical on sprint | attach | **fixed** (9d2d307) (sprint clip turn toned down, `tools/damp_motion.py`; rerun after `mas36_load.py` does not touch sprint) |
| S2 | many | gun leaves the screen on sprint (rifles, launchers, miniguns, flamers) | anim | decide. MineAssault's guns do the same: median 23% of the gun visible in a sprint against 26% on ours, its launchers 0%. Under 5% on ours: flamer, flamer_topaz, daybreaker, lasrifle, bolter |
| A1 | stinger | aiming filled the screen with the sight housing | attach | **fixed** (9d2d307): aims through its scope (PiP optic, `stinger_scope` in `tools/ntm_gun_pack.py`) |

## Other
- Check mag (G): not a bug. MineAssault shows the ammo counter for a few seconds (`LocalGun.keys`) and has no gun motion for it.
- `H` opens both inspect and the WFMedical screen.
