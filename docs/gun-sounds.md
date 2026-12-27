# Gun sounds

`wfntm:foley.*`: 70 sets of handling sounds (levers, bolts, slides, magazines, rounds, latches, belts, empty clicks, the gun shifted in the
hands) and 57 of shots, suppressed shots and spent cases, 2 to 6 takes each, picked at random.

## Where they come from

**The user's own collection** (SilentYeti, 294 files used, every one named in `gun-sounds-used.txt`). Compared byte for byte with the files of
the S.T.A.L.K.E.R. modpack GAMMA, they come from:

| Pack, as GAMMA names it | Files used |
|---|---|
| Oleh's Weapons Sounds Tweaks and Fixes | 231 |
| 274- Dark Signal Audio Pack - Shrike | 58 |
| 410- 3DSS for GAMMA - Redotix99 & Andtheherois & party50 | 2 (toz34_teivaz_reload_both.ogg, toz34_teivaz_unjam.ogg) |
| 69- AWAR - JCesarN | 1 (g3_reload_empty.ogg) |
| origin not found | 1 (hpsa_reload_empty.ogg) |
| 262- MP412 Rex Reanimation - Aoldri | 1 (mp412_ammocheck_partial.ogg) |

SilentYeti has the authors' permission to redistribute. **Before this is published: confirm that it covers each pack above, and put the
authors' names in the pack's CREDITS.md.** Files from Escape from Tarkov named folders and packs are left out on purpose; `test_gun_sounds.py` checks.

**freesound.org**, all CC0 (public domain):

| Recording | By | Used for |
|---|---|---|
| [Pump Action Shotgun](https://freesound.org/s/387190/) | awrmacd | pumps, the Henry's magazine tube |
| [Loading cartridges into a rifle](https://freesound.org/s/675957/) | craigsmith | single rounds |
| [Revolver reloading](https://freesound.org/s/475421/) | o_ciz | cylinders |
| [Bullets on each other](https://freesound.org/s/882739/) | ThePeasantJoe | spent cases |
| [Revolver Dryfire](https://freesound.org/s/508745/) | AugustSandberg | hammers |
| [Briefcase latch](https://freesound.org/s/545521/) | rsellick | latches |
| [gun_handling](https://freesound.org/s/458873/) | drummy | small guns moved |
| [Single Action Army foley](https://freesound.org/s/567611/) | e9118586020 | small guns moved |
| [M1 Garand handling](https://freesound.org/s/460850/) | MPierluissi | rifles and (slower) heavy guns moved |

`tools/gun_sounds.py cut <freesound folder> <collection folder>` cuts and masters them: `TAKES` for handling (hits cut out of whole reloads), `SHOTS`
for shots and cases. Rumble out, takes of a set tuned towards one another, equally loud, their hit at the same time; hiss down 14 dB at most on
freesound's. A shot is about as loud as NTM's own was. Racking is louder than other handling (`RACK`, `HEAVY_RACK`).

`SHOOTS`, `QUIETS`, `CASINGS` and `DRY` say which gun has which. Energy weapons, black powder guns, the minigun and NTM's odder guns keep NTM's
own shots: take a gun out of `SHOOTS` and rebuild its definition to give it NTM's back.

**Turning a gun over makes no sound.** An inspect is heard only where a part moves, a hand taps or slaps the gun, or it is caught (`TOUCHED`).

`tools/gun_sounds.py [gun...]` places them. `PARTS` says what each part of a gun sounds like; the time is where the part gets to its stop
in the clip. `swapped` replaces the sounds a hand makes without a part, at the time they had. `ADD` fills clips that were silent.
`sound_check.py --fix` runs it last, so the load tools go on naming NTM's old sounds.

MineAssault plays a magazine click of its own as a reload ends (`magSeated`, `magSeatedEmpty`), wherever a gun does not name one. On these guns it
doubled the magazine, or came after the hands had finished. Every gun here that does not load single rounds names it at volume 0.

Which recording holds what was told from its name, its description and the shape of its waveform, not by ear.
