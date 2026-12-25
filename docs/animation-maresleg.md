# Broken Mare's Leg (`maresleg_broken`): open issues

Parked on 2026-12-24 at the user's request, **not approved**. The clips in the pack are the last attempt, better than NTM's but not right.
Read [animation-guide.md](animation-guide.md) first.

Files: `BROKEN` and `clips()` in `tools/lever_reload.py` (loading), `GUNS['maresleg_broken']` and `LOOKS` in `tools/hand_load.py`
(hold, size, draw, charge, unjam, inspect). After `hand_load.py maresleg_broken` always run `lever_reload.py maresleg_broken`.

## What was reported

1. The hand passes straight through the gun while loading.
2. The gun is very small on screen, and the hands cover most of its detail.

## Where it stands

| # | Issue | State |
|---|---|---|
| 1 | **Shell not held all the way in.** From about 0.45 to 0.55 s of `loadLoop` the shell slides into the port with the fingertips just below it, a visible gap | open |
| 2 | **Hand through the receiver.** Gone in the frames checked after the last change, bought with the gap in 1 | trade-off, see below |
| 3 | **Hands cover the gun.** At rest the right hand hides the lever and the back of the receiver, the left hides the underside of the barrel | open. The gun is 20% bigger and 9 cm closer than it was, still small |
| 4 | **Aimed view is mostly arm.** The forearms fill the lower middle; only the top of the barrel shows above them | open |
| 5 | **Gun stands still while loading**: 0.68 of each shell, the scan's limit is 0.62. The full Mare's Leg does the same | open |
| 6 | **Tail of the last shell** shows in the open breech all through loading, before the first one goes in too | not looked into |
| 7 | Draw, inspect, charge and unjam are new and were seen only by the author. No real jam was played | needs review |

## Why the loading is hard

The gun is short and drawn at 0.67 scale, while the hand box stays about 8 cm thick, wider than the receiver. The port is on top and the
hand comes from the lower left, so the hand meets the receiver's lower edge before the fingers reach the port.

The hand also follows the shell (`'on': 'round'`). As the shell slides 4 cm forward into the tube, the hand is dragged forward
with it into that edge. That is what cuts a dark sliver through the hand at 0.60 to 0.67 s.

## What was tried (hand against shell, player frame, metres)

| Change | Result |
|---|---|
| `nudge` y -0.026 | port visible, small gap to the shell at 0.38 s |
| `nudge` y -0.011, no other points | shell held, but the hand hides the whole port and cuts the receiver |
| `push` [0.004, -0.036, -0.030] | still hides the port |
| `push` [-0.012, -0.058, -0.016] | hides less, sliver from 0.65 s |
| `push` [-0.026, -0.070, -0.016] | hand far below, shell floats in alone |
| `push` [0, -0.044, -0.014] with `let_go` close to it | shell held, sliver for three frames as the hand leaves |
| the same `push` until 0.54 s, `let_go` [0.003, -0.108, 0] | **current**: no sliver, small gap (issue 1) |

Moving these offsets again only trades issue 1 for issue 2.

## Ideas not tried

- Turn the gun further over (`turn` roll) so the port faces the left hand, and bring the hand in from above or the side.
- Pin the hand to the gun, not the shell, once the shell is at the port, and let a short thumb push finish it.
- Change the forearm direction (`FOREARM`) for this gun so the hand box lies along the receiver, not across it.
- Hold it as a one-handed pistol at rest, so the left hand stops hiding the barrel. That also helps the aimed view.
- Give the gun a small dip and roll per shell, larger than `GIVE`, for issue 5.
