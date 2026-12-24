# First-person animation research, 2026-12-23

What published work suggests for our scripted clips. Item 1's cheap version and the sprung gun are now in `tools/hand_load.py`
(`spline()`, `STAGGER`); the engine ideas are untried. Each item says how well it is
sourced: **read** (page read), **paper** (text of the paper checked), **general** (known technique, not re-read).

## Worth doing, in order

### 1. Stop stopping at every key (ours, code checked)
`path()` in `tools/mas36_load.py`, used by `hand_load.py`, smoothsteps between each pair of keys, so velocity is zero at
**every** key: a move with a key in the middle halts there. `pepperbox_reload.py` already says "keyed stops dead at every
key" and fixes it with a spring; the other scripts do not.
- Cheapest: interpolate with `PchipInterpolator` (already imported, `spline()` in `hand_load.py`). It keeps speed through
  a key and does not overshoot. Keep the real stops by doubling those keys (two keys, same value).
- For weight and follow-through: reuse `spring()` from `pepperbox_reload.py` (3 Hz, damping 1 on the gun).
- Keep contacts exact: filter the gun's pose, then work out the hands from it.

### 2. Minimum-jerk for hand reaches (general: Flash & Hogan 1985)
Human point-to-point hand motion is close to `s(u) = 10u^3 - 15u^4 + 6u^5`, u from 0 to 1. Unlike smoothstep
(`3u^2 - 2u^3`), acceleration is also zero at both ends, so no snap on leaving or arriving. Use it for real stop-to-stop
moves (support hand to pouch, pouch to opening), not through intermediate keys.

### 3. Anticipation and overshoot from one filter (paper: Wang et al., SIGGRAPH 2006, "The Cartoon Animation Filter")
`x* = x - A * gaussian(x'')`: subtract the smoothed second derivative. It adds a small move the other way before a motion
and an overshoot after it, to motion that is already keyed. On baked 60 fps channels:
`x - k * s*s * scipy.ndimage.gaussian_filter1d(x, s, axis=0, order=2)`, s in frames. `s = 4, k = 0.3` is my guess for a
start, not from the paper. Gun pose only (not hand contacts or the round entering the gun); taper to zero at clip ends.

### 4. Readability rules (read: Overwatch GDC 2017 summary; Battlefield 3 GDC 2013 summary)
- Keep hands, magazines and big parts out of the reticle and off the middle of the screen during reloads. Overwatch moved
  a reload to the other hand for this.
- Show the important action in front of the camera even if a real person would hold it lower.
- Give each gun its own timing and one signature action; vary reload length with weight.
- Camera motion only when the player cannot aim anyway (reload, melee, sprint), e.g. a small jar as a magazine seats.
  I have not checked whether MineAssault clips can move the camera.
- Sources: [Overwatch](https://www.invenglobal.com/articles/1187/how-overwatchs-first-person-animation-breathed-life-into-heroes),
  [Battlefield 3](https://www.wolfire.com/blog/2013/04/GDC13-Summary-Animation-Bootcamp-Part-5-6)

## Engine ideas (MineAssault / WFLib, not our scripts)

- **Inertialization** for idle/sprint/reload transitions (read: [Holden, spring roll call](https://theorangeduck.com/page/spring-roll-call);
  Bollo, GDC 2018, abstract only). On a switch, keep `offset = old - new` (and its velocity) and decay it with a
  critically damped spring on top of the new clip, instead of cross-fading. I have not checked how MineAssault blends now.
- **Elbow swivel angle** (general: Tolani et al. 2000; the paper could not be fetched). With shoulder and wrist fixed, the
  elbow can sit anywhere on a circle; one angle picks it. Ours is a fixed pole per side (WFLib `ArmViewPose`, mirrored in
  `hand_load.py` `forearm()`). A per-gun or per-key pole would let a clip turn the elbow away from the gun or out of view.
  Changing only the script would not change the drawn arm.

## Not covered
The GDC videos (Destiny, Overwatch, inertialization) were not watched. I found no academic study of first-person weapon
animation itself. Grasp-synthesis papers came up but are robotics and ML work, too heavy for this.

## Studies (second pass, 2026-12-23)

Few controlled studies touch this directly. Strength is noted for each.

### Weight comes from timing, and the arms help sell it (perception experiments; key sections read)
[Shim, Hecht et al., QJEP 2009](https://experimental.psychologie.uni-mainz.de/files/2024/06/2009_shim-hecht-qjep-better.pdf):
viewers judged the mass of a lifted box from point-light video. Faster was read as lighter, also when the whole video was
sped up or slowed, and viewers mostly did not notice the speed change. Judgement was better when they saw the lifter's
body, not only the box. It was not about games or first person.
- Heavy gun: move it, the magazine and the hand slower; do not rely on pose alone. The hand should visibly work.
- A clip can likely be retimed without looking "sped up", but it will change how heavy the gun feels.

### Viewers catch added acceleration more than added deceleration (experiment; abstract via search only)
[Reitsma & Pollard, ACM TOG 2003](https://ri.cmu.edu/?p=8709), on human jumping, not hands. Errors in horizontal
velocity were also easier to see than vertical. Weak transfer to us: sudden speed-ups are the likelier thing to look wrong.

### Hit feel: freeze, camera, sound (correlational; key sections read)
[Lin et al., 2022](https://arxiv.org/pdf/2208.06155): compared 19 feedback features in the 8 best and 8 worst rated action
games (ratings by a text model on Chinese Steam comments). Hit stop, sound that matches the visuals, and dedicated camera
control stood out. Melee action games, small sample: relevant to our seating "kick" mainly as: land the sound exactly on
the contact.

### What working animators do (interviews with 10 developers; key sections read)
[Gun feel thesis](https://diva-portal.org/smash/get/diva2:1971715/FULLTEXT01.pdf). Practice, not experiment.
- The gun leads; the hands follow it.
- Do not space the beats evenly; uniform tempo reads as robotic.
- Fill waits (hand off fetching a magazine) with a re-grip of the other hand or a small breathing wobble.
- On a return to the shoulder or a seat: overshoot, then 2 to 4 small quick rolls, then settle.
- Show force with a quick sharp roll more than with a big translation.
- React to each insertion: the gun gets pushed along it, or comes up to meet it.
- Trace the gun's centre of mass over the clip; straight, abrupt lines are a warning.
- Same thesis, citing Bungie's Helsby (GDC 2015, second hand): keep a column down the middle of the screen clear; aim the
  held gun along the diagonal from the bottom right corner; camera moves slightly before the arms.

### Looked for and not found
- Any measured threshold for how much hand-into-gun clipping people notice. Work on penetration exists for VR grasping
  only, so clipping still has to be judged by eye.
- A controlled study of viewmodel placement or field of view.
- Could not read: Juicy Game Design (file too large), Hamilton et al. on judging lifted weight (site unreachable),
  O'Sullivan et al. 2003 (not fetched).
