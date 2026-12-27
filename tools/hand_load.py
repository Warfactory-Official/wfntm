#!/usr/bin/env python3
"""Reloads for the guns whose NTM clip moved only the gun (launchers, miniguns, Shredder, coilgun): NTM's own rockets, drum,
box and shell go in from the end NTM feeds,
on its timeline, carried by the left hand. The gun leaves the shoulder and tips its loading end into view, the round
comes up from the pouch, lines up, slides home, the palm seats it. While empty the gun shows no round.
Rerun after ntm_gun_pack.py. `hand_load.py --looks <gun>` redoes only the gun's inspect, draw and the like (LOOKS).

Positions: model units in the gun's frame (x right, y up, +z back); `view`: metres from the eye (x right, y up, -z ahead).
"""
import json
import shutil
import struct
import sys
import tempfile
from pathlib import Path

import numpy as np
from PIL import Image
from scipy.interpolate import PchipInterpolator
from scipy.spatial.transform import Rotation

import glb_pivot
import rig_standard
import sound_check
from checkouts import checkout
import ntm_gun_pack as ntm
from lever_reload import PACK, euler
from mas36_load import CLIP, ROUNDS, STOWED, path, smooth
from pepperbox_reload import keyed, Gltf, spring, vec
from malib.gltf import quaternion_matrix

NTM = checkout('NTM-Continuum') / 'src/main/resources/assets/hbm'
HOLD = PACK / 'assets/wfntm/models/ma_motions_gl/motions/break/load_start.glb'  # hand rotations at rest
REACH = 0.048  # m, what the hand holds -> arm target (the drawn arm runs past its target)
SHOULDER = [0.12, -0.07, 0.19]  # MineAssault WeaponPose.STAND: sight line at the butt's depth, from the eye
PISTOL, HIP = [0.18, -0.19, -0.42], [0.25, -0.2, -0.2]  # its one-handed and hip holds: the right grip, from the eye
# WFLib ArmViewPose: bones, elbow pole and shoulder joints from the eye, right arm first
UPPER, LOWER, STRAIGHT = 0.26, 0.33, 0.995
POLES = {'right': [0.6, -1, 0.2], 'left': [-0.6, -1, 0.2]}
JOINTS = {'right': [0.16, -0.2, 0.30], 'left': [-0.18, -0.2, 0.10]}
PISTOL_JOINTS = {'right': [0.18, -0.2, 0.13], 'left': [-0.18, -0.2, 0.13]}
FETCH = 0.45  # s, pouch to opening
POUCH_TURN = [-14, 0, 22]  # deg off the bore while still low
PAST = [0.004, -0.012, 0.012]  # m beyond rest: low and into the shoulder
UP = [-0.03, 0.03, -0.03]  # m: lifted clear of the shoulder before it comes down
STAGGER = [0, 0.05, 0.1, -0.04, 0.03, 0]  # s, pitch yaw roll x y z of a sprung gun: turning back all at once is a stop too
CLIPS = ('reload_empty', 'reload_tactical')
COIL = 'coil_parts'  # the coilgun's breech, cradle and ball, which NTM's model does not have
COIL_CELLS = {'dark': (34, 33, 38), 'steel': (92, 92, 100), 'light': (150, 148, 150), 'stud': (255, 205, 40), 'green': (120, 255, 60)}

# opening = the end the round enters; poses = t, turn (deg: + muzzle up, left, top left), opening in view (m)
# slide = t, distance still to go (units, back along the bore, or [x, y, z]); grab = t, where along the round the hand holds (z units)
# hold = side the fingers close on (units off the round's axis); kick = the seating's push on the gun (t, m)
# sounds = event, delay: the seating less the time the file takes to peak
# float = t, how far (units) a round let go in the air rises; spin = its turn meanwhile
# butt = where the gun rests on the shoulder (a launcher's pad, not the tube's tail: with the tail there the grips are out
# of reach and the shoulders get dragged into view); grips = its handles; hip = the whole hold moved (m)
# hits = t, turn (deg), Hz, decay: knocks the gun answers with a few dying rolls; pose 'past' = a little beyond rest
# rim = the way a round swings out on its way to its place (m)
# bow = m to the left the hand swings out on its way from and to its grip, clear of the other arm
# reach = m from the arm's target to what it holds: REACH suits a round as thick as the fist, 0 puts a small one in the fingertips
# twist = t, deg about the axis: the swapped part unscrewed and screwed on; base = where a WFLib round's tail sits behind the seat (units)
# carried = the part the left hand's grip is on, lever = the one the right hand works; holding = clip with the gun's own grip
# rack = what an empty gun's reload does differently: the slide worked at the end
# on = the part another one sits on and swings with; ride = nodes hung under another, to move with it
# spring = Hz: the gun follows its poses on a spring instead of a curve through them
# hand = t, what the left hand is on, or a point (units); parts = node -> its role and t, turn (deg) about `about`, move (units)
RESTING = [0, 0, 0]
# a minigun let down into the lap, the box side up: settling, lighter without its box, sinking as the full one goes in
LAP = [[0.42, [19, 47, -32], [0.01, -0.27, -0.40]], [0.62, [16, 46, -29], [0.01, -0.285, -0.395]], [1.35, [22, 45, -35], [0.005, -0.25, -0.40]],
       [1.95, [17, 47, -30], [0.01, -0.275, -0.40]]]
CHUTE = ([-2.9, -2.6, 3.05], [-1.49, 1.32, 3.95])  # the miniguns' painted belt, corners of its box (units)


def lapped(turn, view, land, leave, end, sags=(), chin=True):
    """Poses of a launcher too heavy for one hand: off the shoulder and dropped into the lap, its other end on the knee or under the arm;
    sagging at each of `sags` and easing up between them, then a dip and a heave back up. `chin`: the tail passes under it on the way."""
    def near(t, tilt, move):
        return [t, [a + b for a, b in zip(turn, tilt)], [a + b for a, b in zip(view, move)]]

    def under(t):
        return [[t, [0.62 * a for a in turn], [0.05, -0.28, -0.08]]] if chin else []
    keys = [[0.14, [5, -4, -3], 'up'], *under(land * 0.6), near(land, [-5, 2, -1], [0.01, -0.035, 0]), near(land + 0.2, RESTING, RESTING),
            *(near(t, [-3, 1, 1], [0, -0.015, 0]) for t in sags),
            *(near((a + b) / 2, RESTING, RESTING) for a, b in zip(sags, sags[1:]) if b - a > 0.6), near(leave, RESTING, RESTING),
            near(leave + 0.3, [-5, 3, 2], [0.01, -0.04, 0.01]), *under(leave + 0.6), [end - 0.24, [4, 2, -3], 'past']]
    return sorted(keys, key=lambda key: key[0])


GUNS = {
    'panzerschreck': {
        'grips': {'right': [0, -1.18, 1.9], 'left': [0, -1.1, -0.95]}, 'butt': [0, -1.0, 4.3],
        'aim': [0.23, 2.4],  # the eye half a metre behind the shield: any nearer and it fills the view
        'end': 2.8, 'spring': 3.8, 'damping': 0.7, 'round': ['rocket'], 'seat': [0, 0, 3.44], 'opening': [0, 0, 7.0],
        'poses': lapped([-52, -44, 22], [0.03, -0.19, -0.24], 0.6, 1.65, 2.8, (1.05, 1.5)),
        'slide': [[0.95, 5.9], [1.05, 4.6], [1.5, 0]], 'grab': [[0, 3.0], [1.05, 3.8], [1.4, 7.2]],
        'hold': [0.0, 0.05], 'gripped': True, 'kick': [1.5, 0.026],
        'hand': [[0.05, 'rest'], [0.48, 'round'], [1.58, 'round'], [2.05, 'pouch'], [2.64, 'rest']],
        'sounds': [('insertrocket', 1.12)]},
    'stinger': {  # muzzle loaded: tail first, the hand by the nose
        'grips': {'right': [0, 2.2, -0.95], 'left': [0, 1.95, -3.8]}, 'butt': [0, 2.6, 1.0],
        'end': 2.8, 'spring': 3.8, 'damping': 0.7, 'round': ['rocket'], 'flip': True, 'seat': [0, 3.5, -6.44], 'opening': [0, 3.5, -10.38],
        'poses': lapped([48, 34, -16], [-0.05, -0.15, -0.36], 0.6, 1.65, 2.8, (1.05, 1.5), chin=False),
        'slide': [[0.95, -8.0], [1.05, -7.0], [1.5, 0]], 'grab': [[0, -5.55], [1.05, -5.75], [1.4, -9.6]],
        'hold': [-0.36, -0.05], 'gripped': True, 'reach': 0.02, 'kick': [1.5, -0.026],
        'hand': [[0.05, 'rest'], [0.48, 'round'], [1.58, 'round'], [2.05, 'pouch'], [2.62, 'rest']],
        'sounds': [('insertrocket', 1.12)]},
    'quadro': {  # one rocket at a time, each to the next of the four tubes; the front rests on the knee, the tail in the lap
        'grips': {'right': [0, 0.25, -0.1], 'left': [0, 0.25, -1.0]}, 'butt': [0, 0.7, 1.7],
        'end': 2.7, 'spring': 4.0, 'damping': 0.7, 'each': [0.75, 1.75], 'round': ['rockets'], 'seat': [0, 1.0, 0.05], 'opening': [0, 1.0, 2.0],
        'turning': [([-0.1, 1.09, -9], [0.1, 1.3, 9]), ([-0.3, 0.9, -9], [-0.09, 1.1, 9]),
                    ([-0.1, 0.7, -9], [0.1, 0.91, 9]), ([0.09, 0.9, -9], [0.3, 1.1, 9])],
        'rounds': {f'rockets{i}': i - 1 for i in range(1, 5)},
        'poses': lapped([-39, -55, 29], [0.02, -0.20, -0.22], 0.58, 1.62, 2.7, (1.1, 1.42)),
        'slide': [[1.12, 2.6], [1.2, 2.2], [1.45, 0]], 'grab': [[1.12, 0.3], [1.24, 0.8], [1.32, 1.0], [1.45, 2.25]], 'fetch': 0.37,
        'hold': [0.08, 0.05], 'gripped': True, 'reach': 0.01, 'kick': [1.4, 0.022],
        'hand': [[0.05, 'rest'], [0.6, 'pouch'], [0.75, 'pouch'], [0.76, 'round'], [1.48, 'round'], [1.74, 'pouch'],
                 [1.95, 'pouch'], [2.56, 'rest']],
        'sounds': [('insertcanister', 1.17)]},
    'fliegerfaust': {  # nine rockets on a drum clipped to the back: the spent one comes off, a full one goes on
        'grips': {'right': [1.4, 0, 1.15], 'left': [-0.98, 0, -3.5]}, 'butt': [0, -0.5, 5.0],
        'end': 4.55, 'spring': 3.8, 'damping': 0.7, 'round': ['drum', *(f'rocket{i}' for i in range(1, 10))], 'seat': [0, 0, 6.8],
        'rounds': {f'rocket{i}': i - 1 for i in range(1, 10)}, 'opening': [0, 0, 6.0],
        'poses': lapped([-50, -40, -50], [0.02, -0.19, -0.25], 0.65, 3.4, 4.55, (1.25, 1.8, 2.8, 3.2)),
        'old': {'pull': [[1.0, 0], [1.35, 1.6]], 'gone': 1.9},
        'slide': [[2.65, 2.4], [2.8, 1.9], [3.2, 0]], 'grab': [[0, 7.2]], 'hold': [-0.3, 0.05], 'kick': [3.2, 0.026],
        'hand': [[0.1, 'rest'], [0.9, 'old'], [1.9, 'old'], [2.2, 'round'], [3.3, 'round'], [3.75, 'pouch'], [4.4, 'rest']],
        'sounds': [('boltopen', 0.98), ('insertcanister', 2.92), ('boltclose', 3.16)]},
    'missile_launcher': {  # as in Fallout 3: high on the shoulder; the front falls open and the launcher sinks into the lower right
        # corner, the missile is dropped in upright from the left, then a flick up swings the front shut and the hand catches it
        'grips': {'right': [1.36, 1.9, 0.4], 'left': [-1.6, 0, -4.85]}, 'butt': [0, 0.2, 3.8], 'hip': [0.02, 0.07, 0],
        'run': [14, 8, 4], 'low': [0.02, -0.16, -0.02],  # front up: front down, the rear block fills the right of the screen
        'end': 3.3, 'round': ['missile'], 'seat': [0, 1.0, -4.69], 'opening': [0, 0.25, -2.44], 'spring': 4.5,
        'poses': [[0.28, [17, 13, 5], [0.17, -0.10, -0.52]], [0.6, [4, 20, -8], [0.23, -0.21, -0.46]], [0.95, [9, 24, -11], [0.25, -0.25, -0.44]],
                  [1.45, [6, 22, -9], [0.23, -0.23, -0.45]], [1.86, [1, 21, -7], [0.24, -0.26, -0.45]], [2.08, [4, 22, -9], [0.24, -0.25, -0.45]],
                  [2.42, [31, 17, 3], [0.17, -0.05, -0.47]], [2.72, [12, 8, -3], [0.17, -0.10, -0.50]], [2.98, [-2, -1, 2], 'past']],
        'slide': [[1.2, [-3, 0, 6]], [1.46, [0, 0, 5.9]], [1.56, [0, 0, 5.0]], [1.84, [0, 0, 0]]], 'grab': [[0, -4.1], [1.5, -4.1], [1.8, -0.9]], 'fetch': 0.4,
        'hold': [-0.16, 0.14], 'gripped': True, 'kick': [2.4, 0.02], 'mount': 'cover', 'reach': 0.03,
        'hits': [[0.56, [-3, 0, 2], 4, 8], [1.84, [-2.5, 0.5, -1.5], 4.5, 8], [2.4, [3, 0, -2.5], 4.5, 8]],
        'pipe': [-1.0, 0.49, 1.3], 'lift': 1.7,  # where the right hand goes in the inspect and the unjam, side on
        'parts': {'cover': {'node': 'front', 'role': 'feed_cover', 'about': [0, 0.25, -1.6875],
                            'keys': [[0.3, RESTING, RESTING], [0.56, [-90, 0, 0], RESTING],
                                     [2.12, [-90, 0, 0], RESTING], [2.4, RESTING, RESTING]]},
                  'chamber': {'node': 'chamber', 'role': 'chamber', 'about': [0, 0.25, -1.6875],
                              'keys': [[0.12, RESTING, RESTING], [0.28, RESTING, [0, 0, -1.5]], [0.3, RESTING, [0, 0, -1.5]],
                                       [0.56, [-90, 0, 0], [0, 0, -1.5]], [2.12, [-90, 0, 0], [0, 0, -1.5]],
                                       [2.4, RESTING, [0, 0, -1.5]], [2.55, RESTING, RESTING]]}},
        'hand': [[0.3, 'rest'], [0.75, 'pouch'], [0.85, 'pouch'], [0.95, 'round'], [1.82, 'round'], [2.12, [-6.5, -1.5, -3.5]], [2.42, 'rest']],
        'sounds': [('boltopen', 0.14), ('insertcanister', 1.54), ('boltclose', 2.34)]},
    'folly': {  # NTM's breech: the ring unscrews, the block drops clear, and goes back once the shell is in
        'grips': {'right': [0, -0.79, 2.8], 'left': [-2.06, -0.2, 2.0]}, 'butt': [0, -0.2, 6.8], 'hip': [-0.01, 0.04, 0],
        'aim': [2.75, 4.6, 1.0], 'run': [-8, 10, 6], 'low': [0.03, -0.15, -0.06],  # through the square window on its left, not over the tube
        'end': 8.1, 'spring': 3.2, 'damping': 0.75, 'round': ['shell'], 'seat': [0, 1.0, 1.5], 'opening': [0, 1.0, 4.0],
        'poses': lapped([-33, -55, 17], [0.06, -0.19, -0.34], 0.75, 6.95, 8.1, (1.45, 2.2, 2.9, 3.6, 4.3, 4.75, 5.5, 6.2)),
        'slide': [[3.95, 5.0], [4.15, 4.2], [4.75, 0]], 'grab': [[0, 1.6], [4.15, 1.9], [4.7, 4.5]],
        'hold': [-0.64, 0.05], 'gripped': True, 'kick': [4.75, 0.03], 'fetch': 0.6,
        'parts': {'cover': {'node': 'cog', 'role': 'feed_cover', 'about': [0, 1.0, 4.0],
                            'keys': [[1.0, RESTING, RESTING], [2.0, [0, 0, 135], [0, 0, 0.5]],
                                     [2.9, [0, 0, 135], [0, -4, 0.5]], [5.2, [0, 0, 135], [0, -4, 0.5]],
                                     [6.0, [0, 0, 135], [0, 0, 0.5]], [6.9, RESTING, RESTING]]},
                  'bolt': {'node': 'bolt', 'role': 'bolt', 'about': [0, 1.0, 4.0],
                           'keys': [[1.0, RESTING, RESTING], [2.0, RESTING, [0, 0, 0.5]], [2.9, RESTING, [0, -4, 0.5]],
                                    [5.2, RESTING, [0, -4, 0.5]], [6.0, RESTING, [0, 0, 0.5]], [6.9, RESTING, RESTING]]}},
        'work': [-1.6, 1.9, 4.4],
        'hand': [[0.2, 'rest'], [0.95, 'work'], [2.9, 'work'], [3.4, 'round'], [4.83, 'round'], [5.2, 'work'],
                 [6.95, 'work'], [7.25, 'pouch'], [7.95, 'rest']],
        'sounds': [('screw', 1.99), ('insertrocket', 4.37), ('screw', 6.0)]},
    'autoshotgun_shredder': {  # the drum drops out below, a full one goes up; the palm on the drum's side, too wide to reach past
        'grips': {'right': [0, -1.2, 4.25], 'left': [-3.1, -1.2, 0.4]},
        'end': 2.6, 'swap': ['magazine', 'shells'], 'seat': [0, -1.0, 0.44], 'opening': [0, 0.6, 0.44], 'axis': [0, -1, 0],
        'poses': [[0.5, [16, 20, -34], [0.05, -0.10, -0.46]], [1.3, [20, 16, -38], [0.06, -0.08, -0.46]],
                  [1.85, [17, 18, -34], [0.05, -0.10, -0.45]]],
        'old': {'pull': [[0.5, 0], [0.72, 1.8]], 'gone': 1.05}, 'fetch': 0.42,
        'slide': [[1.5, 2.4], [1.6, 2.0], [1.82, 0]], 'grab': [[0, -0.1]], 'hold': [-2.9, -0.4], 'kick': [1.82, 0.012],
        'hand': [[0.05, 'rest'], [0.45, 'old'], [1.02, 'old'], [1.12, 'round'], [1.92, 'round'], [2.45, 'rest']],
        'sounds': [('magremove', 0.38), ('maginsert', 1.71)]},
    # the box under the receiver is swapped, its belt drawn up and laid in the feed, then the barrels spin up as NTM's do
    **{gun: {
        'grips': {'right': [0, 3.5, 9.4], 'left': [-3.3, 0, 1.8]}, 'hip': [0, 0.02, -0.1],
        'end': 3.6, 'swap': ['ma_box'], 'split': ['gun', [-1.5, -4, 2.75], [1.5, -2, 5.25]], 'axis': [0, -1, 0],
        'belt': {'chute': CHUTE, 'feed': [-1.95, 1.15, 3.5], 'mouth': [-1.5, -2.37, 3.5], 'held': [2.3, 2.85], 'drawn': [0.25, 0.6],
                 'guides': [[-2.69, 0.44, 3.5], [-2.69, -1.69, 3.5]]},
        'seat': [0, -3, 4], 'opening': [0, -2, 4],
        'spring': 2.6, 'damping': 0.75, 'poses': [*LAP, [2.4, [18, 44, -28], [0.01, -0.26, -0.40]], [2.85, [15, 45, -22], [0.02, -0.275, -0.40]]],
        'hits': [[0.8, [2, 0, -3], 3.5, 8], [1.9, [-2.5, 0.5, 3], 3.5, 8], [2.86, [-1.5, -1, -2], 4, 9]],
        'old': {'pull': [[0.6, 0], [0.8, 2.2]], 'gone': 1.12}, 'fetch': 0.42,
        'slide': [[1.55, 2.8], [1.65, 2.3], [1.9, 0]], 'grab': [[0, 4]], 'hold': [-1.2, -0.8], 'kick': [1.9, 0.01],
        'parts': {'chamber': {'node': 'chamber', 'role': 'chamber', 'about': [0, 0, 0],
                              'keys': [[2.95, RESTING, RESTING], [3.55, [0, 0, 180], RESTING]]}},
        'hand': [[0.05, 'rest'], [0.55, 'old'], [1.1, 'old'], [1.17, 'round'], [2.0, 'round'], [2.28, 'mouth'],
                 [2.36, 'mouth'], [2.78, 'feed'], [2.9, 'feed'], [3.45, 'rest']],
        'sounds': [('magremove', 0.45), ('maginsert', 1.79), ('revolverspin', 2.95)]}
       for gun in ('minigun', 'minigun_hell')},
    'minigun_lacunae': {  # capacitors in the box: no belt
        'grips': {'right': [0, 3.5, 9.4], 'left': [-3.3, 0, 1.8]}, 'hip': [0, 0.02, -0.1],
        'end': 2.8, 'swap': ['ma_box'], 'split': ['gun', [-1.5, -4, 2.75], [1.5, -2, 5.25]], 'axis': [0, -1, 0],
        'bare': CHUTE, 'seat': [0, -3, 4], 'opening': [0, -2, 4],
        'spring': 2.6, 'damping': 0.75, 'poses': LAP, 'hits': [[0.8, [2, 0, -3], 3.5, 8], [1.9, [-2.5, 0.5, 3], 3.5, 8]],
        'old': {'pull': [[0.6, 0], [0.8, 2.2]], 'gone': 1.12}, 'fetch': 0.42,
        'slide': [[1.55, 2.8], [1.65, 2.3], [1.9, 0]], 'grab': [[0, 4]], 'hold': [-1.2, -0.8], 'kick': [1.9, 0.01],
        'parts': {'chamber': {'node': 'chamber', 'role': 'chamber', 'about': [0, 0, 0],
                              'keys': [[2.0, RESTING, RESTING], [2.75, [0, 0, 180], RESTING]]}},
        'hand': [[0.05, 'rest'], [0.55, 'old'], [1.1, 'old'], [1.17, 'round'], [2.0, 'round'], [2.6, 'rest']],
        'sounds': [('magremove', 0.45), ('maginsert', 1.79), ('revolverspin', 2.0)]},
    # carried by its two wooden handles, one behind and one in front; the drum is as long as an arm and drops out below.
    # The front handle is within reach only with the gun home, so the hand leaves it first and takes it last
    'mk108': {
        'grips': {'right': [0, 1.87, 5.8], 'left': [-0.45, 1.35, 0]}, 'butt': [0, 1.07, 8.6], 'hip': [-0.02, -0.03, -0.06],
        'scale': 0.68, 'stance': 'hip',  # 0.95 m, the real one's 1.06: at 1.95 m the rear handle was half a metre behind the eye
        'run': [-10, 22, 16],
        'end': 6.05, 'mag': True, 'first': [0.95, 2.05], 'last': [1.85, 4.85], 'commit': 4.8, 'seat': [0, -1.56, 3.5], 'opening': [0, -1.56, 3.5], 'axis': [-0.45, -0.89, 0],
        # NTM's own grenade belt, on NTM's path: out of the drum, up the left side, in through the slot under the cover
        'belt': {'source': ('mk108', ('Grenade', 'Belt')), 'centre': 2.25, 'pitch': 0.53125, 'feed': [-0.094, 0.111, 2.25], 'mouth': [-1.375, -2.3, 2.25],
                 'guides': [[-1.15, 0.111, 2.25], [-1.56, -0.23, 2.25], [-1.468, -0.754, 2.25]],
                 'hands': {'mouth': [-1.75, -1.8, 2.45], 'pull': [-4.8, -0.9, 2.7], 'feed': [-2.0, -0.75, 2.6]}, 'held': [3.55, 4.75]},
        # these keys are for a dry gun; with a belt still in it the hand lifts that off and back to the drum first
        'strip': {'at': 0.81, 'for': 0.6, 'drawn': [1.1, 1.5], 'hand': [[1.08, 'feed'], [1.14, 'feed'], [1.46, 'mouth'], [1.52, 'mouth']],
                  'sounds': [('magsmallremove', 1.12)]},
        'parts': {'cover': {'node': 'ma_feed_cover', 'role': 'feed_cover', 'about': [0, 0.6875, 1.0],
                            'keys': [[0.42, RESTING, RESTING], [0.8, [-60, 0, 0], RESTING], [5.05, [-60, 0, 0], RESTING], [5.33, RESTING, RESTING]]}},
        'lid': [-0.75, 0.75, 2.9],
        'poses': [[0.42, [10, 22, -12], [0.18, -0.345, -0.38]], [1.05, [16, 38, -33], [0.14, -0.29, -0.38]], [1.5, [14, 37, -30], [0.145, -0.305, -0.375]],
                  [2.3, [20, 40, -37], [0.13, -0.275, -0.38]], [3.15, [17, 38, -33], [0.14, -0.29, -0.38]], [3.35, [14, 37, -30], [0.145, -0.31, -0.375]],
                  [4.12, [18, 39, -33], [0.14, -0.285, -0.38]], [4.9, [13, 29, -21], [0.16, -0.325, -0.38]], [5.33, [9, 24, -16], [0.175, -0.35, -0.38]]],
        'spring': 2.6, 'damping': 0.75, 'hits': [[1.5, [2, 0, -3], 3.5, 8], [3.2, [-2.5, 0.5, 3], 3.5, 8], [5.33, [-2, -1, -1], 4, 9]],
        'old': {'pull': [[1.25, 0], [1.65, 1.4]], 'gone': 2.1}, 'fetch': 0.68,
        'slide': [[2.65, 2.0], [2.8, 1.6], [3.2, 0]], 'grab': [[0, 4.2]], 'hold': [-1.7, -1.35], 'kick': [3.2, 0.014],
        'hand': [[0.02, 'rest'], [0.38, 'lid'], [0.8, 'lid'], [1.12, 'old'], [2.0, 'old'], [2.14, 'round'], [3.28, 'round'], [3.5, 'mouth'], [3.58, 'mouth'],
                 [4.14, 'pull'], [4.2, 'pull'], [4.67, 'feed'], [4.77, 'feed'], [5.03, 'lid'], [5.35, 'lid'], [5.85, 'rest']],
        'sounds': [('revolverclose', 0.45), ('magremove', 1.23), ('maginsert', 3.1), ('magsmallremove', 3.66), ('magsmallinsert', 4.65), ('revolverclose', 5.27)]},
    'm2': {  # cover up, can off its bracket, full one on, belt into the tray, cover down; right hand works the handle
        'grips': {'right': [0.33, 1.64, 2.98], 'left': [-0.31, 1.5, 1.98]}, 'butt': [0, 1.68, 3.08], 'hip': [0.1, -0.1, 0.1],
        'scale': 2.160994057266343, 'stance': 'pistol', 'aim': [1.96, 3.5, 2.235], 'run': [-10, 18, 10],
        'end': 5.9, 'mag': True, 'first': [0.95, 2.05], 'last': [1.85, 4.85], 'commit': 4.8,
        'seat': [-0.8, 0.94, 0.4], 'opening': [0, 1.8, 0.6], 'axis': [-0.8, -0.6, 0],
        'belt': {'pitch': 0.135, 'hands': {'mouth': [-0.8, 1.42, 0.45], 'pull': [-0.95, 1.95, 0.5], 'feed': [-0.34, 1.75, 0.5]}, 'held': [3.55, 4.75]},
        'strip': {'at': 0.81, 'for': 0.6, 'drawn': [1.1, 1.5], 'hand': [[1.08, 'feed'], [1.14, 'feed'], [1.46, 'mouth'], [1.52, 'mouth']],
                  'sounds': [('magsmallremove', 1.12)]},
        'parts': {'cover': {'node': 'ma_feed_cover', 'role': 'feed_cover', 'about': [0, 1.96, 0.08],
                            'keys': [[0.42, RESTING, RESTING], [0.8, [-64, 0, 0], RESTING], [5.02, [-64, 0, 0], RESTING], [5.3, RESTING, RESTING]]},
                  'charging_handle': {'node': 'ma_charging_handle', 'role': 'charging_handle', 'about': [0, 0, 0], 'keys': [[0, RESTING, RESTING], [9, RESTING, RESTING]]},
                  'bolt': {'node': 'ma_bolt', 'role': 'bolt', 'about': [0, 0, 0], 'keys': [[0, RESTING, RESTING], [9, RESTING, RESTING]]}},
        'lid': [-0.27, 1.98, 0.75], 'pipe': [0.6, 1.65, 1.3], 'pulls': 'charging_handle', 'lift': 0.3,
        'poses': [[0.42, [4, 12, -10], [0.15, -0.24, -0.47]], [1.05, [9, 24, -24], [0.17, -0.15, -0.48]], [1.5, [10, 26, -27], [0.16, -0.14, -0.48]],
                  [2.3, [11, 23, -24], [0.17, -0.15, -0.48]], [3.15, [10, 26, -27], [0.16, -0.14, -0.48]], [4.12, [11, 24, -24], [0.165, -0.145, -0.48]],
                  [4.9, [7, 18, -17], [0.15, -0.2, -0.47]], [5.3, [4, 13, -10], [0.15, -0.25, -0.46]]],
        'old': {'pull': [[1.25, 0], [1.65, 1.4]], 'gone': 2.1}, 'fetch': 0.68, 'reach': 0.045,
        'slide': [[2.65, 2.0], [2.8, 1.6], [3.2, 0]], 'grab': [[0, 0.4]], 'hold': [-0.62, -0.1], 'kick': [3.2, 0.014],
        'hand': [[0.02, 'rest'], [0.38, 'lid'], [0.58, 'lid'], [1.12, 'old'], [2.0, 'old'], [2.14, 'round'], [3.28, 'round'], [3.5, 'mouth'], [3.58, 'mouth'],
                 [4.14, 'pull'], [4.2, 'pull'], [4.67, 'feed'], [4.77, 'feed'], [5.0, 'lid'], [5.32, 'lid'], [5.75, 'rest']],
        'sounds': [('openlatch', 0.42), ('magremove', 1.23), ('maginsert', 3.1), ('magsmallremove', 3.66), ('magsmallinsert', 4.65), ('revolverclose', 5.24)]},
    'bolter': {  # the magazine drops out of the well below, a full one goes up
        'grips': {'right': [0, 0.95, 1.95], 'left': [0, 0.6, -0.95]}, 'trigger': [0, 1.15, 1.5], 'butt': [0, 1.5, 5.95], 'hip': [0.02, 0.0, -0.09],
        'scale': 1.15,
        'aim': [0.3, 5.2], 'spring': 5.0,
        'end': 2.4, 'mag': True, 'first': [0.5, 0.96], 'last': [0.75, 1.61], 'commit': 1.54,
        'seat': [0, 1.75, 0.12], 'opening': [0, 1.75, 0.12], 'axis': [0, -1, 0],
        # swung up, dragged down by the yank, thrown up to show the well, down to meet the new one, driven up, past rest
        'poses': [[0.32, [15, 20, -28], [0.12, -0.075, -0.62]], [0.54, [9, 14, -19], [0.12, -0.105, -0.62]],
                  [0.8, [21, 26, -42], [0.1, -0.04, -0.65]], [1.08, [19, 21, -36], [0.11, -0.055, -0.63]],
                  [1.36, [11, 13, -21], [0.12, -0.09, -0.63]], [1.56, [20, 22, -35], [0.105, -0.045, -0.65]],
                  [1.82, [7, 8, -10], [0.13, -0.12, -0.61]], [2.04, [-2.5, -2, 5], 'past']],
        'old': {'pull': [[0.42, 0], [0.48, 0.2], [0.62, 2.3]], 'gone': 0.92}, 'fetch': 0.42,
        'slide': [[1.16, 2.7], [1.3, 1.5], [1.42, 1.25], [1.52, 0]], 'grab': [[0, 0.3]], 'hold': [-0.4, -2.3], 'kick': [1.52, 0.02],
        # the yank, a re-grip while the left hand is away, the magazine catching the well, the slam, the shoulder
        'hits': [[0.48, [-1.5, 0, 5], 4.5, 9], [0.92, [1, -0.8, -3], 3, 7], [1.3, [0.8, 0, -1.8], 5, 10],
                 [1.52, [0, 1, -5], 4.5, 8], [2.02, [0.8, 0, 2.2], 4, 8]],
        'hand': [[0.03, 'rest'], [0.36, 'old'], [0.88, 'old'], [0.98, 'round'], [1.6, 'round'], [1.98, 'rest']],
        'sounds': [('magremove', 0.42), ('maginsert', 1.42)]},
    'coilgun': {  # Deep Rock Galactic's coil gun: the rear cap drops open, the ball is let go over the cradle, floats, snaps in
        'grips': {'right': [0, -0.37, 1.27], 'left': [0, -0.33, -1.01]}, 'hip': [0, 0, 0.03],
        'end': 2.1, 'round': [], 'dome': 1.69, 'seat': [0, 0.645, 1.42], 'opening': [0, 0.645, 1.7],
        'poses': [[0.32, [17, 20, 2], [0.06, -0.115, -0.34]], [0.62, [21, 23, 4], [0.03, -0.075, -0.32]],
                  [0.95, [24, 14, 10], [0.02, -0.07, -0.32]], [1.25, [17, 27, -8], [0.0, -0.085, -0.32]],
                  [1.47, [13, 22, -2], [0.03, -0.12, -0.32]], [1.7, [26, 17, 4], [0.05, -0.09, -0.32]]],
        'slide': [[0.92, 0.68], [1.02, 0.54], [1.44, 0.54], [1.58, 0]], 'grab': [[0, 1.44]], 'hold': [-0.19, 0.0], 'reach': 0.015, 'pouch': [-0.42, -0.42, -0.3],
        'float': [[1.04, 0], [1.27, 0.24], [1.45, 0]], 'spin': [40, 120, 0], 'kick': [1.58, 0.012], 'fetch': 0.38,
        'parts': {'cover': {'node': 'coil_cap', 'role': 'feed_cover', 'about': [0, 0.285, 1.7],
                            'keys': [[0.4, RESTING, RESTING], [0.58, [109, 0, 0], RESTING], [0.7, [97, 0, 0], RESTING],
                                     [0.82, [100, 0, 0], RESTING], [1.43, [100, 0, 0], RESTING], [1.58, RESTING, RESTING]]}},
        'hand': [[0.03, 'rest'], [0.5, 'round'], [1.04, 'round'], [1.36, 'pouch'], [1.42, 'pouch'], [2.0, 'rest']],
        'sounds': [('coilgunreload', 1.0)]},
    'laser_pistol': {  # NTM's rocker on the left side: its front pressed in, the capacitor comes out behind and is drawn off rearward
        'grips': {'right': [0, -0.3, 1.6], 'left': [0, -0.8, 1.45]}, 'trigger': [0, 0.1, 0.2], 'stance': 'pistol',
        'spring': 5.0, 'end': 2.7, 'swap': ['battery'], 'seat': [-0.88, 2.06, 2.85], 'opening': [-1.0, 2.06, 2.9], 'mount': 'charging_handle',
        # muzzle swung well left and level, the cell held by its front edge: it shows past the fist, and the arms run clear of
        # each other (rolled over instead, the handle comes left of the bay and they cross)
        'poses': [[0.32, [8, 48, 1], [0.0, -0.095, -0.35]], [0.54, [2, 55, -4], [-0.015, -0.11, -0.335]],
                  [0.92, [12, 47, 5], [-0.005, -0.08, -0.345]], [1.3, [7, 53, 0], [-0.015, -0.095, -0.34]],
                  [1.63, [2, 56, -5], [-0.02, -0.11, -0.33]], [1.93, [11, 48, 3], [-0.005, -0.085, -0.35]],
                  [2.16, [7, 26, 2], [0.05, -0.1, -0.385]], [2.41, [-2, -2, 4], 'past']],
        'reach': 0, 'bow': 0.06, 'pouch': [-0.45, -0.5, -0.3],
        'old': {'pull': [[0.68, 0], [0.8, 0.4], [1.02, 1.45]], 'gone': 1.32}, 'fetch': 0.4,
        'slide': [[1.62, 1.45], [1.7, 1.12], [1.77, 1.0], [1.88, 0]], 'grab': [[0, 1.45]], 'hold': [-0.5, 0.8], 'kick': [1.88, 0.01],
        'parts': {'charging_handle': {'node': 'charging handle', 'role': 'charging_handle', 'about': [-1.12, 0, 1.91],
                                      'keys': [[0.4, RESTING, RESTING], [0.47, [0, -23, 0], RESTING], [0.55, [0, -20, 0], RESTING],
                                               [1.99, [0, -20, 0], RESTING], [2.07, RESTING, RESTING]]}},
        'lid': [-1.38, 2.06, 1.15], 'lid_part': 'charging_handle',
        # the press, the cell coming free, it catching the rails, the seating, the rocker shut
        'hits': [[0.42, [0, -1.5, -3], 5, 10], [0.8, [-1.2, 0.8, 2.5], 4.5, 9], [1.7, [0.6, 0, 1.6], 5, 10],
                 [1.88, [1, -0.8, -3], 4.5, 9], [2.06, [0, -1.5, -3], 5, 10]],
        'hand': [[0.03, 'rest'], [0.34, 'lid'], [0.5, 'lid'], [0.64, 'old'], [1.24, 'old'], [1.32, 'round'], [2.11, 'round'], [2.5, 'rest']],
        'sounds': [('revolvercock', 0.23), ('magsmallremove', 0.69), ('magsmallinsert', 1.56), ('revolverclose', 1.88)]},
}
GUNS.update({
    'fatman': {  # the handle drawn back opens the side, the bomb goes in from the left, the handle runs it back on the piston
        'grips': {'right': [0, -1.15, 0.6], 'left': [-1.1, -1.7, -4.1]}, 'trigger': [0, -0.97, 0.2], 'butt': [0, 1.18, 5.0], 'hip': [-0.05, 0, 0.05],
        'holding': 'fatman/draw', 'carried': 'charging_handle', 'spring': 3.5,
        'end': 3.1, 'round': ['ma_round'], 'rounds': {'ma_round': 0}, 'base': 1.19, 'seat': [0, 1.0, 1.3], 'opening': [-1.0, 1.0, -1.7],
        'poses': [[0.4, [8, 32, -28], [-0.01, -0.09, -0.5]], [0.95, [12, 37, -24], [0.02, -0.1, -0.5]],
                  [1.5, [7, 32, -18], [0.02, -0.14, -0.49]], [2.1, [12, 30, -26], [0.0, -0.09, -0.49]], [2.68, [-2, -2, 3], 'past']],
        'slide': [[1.2, [-2.4, 0.7, -3]], [1.32, [-1.6, 0.4, -3]], [1.5, [0, 0, -3]], [2.2, [0, 0, -3]], [2.8, [0, 0, 0]]],
        'grab': [[0, 1.3]], 'hold': [-0.75, -0.45], 'fetch': 0.42, 'kick': [1.5, 0.008],
        'hits': [[0.48, [-1.2, 0, 2], 4, 8], [1.5, [-1, 1.2, 2.5], 4, 8], [2.78, [1.2, 0, -2], 4, 9]],
        'parts': {'charging_handle': {'node': 'charging handle', 'role': 'charging_handle', 'about': [0, 0, 0],
                                      'keys': [[0.1, RESTING, RESTING], [0.5, RESTING, [0, 0, 2]], [2.2, RESTING, [0, 0, 2]], [2.8, RESTING, RESTING]]},
                  'cover': {'node': 'ma_feed_cover', 'role': 'feed_cover', 'about': [-0.25, 0.125, 0],
                            'keys': [[0.25, RESTING, RESTING], [0.5, [0, 0, 45], RESTING], [1.7, [0, 0, 45], RESTING], [1.95, RESTING, RESTING]]}},
        'hand': [[0.55, 'rest'], [0.8, 'round'], [1.58, 'round'], [2.02, 'rest']],
        'sounds': [('fatmanfull', 0)]},
    'fireext': {  # the empty bottle unscrewed from under the valve, a full one screwed on
        'grips': {'right': [1.27, 2.53, -0.23], 'left': [1.14, 2.5, -0.36]}, 'aim': [-0.25, 0.5], 'holding': 'fireext/draw', 'spring': 4.5,
        'end': 2.5, 'swap': ['ma_box'], 'split': ['cylinder', [-0.51, -0.1, -0.51], [0.51, 2.63, 0.51], 2.47], 'axis': [0, -1, 0],
        'seat': [1.25, 2.2, -0.29], 'opening': [1.25, 2.5, -0.29],
        'poses': [[0.34, [10, 22, -14], [0.15, -0.13, -0.47]], [0.7, [14, 28, -21], [0.14, -0.11, -0.47]], [1.1, [8, 22, -12], [0.15, -0.14, -0.47]],
                  [1.62, [15, 28, -22], [0.14, -0.105, -0.47]], [1.98, [9, 20, -12], [0.15, -0.14, -0.47]], [2.2, [-2, -2, 4], 'past']],
        'old': {'pull': [[0.62, 0], [0.8, 0.18]], 'gone': 1.12}, 'fetch': 0.4, 'twist': [[0.36, 0], [0.62, 60], [1.0, 60], [1.1, -60], [1.66, -60], [1.9, 0]],
        'slide': [[1.4, 0.25], [1.5, 0.16], [1.62, 0.01], [1.9, 0]], 'grab': [[0, -0.29]], 'hold': [-0.14, -0.08], 'kick': [1.62, 0.01],
        'reach': 0, 'bow': 0.04,
        'hits': [[0.62, [-1, 0, 2.5], 4, 9], [1.62, [1, -0.8, -3], 4.5, 9], [1.9, [0, 1, -2], 5, 10]],
        'hand': [[0.03, 'rest'], [0.34, 'old'], [1.05, 'old'], [1.14, 'round'], [1.94, 'round'], [2.35, 'rest']],
        'sounds': [('screw', 0.36), ('insertcanister', 1.42), ('pressurevalve', 1.92)]},
    'congolake': {'grips': {'right': [0.03, 1.2, 1.8], 'left': [-0.42, 1.03, -3.07]}, 'holding': '../ma_motions_pump/motions/pump/draw',
                  'carried': 'pump', 'end': 1, 'seat': [0, 1.2, -1], 'opening': [0, 1.8, -0.4], 'poses': [],
                  'parts': {'pump': {'node': 'pomp', 'role': 'pump', 'about': [0, 0, 0]}, 'bolt': {'node': 'bolt', 'role': 'bolt', 'about': [0, 0, 0]}}},
    **{gun: {'grips': {'right': [0, 0.01, 3.8], 'left': [0, 0.45, -1.3]}, 'holding': f'{gun}/draw', 'lever': 'charging_handle', 'slip': [0, -0.2, -0.3], 'end': 1,
             'seat': [0, 0.28, 0.77], 'opening': [0, 1.0, 1.5], 'poses': [],
             'parts': {'charging_handle': {'node': 'charging handle', 'role': 'charging_handle', 'about': [0, 0.25, 2.32]}}}
       for gun in ('henry', 'henry_lincoln', 'henry_counter')},
})


# breaks open, single shot, or fires from an open bolt: a closed action would hold one round too many
NO_CHAMBER = {'double_barrel', 'double_barrel_sacred_dragon', 'coilgun', 'uzi', 'am180', 'mk108', 'minigun', 'minigun_hell',
              'autoshotgun', 'autoshotgun_heretic', 'autoshotgun_sexy', 'autoshotgun_shredder', 'bolter'}
HINGE = [0, -0.4375, 0.875]  # NTM's, under the breech
DOUBLE = {  # the barrels drop on their hinge, shells go in one by one, the left hand shuts it
    'end': 2.05, 'each': [0.75, 1.45], 'round': ['shells'], 'rounds': {'shell1': 0, 'shell2': 1},
    'turning': [([-0.6, -0.3, 0], [0, 0.3, 2]), ([0, -0.3, 0], [0.6, 0.3, 2])],
    'mount': 'chamber', 'seat': [0, 0, 1.125], 'opening': [0, 0.75, 1.06], 'spring': 4.5,
    'poses': [[0.26, [8, 10, -8], [0.07, -0.15, -0.42]], [0.5, [20, 24, -14], [0.05, -0.11, -0.40]],
              [0.78, [15, 20, -9], [0.05, -0.13, -0.40]], [1.05, [19, 25, -13], [0.04, -0.11, -0.40]],
              [1.22, [14, 21, -9], [0.05, -0.14, -0.40]], [1.45, [15, 20, -9], [0.05, -0.13, -0.40]],
              [1.66, [6, 7, -5], [0.09, -0.15, -0.44]], [1.85, [-2, -1, 3], 'past']],
    'fetch': 0.36,
    'slide': [[1.06, 1.9], [1.13, 1.45], [1.25, 0]], 'grab': [[1.08, 1.2], [1.22, 1.6]], 'hold': [-0.2, -0.75], 'reach': 0.04, 'over': 0.16, 'kick': [1.25, 0.012],
    'hits': [[0.42, [-3, 0, 1.5], 4, 9], [1.66, [2.5, 0, -2], 5, 10]],
    'parts': {'chamber': {'node': 'chamber', 'role': 'chamber', 'about': HINGE,
                          'keys': [[0.26, RESTING, RESTING], [0.42, [-60, 0, 0], RESTING], [1.5, [-60, 0, 0], RESTING], [1.66, RESTING, RESTING]]},
              'charging_handle': {'node': 'charging handle', 'role': 'charging_handle', 'about': [0.3125, 0.3125, 0], 'on': 'chamber',
                                  'keys': [[0.14, RESTING, RESTING], [0.26, [0, 0, 90], RESTING], [1.62, [0, 0, 90], RESTING], [1.72, RESTING, RESTING]]}},
    'hand': [[0.46, 'rest'], [0.7, 'pouch'], [0.75, 'pouch'], [0.76, 'round'], [1.27, 'round'], [1.44, 'pouch'], [1.46, 'pouch'], [1.62, 'rest']],
    'sounds': [('revolvercock', 0.2), ('magsmallinsert', 1.13), ('revolverclose', 1.52)]}
GUNS['double_barrel'] = {**DOUBLE, 'grips': {'right': [0, -0.75, 3.7], 'left': [0, -0.62, -0.9]}, 'ride': {'chamber': ['barrelshort', 'buckle']}}
GUNS['double_barrel_sacred_dragon'] = {**DOUBLE, 'grips': {'right': [0, -0.75, 3.9], 'left': [0, -0.62, 0.2]}, 'ride': {'chamber': ['buckle']}, 'hold': [-0.1, -0.52]}

HANDLE = {'node': 'charging handle', 'role': 'charging_handle', 'about': [-0.37, -0.06, 0]}
GUNS.update({
    # only the draw is ours; the AMATs share theirs
    **{gun: {'grips': {}, 'end': 1, 'seat': RESTING, 'opening': RESTING, 'poses': [], **own} for gun, own in (
        ('flaregun', {}), ('n_i_4_n_i', {'holding': 'n_i_4_n_i/draw'}),
        ('amat', {'holding': '../ma_motions_awp/motions/awp/draw'}))},
})


def pistol(rack_at, travel, worked=([7, 17, -10], [12, 20, -15], [2, 14, -4]), part=('charging_handle', 'charging handle'),
           turned=RESTING, about=RESTING, turns=None, along=(), working=None, **spec):
    """A magazine pistol: `rack_at` = where the left hand takes the slide, `travel` its way back (units),
    `worked`, `working` the gun's turns and views meanwhile, `part` its role and node, `turned`, `about` a crank's swing;
    `turns` = the gun's turns while the magazine is changed, `along` = parts (role = node) the slide takes back with it."""
    settle = [[7, 9, -7], [0.13, -0.24, -0.4]] if turns or working else [[9, 11, -8], [0.1, -0.2, -0.36]]
    working = working or (([0.09, -0.2, -0.42], [0.08, -0.17, -0.42], [0.1, -0.2, -0.42]) if turns else ([0.01, -0.16, -0.28], [0, -0.15, -0.27], [0.03, -0.17, -0.3]))  # a pistol: close in
    still = [[0, RESTING, RESTING], [9, RESTING, RESTING]]
    back = [0, 0, travel]
    role, node = part
    part = {'node': node, 'role': role, 'about': about}
    poses = lambda low, high: [  # noqa: E731
        [0.3, [36, 40, -38], low], [0.52, [31, 35, -32], np.add(low, [0, -0.02, 0]).tolist()], [0.82, [42, 44, -46], high],
        [1.08, [40, 41, -42], np.add(high, [0.01, -0.015, 0]).tolist()], [1.36, [34, 36, -34], np.add(low, [0, -0.01, 0]).tolist()], [1.56, [41, 41, -41], high]]
    swap = [[0.03, 'rest'], [0.34, 'old'], [0.9, 'old'], [0.98, 'round'], [1.6, 'round']]
    seen = spec.pop('seen')
    begin = poses(*seen)
    clear = spec.pop('clear')
    # `righty`: the handle is on the right, worked by the right hand at that point while the left holds the gun; an arm across the receiver goes through it
    work = {'hand': swap + [[2.02, 'rest']], 'right': [[1.7, 0], [1.94, 1], [2.26, 1], [2.56, 0]]} if 'righty' in spec else \
        {'hand': swap + [[1.76, clear], [1.94, 'lid'], [2.26, 'lid'], [2.68, 'rest']]}
    if 'righty' in spec:
        spec.update(pipe=spec['righty'], pulls=role, lift=[0.9, 0, 0])
    if turns:
        begin = [[t, turn, at] for (t, _, at), turn in zip(begin, turns)]
    return {
        'stance': 'pistol', 'spring': 5.0, 'mag': True, 'first': [0.5, 0.96], 'last': [0.75, 1.61], 'commit': 1.54, 'fetch': 0.42, 'reach': 0.03, 'bow': 0.05,
        'pouch': [-0.4, -0.55, -0.3], 'end': 2.35, 'kick': [1.52, 0.012], 'poses': begin + [[1.84, *settle], [2.04, [-2.5, -2, 4], 'past']],
        'hits': [[0.46, [-1.5, 0, 4], 4.5, 9], [1.3, [0.8, 0, -1.8], 5, 10], [1.52, [1.5, 1, -4], 4.5, 8]],
        'hand': swap + [[2.02, 'rest']], 'lid': rack_at, 'lid_part': role,
        'parts': {role: {**part, 'keys': still}, **{r: {'node': r, 'role': r, 'about': RESTING, 'keys': still} for r in along}},
        'rack': {'end': 3.0, 'poses': begin + [[1.94, worked[0], working[0]], [2.14, worked[1], working[1]], [2.32, worked[2], working[2]], [2.66, [-2.5, -2, 4], 'past']],
                 'hits': [[0.46, [-1.5, 0, 4], 4.5, 9], [1.3, [0.8, 0, -1.8], 5, 10], [1.52, [1.5, 1, -4], 4.5, 8], [2.24, [-2, 0.5, 2], 5, 9]],
                 **work,
                 'parts': {role: {**part, 'keys': [[1.96, RESTING, RESTING], [2.12, turned, back], [2.18, turned, back], [2.24, RESTING, RESTING]]},
                           **{r: {'node': r, 'role': r, 'about': RESTING, 'keys': [[1.96, RESTING, RESTING], [2.12, RESTING, back], [2.18, RESTING, back], [2.24, RESTING, RESTING]]} for r in along}},
                 'sounds': spec['sounds'] + [('pistolcock', 1.98)]}, **spec}


PULLED = ([31, -22, 24], [38, -28, 31], [24, -16, 20])  # muzzle up to the right: the hand on the back of the slide leaves the gun in sight
GUNS.update({
    'star_f': pistol([-1.3, 3.1, 3.0], 1.8, clear=[-5, 1.5, 2.5], worked=PULLED, seen=([0.03, -0.125, -0.28], [0.02, -0.105, -0.27]),
                     grips={'right': [0, -1.2, 3.75], 'left': [0, -2.1, 3.4]}, trigger=[0, 1.0, -0.4], holding='star_f/draw',
                     seat=[0, 2.84, 2.75], opening=[0, -3.7, 3.4], axis=[0, -0.988, 0.155],
                     old={'pull': [[0.42, 0], [0.48, 0.6], [0.64, 8]], 'gone': 0.94}, slide=[[1.14, 8.6], [1.3, 6.2], [1.42, 5.4], [1.52, 0]],
                     grab=[[0, 3.85]], hold=[-0.9, -6.3], sounds=[('magremove', 0.42), ('maginsert', 1.42)]),
    'aberrator': pistol([-0.1, 2.65, 3.6], 1.12, worked=PULLED, clear=[-3.4, 1.8, 3.6], seen=([0.03, -0.13, -0.30], [0.02, -0.11, -0.29]),
                        grips={'right': [0, -0.1, 3.5], 'left': [0, -0.6, 3.35]}, trigger=[0, 0.8, 2.25], holding='aberrator/draw',
                        seat=[0, 1.81, 1.25], opening=[0, 0, 1.25], axis=[0, -1, 0],
                        old={'pull': [[0.42, 0], [0.48, 0.25], [0.64, 2.8]], 'gone': 0.94}, slide=[[1.14, 3.2], [1.3, 2.1], [1.42, 1.8], [1.52, 0]],
                        grab=[[0, 1.25]], hold=[-0.8, -1.8], sounds=[('magsmallremove', 0.42), ('magsmallinsert', 1.42)]),
    'lag': pistol([-0.5, 1.35, 2.6], 1.3, part=('slide', 'slide'), clear=[-3.5, 1, 2], worked=PULLED,
                  seen=([0.03, -0.125, -0.29], [0.02, -0.105, -0.28]), grips={'right': [0.15, -1.6, 1.85], 'left': [-1.1, -1.9, 1.5]}, damping=0.6,
                  holding='../ma_motions_pistol/motions/pistol/draw', pipe=[0.15, -1.6, 1.85], lift=0,
                  seat=[0, 0.5625, 1.5625], opening=[0, -3.44, 2.65], axis=[0, -0.966, 0.26],
                  old={'pull': [[0.42, 0], [0.48, 0.4], [0.64, 5.2]], 'gone': 0.94}, slide=[[1.14, 5.6], [1.3, 4.1], [1.42, 3.5], [1.52, 0]],
                  grab=[[0, 2.3]], hold=[-1.2, -4.3], sounds=[('magremove', 0.42), ('maginsert', 1.42)]),
    'charge_thrower': {  # down the muzzle, tail first
        'grips': {'right': [0, -1.2, 4.45], 'left': [0, -1.35, 1.35]}, 'trigger': [0, -0.85, 3.9], 'holding': 'charge_thrower/draw',
        'end': 3.2, 'round': ['ma_round'], 'rounds': {'ma_round': 0}, 'base': 3.7, 'seat': [0, 0, -5.4], 'opening': [0, 0, -5.76],
        'poses': [[0.75, [26, 34, -16], [-0.07, -0.10, -0.52]], [1.45, [30, 30, -11], [-0.05, -0.12, -0.51]], [2.2, [26, 33, -14], [-0.07, -0.10, -0.52]]],
        'slide': [[1.3, -4.9], [1.45, -4.2], [2.05, 0]], 'grab': [[0, -4.9], [1.45, -5.2], [1.8, -6.8], [2.0, -7.4]], 'fetch': 0.55,
        'hold': [-0.4, -0.1], 'kick': [2.05, -0.016], 'bow': 0.04,
        'hand': [[0.05, 'rest'], [0.7, 'pouch'], [0.76, 'round'], [2.12, 'round'], [2.95, 'rest']],
        'sounds': [('insertrocket', 1.5), ('boltclose', 2.0)]},
    **{gun: {'grips': {'right': right, 'left': left}, 'holding': f'{gun}/draw', 'lever': 'charging_handle', 'end': 1,
             'seat': [0, 0.3, 0.75], 'opening': [0, 1.0, 1.5], 'poses': [],
             'parts': {'charging_handle': {'node': 'charging handle', 'role': 'charging_handle', 'about': [0, 0.13, 2.87]}}}
       for gun, right, left in (('maresleg', [0, -0.23, 4.75], [-0.4, 0.0, -1.31]), ('maresleg_broken', [0, 0.21, 3.11], [0, -0.45, -0.9]))},
})
GUNS['zomg'] = {  # ntm_zomg_pack.py's: the two canisters on the left screwed out and full ones in, the rear one first
    'grips': {'right': [0, -0.45, 3.15], 'left': [-0.45, 0.0, 0.5]}, 'holding': 'missile_launcher/draw', 'hip': [0.02, 0.012, -0.1],
    'run': [10, 12, 6], 'low': [0, -0.08, 0], 'end': 6.8, 'spring': 4.5, 'reach': 0.03, 'bow': 0.05,
    'axis': [-0.7071, 0.7071, 0], 'seat': [-0.85, 1.7, 1.1], 'opening': [-0.85, 1.7, 1.1],
    # rolled left: a canister comes out sideways, its body clear of the arm that holds its cap
    'poses': [[0.5, [10, 12, 24], [-0.05, -0.12, -0.45]], [1.4, [18, 15, 31], [-0.03, -0.095, -0.45]], [2.3, [11, 11, 24], [-0.05, -0.125, -0.46]],
              [3.2, [14, 13, 27], [-0.04, -0.11, -0.45]], [4.25, [20, 15, 32], [-0.03, -0.095, -0.45]], [5.2, [11, 11, 24], [-0.05, -0.125, -0.46]],
              [6.05, [13, 13, 25], [-0.04, -0.11, -0.45]], [6.4, [-2, -2, 4], 'past']],
    'cans': {'cover': 0.5, 'hammer': 3.35},
    'parts': {'cover': {'node': 'canister_rear', 'role': 'feed_cover', 'about': [-0.44, 1.28, 1.4]},
              'hammer': {'node': 'canister_front', 'role': 'hammer', 'about': [-0.44, 1.28, 0.8]}},
    'hits': [[t + at, knock, 4.5, 9] for t in (0.5, 3.35) for at, knock in
             ((0.05, [0, 1, -1.5]), (0.72, [-1.2, 0.5, 2]), (2.0, [1, -0.8, -2.5]), (2.67, [0, 1, -1.8]))],
    'hand': [[0.05, 'rest'], [0.45, 'cover'], [3.22, 'cover'], [3.35, 'hammer'], [6.08, 'hammer'], [6.6, 'rest']],
    'sounds': [(event, round(t + at, 2)) for t in (0.5, 3.35) for event, at in (('imfe.unscrew', 0.0), ('imfe.seat', 1.8), ('imfe.screw', 2.05))]
    + [('imfe.valve', 6.02)]}  # imfe_sounds.py's
LONG = [[12, 20, -30], [8, 16, -24], [17, 24, -40], [15, 22, -36], [10, 17, -27], [16, 22, -36]]
MAGS = [('magremove', 0.42), ('maginsert', 1.42)]
GUNS.update({
    'g3_zebra': pistol([-0.4, 0.73, -5.6], 3.25, along=['bolt'], turns=LONG, clear=[-4, 0, -2], seen=([0.03, -0.12, -0.5], [0.02, -0.09, -0.5]),
                       worked=([5, 10, -12], [9, 13, -18], [1, 7, -5]), working=([0.1, -0.21, -0.28], [0.09, -0.19, -0.27], [0.11, -0.22, -0.28]),
                       grips={'right': [0, -1.94, 4.33], 'left': [-0.5, -1.0, -4.27]}, holding='g3_zebra/draw', seat=[0, -0.0625, 0.59], opening=[0, -0.9, 0.59], axis=[0, -1, 0],
                       old={'pull': [[0.42, 0], [0.48, 0.4], [0.64, 5]], 'gone': 0.94}, slide=[[1.14, 5.4], [1.3, 3.2], [1.42, 2.6], [1.52, 0]],
                       grab=[[0, 0]], hold=[-0.5, -2.9], sounds=MAGS),
    'uzi': pistol([-0.1, 2.0, -2.3], 2.0, turns=[[t[0], t[1] + 6, t[2] - 16] for t in LONG], clear=[-5, 0, -2], seen=([0.0, -0.15, -0.35], [-0.01, -0.135, -0.345]),
                  working=([0.13, -0.25, -0.36], [0.13, -0.23, -0.35], [0.14, -0.26, -0.37]),
                  grips={'right': [0.22, -1.7, 0.85], 'left': [-0.55, 0.15, -4.7]}, holding='uzi/draw', seat=[0, 0.75, 0.875], opening=[0, -3.25, 0.875], axis=[0, -1, 0],
                  old={'pull': [[0.42, 0], [0.48, 0.5], [0.64, 6.5]], 'gone': 0.94}, slide=[[1.14, 7], [1.3, 5.2], [1.42, 4.5], [1.52, 0]],
                  grab=[[0, 0]], hold=[-0.6, -4.8], sounds=MAGS),
    'greasegun': pistol([1.3, -0.55, -1.21], 0, turned=[90, 0, 0], about=[0, -1.42, 0.15], turns=LONG, clear=[-3, 3, -1],
                        worked=([12, 6, 14], [17, 8, 20], [7, 6, 8]), working=([-0.05, -0.18, -0.46], [-0.06, -0.16, -0.45], [0.0, -0.2, -0.45]), seen=([0.03, -0.14, -0.5], [0.02, -0.11, -0.5]),
                        grips={'right': [0, -2.3, 4.05], 'left': [0, -1.6, -1.9]}, holding='greasegun/draw', righty=[2.2, -0.75, -1.2], seat=[0, -0.1, -1.875], opening=[0, -2.4, -1.875], axis=[0, -1, 0],
                        old={'pull': [[0.42, 0], [0.48, 0.5], [0.64, 6]], 'gone': 0.94}, slide=[[1.14, 6.5], [1.3, 5], [1.42, 4.4], [1.52, 0]],
                        grab=[[0, 0]], hold=[-0.5, -5.2], sounds=MAGS),
    'carbine': pistol([0.7, 1.05, -1.06], 1.0, turns=LONG, clear=[-2.4, 1.2, -2.2], worked=([12, 6, 10], [17, 8, 15], [7, 6, 6]), working=([-0.03, -0.15, -0.44], [-0.04, -0.13, -0.42], [0.0, -0.17, -0.43]),
                      seen=([0.04, -0.12, -0.46], [0.03, -0.09, -0.46]), grips={'right': [0, -0.15, 2.25], 'left': [-0.15, -0.5, -3.4]}, holding='carbine/draw', righty=[1.3, 0.75, -1.0],
                      seat=[0, 1.0, -0.625], opening=[0, -0.5, -0.625], axis=[0, -1, 0],
                      old={'pull': [[0.42, 0], [0.48, 0.3], [0.64, 3]], 'gone': 0.94}, slide=[[1.14, 3.6], [1.3, 2.3], [1.42, 1.8], [1.52, 0]],
                      grab=[[0, 0]], hold=[-0.4, -1.9], sounds=MAGS)})
for gun in ('g3_zebra', 'uzi', 'greasegun', 'carbine'):
    del GUNS[gun]['stance']
GUNS['g3'] = {**GUNS['g3_zebra'], 'grips': {'right': [0.25555590925388433, -2.4236112236425305, 4.43], 'left': [-1.0943508873114414, -0.8513355737103816, -3.785552411460086]}, 'holding': '../ma_motions_g3/motions/g3/draw', 'only': {  # the rest = MineAssault's G3
    'loadStart': [(f'ma_stalker/h/g3/reload_empty/magin.a{i}', at) for i, at in enumerate((0.65, 0.88, 1.05, 1.15))]}}
GUNS['am180'] = pistol([-0.6, 1.83, 1.4], 1.45, part=('bolt', 'bolt'), clear=[-3.5, 1.5, 0.5], seen=([0.04, -0.13, -0.5], [0.03, -0.15, -0.5]),
                       turns=[[2, 14, -8], [6, 17, -12], [-2, 12, -6], [0, 14, -8], [5, 17, -13], [-2, 13, -7]],
                       worked=([5, 12, -14], [9, 15, -20], [1, 8, -6]), working=([0.06, -0.13, -0.44], [0.05, -0.11, -0.43], [0.08, -0.14, -0.44]),
                       grips={'right': [0, 0.1, 3.2], 'left': [0, 1.1, -5.0]}, holding='am180/draw', seat=[0, 2.61, -1.52], opening=[0, 2.61, -1.52], axis=[0, 1, 0],
                       old={'pull': [[0.42, 0], [0.48, 0.3], [0.68, 5.5]], 'gone': 0.94}, slide=[[1.12, 5], [1.3, 1.3], [1.42, 0.8], [1.52, 0]],
                       grab=[[0, 0]], hold=[-2.1, -0.3], sounds=[('magremove', 0.42), ('maginsert', 1.42)])
GUNS['autoshotgun'] = pistol([0, 0, 0], 0, clear=[-4, 0, 0], seen=([0.0, -0.15, -0.5], [-0.01, -0.12, -0.5]), turns=LONG,
                             grips={'right': [0, -1.4, 4.3], 'left': [0, -1.0, -4.0]}, trigger=[0, -0.9, 3.0], carried_by=('mag_autoshotgun_20', 'shells', [0, 1.5, 0.4375]), holding='autoshotgun/draw', seat=[0, 1.5, 0.44], opening=[0, 0, 0.44], axis=[0, -1, 0],
                             old={'pull': [[0.42, 0], [0.48, 0.3], [0.68, 6]], 'gone': 0.94}, slide=[[1.12, 6], [1.3, 2.6], [1.42, 1.8], [1.52, 0]],
                             grab=[[0, 0]], hold=[-2.4, -3.2], sounds=[('magremove', 0.42), ('maginsert', 1.42)])
for key in ('rack', 'parts', 'lid', 'lid_part'):
    del GUNS['autoshotgun'][key]
for gun in ('am180', 'autoshotgun'):
    del GUNS[gun]['stance']
GUNS['hangman'] = {  # flap swung off the magazine, slapped shut over the new one
    'grips': {'right': [0, -2.0, 12.5], 'left': [0, -2.1, -5.5]}, 'trigger': [0, -1.9, 8.6], 'holding': 'hangman/draw', 'spring': 5.0,
    'end': 2.8, 'mag': True, 'first': [0.5, 1.12], 'last': [0.5, 1.8], 'commit': 1.72, 'fetch': 0.42, 'reach': 0.03, 'bow': 0.06,
    'seat': [0, 0.44, 3.42], 'opening': [0, -3, 3.42], 'axis': [0, -1, 0],
    'poses': [[0.16, [8, 15, -20], [0.04, -0.12, -0.360]], [0.36, [14, 21, -34], [0.03, -0.11, -0.360]], [0.72, [8, 16, -25], [0.03, -0.12, -0.360]], [0.98, [17, 23, -40], [0.02, -0.10, -0.360]],
              [1.26, [14, 21, -35], [0.02, -0.11, -0.360]], [1.54, [9, 17, -26], [0.03, -0.12, -0.360]], [1.72, [16, 22, -36], [0.02, -0.10, -0.360]],
              [1.98, [6, 14, -18], [0.05, -0.14, -0.340]], [2.4, [-2.5, -2, 4], 'past']],
    'parts': {'cover': {'node': 'cover', 'role': 'feed_cover', 'about': [2.41, -1.48, 0],
                        'keys': [[0.17, RESTING, RESTING], [0.34, [0, 0, 90], RESTING], [1.8, [0, 0, 90], RESTING], [1.95, RESTING, RESTING]]}},
    'lid': [-2.4, -2.6, 1.8],
    'old': {'pull': [[0.7, 0], [0.76, 0.8], [0.92, 11]], 'gone': 1.12}, 'slide': [[1.34, 12], [1.5, 6], [1.62, 4.4], [1.72, 0]], 'grab': [[0, -0.8]], 'hold': [-1.5, -3.0], 'kick': [1.72, 0.014],
    'hits': [[0.34, [0, 0, -3], 5, 9], [0.74, [-1.5, 0, 4], 4.5, 9], [1.5, [0.8, 0, -1.8], 5, 10], [1.72, [0, 1, -4], 4.5, 8], [1.95, [0, 0, 4], 5, 9]],
    'hand': [[0.02, 'rest'], [0.15, 'lid'], [0.24, 'lid'], [0.6, 'old'], [1.06, 'old'], [1.18, 'round'], [1.76, 'round'], [1.88, [-3.6, -3.0, 1.8]], [2.0, [-2.4, -2.6, 1.8]], [2.42, 'rest']],
    'sounds': [('openlatch', 0.16), ('magremove', 0.7), ('maginsert', 1.6), ('revolverclose', 1.9)]}
for gun in ('autoshotgun_heretic', 'autoshotgun_sexy'):  # lever, cover, box out to the left
    GUNS[gun] = {
        'grips': {'right': [0.95, -1.5, 7.1], 'left': [-1.45, -0.6, 1.5]}, 'trigger': [0.95, -1.0, 6.6], 'butt': [0, -0.1, 12.0], 'holding': f'{gun}/draw', 'spring': 4.0,
        'end': 3.9, 'mag': True, 'first': [0.75, 1.5], 'last': [0.65, 2.4], 'commit': 2.2, 'fetch': 0.5, 'reach': 0.045, 'bow': 0.06,
        'seat': [0.25, -0.06, 4.0], 'opening': [-1.2, -1.0, 4.0], 'axis': [-0.9, -0.436, 0],
        'poses': [[0.3, [6, 16, -18], [0.05, -0.18, -0.300]], [0.66, [2, 20, -26], [0.05, -0.15, -0.320]], [1.02, [6, 17, -21], [0.04, -0.17, -0.320]], [1.35, [9, 23, -32], [0.03, -0.145, -0.295]],
                  [1.74, [7, 21, -28], [0.04, -0.155, -0.295]], [2.04, [4, 17, -22], [0.05, -0.175, -0.275]], [2.24, [8, 21, -29], [0.04, -0.14, -0.330]],
                  [2.66, [5, 16, -19], [0.05, -0.17, -0.300]], [2.96, [1, 13, -14], [0.06, -0.20, -0.290]], [3.42, [-2.5, -2, 3], 'past']],
        'parts': {'cover': {'node': 'cover', 'role': 'feed_cover', 'about': [0, 0.6, 2.8],
                            'keys': [[0.42, RESTING, RESTING], [0.66, [-60, 0, 0], RESTING], [2.62, [-60, 0, 0], RESTING], [2.82, RESTING, RESTING]]},
                  'charging_handle': {'node': 'charging handle', 'role': 'charging_handle', 'about': [0, 0.47, 6.87],
                                      'keys': [[0.24, RESTING, RESTING], [0.36, [-60, 0, 0], RESTING], [2.94, [-60, 0, 0], RESTING], [3.06, RESTING, RESTING]]}},
        'lid': [-0.95, 0.75, 3.7],
        'old': {'pull': [[1.02, 0], [1.1, 0.4], [1.32, 4.5]], 'gone': 1.5}, 'slide': [[1.72, 5], [1.94, 1.8], [2.08, 1.2], [2.2, 0]], 'grab': [[0, 0]], 'hold': [-1.4, -1.1], 'kick': [2.2, 0.014],
        'hits': [[0.36, [0, 0, 2], 5, 9], [0.66, [2, 0, 0], 4, 8], [1.08, [0, -1.5, 4], 4, 8], [2.2, [0, 2, -4], 4, 8], [2.82, [-3, 0, 1.5], 4.5, 8]],
        'hand': [[0.02, 'rest'], [0.22, [-0.5, 1.0, 7.0]], [0.36, [-0.5, 0.9, 6.4]], [0.44, 'lid'], [0.6, 'lid'], [0.94, 'old'], [1.46, 'old'], [1.56, 'round'], [2.26, 'round'],
                 [2.44, [-4.2, 0.6, 4.4]], [2.64, 'lid'], [2.84, 'lid'], [2.94, [-0.5, 0.9, 6.4]], [3.06, [-0.5, 1.0, 7.0]], [3.5, 'rest']],
        'sounds': [('openlatch', 0.25), ('magremove', 1.02), ('maginsert', 2.08), ('revolverclose', 2.76)]}
GUNS['maresleg']['slip'] = [-0.8, -0.2, -0.45]
GUNS['maresleg_broken'].update(scale=0.67, hip=[-0.02, 0.03, 0.09])  # small, and all hands at arm's length
for skin in ('laser_pistol_morning_glory', 'laser_pistol_pew_pew'):
    GUNS[skin] = GUNS['laser_pistol']


def forearm(point, joint, pole, reach=REACH):
    """MineAssault's arm with its fingers on `point`: (direction elbow -> hand, shoulder it ends up at), view space."""
    y = np.subtract(point, joint)
    y /= np.linalg.norm(y)
    for _ in range(12):
        wrist = point - reach * y
        line = wrist - joint
        far = np.linalg.norm(line)
        line /= far
        span = float(np.clip(far, LOWER - UPPER + 1e-3, (UPPER + LOWER) * STRAIGHT))
        along = (UPPER ** 2 - LOWER ** 2 + span ** 2) / (2 * span)
        out = pole - np.dot(pole, line) * line
        elbow = wrist - span * line + along * line + np.sqrt(max(UPPER ** 2 - along ** 2, 0)) * out / np.linalg.norm(out)
        y = (wrist - elbow) / np.linalg.norm(wrist - elbow)
    return y, wrist - span * line


def spline(keys, t):
    times, values = zip(*keys)
    return PchipInterpolator(times, np.asarray(values, float), axis=0)(float(np.clip(t, times[0], times[-1])))


def attributes(doc, binary, arrays):
    """Appends triangle soup (name -> n x width floats) to the model; its primitive attributes."""
    out = {}
    for name, data in arrays.items():
        data = np.asarray(data, '<f4')
        binary.extend(b'\0' * (-len(binary) % 4))
        doc['bufferViews'].append({'buffer': 0, 'byteOffset': len(binary), 'byteLength': data.nbytes})
        binary.extend(data.tobytes())
        doc['accessors'].append({'bufferView': len(doc['bufferViews']) - 1, 'componentType': 5126, 'count': len(data),
                                 'type': f'VEC{data.shape[1]}', 'min': data.min(0).tolist(), 'max': data.max(0).tolist()})
        out[name] = len(doc['accessors']) - 1
    doc['buffers'][0]['byteLength'] = len(binary)
    return out


def palette(doc):
    """The coilgun's own small texture, green cells glowing: material index."""
    for name, cells in ((COIL, COIL_CELLS), (f'{COIL}_glow', {k: c if k in ('green', 'stud') else (0, 0, 0) for k, c in COIL_CELLS.items()})):
        image = Image.new('RGBA', (8 * len(cells), 8))
        for i, colour in enumerate(cells.values()):
            image.paste((*colour, 255), (8 * i, 0, 8 * i + 8, 8))
        image.save(PACK / f'assets/wfntm/textures/sketchfab/{name}.png')
        doc['images'].append({'mimeType': 'image/png', 'uri': f'../textures/sketchfab/{name}.png',
                              'extras': {'resourceLocation': f'wfntm:textures/sketchfab/{name}.png'}})
        doc['textures'].append({**doc['textures'][0], 'source': len(doc['images']) - 1})
    paint = json.loads(json.dumps(doc['materials'][0]))
    paint.update(name=COIL, emissiveTexture={'index': len(doc['textures']) - 1}, emissiveFactor=[1, 1, 1])
    paint['pbrMetallicRoughness']['baseColorTexture'] = {'index': len(doc['textures']) - 2}
    doc['materials'].append(paint)
    return len(doc['materials']) - 1


def painted(doc, binary, name, faces, material):
    """Flat faces ([corners], cell) -> mesh index."""
    at, normal, uv = [], [], []
    for corners, cell in faces:
        corners = np.asarray(corners, float)
        n = np.cross(corners[1] - corners[0], corners[2] - corners[0])
        for i in range(1, len(corners) - 1):
            at += [corners[0], corners[i], corners[i + 1]]
            normal += [n / np.linalg.norm(n)] * 3
            uv += [[(list(COIL_CELLS).index(cell) + 0.5) / len(COIL_CELLS), 0.5]] * 3
    doc['meshes'].append({'name': name, 'primitives': [{'attributes': attributes(doc, binary, {
        'POSITION': at, 'NORMAL': normal, 'TEXCOORD_0': uv}), 'material': material}]})
    return len(doc['meshes']) - 1


def ball(radius=0.21):
    """Deep Rock's round: a football of grey plates, a yellow stud on each pentagon."""
    gold = (1 + 5 ** 0.5) / 2
    tips = np.array([p for a in (-1, 1) for b in (-gold, gold) for p in ([0, a, b], [a, b, 0], [b, 0, a])]) / np.hypot(1, gold)
    near = np.linalg.norm(tips[:, None] - tips[None], axis=2) < 1.1
    plates = []
    for i, tip in enumerate(tips):  # pentagons round the tips
        plates.append((tip, [(2 * tip + tips[j]) / 3 for j in np.flatnonzero(near[i]) if j != i], 'steel'))
        for j in range(i + 1, 12):
            for k in range(j + 1, 12):
                if near[i, j] and near[j, k] and near[i, k]:
                    three = tips[[i, j, k]]
                    plates.append((three.mean(0), [(2 * a + b) / 3 for a in three for b in three if a is not b], 'light'))
    faces = []
    for middle, corners, cell in plates:
        out = middle / np.linalg.norm(middle)
        side = np.cross(out, [0.3, 0.5, 0.8])
        corners = sorted(corners, key=lambda c: np.arctan2(c @ np.cross(out, side), c @ side))
        rim = np.array([c / np.linalg.norm(c) for c in corners]) * radius
        flat = rim.mean(0)
        face = flat + (rim - flat) * 0.84 + out * 0.03 * radius
        faces += [(face, cell)] + [((rim * 0.97)[[i, i - 1]].tolist()[::-1] + face[[i, i - 1]].tolist(), 'dark') for i in range(len(rim))]
        if cell == 'steel':
            stud = flat + (rim - flat) * 0.36 + out * 0.09 * radius
            faces += [(stud, 'stud')]
    return faces


def dome(doc, binary, mesh, cut):
    """The rear dome as a cap of its own, with what it covers: the lit breech, and the cradle inside the cap."""
    middle = np.array([0, 0.645])
    cap = split(doc, binary, mesh, [-1, 0.1, cut], [1, 1.2, 3])
    material = palette(doc)

    def ring(radius, z, sides=8):
        a = (np.arange(sides) + 0.5) * 2 * np.pi / sides
        return np.column_stack((middle[0] + radius * np.cos(a), middle[1] + radius * np.sin(a), np.full(sides, z)))

    def band(a, b, cell, which=range(8)):
        return [([a[i], a[(i + 1) % len(a)], b[(i + 1) % len(b)], b[i]], cell) for i in which]

    breech = band(ring(0.375, 1.697), ring(0.31, 1.697), 'steel') + band(ring(0.31, 1.697), ring(0.29, 1.2), 'dark')
    breech += [(ring(0.29, 1.2), 'dark'), (ring(0.055, 1.21), 'green')]
    for r in (0.10, 0.165, 0.23):
        breech += band(ring(r + 0.028, 1.21), ring(r, 1.21), 'green')
    for z in (1.36, 1.53):  # ribs down the breech, a lit line on each
        breech += band(ring(0.306, z + 0.05), ring(0.275, z + 0.03), 'steel') + band(ring(0.275, z + 0.03), ring(0.275, z - 0.03), 'steel')
        breech += band(ring(0.2745, z + 0.012), ring(0.2745, z - 0.012), 'green')
    inside = band(ring(0.375, 1.702), ring(0.31, 1.702), 'steel') + band(ring(0.31, 1.702), ring(0.27, 1.8), 'dark') + [(ring(0.27, 1.8), 'dark')]
    for i in range(8):  # the cradle: eight blocks round a lit pad
        for lo, hi, z in ((0.14, 0.24, 1.545),):
            a, b, c, d = ring(lo, z), ring(hi, z + 0.03), ring(hi, 1.8), ring(lo, 1.8)
            j = (i + 1) % 8
            narrow = lambda p: (p[i] * 0.9 + p[j] * 0.1, p[j] * 0.9 + p[i] * 0.1)  # noqa: E731
            (a0, a1), (b0, b1), (c0, c1), (d0, d1) = map(narrow, (a, b, c, d))
            inside += [([a0, a1, b1, b0], 'light'), ([b0, b1, c1, c0], 'light'), ([a0, b0, c0, d0], 'steel'),
                       ([a1, b1, c1, d1], 'steel'), ([a0, a1, d1, d0], 'steel')]
    inside += [(ring(0.139, 1.575), 'green'), (ring(0.23, 1.7), 'dark')]
    for x in (-0.16, 0.1):  # hinge knuckles
        lo, hi = np.array([x, 0.24, 1.62]), np.array([x + 0.06, 0.33, 1.74])
        p = np.array([[a, b, c] for a in (lo[0], hi[0]) for b in (lo[1], hi[1]) for c in (lo[2], hi[2])])
        breech += [(p[q], 'light') for q in ([0, 1, 3, 2], [4, 5, 7, 6], [0, 1, 5, 4], [2, 3, 7, 6], [0, 2, 6, 4], [1, 3, 7, 5])]
    return cap, painted(doc, binary, 'coil_breech', breech, material), painted(doc, binary, 'coil_cradle', inside, material), material


def split(doc, binary, mesh, lo, hi, below=np.inf):
    """Moves the triangles inside a box, each with a corner under `below`, out of a mesh into a mesh of their own."""
    prim, = doc['meshes'][mesh]['primitives']

    def values(i):
        a, view = doc['accessors'][i], doc['bufferViews'][doc['accessors'][i]['bufferView']]
        width, kind = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3}[a['type']], np.dtype({5126: '<f4', 5123: '<u2', 5125: '<u4'}[a['componentType']])
        if view.get('byteStride', width * kind.itemsize) != width * kind.itemsize:
            raise SystemExit('interleaved mesh: not handled')
        start = view.get('byteOffset', 0) + a.get('byteOffset', 0)
        return np.frombuffer(bytes(binary[start:start + width * kind.itemsize * a['count']]), kind).reshape(-1, width)

    order = values(prim.pop('indices')).ravel() if 'indices' in prim else slice(None)
    arrays = {n: (v := values(i)[order]).reshape(-1, 3 * v.shape[1]) for n, i in prim['attributes'].items()}
    corners = arrays['POSITION'].reshape(-1, 3, 3)
    inside = ((corners >= np.array(lo) - 1e-3) & (corners <= np.array(hi) + 1e-3)).all((1, 2)) & (corners[..., 1].min(1) < below)
    if not inside.any():
        raise SystemExit('nothing to split off')

    def soup(pick):
        return attributes(doc, binary, {n: v[pick].reshape(-1, v.shape[1] // 3) for n, v in arrays.items()})

    apart = {**prim, 'attributes': soup(inside)}
    prim['attributes'] = soup(~inside)
    doc['meshes'].append({'name': 'box', 'primitives': [apart]})
    return len(doc['meshes']) - 1


def floats(doc, binary, i):
    a, view = doc['accessors'][i], doc['bufferViews'][doc['accessors'][i]['bufferView']]
    width = int(a['type'][3])
    return np.frombuffer(bytes(binary), '<f4', width * a['count'], view.get('byteOffset', 0)).reshape(-1, width)


def floats_1(doc, binary, i):
    a, view = doc['accessors'][i], doc['bufferViews'][doc['accessors'][i]['bufferView']]
    return np.frombuffer(bytes(binary), '<f4', a['count'], view.get('byteOffset', 0) + a.get('byteOffset', 0))


def texel(doc, colour):
    """UV of the gun texture's texel nearest a colour."""
    image = np.asarray(Image.open(PACK / 'assets/wfntm/models' / doc['images'][0]['uri']).convert('RGBA'), int)
    off = np.abs(image[..., :3] - colour).sum(-1) + 1000 * (image[..., 3] < 255)
    y, x = np.unravel_index(off.argmin(), off.shape)
    return [(x + 0.5) / image.shape[1], (y + 0.5) / image.shape[0]]


def ship(file, doc, arrays, nodes):
    """A model of its own in the gun's texture: mesh on node 0, the last node the root."""
    made, binary = {k: doc[k] for k in ('asset', 'images', 'textures', 'samplers', 'materials')}, bytearray()
    made.update(buffers=[{'byteLength': 0}], bufferViews=[], accessors=[], nodes=nodes, scene=0,
                scenes=[{'nodes': [len(nodes) - 1]}])
    made['meshes'] = [{'primitives': [{'attributes': attributes(made, binary, arrays), 'material': 0}]}]
    nodes[0]['mesh'] = 0
    glb_pivot.save(str(file), made, binary)


def link_size(gun):
    """Belted round / a real 46 mm one: 0.84 units long, just inside NTM's 0.9 wide painted belt and the slot it enters."""
    scale = json.loads((PACK / f'mineassault/wfntm/guns/{gun}.json').read_text())['display']['thirdPerson']['scale'][0]
    return 0.84 * 0.09375 * scale / 0.046


def link(file, doc, size, length=0.046, radius=0.0044, pitch=0.01):
    """One belted round, metres x `size`: nose -Z, X along the belt."""
    brass, copper, steel = (texel(doc, c) for c in ([231, 186, 72], [181, 142, 44], [77, 84, 88]))
    ring = lambda size, z: [np.array([size * np.cos(a), size * np.sin(a), z]) for a in np.linspace(0, 2 * np.pi, 9)]  # noqa: E731
    faces, paint = [], []

    def tube(a, b, uv):
        for i in range(8):
            faces.extend([[a[i], b[i], b[i + 1]], [a[i], b[i + 1], a[i + 1]]])
            paint.extend([uv, uv])

    back, neck, tip = length / 2, -length * 0.14, -length / 2
    tube(ring(1e-5, back), ring(radius, back), copper)
    tube(ring(radius, back), ring(radius, neck), brass)
    tube(ring(radius, neck), ring(radius * 0.62, neck - 0.003), brass)
    tube(ring(radius * 0.62, neck - 0.003), ring(radius * 0.5, tip * 0.75), copper)
    tube(ring(radius * 0.5, tip * 0.75), ring(1e-5, tip), copper)
    for z in (0.010, -0.002):  # two steel bands reaching to the next round
        x0, x1, y, w = -radius * 0.7, pitch + radius * 0.4, radius * 1.12, 0.003
        for side in (y, -y):
            q = [np.array(c) for c in ([x0, side, z], [x1, side, z], [x1, side, z + w], [x0, side, z + w])]
            faces.extend([[q[0], q[1], q[2]], [q[0], q[2], q[3]]])
            paint.extend([steel, steel])
    flat = np.array(faces)
    keep = np.linalg.norm(np.cross(flat[:, 1] - flat[:, 0], flat[:, 2] - flat[:, 0]), axis=1) > 1e-10
    flat, paint = flat[keep], np.array(paint)[keep]
    normal = np.cross(flat[:, 1] - flat[:, 0], flat[:, 2] - flat[:, 0])
    normal /= np.linalg.norm(normal, axis=1)[:, None]
    normal *= np.where((normal * (flat.mean(1) * [1, 1, 0.05])).sum(1) < 0, -1, 1)[:, None]
    arrays = {'POSITION': flat.reshape(-1, 3) * size, 'NORMAL': np.repeat(normal, 3, 0), 'TEXCOORD_0': np.repeat(paint, 3, 0)}
    bands = {k: v[-24:] for k, v in arrays.items()}  # the last 8 faces: what a fired round leaves
    for out, a in ((file, arrays), (empty_link(file), bands)):
        ship(out, doc, a, [{'name': 'link'}, {'name': 'belt_link', 'children': [0]}])


def belt_models(model):
    """NTM's belts come apart: one bare link leaves with each case."""
    return {'link': model.replace('.glb', '_link.glb'), 'empty': model.replace('.glb', '_empty.glb'), 'disintegrating': True}


def empty_link(file):
    return file.with_name(file.name.replace('_link.glb', '_empty.glb'))


def belt(file, doc, binary, spec, add, root, slot):
    """The box becomes the magazine's own model, the painted-on belt goes: MineAssault hangs a live one in its place."""
    nodes, b = doc['nodes'], spec['belt']
    body = nodes[slot['gun']]['mesh']
    split(doc, binary, body, *b['chute'])
    doc['meshes'].pop()
    box = doc['meshes'][split(doc, binary, body, *spec['split'][1:])]['primitives'][0]['attributes']
    doc['meshes'].pop()
    name = f'mag_{Path(file).stem[4:]}_box'
    ship(Path(file).with_name(f'{name}.glb'), doc, {k: floats(doc, binary, i) for k, i in box.items()}, [
        {'name': 'box'}, {'name': 'ma_mount', 'translation': spec['seat'], 'extras': {'mineassaultRole': 'mount'}},
        {'name': 'ma_belt_mouth', 'translation': b['mouth'], 'rotation': turn_z(90),  # +Y out of the box, to the left
         'extras': {'mineassaultRole': 'belt_mouth'}},
        {'name': 'magazine', 'children': [0, 1, 2], 'extras': {'mineassaultRole': 'root'}}])
    link(Path(file).with_name(f'{name}_link.glb'), doc, link_size(Path(file).stem))
    nodes[slot['ma_belt_feed']].update(translation=b['feed'], rotation=turn_z(-137))  # X down the belt, Z along the rounds
    nodes[slot['ma_belt_box_socket']]['translation'] = spec['seat']
    add(root, name='ma_mag_socket', translation=spec['seat'], extras={'mineassaultRole': 'mag_socket'})
    for i, at in enumerate(b['guides'], 1):
        add(root, name=f'ma_belt_guide_{i}', translation=at,
            extras={'mineassaultRole': 'belt_guide', 'mineassaultInterface': f'belt_guide_{i}'})
    glb_pivot.save(file, doc, binary)


def drum_belt(file, doc, spec, add, root):
    """NTM's belt between the drum and the breech, live: one grenade with its link as MineAssault's belt link."""
    b, name = spec['belt'], f"mag_{Path(file).stem[4:]}_30"
    drum = Path(file).with_name(f'{name}.glb')
    mag, binary = glb_pivot.load(str(drum))
    slot = {n.get('name'): i for i, n in enumerate(mag['nodes'])}
    shift = np.array(mag['nodes'][slot['ma_mount']]['translation']) - spec['seat']  # gun -> drum coordinates
    top = mag['nodes'][slot['magazine']]
    top['children'] = [c for c in top['children'] if c != slot.get('mag_belt')]  # the one painted link: now a live one
    at = [float(v) for v in shift + b['mouth']]
    if 'ma_belt_mouth' in slot:
        mag['nodes'][slot['ma_belt_mouth']]['translation'] = at
    else:
        mag['nodes'].append({'name': 'ma_belt_mouth', 'translation': at, 'extras': {'mineassaultRole': 'belt_mouth'}})  # +Y out of the drum
        top['children'].append(len(mag['nodes']) - 1)
    glb_pivot.save(str(drum), mag, binary)

    obj, parts = b['source']
    groups = ntm.obj_groups(NTM / f'models/weapons/{obj}.obj')
    metres = 0.09375 * spec['scale']
    face = np.array([1, -1, -1])  # OBJ -> link: X down the belt, nose -Z
    file = drum.with_name(f'{name}_link.glb')
    for out, some in ((file, parts), (empty_link(file), parts[-1:])):  # the link itself is the last part
        p, uv, n = (np.concatenate(a) for a in zip(*(groups[part] for part in some)))
        ship(out, mag, {
            'POSITION': (p * face - [0, 0, b['centre']]) * metres, 'NORMAL': n * face,
            'TEXCOORD_0': np.column_stack([uv[:, 0], 1 - uv[:, 1]])}, [{'name': 'link'}, {'name': 'belt_link', 'children': [0]}])

    add(root, name='ma_belt_feed', translation=b['feed'], rotation=turn_z(180), extras={'mineassaultRole': 'belt_feed'})
    add(root, name='ma_belt_box_socket', translation=[float(v) for v in spec['seat']], extras={'mineassaultRole': 'belt_box_socket'})
    for i, at in enumerate(b['guides'], 1):
        add(root, name=f'ma_belt_guide_{i}', translation=at,
            extras={'mineassaultRole': 'belt_guide', 'mineassaultInterface': f'belt_guide_{i}'})


def turn_z(degrees):
    return [0.0, 0.0, float(np.sin(np.radians(degrees) / 2)), float(np.cos(np.radians(degrees) / 2))]


def skin_part(skin, suffix, tube):
    return f'{skin}_{suffix}{tube + 1}'


# Held up close: at a wide view the rifle distance leaves a revolver too small to see its chambers. The light one broken open against the
# left hand, the star throws the cases, six thumbed in one by one, shut on the hand
LIGHT_REVOLVER = {
    'grips': {}, 'end': 2.2, 'each': [0.95, 88 / 60], 'round': ['ma_round'], 'rounds': {f'ma_round_{k}': k for k in range(6)},
    'mount': 'chamber', 'seat': [0.65, 1.375, 3.41], 'opening': [0, 1.0, 3.4], 'spring': 5.0,
    'poses': [[0.24, [14, -10, -10], [0.09, -0.12, -0.36]], [0.52, [30, -24, -14], [0.05, -0.04, -0.19]], [0.66, [42, -22, -10], [0.05, -0.02, -0.19]],
              [0.95, [24, -9, 20], [0.0, -0.02, -0.18]], [1.2, [27, -11, 18], [-0.002, -0.015, -0.18]], [88 / 60, [24, -9, 20], [0.0, -0.02, -0.18]],
              [1.72, [18, -6, 12], [0.07, -0.07, -0.26]], [1.86, [0, 4, -8], [0.10, -0.13, -0.36]], [2.02, [-2, -1, 3], 'past']],
    'fetch': 0.3, 'pouch': [-0.26, -0.42, -0.36], 'slide': [[1.17, 1.9], [1.23, 1.4], [1.33, 0]], 'grab': [[1.23, 3.15], [1.33, 3.6]], 'hold': [-1.73, 3.96], 'gripped': True,
    'reach': 0.02, 'over': 0.12, 'kick': [1.33, 0.006],
    'hits': [[0.5, [-4, 0, 2], 4, 9], [0.66, [3, 0, 0], 5, 9], [1.84, [4, 1, -4], 5, 9]],
    'lid_part': 'chamber', 'lid': [-0.9, 2.2, -2.6],
    'parts': {'chamber': {'node': 'chamber', 'role': 'chamber', 'about': [0, -0.2, 0.3],
                          'keys': [[0.32, RESTING, RESTING], [0.5, [-58, 0, 0], RESTING], [1.72, [-58, 0, 0], RESTING], [1.84, RESTING, RESTING]]},
              'forward_assist': {'node': 'charging handle', 'role': 'forward_assist', 'about': [0, 2.35, 1.0], 'on': 'chamber',
                                  'keys': [[0.2, RESTING, RESTING], [0.32, [-70, 0, 0], RESTING], [1.8, [-70, 0, 0], RESTING], [1.92, RESTING, RESTING]]}},
    'hand': [[0.04, 'rest'], [0.3, 'lid'], [0.52, 'lid'], [0.9, 'pouch'], [0.95, 'pouch'], [0.96, 'round'], [1.35, 'round'], [1.46, 'pouch'], [88 / 60, 'pouch'],
             [1.7, 'lid'], [1.84, 'lid'], [2.16, 'rest']],
    'sounds': [('revolvercock', 0.3), ('magsmallremove', 0.6), ('magsmallinsert', 1.28), ('revolverclose', 1.8)]}
# The heavy one's cylinder pushed out to the left, muzzle up and the rod punched, muzzle down for six rounds, then flicked shut with the wrist
HEAVY_REVOLVER = {
    'grips': {}, 'end': 2.45, 'each': [1.2, 1.7], 'round': ['ma_round'], 'rounds': {f'ma_round_{k}': k for k in range(6)},
    'mount': 'chamber', 'seat': [0.65, 2.125, 2.47], 'opening': [-2.2, 0.4, 2.45], 'spring': 5.0,
    'poses': [[0.28, [10, -8, 14], [-0.0, -0.09, -0.28]], [0.66, [50, -26, 10], [0.02, -0.05, -0.20]], [0.8, [54, -26, 12], [0.02, -0.045, -0.20]],
              [1.2, [24, -9, 20], [-0.025, -0.035, -0.18]], [1.45, [27, -11, 18], [-0.027, -0.03, -0.18]], [1.7, [24, -9, 20], [-0.025, -0.035, -0.18]],
              [1.92, [16, -14, 34], [0.0, -0.08, -0.27]], [2.06, [6, 4, -26], [0.0, -0.12, -0.36]], [2.24, [-2, -1, 3], 'past']],
    'fetch': 0.3, 'pouch': [-0.26, -0.42, -0.36], 'slide': [[1.4, 1.9], [1.46, 1.4], [1.56, 0]], 'grab': [[1.46, 0.47], [1.56, 1.14]], 'hold': [1.47, 0.67], 'gripped': True,
    'reach': 0.03, 'over': 0.12, 'kick': [1.56, 0.006],
    'hits': [[0.42, [0, 0, 5], 4, 9], [0.7, [-5, 0, 0], 5, 9], [2.02, [3, 2, -6], 5, 9]],
    'parts': {'chamber': {'node': 'ma_chamber', 'role': 'chamber', 'about': [-0.35, -0.13, 0.06],
                          'keys': [[0.3, RESTING, RESTING], [0.44, [0, 0, 88], RESTING], [1.9, [0, 0, 88], RESTING], [2.02, RESTING, RESTING]]}},
    'hand': [[0.04, 'rest'], [0.3, [-1.3, 1.6, 1.0]], [0.44, [-2.6, 0.9, 1.0]], [0.62, [-2.2, 0.4, -2.6]], [0.7, [-2.2, 0.4, -1.4]], [0.78, [-2.2, 0.4, -1.4]],
             [1.12, 'pouch'], [1.2, 'pouch'], [1.21, 'round'], [1.58, 'round'], [1.69, 'pouch'], [1.7, 'pouch'], [2.3, 'rest']],
    'sounds': [('revolvercock', 0.32), ('magsmallremove', 0.68), ('magsmallinsert', 1.51), ('revolverclose', 1.98)]}
GUNS.update({f'heavy_revolver{skin}': HEAVY_REVOLVER for skin in ('', '_lilmac', '_protege')})
GUNS.update({gun: LIGHT_REVOLVER for gun in ('light_revolver', 'light_revolver_atlas')})


def model(file, spec):
    doc, binary = glb_pivot.load(file)
    slot = {n.get('name'): i for i, n in enumerate(doc['nodes'])}
    nodes = doc['nodes']
    for name, at in {**{f'ma_grip_{s}': at for s, at in spec['grips'].items()},
                     **{name: spec[key] for name, key in (('ma_butt', 'butt'), ('trigger', 'trigger')) if key in spec}}.items():
        nodes[slot[name]]['translation'] = [float(v) for v in at]
    if 'aim' in spec:
        for name, z in zip(('ma_sight_rear', 'ma_cheek'), spec['aim']):
            nodes[slot[name]]['translation'][2] = z
        for name in ('ma_sight_front', 'ma_sight_rear', 'ma_cheek') if len(spec['aim']) > 2 else ():
            nodes[slot[name]]['translation'][1] = spec['aim'][2]
    for carrier, names in spec.get('ride', {}).items():
        for i in (slot[n] for n in names):
            for n in nodes:
                if i in n.get('children', []):
                    n['children'].remove(i)
            nodes[slot[carrier]].setdefault('children', []).append(i)
    if 'belt' in spec and 'mag' in spec:
        root = next(i for i, n in enumerate(nodes) if (n.get('extras') or {}).get('mineassaultRole') == 'root')

        def hang(parent, **node):
            nodes.append(node)
            nodes[parent].setdefault('children', []).append(len(nodes) - 1)

        if 'ma_belt_feed' not in slot:
            drum_belt(file, doc, spec, hang, root)
    if any('missile' in slot and slot['missile'] in n.get('children', []) and n.get('name') == 'front' for n in nodes) or 'ma_held_round' in slot or 'ma_old_round' in slot or 'ma_mag_socket' in slot:
        glb_pivot.save(file, doc, binary)
        return

    def add(parent, **node):
        nodes.append(node)
        nodes[parent].setdefault('children', []).append(len(nodes) - 1)
        return len(nodes) - 1

    def ride(names):
        moved = [slot[n] for n in names]
        nodes[root]['children'] = [c for c in nodes[root]['children'] if c not in moved]
        nodes[add(root, name='ma_old_round', extras={'mineassaultRole': 'feed_cover'})]['children'] = moved

    root = next(i for i, n in enumerate(nodes) if (n.get('extras') or {}).get('mineassaultRole') == 'root')
    if 'mount' in spec and 'missile' in slot:  # what is loaded swings with it
        inside = slot['missile']
        nodes[root]['children'].remove(inside)
        nodes[slot[spec['parts'][spec['mount']]['node']]]['children'] = [inside]
    if 'dome' in spec:
        cap, breech, cradle, material = dome(doc, binary, nodes[slot['coilgun']]['mesh'], spec['dome'])
        slot['coil_cap'] = add(root, name='coil_cap', mesh=cap)
        add(slot['coil_cap'], name='coil_cradle', mesh=cradle)
        add(root, name='coil_breech', mesh=breech)
    for part in spec.get('parts', {}).values():
        nodes[slot[part['node']]].setdefault('extras', {})['mineassaultRole'] = part['role']
    if 'belt' in spec:
        belt(file, doc, binary, spec, add, root, slot)
        return
    if 'turning' in spec:  # one mesh holding every round: a node each, the held one turned to the next tube
        source, turns = nodes[slot[spec['round'][0]]], 360 // len(spec['turning'])
        skins = [source] if 'mesh' in source else [nodes[i] for i in source['children']]
        meshes = []  # per skin, per tube
        for skin in skins:
            mesh = skin.pop('mesh')
            meshes.append([split(doc, binary, mesh, lo, hi) if i < len(spec['turning']) - 1 else mesh for i, (lo, hi) in enumerate(spec['turning'])])

        parent = slot[spec['parts'][spec['mount']]['node']] if 'mount' in spec else root
        for tube, name in enumerate(spec['rounds']):
            at = add(parent, name=name)
            for skin, own in zip(skins, meshes):
                add(at, name=skin_part(skin['name'], '', tube), mesh=own[tube])
        add(root, name='ma_load_socket', translation=[float(v) for v in spec['seat']],
            extras={'mineassaultRole': 'load_socket'})
        held = add(root, name='ma_held_round', translation=[float(v) for v in spec['seat']],
                   extras={'mineassaultRole': 'held_round'})
        drum = add(held, name='ma_tube_turn', extras={'mineassaultRole': 'cylinder', 'mineassaultIndex': turns})
        for skin, own in zip(skins, meshes):
            add(drum, name=skin_part(skin['name'], 'held', 0), mesh=own[0], translation=[-float(v) for v in spec['seat']])
        glb_pivot.save(file, doc, binary)
        return
    if 'round' not in spec and 'swap' not in spec:
        glb_pivot.save(file, doc, binary)
        return
    if 'swap' in spec:
        if 'split' in spec:
            if 'bare' in spec:  # NTM's painted cartridge belt goes
                split(doc, binary, nodes[slot['gun']]['mesh'], *spec['bare'])
                doc['meshes'].pop()
            slot['ma_box'] = add(root, name='ma_box', mesh=split(doc, binary, nodes[slot[spec['split'][0]]]['mesh'],
                                                                 *spec['split'][1:]),
                                 **{k: v for k, v in nodes[slot[spec['split'][0]]].items() if k in ('translation', 'rotation', 'scale', 'matrix')})
        ride(spec['swap'])
        glb_pivot.save(file, doc, binary)
        return
    add(root, name='ma_load_socket', translation=[float(v) for v in spec['seat']],
        extras={'mineassaultRole': 'load_socket'})
    held = add(root, name='ma_held_round', translation=[float(v) for v in spec['seat']],
               extras={'mineassaultRole': 'held_round'})  # own mesh: MineAssault draws no calibre model
    if 'flip' in spec:  # NTM stores this one nose backwards
        nodes[slot[spec['round'][0]]].update(rotation=[0, 1, 0, 0], translation=[0, 0, 2.0 * spec['seat'][2]])
    for name in spec['round']:
        turned = {'rotation': [0, 1, 0, 0]} if 'flip' in spec else {}
        shown = nodes[slot[name]]
        shown = shown if 'mesh' in shown else nodes[shown['children'][0]]  # one child per finish, the shipped one first
        add(held, name=f'held_{name}', mesh=shown['mesh'], **turned,
            translation=[-float(v) * (-1 if turned and i == 2 else 1) for i, v in enumerate(spec['seat'])])
    if 'dome' in spec:
        add(held, name='held_ball', mesh=painted(doc, binary, 'coil_ball', ball(), material))
    if 'old' in spec:  # what is still loaded: its own part, so the clip can take it out
        ride(spec['round'])
    glb_pivot.save(file, doc, binary)


# Inspects, our own poses on the rhythm of MineAssault's RPG-7 one (its clip may not be altered): one side, the other, a
# last look, settle, both hands staying on. poses = t, turn (deg), move of the right grip (m), or with `see` where the
# opening is seen (view, m) as in the reloads; keys = the parts' own time line; kick as there
def swung(start, shut):
    """The missile launchers' front and its tube, opening from `start` and shut again by `shut`."""
    front = [[start + 0.17, RESTING, RESTING], [start + 0.57, [-90, 0, 0], RESTING],
             [shut - 0.4, [-90, 0, 0], RESTING], [shut, RESTING, RESTING]]
    out = [0, 0, -1.5]
    return {'cover': front, 'chamber': [[start, RESTING, RESTING], *([t, turn, out] for t, turn, _ in front),
                                        [shut + 0.13, RESTING, RESTING]]}


FOLEY = 'ma_motions_pump/m870/m870_inspect_'
HANDLED = [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 2.05), (FOLEY + 'rattle', 3.75), (FOLEY + 'end', 5.0)]
LOOKS = {
    'panzerschreck': {'inspect': {
        'end': 5.9, 'sounds': HANDLED,
        'poses': [[0.7, [16, 24, -34], [-0.10, 0.03, -0.08]], [1.9, [19, 28, -39], [-0.11, 0.04, -0.08]],
                  [2.75, [8, 22, 48], [-0.09, 0.09, -0.14]], [3.6, [10, 25, 53], [-0.09, 0.10, -0.14]],
                  [4.35, [24, 10, 8], [-0.05, 0.02, -0.03]], [4.8, [22, 8, 6], [-0.05, 0.02, -0.03]]]}},
    'stinger': {'inspect': {
        'end': 5.9, 'sounds': HANDLED,
        'poses': [[0.7, [20, 26, -30], [-0.09, 0.03, -0.06]], [1.9, [23, 30, -35], [-0.10, 0.04, -0.06]],
                  [2.75, [6, 26, 44], [-0.08, 0.08, -0.12]], [3.6, [8, 29, 50], [-0.08, 0.09, -0.12]],
                  [4.35, [26, 12, 6], [-0.05, 0.01, -0.03]], [4.8, [24, 10, 5], [-0.05, 0.01, -0.03]]]}},
    'quadro': {'inspect': {
        'end': 5.9, 'sounds': HANDLED,
        'poses': [[0.7, [22, 34, -40], [-0.10, 0.03, -0.10]], [1.9, [25, 38, -46], [-0.11, 0.04, -0.10]],
                  [2.75, [8, 30, 58], [-0.08, 0.09, -0.14]], [3.6, [10, 34, 64], [-0.08, 0.10, -0.14]],
                  [4.35, [30, 14, 8], [-0.05, 0.01, -0.05]], [4.8, [27, 11, 6], [-0.05, 0.01, -0.05]]]}},
    'fliegerfaust': {'inspect': {
        'end': 5.9, 'sounds': HANDLED,
        'poses': [[0.7, [12, 30, -9], [-0.06, 0.0, -0.10]], [1.9, [15, 35, -13], [-0.07, 0.01, -0.10]],
                  [2.75, [17, 25, 15], [-0.08, 0.01, -0.13]], [3.6, [20, 28, 19], [-0.09, 0.02, -0.13]],
                  [4.35, [13, 13, 10], [-0.05, 0.0, -0.08]], [4.8, [12, 11, 8], [-0.05, 0.0, -0.07]]]}},
    'missile_launcher': {
        'inspect': {
            'end': 5.6, 'keys': swung(2.1, 4.35), 'kick': [4.35, 0.02],
            'hand': [[2.45, 'rest'], [2.75, 'pouch'], [3.45, 'pouch'], [3.85, 'rest']],  # lets the front fall, comes back to shut it
            'sounds': [(FOLEY + 'raise', 0.0), ('ntm.weapon.reload.boltopen', 2.13), (FOLEY + 'rattle', 3.1),
                       ('ntm.weapon.reload.boltclose', 4.31), (FOLEY + 'end', 4.75)],
            'right': [[1.75, 0], [2.4, 1], [4.45, 1], [5.1, 0]],
            'poses': [[0.7, [14, 22, 20], [-0.05, -0.09, -0.17]], [1.7, [17, 25, 25], [-0.05, -0.08, -0.18]],
                      [2.7, [14, 58, -8], 'see', [0.1, -0.1, -0.42]], [3.3, [8, 62, -14], 'see', [0.11, -0.09, -0.41]],
                      [3.9, [5, 55, -4], 'see', [0.1, -0.12, -0.42]], [4.32, [18, 36, 3], 'see', [0.06, -0.13, -0.5]]]},
        'unjam': {
            'end': 1.8, 'keys': swung(0.05, 1.39), 'kick': [1.39, 0.02],
            'hand': [[0.4, 'rest'], [0.6, 'pouch'], [0.75, 'pouch'], [0.98, 'rest']],
            'sounds': [('ntm.weapon.reload.boltopen', 0.08), ('ntm.weapon.reload.boltclose', 1.35)],
            'right': [[0.02, 0], [0.4, 1], [1.38, 1], [1.74, 0]],
            'poses': [[0.3, [2, 38, -4], 'see', [0.08, -0.17, -0.5]], [0.62, [16, 56, -10], 'see', [0.1, -0.1, -0.42]],
                      [0.85, [8, 57, -4], 'see', [0.1, -0.13, -0.42]], [1.36, [18, 36, 3], 'see', [0.06, -0.13, -0.5]]]}},
}


def slid(*keys):
    return [[t, RESTING, [0, 0, z]] for t, z in keys]


def swung_down(*keys):
    return [[t, [deg, 0, 0], RESTING] for t, deg in keys]


PUMPED = slid((2.95, 0), (3.12, 0.5), (3.6, 0.5), (3.78, 0))
RACKED = slid((0.45, 0), (0.7, 2), (0.95, 0), (1.05, 0), (1.3, 2), (1.55, 0))
LOOKS.update({
    'fatman': {
        'inspect': {
            'end': 5.6, 'keys': {'charging_handle': slid((1.0, 0), (1.35, 2), (2.0, 2), (2.35, 0)),
                                 'cover': [[1.2, RESTING, RESTING], [1.42, [0, 0, 45], RESTING], [2.0, [0, 0, 45], RESTING], [2.25, RESTING, RESTING]]},
            'kick': [2.35, 0.012],
            'sounds': [(FOLEY + 'raise', 0.0), ('ntm.weapon.reload.boltopen', 1.05), ('ntm.weapon.reload.boltclose', 2.28), (FOLEY + 'rattle', 3.5), (FOLEY + 'end', 4.7)],
            'poses': [[0.7, [8, 24, -16], [-0.08, 0.03, -0.04]], [1.7, [12, 30, -24], [-0.09, 0.05, -0.05]], [2.35, [7, 24, -14], [-0.08, 0.03, -0.04]],
                      [3.0, [12, 14, 20], [-0.07, 0.03, -0.08]], [3.7, [15, 16, 25], [-0.07, 0.04, -0.08]], [4.4, [14, 6, 4], [-0.03, 0.0, -0.02]]]},
        'unjam': {
            'end': 2.1, 'keys': {'charging_handle': RACKED}, 'kick': [1.55, 0.012],
            'sounds': [('ntm.weapon.reload.boltopen', 0.47), ('ntm.weapon.reload.boltclose', 0.88), ('ntm.weapon.reload.boltopen', 1.07), ('ntm.weapon.reload.boltclose', 1.48)],
            'poses': [[0.4, [8, 24, -16], [-0.08, 0.02, -0.04]], [0.72, [13, 28, -22], [-0.08, 0.04, -0.03]], [0.98, [6, 23, -13], [-0.08, 0.02, -0.05]],
                      [1.3, [13, 27, -20], [-0.08, 0.04, -0.03]], [1.6, [4, 16, -8], [-0.05, 0.01, -0.03]]]}},
    'fireext': {'inspect': {
        'end': 4.4, 'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'rattle', 1.7), (FOLEY + 'end', 3.6)],
        'poses': [[0.6, [20, 28, -24], [-0.10, 0.08, -0.12]], [1.4, [25, 34, -31], [-0.11, 0.1, -0.12]], [2.1, [30, 30, 14], [-0.06, 0.09, -0.12]],
                  [2.9, [36, 36, 20], [-0.06, 0.1, -0.12]], [3.5, [8, 6, -4], [-0.03, 0.02, -0.04]]]}},
    'congolake': {'inspect': {  # port on its left: pump worked while that side shows
        'end': 5.6, 'keys': {'pump': slid((1.25, 0), (1.7, 0.62), (2.45, 0.66), (2.72, 0)), 'bolt': slid((1.25, 0), (1.7, 0.62), (2.45, 0.66), (2.72, 0))}, 'kick': [2.72, 0.012],
        'sounds': [(FOLEY + 'raise', 0.0), ('ntm.weapon.reload.shotguncockopen', 1.35), ('ntm.weapon.reload.shotguncockclose', 2.5), (FOLEY + 'twist', 3.0), (FOLEY + 'end', 4.7)],
        'poses': [[0.75, [10, 20, -26], [-0.05, 0.02, 0.04]], [1.7, [13, 25, -33], [-0.06, 0.035, 0.05]], [2.45, [15, 27, -36], [-0.06, 0.04, 0.05]],
                  [2.85, [9, 21, -26], [-0.05, 0.025, 0.04]], [3.6, [8, 27, 42], [-0.05, 0.07, 0.02]], [4.2, [10, 30, 48], [-0.05, 0.075, 0.02]], [4.8, [9, 7, 5], [-0.02, 0.01, 0.03]]]}},
    **{gun: {
        'inspect': {
            'end': 5.6, 'keys': {'charging_handle': swung_down((2.95, 0), (3.2, 38), (3.62, 35), (3.85, 0))}, 'kick': [3.85, 0.01],
            'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 2.05), ('ntm.weapon.reload.levercock', 2.98), (FOLEY + 'end', 4.7)],
            'poses': [[0.7, [16, 24, -34], [-0.10, 0.03, -0.08]], [1.8, [20, 29, -40], [-0.11, 0.04, -0.08]], [2.6, [10, 26, 20], [-0.09, 0.07, -0.12]],
                      [3.3, [15, 30, 27], [-0.10, 0.09, -0.12]], [3.9, [6, 18, 10], [-0.07, 0.04, -0.08]], [4.5, [13, 8, 4], [-0.04, 0.01, -0.03]]]},
        'unjam': {
            'end': 2.2, 'kick': [1.6, 0.01],
            'keys': {'charging_handle': swung_down((0.45, 0), (0.7, 60), (0.95, 0), (1.1, 0), (1.35, 60), (1.6, 0))},
            'sounds': [('ntm.weapon.reload.levercock', 0.45), ('ntm.weapon.reload.levercock', 1.1)],
            'poses': [[0.4, [10, 20, -18], [-0.08, 0.04, -0.08]], [0.7, [17, 23, -24], [-0.08, 0.06, -0.09]], [1.0, [8, 19, -15], [-0.08, 0.04, -0.07]],
                      [1.35, [16, 23, -23], [-0.08, 0.06, -0.09]], [1.65, [3, 12, -8], [-0.04, 0.01, -0.03]]]}}
       for gun in ('henry', 'henry_lincoln', 'henry_counter')},
})


COCK = 'ntm.weapon.reload.pistolcock'
LOOKS.update({
    'charge_thrower': {'inspect': {
        'end': 5.0, 'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 1.9), (FOLEY + 'end', 4.1)],
        'poses': [[0.7, [10, 26, -10], [-0.10, 0.07, -0.10]], [1.6, [14, 33, -22], [-0.12, 0.09, -0.11]], [2.5, [7, 20, 14], [-0.10, 0.08, -0.10]],
                  [3.3, [10, 24, 20], [-0.10, 0.09, -0.10]], [4.1, [12, 8, 3], [-0.03, 0.02, -0.03]]]}},
    'bolter': {
        'inspect': {'end': 5.4, 'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 2.05), (FOLEY + 'rattle', 3.5), (FOLEY + 'end', 4.6)],
                    'poses': [[0.7, [12, 24, -22], [-0.09, 0.04, -0.10]], [1.8, [16, 29, -28], [-0.10, 0.05, -0.10]], [2.6, [9, 12, 13], [-0.05, 0.05, -0.05]],
                              [3.5, [12, 14, 17], [-0.05, 0.06, -0.05]], [4.3, [16, 8, 5], [-0.04, 0.02, -0.06]]]},
        'unjam': {  # tilted, two knocks up on the magazine
            'end': 1.9, 'kick': [1.1, -0.01], 'hand': [[0.05, 'rest'], [0.4, [-0.3, -1.0, 0.3]], [0.52, [-0.3, -0.62, 0.3]], [0.8, [-0.3, -1.05, 0.3]], [0.92, [-0.3, -0.62, 0.3]], [1.0, [-0.3, -0.62, 0.3]], [1.5, 'rest']],
            'sounds': [('ntm.weapon.reload.impact', 0.5), ('ntm.weapon.reload.impact', 0.9)],
            'poses': [[0.35, [12, 20, -22], [-0.06, 0.03, -0.08]], [0.56, [16, 23, -27], [-0.06, 0.05, -0.08]], [0.76, [11, 20, -21], [-0.06, 0.03, -0.08]],
                      [0.96, [17, 23, -28], [-0.06, 0.05, -0.08]], [1.35, [5, 9, -8], [-0.02, 0.01, -0.03]]]}},
    **{gun: {'unjam': {
        'end': 1.9, 'keys': {'charging_handle': [[0.42, RESTING, RESTING], [0.52, [0, -23, 0], RESTING], [0.66, RESTING, RESTING], [0.86, RESTING, RESTING],
                                                 [0.96, [0, -23, 0], RESTING], [1.1, RESTING, RESTING]]},
        'hand': [[0.03, 'rest'], [0.4, 'lid'], [1.12, 'lid'], [1.55, 'rest']], 'kick': [1.1, 0.008],
        'sounds': [('ntm.weapon.reload.revolvercock', 0.42), ('ntm.weapon.reload.revolverclose', 0.62), ('ntm.weapon.reload.revolvercock', 0.86), ('ntm.weapon.reload.revolverclose', 1.06)],
        'poses': [[0.36, [8, 46, 1], 'see', [0.0, -0.095, -0.35]], [0.54, [4, 51, -4], 'see', [-0.01, -0.105, -0.34]], [0.76, [10, 46, 3], 'see', [0.0, -0.085, -0.35]],
                  [0.98, [4, 51, -4], 'see', [-0.01, -0.105, -0.34]], [1.2, [9, 40, 3], 'see', [0.02, -0.09, -0.36]]]}}
       for gun in ('laser_pistol', 'laser_pistol_morning_glory', 'laser_pistol_pew_pew')},
    **{gun: {
        'charge': {'end': 1.0, 'keys': {'charging_handle': swung_down((0.25, 0), (0.48, 62), (0.54, 62), (0.76, 0))}, 'kick': [0.76, 0.01],
                   'sounds': [('ntm.weapon.reload.levercock', 0.28)],
                   'poses': [[0.26, [6, 8, -8], [-0.03, 0.02, -0.03]], [0.5, [12, 11, -13], [-0.04, 0.04, -0.03]], [0.76, [2, 5, -4], [-0.02, 0.01, -0.02]]]},
        'unjam': LOOKS['henry']['unjam']} for gun in ('maresleg', 'maresleg_broken')},
})
LOOKS['maresleg_broken']['inspect'] = LOOKS['henry']['inspect']
for gun, up, down in (*((gun, [[6, 10, -10], [-0.04, 0.03, -0.04]], [[12, 15, -17], [-0.06, 0.05, -0.06]]) for gun in ('henry', 'henry_lincoln', 'henry_counter')),
                      ('maresleg', [[7, 2, -8], [0, 0.03, -0.07]], [[12, 3, -14], [0, 0.05, -0.12]])):  # the lever thrown after a shot, brought up into view
    LOOKS[gun].pop('charge', None)  # no manual gun plays it (`lever_reload.py`)
    LOOKS[gun]['cycle'] = {
        'end': 0.75, 'spring': [5.0, 0.6], 'kick': [0.54, 0.012], 'keys': {'charging_handle': swung_down((0.08, 0), (0.29, 62), (0.34, 62), (0.54, 0))},
        'sounds': [('ntm.weapon.reload.levercock', 0.1)],
        'poses': [[0.12, *up], [0.31, *down], [0.52, *(np.multiply(down, 0.5).tolist())], [0.64, [0.5, 0, 0.4], [0, 0.001, 0.001]]]}
for look in LOOKS['maresleg_broken']:  # held out like a pistol: brought in, or the left arm hides the lever
    LOOKS['maresleg_broken'][look] = {**LOOKS['maresleg_broken'][look], 'poses': [[t, turn, np.add(at, [-0.06, 0.07, 0.16]).tolist()]
                                                                                 for t, turn, at in LOOKS['maresleg_broken'][look]['poses']]}

OPENED = [[2.5, RESTING, RESTING], [2.68, [-60, 0, 0], RESTING], [3.75, [-60, 0, 0], RESTING], [3.95, RESTING, RESTING]]
LOOKS['double_barrel'] = {'inspect': {  # one side, the other, broken open to check the shells, shut
    'end': 5.4, 'kick': [3.95, 0.01],
    'keys': {'chamber': OPENED,
             'charging_handle': [[2.38, RESTING, RESTING], [2.5, [0, 0, 90], RESTING], [3.9, [0, 0, 90], RESTING], [4.02, RESTING, RESTING]]},
    'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 1.35), ('ntm.weapon.reload.revolvercock', 2.42), (FOLEY + 'rattle', 2.95),
               ('ntm.weapon.reload.revolverclose', 3.8), (FOLEY + 'end', 4.5)],
    'poses': [[0.6, [10, 30, -24], [-0.10, 0.05, -0.08]], [1.3, [13, 35, -29], [-0.11, 0.06, -0.08]], [2.1, [7, 18, 20], [-0.07, 0.03, -0.06]],
              [2.5, [10, 18, 8], 'see', [0.05, -0.13, -0.42]], [2.85, [20, 26, -12], 'see', [0.03, -0.10, -0.38]],
              [3.45, [22, 20, 6], 'see', [0.03, -0.09, -0.37]], [3.95, [10, 14, -8], 'see', [0.07, -0.13, -0.42]], [4.5, [13, 9, 5], [-0.03, 0.03, -0.04]]]}}
LOOKS['double_barrel_sacred_dragon'] = {'inspect': {**LOOKS['double_barrel']['inspect'],  # bigger: kept closer, in the left arm's reach
                                                    'poses': [[t, turn, *([[0.6 * at[0], at[1], 0.04]] if at != 'see' else [at, *view])]
                                                              for t, turn, at, *view in LOOKS['double_barrel']['inspect']['poses']]}}


def worked_looks(gun, back, turned=RESTING):
    """Inspect, charge and unjam of a long gun, its handle worked in the empty reload's poses."""
    moves = lambda *keys: {role: [[t, np.multiply(turned, f).tolist(), [0, 0, back * f]] for t, f in keys] for role in GUNS[gun]['parts']}  # noqa: E731
    ready, pulled, shut = [[turn, 'see', view] for t, turn, view in GUNS[gun]['rack']['poses'] if 1.9 < t < 2.4]
    settled = [[-2, -2, 3], [0, 0.003, 0]]
    righty = 'righty' in GUNS[gun]
    work = lambda a, b, c, d: {'right': [[a, 0], [b, 1], [c, 1], [d, 0]]} if righty else {'hand': [[a, 'rest'], [b, 'lid'], [c, 'lid'], [d, 'rest']]}  # noqa: E731
    return {
        'inspect': {'end': 4.8, 'spring': [3.5, 0.6], 'keys': moves((2.76, 0), (2.94, 0.6), (3.3, 0.6), (3.38, 0)), 'kick': [3.38, 0.006],
                    **work(1.95, 2.7, 3.42, 4.05),
                    'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 1.35), ('ntm.weapon.reload.revolvercock', 2.68), ('ntm.weapon.reload.revolverclose', 3.2), (FOLEY + 'end', 4.0)],
                    'poses': [[0.2, [-3, -4, 4], [0.01, -0.01, 0]], [0.5, [13, 30, -24], [-0.09, 0.05, 0.03]], [1.25, [15, 33, -27], [-0.09, 0.055, 0.03]],
                              [1.5, [9, 14, 26], [-0.08, 0.05, 0.03]], [2.0, [11, 16, 30], [-0.08, 0.055, 0.03]],
                              [2.5, *ready], [2.95, *pulled], [3.26, *pulled], [3.42, *shut], [4.1, *settled]]},
        'charge': {'end': 1.4, 'spring': [5.0, 0.65], 'keys': moves((0.5, 0), (0.66, 1), (0.72, 1), (0.78, 0)), 'kick': [0.78, 0.01], 'sounds': [(COCK, 0.52)],
                   **work(0.02, 0.46, 0.8, 1.24), 'poses': [[0.34, *ready], [0.66, *pulled], [0.8, *shut], [1.12, *settled]]},
        'unjam': {'end': 2.0, 'spring': [5.0, 0.65], 'keys': moves((0.5, 0), (0.66, 1), (0.78, 0), (0.94, 0), (1.08, 1), (1.14, 1), (1.2, 0)), 'kick': [1.2, 0.01],
                  'sounds': [(COCK, 0.5), (COCK, 0.92)], **work(0.02, 0.46, 1.22, 1.76),
                  'poses': [[0.34, *ready], [0.64, *pulled], [0.84, *shut], [1.08, *pulled], [1.24, *shut], [1.64, *settled]]}}


def quicker(look, end):
    """The same look in less time."""
    f = end / look['end']
    timed = lambda keys: [[k[0] * f, *k[1:]] for k in keys]  # noqa: E731
    return {**look, 'end': end, 'keys': {c: timed(k) for c, k in look['keys'].items()}, 'kick': [look['kick'][0] * f, look['kick'][1]],
            'sounds': [(event, round(t * f, 3)) for event, t in look['sounds']], **{k: timed(look[k]) for k in ('hand', 'right', 'poses') if k in look}}


for gun, back in (('star_f', 1.8), ('aberrator', 1.12), ('lag', 1.3)):  # both sides shown close to the eye, the slide drawn halfway and let go
    LOOKS[gun] = worked_looks(gun, back)
    LOOKS[gun].update(charge=quicker(LOOKS[gun]['charge'], 1.15), unjam=quicker(LOOKS[gun]['unjam'], 1.75))
    LOOKS[gun]['inspect']['poses'][1:5] = [[0.55, [34, 42, -36], 'see', [0.03, -0.13, -0.29]], [1.25, [40, 46, -42], 'see', [0.02, -0.115, -0.28]],
                                           [1.6, [30, -30, 30], 'see', [0.02, -0.15, -0.29]], [2.1, [35, -36, 36], 'see', [0.01, -0.14, -0.28]]]
LOOKS['lag']['inspect'] = {  # NTM's joke: the muzzle swung round to the eye; here the left hand brings it
    'end': 5.1, 'whip': [3.0, 0.6], 'opening': [0, 1.0, -10.1], 'right': [[0.45, 0], [0.95, 1], [4.12, 1], [4.55, 0]],
    'hand': [[0.02, 'rest'], [0.32, [-0.3, -0.35, -4]], [0.75, [0, -0.35, -6.5]], [3.8, [0, -0.35, -6.5]], [4.15, [-0.2, -0.35, -5]], [4.5, 'rest']],
    'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 0.6), (FOLEY + 'rattle', 2.58), (FOLEY + 'end', 4.0)],
    'poses': [[0.24, [-3, -8, 4], 'see', [0.2, -0.14, -0.74]],  # wound up
              [0.62, [9, 60, -14], 'see', [-0.14, 0.0, -0.55]], [0.86, [5, 132, -10], 'see', [-0.17, 0.01, -0.34]], [1.1, [0, 180, 3], 'see', [0, 0, -0.23]],
              [1.45, [1, 175, 0], 'see', [0, 0, -0.22]], [1.7, [1, 176, 0], 'see', [0, 0.002, -0.23]],  # what?
              [2.12, [2, 179, 1], 'see', [0, 0, -0.092]], [2.5, [2, 178, 1], 'see', [0, 0, -0.088]],  # closer
              [2.68, [-1, 176, -13], 'see', [0.002, 0, -0.086]], [2.98, [-1, 176, -12], 'see', [0.002, 0, -0.086]],
              [3.16, [2, 180, 11], 'see', [-0.002, 0, -0.088]], [3.44, [2, 180, 10], 'see', [-0.002, 0, -0.088]],
              [3.64, [0, 172, 0], 'see', [0, 0, -0.2]], [3.84, [3, 180, 3], 'see', [0, -0.005, -0.21]],  # away, wound up again
              [4.18, [8, 85, -12], 'see', [-0.2, -0.02, -0.38]], [4.5, [5, 8, -5], 'see', [0.11, -0.09, -0.74]], [4.7, [-3, -5, 4], 'see', [0.186, -0.134, -0.74]]]}


LOOKS.update({'g3_zebra': worked_looks('g3_zebra', 3.25), 'uzi': worked_looks('uzi', 2.0), 'greasegun': worked_looks('greasegun', 0, [90, 0, 0]),
              'carbine': worked_looks('carbine', 1.0), 'am180': worked_looks('am180', 1.45)})


def struck_looks(at, turned, cover=None, near=0.03):
    """Inspect and unjam of a gun without a handle: the left hand strikes the magazine `at` a point; a `cover` (role, degrees) is
    looked under. `turned` = the gun's turn and place while it is worked on."""
    turn, place = turned
    knocked = [np.add(turn, [-3, -4, 9]).tolist(), np.add(place, [0.012, 0.004, 0]).tolist()]
    away = np.add(at, [-1.6, -0.4, 0]).tolist()
    opened = lambda a, b, c, d: {} if cover is None else {cover[0]: [[a, RESTING, RESTING], [b, cover[1], RESTING], [c, cover[1], RESTING], [d, RESTING, RESTING]]}  # noqa: E731
    lid = [[2.05, 'rest'], [2.5, 'lid'], [3.2, 'lid'], [3.75, 'rest']] if cover else [[2.05, 'rest'], [2.5, away], [2.6, at], [2.78, at], [3.3, 'rest']]
    return {
        'inspect': {'end': 4.6 if cover else 4.2, 'spring': [3.5, 0.6], 'keys': opened(2.52, 2.72, 3.0, 3.18), 'hand': lid, 'kick': [3.18 if cover else 2.6, 0.006],
                    'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 1.35), (FOLEY + 'end', 3.7 if cover else 3.3)],
                    'poses': [[0.2, [-3, -4, 4], [0.01, -0.01, 0]], [0.5, [12, 28, -22], [-0.08, 0.04, near]], [1.25, [14, 31, -25], [-0.08, 0.045, near]],
                              [1.5, [8, 13, 22], [-0.07, 0.04, near]], [2.0, [10, 15, 26], [-0.07, 0.045, near]],
                              [2.45, turn, place], [2.68, *(knocked if cover is None else [np.add(turn, [2, 1, -3]).tolist(), place])], [3.05, turn, place],
                              [3.7 if cover else 3.55, [-2, -2, 3], [0, 0.003, 0]]]},
        'unjam': {'end': 1.9, 'spring': [5.0, 0.6], 'keys': opened(0.44, 0.58, 1.12, 1.26), 'kick': [1.0, 0.01],
                  'sounds': [('ntm.weapon.reload.magsmallinsert', 0.62), ('ntm.weapon.reload.magsmallinsert', 0.94)],
                  'hand': [[0.02, 'rest'], *([[0.42, 'lid'], [0.56, 'lid']] if cover else [[0.5, away]]), [0.68, at], [0.74, at], [0.88, away], [1.0, at], [1.06, at],
                           *([[1.16, 'lid'], [1.28, 'lid']] if cover else []), [1.66, 'rest']],
                  'poses': [[0.36, turn, place], [0.7, *knocked], [0.86, turn, place], [1.02, *knocked], [1.24, turn, place], [1.6, [-2, -2, 3], [0, 0.003, 0]]]}}


LOOKS.update({'autoshotgun': struck_looks([-2.6, -1.6, 0.44], ([11, 18, -26], [-0.08, 0.05, 0.0])),
              'hangman': struck_looks([-1.9, -2.6, 3.42], ([12, 18, -26], [-0.09, 0.04, 0.04]), ('cover', [0, 0, 90])),
              **{gun: struck_looks([-1.5, -1.1, 4.0], ([2, 20, -26], [-0.05, 0.02, 0.0]), ('cover', [-60, 0, 0]), 0.0) for gun in ('autoshotgun_heretic', 'autoshotgun_sexy')}})
for gun in ('autoshotgun_heretic', 'autoshotgun_sexy'):  # nothing to charge once the box is in
    LOOKS[gun]['charge'] = {'end': 0.3, 'sounds': [], 'poses': [[0.15, RESTING, RESTING]]}


def drawn(end, hand=()):
    """Turned up into the hold, a touch past it and back; the left hand comes up to a gun held in two. MineAssault's own
    drop (DrawLead) brings the gun in from below over the first half: lowered here too, it would show only as it stops."""
    return {'end': end, 'from': [-30, 20, 34, 0.03, -0.07, 0.04], 'sounds': [], 'hand': [*hand, [end * 0.8, 'rest']],
            'poses': [[end * 0.74, [3, -2, -4], [0, 0.008, 0]]]}


for gun, end in (('star_f', 0.55), ('aberrator', 0.55), ('lag', 0.55), ('laser_pistol', 0.55), ('laser_pistol_morning_glory', 0.55), ('laser_pistol_pew_pew', 0.55), ('bolter', 0.6),
                 ('maresleg', 0.6), ('maresleg_broken', 0.6), ('charge_thrower', 0.75), ('fatman', 0.9), ('fireext', 0.6),
                 ('henry', 0.6), ('henry_lincoln', 0.6), ('henry_counter', 0.6),
                 ('flaregun', 0.55), ('light_revolver', 0.55), ('n_i_4_n_i', 0.55), ('amat', 0.8),
                 ('g3_zebra', 0.6), ('uzi', 0.6), ('greasegun', 0.6), ('carbine', 0.6),
                 ('am180', 0.6), ('autoshotgun', 0.6), ('hangman', 0.6), ('autoshotgun_heretic', 0.9), ('autoshotgun_sexy', 0.9)):
    LOOKS.setdefault(gun, {})['draw'] = drawn(end, () if end == 0.55 else [[end * 0.15, 'pouch']])
LOOKS['light_revolver_atlas'] = LOOKS['light_revolver']
# Left side to the eye, the cylinder pushed out and its chambers read, flicked shut, right side
LOOKS.update({f'heavy_revolver{skin}': {'inspect': {
    'end': 4.7, 'spring': [5.0, 1.0],
    'poses': [[0.5, [14, 44, -10], 'see', [-0.02, -0.06, -0.25]], [1.2, [10, 52, -6], 'see', [-0.01, -0.06, -0.24]], [1.62, [24, -9, 20], 'see', [-0.02, -0.04, -0.19]],
              [2.5, [31, -15, 12], 'see', [-0.02, -0.03, -0.18]], [2.85, [18, -14, 34], 'see', [-0.01, -0.08, -0.25]], [3.02, [6, 4, -24], 'see', [0.0, -0.10, -0.32]],
              [3.45, [10, -46, 10], 'see', [0.02, -0.06, -0.27]], [4.0, [8, -52, 14], 'see', [0.02, -0.06, -0.26]]],
    'hand': [[0.1, 'rest'], [0.45, [-1.6, -2.4, 3.2]], [1.2, [-1.3, 1.6, 1.0]], [1.36, [-1.3, 1.6, 1.0]], [1.52, [-2.6, 0.9, 1.0]], [1.95, 'pouch'], [3.95, 'pouch'], [4.55, 'rest']],
    'keys': {'chamber': [[1.36, RESTING, RESTING], [1.52, [0, 0, 88], RESTING], [2.87, [0, 0, 88], RESTING], [2.99, RESTING, RESTING]]},
    'sounds': [('ntm.weapon.reload.revolvercock', 1.38), ('ntm.weapon.reload.revolverclose', 2.95)]}} for skin in ('', '_lilmac', '_protege')})
CHARGED = {'charging_handle': slid((0.5, 0), (0.8, 1.0), (0.92, 1.0), (1.02, 0)), 'bolt': slid((0.5, 0), (0.8, 1.0), (0.92, 1.0), (1.02, 0))}
later = lambda keys, by: [[round(t + by, 3), *rest] for t, *rest in keys]  # noqa: E731
GUNS['m2']['rack'] = {
    'end': 7.0, 'right': [[5.55, 0], [5.9, 1], [6.42, 1], [6.8, 0]], 'kick': [6.42, 0.012],
    'poses': GUNS['m2']['poses'] + [[5.85, [6, -5, 12], [0.03, -0.22, -0.85]], [6.25, [9, -6, 15], [0.02, -0.2, -0.82]], [6.5, [5, -4, 11], [0.04, -0.22, -0.86]]],
    'parts': {**GUNS['m2']['parts'], **{c: {**GUNS['m2']['parts'][c], 'keys': later(CHARGED[c], 5.4)} for c in CHARGED}},
    'sounds': GUNS['m2']['sounds'] + [('boltopen', 5.92), ('boltclose', 6.36)]}
LOOKS['m2'] = {
    'draw': drawn(1.0, [[0, 'rest']]),
    'inspect': {
        'end': 5.6, 'keys': {c: later(k, 2.6) for c, k in CHARGED.items()}, 'kick': [3.62, 0.01], 'right': [[2.6, 0], [3.05, 1], [3.62, 1], [4.05, 0]],
        'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 2.05), ('ntm.weapon.reload.boltopen', 3.12), ('ntm.weapon.reload.boltclose', 3.56), (FOLEY + 'end', 4.7)],
        'poses': [[0.75, [8, 18, -24], [-0.03, 0.03, 0.02]], [1.8, [11, 23, -31], [-0.04, 0.05, 0.02]], [2.7, [6, -4, 10], [-0.12, 0.03, 0.0]],
                  [3.4, [9, -5, 13], [-0.13, 0.04, 0.0]], [4.1, [6, -1, 7], [-0.09, 0.03, 0.0]], [4.8, [4, 3, 2], [-0.01, 0.01, 0.01]]]},
    'unjam': {
        'end': 1.8, 'keys': CHARGED, 'kick': [1.02, 0.012], 'right': [[0.05, 0], [0.45, 1], [1.02, 1], [1.45, 0]],
        'sounds': [('ntm.weapon.reload.boltopen', 0.52), ('ntm.weapon.reload.boltclose', 0.96)],
        'poses': [[0.45, [6, -3, 12], [-0.11, 0.03, 0.0]], [0.85, [9, -4, 15], [-0.12, 0.04, 0.01]], [1.1, [4, -2, 9], [-0.1, 0.02, 0.0]]]}}
LOOKS['m2']['charge'] = LOOKS['m2']['unjam']
LOOKS['zomg'] = {
    'draw': drawn(0.9, [[0.14, 'pouch']]),
    'fire': {'end': 0.7, 'sounds': [], 'poses': [[0.07, [5, -0.6, 1.5], [0, 0.012, 0.05]], [0.3, [-0.8, 0.2, -0.3], [0, -0.004, -0.004]]]},
    # canted, then knocked back the other way as the switch goes over; the click is the definition's `modeSwitch` sound
    'modeSwitch': {'end': 0.6, 'sounds': [], 'poses': [[0.12, [1.5, 3, -6], [0, -0.006, 0.006]], [0.19, [-3.5, -1.2, 5], [0, 0.010, 0.026]],
                                                      [0.36, [0.9, 0.4, -1.2], [0, -0.003, -0.003]]]},
    'inspect': {'end': 4.2, 'sounds': [], 'poses': [  # the tank's side, then the screen's
        [0.7, [10, -27, 20], [0.0, -0.01, -0.06]], [1.7, [12, -30, 23], [0.0, -0.005, -0.06]],
        [2.5, [12, 38, -20], [-0.02, -0.01, -0.06]], [3.4, [10, 41, -22], [-0.02, -0.01, -0.06]]]}}
LOOKS['missile_launcher_laser'] = LOOKS['missile_launcher']
GUNS['missile_launcher_laser'] = {k: GUNS['missile_launcher'][k] for k in  # fed from the inventory: no reload to load by hand
                                  ('grips', 'butt', 'hip', 'run', 'low', 'end', 'seat', 'opening', 'poses', 'mount', 'parts', 'pipe', 'lift')}


# ---- batch 6: the heavy and energy guns. `looks_only`: build() leaves the model alone but for `grips`, and the reloads but for those in LOOKS
WHOLE = lambda gun, **own: {'grips': {}, 'end': 1, 'seat': RESTING, 'opening': RESTING, 'poses': [], 'holding': f'{gun}/draw', 'looks_only': True, **own}  # noqa: E731
GUNS.update({
    'tau': WHOLE('tau', parts={'cover': {'node': 'tau_rotor_hand', 'role': 'feed_cover', 'about': [0, -0.25, 1.75], 'flows': True}}),
    'egon': WHOLE('egon'),
    'tesla_cannon': WHOLE('tesla_cannon', grips={'right': [0, -2.1, 1.67], 'left': [-0.95, -0.75, -3.1]}, toy=('chuddie', 0.17),
                          parts={'cover': {'node': 'cog', 'role': 'feed_cover', 'about': [0, -1.625, -1.5]}, 'bolt': {'node': 'capacitor', 'role': 'bolt', 'about': [0, -0.37, -1.5]}}),
    'chemthrower': WHOLE('chemthrower', grips={'right': [0, 0.45, 4.9], 'left': [0.15, 2.2, 0.0]}, stance='hip', hip=[-0.02, -0.1, 0.1], toy=('canister', 0.26)),
    'lasrifle': WHOLE('lasrifle', grips={'right': [0, -0.6, 4.1], 'left': [-0.95, -1.1, -2.2]}, lid_part='charging_handle', lid=[0, -1.25, 0.9],
                      parts={'cover': {'node': 'battery', 'role': 'feed_cover', 'about': [0, -0.06, -0.25]}, 'charging_handle': {'node': 'charging handle', 'role': 'charging_handle', 'about': [0, -0.38, -1.98]}}),
    **{gun: WHOLE(gun, grips={'right': [0, 1.95, 6.4], 'left': [-2.3, 0, 0.35]}, hip=[-0.04, 0.0, -0.1], commit=3.84)  # low: the right arm reaches over the gun
       for gun in ('flamer', 'flamer_topaz', 'flamer_daybreaker')},
})
RELOAD = 'ntm.weapon.reload.'
TAP = 'ma_motions_pump/m870/m870_inspect_rattle3'
WOUND, SETTLED = [[-3, -4, 4], [0.01, -0.01, 0]], [[-2, -2, 3], [0, 0.003, 0]]


def tapped(at, away, *times):
    """Left hand off its grip, the fingers on a point at each of `times`, back again."""
    hits = [k for t in times for k in ([t - 0.13, away], [t - 0.02, at], [t + 0.03, at])]
    return [[times[0] - 0.75, 'rest'], *hits, [times[-1] + 0.16, away], [times[-1] + 0.8, 'rest']]


def spun(start, *turns):
    """Barrels or a rotor flicked by hand and running down: (seconds after the flick, degrees)."""
    return [[start, RESTING, RESTING], *([start + t, [0, 0, deg], RESTING] for t, deg in turns)]


LOOKS.update({
    'tau': {'inspect': {  # the rotor flicked and left to run down
        'end': 5.2, 'spring': [3.2, 0.6], 'keys': {'cover': spun(1.5, (0.1, -90), (0.5, -560), (1.0, -900), (1.6, -1060), (2.1, -1080))},
        'hand': [[0.6, 'rest'], [1.12, [-1.25, -1.1, 1.9]], [1.42, [-1.1, -1.1, 1.9]], [1.62, [-1.1, 0.35, 1.9]], [1.74, [-1.5, 0.8, 1.7]], [2.35, 'rest']], 'kick': [1.55, 0.008],
        'reach': 0.03,
        'sounds': [(FOLEY + 'raise', 0.0), (RELOAD + 'revolverspin', 1.5), (FOLEY + 'twist', 3.2), (FOLEY + 'end', 4.3)],
        'opening': [0, 0, 0],  # near and low: held out, the right arm stretched to its cut end
        'poses': [[0.2, *WOUND], [0.65, [12, 40, -24], 'see', [0.04, -0.165, -0.38]], [1.1, [6, 42, -20], 'see', [0.04, -0.195, -0.375]], [1.42, [8, 44, -24], 'see', [0.035, -0.185, -0.37]],  # sags on the one hand
                  [1.62, [13, 47, -31], 'see', [0.03, -0.165, -0.365]], [1.95, [7, 43, -21], 'see', [0.035, -0.19, -0.375]], [2.75, [14, 47, -29], 'see', [0.03, -0.16, -0.37]],
                  [3.4, [9, 14, 20], 'see', [0.05, -0.185, -0.40]], [4.1, [13, 17, 27], 'see', [0.05, -0.17, -0.395]], [4.65, *SETTLED]]}},
    'egon': {'inspect': {  # the read-out brought up to the eye and tapped, then the coil side
        'end': 5.4, 'spring': [2.8, 0.62], 'opening': [1.44, 0.6, -0.3],
        'hand': tapped([1.35, 0.72, -0.1], [0.75, 1.75, 0.5], 1.75, 2.05), 'kick': [1.75, 0.003],
        'sounds': [(FOLEY + 'raise', 0.0), (TAP, 1.72), (TAP, 2.02), (FOLEY + 'twist', 3.2), (FOLEY + 'end', 4.5)],
        'poses': [[0.2, *WOUND], [0.8, [20, 6, 10], 'see', [0.03, -0.055, -0.40]], [1.6, [23, 9, 13], 'see', [0.02, -0.035, -0.38]], [1.8, [20, 8, 11], 'see', [0.02, -0.043, -0.385]],
                  [2.9, [24, 10, 14], 'see', [0.015, -0.03, -0.36]], [3.5, [8, 12, -16], [-0.03, 0.06, 0.03]], [4.2, [11, 15, -21], [-0.03, 0.07, 0.03]], [4.85, *SETTLED]]}},
    'tesla_cannon': {
        'inspect': {  # NTM's, with the infinite battery's figure: it comes out of the pouch, is squeezed, goes back
            'end': 5.0, 'spring': [2.6, 0.65],
            'toy': [[0.95, [0, -40, 25], [-0.3, -0.5, -0.4]], [1.55, [6, 14, -8], [-0.12, 0.02, -0.46]], [1.93, [0, 0, 0], [-0.115, 0.015, -0.45]], [2.03, [-5, -3, 2], [-0.115, 0.03, -0.445]], [2.3, [2, 3, -3], [-0.115, 0.01, -0.45]],
                    [2.73, [0, 6, -4], [-0.112, 0.015, -0.45]], [2.83, [-5, 8, -7], [-0.112, 0.03, -0.445]], [3.1, [2, 10, -4], [-0.112, 0.01, -0.45]], [3.35, [0, 6, 4], [-0.12, 0.02, -0.46]], [3.9, [0, -40, 25], [-0.3, -0.5, -0.4]]],
            'squeeze': [1.95, 2.75], 'hand': [[0.15, 'rest'], [0.9, 'pouch'], [0.96, 'round'], [3.9, 'round'], [3.96, 'pouch'], [4.6, 'rest']],
            'sounds': [(FOLEY + 'raise', 0.0), ('ntm.block.squeakytoy', 1.95), ('ntm.block.squeakytoy', 2.75), (FOLEY + 'end', 4.1)],
            'poses': [[0.2, *WOUND], [0.8, [-10, -6, 16], [0.05, -0.05, 0.0]], [2.0, [-12, -8, 19], [0.055, -0.055, 0.0]], [3.3, [-9, -6, 14], [0.05, -0.045, 0.0]], [4.45, *SETTLED]]},
        'fire': {'end': 0.5, 'sounds': [], 'keys': {'cover': [[0.13, RESTING, RESTING], [0.44, [0, 0, 22.5], RESTING]]}, 'poses': [[0.25, RESTING, RESTING]]}},  # the gear, one tooth on
    'coilgun': {'inspect': {  # thrown up and caught where NTM twirls it; then the breech is looked into
        'end': 5.1, 'toss': [0.6, 1.22, 1, 0.24, [0, 0.1, -0.2]], 'spring': [4.5, 0.75],
        'keys': {'cover': [[2.7, RESTING, RESTING], [2.9, [-70, 0, 0], RESTING], [3.7, [-70, 0, 0], RESTING], [3.88, RESTING, RESTING]]}, 'kick': [3.88, 0.008],
        'hand': [[0.02, 'rest'], [0.3, 'pouch'], [1.4, 'pouch'], [1.85, 'rest'], [3.4, 'rest'], [3.7, [-0.75, 0.1, 2.6]], [3.9, [-0.45, 0.45, 2.3]], [4.4, 'rest']],
        'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 0.38), (FOLEY + 'rattle', 1.19), (RELOAD + 'openlatch', 2.72), (RELOAD + 'revolverclose', 3.7), (FOLEY + 'end', 4.4)],
        'poses': [[0.4, [-10, 14, 0], [-0.03, -0.04, -0.08]], [0.6, [16, 18, 0], [-0.04, 0.04, -0.12]], [0.8, [5, 16, 0], [-0.04, 0.0, -0.12]], [1.1, [2, 16, 0], [-0.04, 0.03, -0.12]],
                  [1.32, [-4, 14, -3], [-0.03, -0.03, -0.09]], [1.8, [14, 34, -20], [-0.09, 0.07, -0.02]], [2.35, [17, 38, -25], [-0.10, 0.075, -0.02]],
                  [2.9, [-12, 24, -14], [-0.09, 0.04, -0.06]], [3.6, [-15, 27, -17], [-0.09, 0.045, -0.06]], [3.92, [-8, 20, -10], [-0.08, 0.035, -0.07]], [4.55, *SETTLED]]}},
    'chemthrower': {'inspect': {  # the gauge tapped, the tank shaken
        'end': 5.0, 'spring': [3.0, 0.6], 'hand': tapped([-1.75, 0.9, -0.5], [-2.5, 0.1, 0.0], 1.6, 1.88), 'kick': [1.6, 0.003],
        'sounds': [(FOLEY + 'raise', 0.0), (TAP, 1.57), (TAP, 1.85), (FOLEY + 'end', 4.1)],
        'poses': [[0.2, *WOUND], [0.75, [10, 16, -14], [-0.07, 0.115, -0.03]], [1.5, [13, 19, -18], [-0.07, 0.125, -0.03]], [1.7, [10, 18, -15], [-0.07, 0.120, -0.03]],
                  [2.7, [8, 10, 12], [-0.08, 0.105, -0.01]], [2.95, [10, 11, 24], [-0.08, 0.115, -0.01]], [3.15, [8, 10, 9], [-0.08, 0.105, -0.01]], [3.35, [11, 12, 23], [-0.08, 0.115, -0.01]],
                  [3.75, [9, 11, 16], [-0.08, 0.110, -0.01]], [4.45, *SETTLED]]}},
    **{gun: {'inspect': {  # tank side, gauge tapped, a shake
        'end': 5.0, 'spring': [2.8, 0.6], 'hand': tapped([-1.6, 0.85, 4.5], [-2.7, 0.1, 4.7], 1.65, 1.93), 'kick': [1.65, 0.003],
        'sounds': [(FOLEY + 'raise', 0.0), (TAP, 1.62), (TAP, 1.9), (FOLEY + 'end', 4.1)],
        'poses': [[0.2, *WOUND], [0.75, [8, 24, -16], [-0.09, 0.06, -0.03]], [1.55, [11, 28, -21], [-0.10, 0.07, -0.03]], [1.75, [8, 26, -17], [-0.10, 0.063, -0.03]],
                  [2.75, [6, 10, 14], [-0.08, 0.05, 0.03]], [3.0, [9, 11, 27], [-0.08, 0.06, 0.03]], [3.2, [6, 10, 11], [-0.08, 0.05, 0.03]], [3.42, [9, 12, 26], [-0.08, 0.06, 0.03]],
                  [3.85, [7, 11, 18], [-0.08, 0.055, 0.03]], [4.5, *SETTLED]]}} for gun in ('flamer', 'flamer_topaz', 'flamer_daybreaker')},
    'lasrifle': {'inspect': {  # the lever under it dropped to see the battery, slapped shut
        'end': 5.2, 'spring': [3.3, 0.6], 'keys': {'charging_handle': swung_down((2.55, 0), (2.8, 62), (3.3, 60), (3.46, 0))}, 'kick': [3.46, 0.008],
        'hand': [[1.8, 'rest'], [2.45, 'lid'], [3.5, 'lid'], [4.2, 'rest']],
        'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 1.35), (RELOAD + 'magsmallremove', 2.58), (RELOAD + 'revolverclose', 3.4), (FOLEY + 'end', 4.3)],
        'opening': [0, -0.6, 0.2],
        'poses': [[0.2, *WOUND], [0.6, [8, 22, -14], [-0.07, 0.0, -0.10]], [1.3, [10, 26, -18], [-0.08, 0.005, -0.10]], [1.7, [3, 8, 9], [-0.03, -0.03, -0.10]],
                  [2.4, [20, 34, -40], 'see', [-0.02, -0.13, -0.50]], [2.85, [25, 38, -48], 'see', [-0.03, -0.11, -0.49]], [3.3, [23, 37, -46], 'see', [-0.03, -0.115, -0.49]],
                  [3.52, [15, 30, -34], 'see', [0.0, -0.14, -0.50]], [4.4, *SETTLED]]}},
    **{gun: {'inspect': {  # barrels thrown round by hand; six of them, so every 60 degrees looks alike
        'end': 5.6, 'spring': [2.4, 0.62], 'parts': {'chamber': {**GUNS[gun]['parts']['chamber'], 'flows': True}}, 'keys': {'chamber': spun(1.6, (0.12, 60), (0.6, 400), (1.2, 640), (1.8, 710), (2.2, 720))},
        'hand': [[0.7, 'rest'], [1.4, [-1.3, 1.45, 1.2]], [1.6, [-1.75, 0.3, 1.2]], [1.76, [-1.9, -0.7, 1.3]], [2.45, 'rest']], 'kick': [1.6, 0.005],
        'sounds': [(FOLEY + 'raise', 0.0), (RELOAD + 'revolverspin', 1.6), (FOLEY + 'twist', 3.5), (FOLEY + 'end', 4.7)],
        'poses': [[0.25, *WOUND], [0.85, [8, 24, -16], [-0.10, 0.08, 0.03]], [1.5, [10, 28, -20], [-0.11, 0.09, 0.04]], [1.75, [8, 26, -12], [-0.11, 0.08, 0.04]],
                  [3.1, [12, 31, -22], [-0.11, 0.10, 0.03]], [3.75, [7, 12, 20], [-0.09, 0.07, 0.0]], [4.4, [10, 14, 24], [-0.09, 0.08, 0.0]], [5.05, *SETTLED]]},
             'charge': {  # the barrels pulled a step round by hand
        'end': 1.05, 'parts': {'chamber': GUNS[gun]['parts']['chamber']}, 'keys': {'chamber': [[0.42, RESTING, RESTING], [0.62, [0, 0, 60], RESTING]]}, 'kick': [0.62, 0.006],
        'hand': [[0.03, 'rest'], [0.36, [-1.3, 1.45, 1.2]], [0.42, [-1.4, 1.35, 1.2]], [0.62, [-1.9, -0.7, 1.3]], [0.95, 'rest']], 'sounds': [(RELOAD + 'revolvercock', 0.42)],
        'poses': [[0.36, [7, 20, -16], [-0.08, 0.05, 0.06]], [0.64, [4, 17, -9], [-0.08, 0.035, 0.06]], [0.9, *SETTLED]]},
             'unjam': {  # wrenched back against the jam twice, then thrown round
        'end': 1.7, 'parts': {'chamber': GUNS[gun]['parts']['chamber']}, 'kick': [1.08, 0.008],
        'keys': {'chamber': [[0.4, RESTING, RESTING], [0.52, [0, 0, 14], RESTING], [0.62, RESTING, RESTING], [0.72, RESTING, RESTING], [0.84, [0, 0, 16], RESTING],
                             [0.92, [0, 0, 14], RESTING], [1.08, [0, 0, 60], RESTING], [1.35, [0, 0, 150], RESTING], [1.68, [0, 0, 180], RESTING]]},
        'hand': [[0.03, 'rest'], [0.36, [-1.35, 1.4, 1.2]], [0.52, [-1.6, 1.0, 1.2]], [0.72, [-1.35, 1.4, 1.2]], [0.92, [-1.6, 1.0, 1.2]], [1.08, [-1.9, -0.7, 1.3]], [1.55, 'rest']],
        'sounds': [(RELOAD + 'revolvercock', 0.46), (RELOAD + 'revolvercock', 0.78), (RELOAD + 'revolverspin', 1.02)],
        'poses': [[0.36, [9, 24, -20], [-0.09, 0.06, 0.07]], [0.8, [11, 26, -23], [-0.09, 0.07, 0.07]], [1.12, [6, 20, -10], [-0.08, 0.04, 0.06]], [1.5, *SETTLED]]}}
       for gun in ('minigun', 'minigun_hell', 'minigun_lacunae')},
    'mk108': {'inspect': {  # the feed cover lifted, the belt looked over, slapped shut
        'end': 5.2, 'spring': [2.4, 0.65], 'keys': {'cover': [[1.75, RESTING, RESTING], [2.1, [-60, 0, 0], RESTING], [3.35, [-60, 0, 0], RESTING], [3.6, RESTING, RESTING]]}, 'kick': [3.6, 0.012],
        'hand': [[0.5, 'rest'], [1.55, 'lid'], [2.12, 'lid'], [2.5, 'pouch'], [2.9, 'pouch'], [3.32, 'lid'], [3.64, 'lid'], [4.45, 'rest']],
        'sounds': [(FOLEY + 'raise', 0.0), (RELOAD + 'openlatch', 1.75), (TAP, 2.5), (RELOAD + 'revolverclose', 3.52), (FOLEY + 'end', 4.5)],
        'poses': [[0.25, *WOUND], [0.9, [5, 16, -16], 'see', [0.2, -0.33, -0.5]], [1.7, [6, 20, -21], 'see', [0.19, -0.315, -0.51]], [2.3, [10, 32, -36], 'see', [0.175, -0.28, -0.54]],
                  [3.2, [12, 35, -40], 'see', [0.17, -0.27, -0.54]], [3.62, [6, 19, -20], 'see', [0.2, -0.335, -0.51]], [4.6, *SETTLED]]}},
    'folly': {'inspect': {  # the panel side, then the breech ring tried by hand: it holds
        'end': 5.6, 'spring': [2.0, 0.7], 'kick': [3.55, 0.003], 'opening': [0, 1.0, 4.0], 'work': [-1.6, 0.5, 4.3],
        'keys': {'cover': [[2.95, RESTING, RESTING], [3.2, [0, 0, 26], RESTING], [3.35, [0, 0, 22], RESTING], [3.6, RESTING, RESTING]]},
        'hand': [[1.75, 'rest'], [2.85, 'work'], [3.7, 'work'], [4.75, 'rest']],
        'sounds': [(FOLEY + 'raise', 0.0), (RELOAD + 'screw', 2.9), (FOLEY + 'end', 4.6)],
        'poses': [[0.3, [-2, -3, 3], [0.005, -0.008, 0]], [0.9, [5, 12, -9], [-0.05, 0.02, -0.05]], [1.5, [7, 15, -12], [-0.055, 0.03, -0.05]],
                  [2.1, [-5, -14, 4], 'see', [0.20, -0.33, -0.22]], [2.8, [-10, -60, 8], 'see', [-0.09, -0.12, -0.36]],
                  [3.2, [-12, -62, 12], 'see', [-0.09, -0.125, -0.36]], [3.75, [-10, -59, 7], 'see', [-0.09, -0.12, -0.36]], [4.5, [-5, -12, 3], 'see', [0.21, -0.34, -0.21]], [5.15, [-1, -1, 2], [0, 0.002, 0]]]}},
    'autoshotgun_shredder': struck_looks([-3.2, -1.0, 0.4], ([12, 26, -30], [-0.09, 0.12, -0.06])),
})
LOOKS['tau']['unjam'] = {  # the rotor wrenched against the jam twice, then thrown round
    **{k: LOOKS['tau']['inspect'][k] for k in ('opening', 'reach')}, 'end': 1.8, 'spring': [4.0, 0.62], 'kick': [1.1, 0.012],
    'keys': {'cover': [[0.42, RESTING, RESTING], [0.54, [0, 0, 16], RESTING], [0.64, RESTING, RESTING], [0.76, RESTING, RESTING], [0.88, [0, 0, 20], RESTING], [0.96, [0, 0, 14], RESTING],
                       [1.1, [0, 0, 90], RESTING], [1.4, [0, 0, 270], RESTING], [1.78, [0, 0, 360], RESTING]]},
    'hand': [[0.03, 'rest'], [0.38, [-1.1, 0.75, 1.9]], [0.54, [-1.15, 0.35, 1.9]], [0.7, [-1.1, 0.8, 1.9]], [0.9, [-1.15, 0.3, 1.9]], [0.96, [-1.15, 0.45, 1.9]], [1.12, [-1.15, -0.9, 1.9]], [1.24, [-1.5, -1.1, 1.7]], [1.68, 'rest']],
    'sounds': [(RELOAD + 'revolvercock', 0.46), (RELOAD + 'revolvercock', 0.8), (RELOAD + 'revolverspin', 1.04)],
    'poses': [[0.36, [7, 42, -21], 'see', [0.04, -0.19, -0.375]], [0.54, [11, 44, -28], 'see', [0.035, -0.178, -0.37]], [0.7, [6, 42, -20], 'see', [0.04, -0.195, -0.375]], [0.9, [12, 45, -29], 'see', [0.035, -0.174, -0.37]],
              [1.1, [15, 47, -33], 'see', [0.03, -0.163, -0.365]], [1.3, [6, 42, -19], 'see', [0.04, -0.195, -0.375]], [1.6, *SETTLED]]}
LOOKS['mk108']['unjam'] = {**struck_looks([-1.75, -0.35, 2.5], (RESTING, RESTING), ('cover', [-60, 0, 0]))['unjam'],  # under the cover, the belt knocked straight
                           'poses': [[0.36, [8, 27, -29], 'see', [0.18, -0.295, -0.52]], [0.7, [5, 24, -22], 'see', [0.185, -0.3, -0.515]], [0.86, [9, 29, -31], 'see', [0.18, -0.29, -0.52]],
                                     [1.02, [5, 24, -21], 'see', [0.185, -0.3, -0.515]], [1.26, [6, 20, -20], 'see', [0.195, -0.325, -0.51]], [1.6, *SETTLED]]}
# as long as before, or a hair over: a longer draw would cost the player time
for gun, end in (('tau', 0.6), ('egon', 0.6), ('tesla_cannon', 1.0), ('coilgun', 0.5), ('chemthrower', 0.6), ('lasrifle', 0.6), ('mk108', 1.0), ('autoshotgun_shredder', 0.6), ('folly', 2.0),
                 *((gun, 0.6) for gun in ('flamer', 'flamer_topaz', 'flamer_daybreaker')), *((gun, 1.0) for gun in ('minigun', 'minigun_hell', 'minigun_lacunae'))):
    LOOKS[gun]['draw'] = drawn(end, () if end == 0.5 else [[end * 0.15, 'pouch']])


def loads(names, **look):
    """One clip for every way the game asks for it."""
    return dict.fromkeys(names, look)


# Reloads for the guns NTM gives none, or one that shows nothing: the left hand brings the thing itself (`carry`)
LOOKS['chemthrower'].update(loads(('reloadTactical', 'reloadEmpty'),  # a jerrycan tipped into the filler on top of the tank, shaken out
    end=2.7, spring=[2.8, 0.65], opening=[0, 2.0, 2.2],
    poses=[[0.45, [6, 6, -6], 'see', [0.06, -0.240, -0.55]], [1.0, [9, 9, -10], 'see', [0.05, -0.220, -0.55]], [1.6, [7, 7, -8], 'see', [0.05, -0.235, -0.55]],
           [2.0, [9, 9, -5], 'see', [0.06, -0.225, -0.55]], [2.4, *SETTLED]],
    carry={'keys': [[0.35, [0, 0, 20], [-0.42, -0.45, -0.35], None], [0.8, [0, 0, 5], [-0.17, 0.13, 0.0], [0, 2.0, 2.2]], [1.02, [0, 0, -95], [-0.13, 0.15, 0.0], [0, 2.0, 2.2]],
                    [1.25, [0, 0, -118], [-0.115, 0.165, 0.0], [0, 2.0, 2.2]], [1.42, [0, 0, -108], [-0.12, 0.15, 0.0], [0, 2.0, 2.2]], [1.58, [0, 0, -122], [-0.115, 0.17, 0.0], [0, 2.0, 2.2]],
                    [1.75, [0, 0, -110], [-0.12, 0.15, 0.0], [0, 2.0, 2.2]], [1.98, [0, 0, -10], [-0.18, 0.12, 0.0], [0, 2.0, 2.2]], [2.25, [0, 0, 20], [-0.42, -0.45, -0.35], None]],
           'hold': [-0.075, 0.03, 0.0]},
    hand=[[0.05, 'rest'], [0.35, 'item'], [2.2, 'item'], [2.6, 'rest']], sounds=[(RELOAD + 'insertcanister', 0.95)]))
TOP, SIDE = [0, -0.37, -1.5], [-1.255, -1.625, -1.5]  # of the wheel that feeds the coil: where a capacitor works, where it is changed
LOOKS['tesla_cannon'].update(loads(('loadStart',),  # the wheel brings the spent capacitor round to the side; a fresh one goes in and is turned up
    end=2.7, spring=[2.4, 0.65], opening=[-1.2, -1.5, -1.5], keys={'cover': [[0.4, RESTING, RESTING], [0.75, [0, 0, 90], RESTING], [1.72, [0, 0, 90], RESTING], [2.05, RESTING, RESTING]]},
    poses=[[0.45, [8, 24, -20], 'see', [0.0, -0.17, -0.52]], [0.95, [11, 29, -27], 'see', [0.0, -0.15, -0.52]], [1.55, [9, 26, -22], 'see', [0.0, -0.165, -0.52]],
           [2.0, [11, 28, -25], 'see', [0.0, -0.155, -0.52]], [2.4, *SETTLED]], kick=[1.6, 0.008],
    carry={'part': 'bolt', 'role': 'bolt', 'seat': TOP, 'stops': True, 'hold': [0.0, 0.025, 0.01], 'keys': [
        [0.4, RESTING, RESTING, TOP, True], [0.575, [0, 0, 45], RESTING, [-0.887, -0.738, -1.5], True], [0.75, [0, 0, 90], RESTING, SIDE, True], [0.86, [0, 0, 90], RESTING, SIDE, True],
        [1.0, [0, 0, 90], RESTING, [-2.4, -1.7, -1.5], True], [1.2, [20, 0, 60], [-0.40, -0.5, -0.36], None], [1.28, [20, 0, 60], [-0.40, -0.5, -0.36], None],
        [1.48, [0, 0, 90], RESTING, [-2.4, -1.7, -1.5], True], [1.6, [0, 0, 90], RESTING, SIDE, True], [1.72, [0, 0, 90], RESTING, SIDE, True],
        [1.885, [0, 0, 45], RESTING, [-0.887, -0.738, -1.5], True], [2.05, RESTING, RESTING, TOP, True]]},
    hand=[[0.05, 'rest'], [0.5, [-2.2, -2.0, -1.4]], [0.7, 'item'], [1.68, 'item'], [1.8, [-1.5, -2.3, -1.4]], [2.02, [-1.3, -0.9, -1.4]], [2.5, 'rest']],
    sounds=[(RELOAD + 'revolverspin', 0.4), (RELOAD + 'magsmallremove', 0.86), (RELOAD + 'magsmallinsert', 1.5), (RELOAD + 'revolverclose', 1.95)]))
LOOKS['tesla_cannon']['loadEnd'] = {'end': 0.1, 'poses': [], 'sounds': []}
CELL = [0, -0.06, -0.25]
LOOKS['lasrifle'].update(loads(('reloadTactical', 'reloadEmpty', 'loadStart'),  # the lever dropped, the cell out from under, a fresh one pushed up, the lever shut
    end=2.7, spring=[2.6, 0.65], opening=[0, -1.0, 0.0], keys={'charging_handle': [[0.42, RESTING, RESTING], [0.62, [84, 0, 0], RESTING], [2.02, [80, 0, 0], RESTING], [2.2, RESTING, RESTING]]},
    poses=[[0.4, [14, 28, -34], 'see', [-0.01, -0.14, -0.50]], [0.95, [19, 34, -44], 'see', [-0.02, -0.12, -0.50]], [1.55, [16, 31, -39], 'see', [-0.02, -0.13, -0.50]],
           [2.1, [19, 33, -42], 'see', [-0.02, -0.12, -0.50]], [2.42, *SETTLED]], kick=[1.75, 0.006],
    carry={'part': 'cover', 'role': 'feed_cover', 'seat': CELL, 'stops': True, 'hold': [-0.02, -0.01, 0.0], 'keys': [
        [0.62, RESTING, RESTING, CELL, True], [0.78, RESTING, RESTING, [0, -1.0, -0.25], True], [0.95, RESTING, RESTING, [0, -2.9, -0.1], True], [1.18, [30, 0, 30], [-0.40, -0.5, -0.36], None],
        [1.26, [30, 0, 30], [-0.40, -0.5, -0.36], None], [1.5, RESTING, RESTING, [0, -2.9, -0.1], True], [1.62, RESTING, RESTING, [0, -1.5, -0.25], True], [1.75, RESTING, RESTING, CELL, True]]},
    hand=[[0.05, 'rest'], [0.4, 'lid'], [0.62, 'lid'], [0.76, 'item'], [1.78, 'item'], [2.0, 'lid'], [2.22, 'lid'], [2.6, 'rest']],
    sounds=[(RELOAD + 'openlatch', 0.42), (RELOAD + 'magsmallremove', 0.72), (RELOAD + 'magsmallinsert', 1.55), (RELOAD + 'levercock', 2.05)]))


def tossed(turns, height, middle, at=0.62, air=0.6):
    """An inspect: thrown up, turning over by itself, caught, then both sides looked at. A gun is never spun in the hand (user 2026-12-25)."""
    c = at + air
    return {'end': c + 2.7, 'spring': [4.0, 0.7], 'toss': [at, c, turns, height, middle], 'kick': [c + 0.02, 0.006],
            'hand': [[0.02, 'rest'], [0.3, 'pouch'], [c + 0.3, 'pouch'], [c + 0.8, 'rest']],
            'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', at - 0.22), (FOLEY + 'rattle', c - 0.03), (FOLEY + 'end', c + 2.0)],
            'poses': [[at - 0.2, [-12, 24, 0], [-0.05, -0.045, -0.06]], [at, [18, 28, 0], [-0.06, 0.045, -0.08]], [at + 0.2, [6, 26, 0], [-0.06, 0.0, -0.08]],
                      [c - 0.1, [2, 24, 0], [-0.06, 0.03, -0.08]], [c + 0.1, [-4, 22, -4], [-0.05, -0.03, -0.06]], [c + 0.6, [15, 38, -22], [-0.09, 0.05, -0.02]],
                      [c + 1.1, [18, 42, -26], [-0.09, 0.055, -0.02]], [c + 1.65, [10, 22, 18], [-0.07, 0.05, -0.02]], [c + 2.3, *SETTLED]]}


for gun in ('laser_pistol', 'laser_pistol_morning_glory', 'laser_pistol_pew_pew'):
    LOOKS[gun]['inspect'] = tossed(1, 0.25, [0, 1.2, -0.5])
LOOKS['n_i_4_n_i']['inspect'] = tossed(2, 0.3, [0, 0.8, 0.6], air=0.7)

# ---- batch 7
SHELL, SPAS = [0, 1.148248016834259, -3.415406482235797], 'ma_motions_pump/spas_12/'  # the SPAS-12's load socket
GUNS.update({
    'mas36': WHOLE('mas36', grips={'right': [0, -0.02, 2.98]}, trigger=[0, -0.2, 2.33], hip=[-0.01, 0.02, -0.08], parts={'bolt': {'node': 'bolt', 'role': 'bolt', 'about': [0, 1.15625, 0]}}, righty=[0.55, 0.65, 2.75], pipe=[0.55, 0.65, 2.75], grasp=0.0, pulls='bolt', lift=[1.5, 1.2, 0.3], bow=0.07),
    'pepperbox': WHOLE('pepperbox', parts={'cylinder': {'node': 'cylinder', 'role': 'cylinder', 'about': RESTING, 'flows': True}}),
    'liberator': WHOLE('liberator'),
    'spas12': WHOLE('spas12', holding='../ma_motions_pump/motions/pump/draw', post=('mainbody', 1.9, -9.2, 2.56), carried='pump', **{  # on its side, the port under the receiver to the eye; two shells a second
        'end': 1.45, 'spring': 4.5, 'damping': 0.7, 'each': [0.5, 1.0], 'round': [], 'seat': SHELL, 'opening': [0, 1.0, -2.4], 'pouch': [-0.27, -0.58, -0.37],
        'poses': [[0.3, [24, 50, -48], [0.01, -0.135, -0.37]], [0.5, [20, 56, -54], [0.0, -0.15, -0.355]], [0.7, [15, 53, -48], [0.0, -0.172, -0.355]],  # sags on the one hand, shoved up by the other
                  [0.88, [31, 60, -62], [0.0, -0.122, -0.345]], [1.0, [20, 56, -54], [0.0, -0.15, -0.355]], [1.2, [7, 13, -9], [0.05, -0.17, -0.42]]],
        'slide': [[0.72, [0, -1.0, 1.5]], [0.79, [0, -0.6, 1.1]], [0.88, [0, -0.1, 0.35]], [0.92, [0, 0, 0]]], 'grab': [[0, -2.75]], 'hold': [0.0, -0.05],  # its back half in the fist
        'fetch': 0.21, 'rim': [0, -0.03, 0], 'reach': -0.004, 'kick': [0.88, 0.014], 'hits': [[0.8, [1.5, 0, -2.5], 5.0, 11]],
        'hand': [[0.05, 'rest'], [0.44, 'pouch'], [0.51, 'pouch'], [0.52, 'round'], [0.87, 'round'], [0.99, 'pouch'], [1.05, 'pouch'], [1.38, 'rest']],
        'sounds': [(FOLEY + 'raise', 0.0), (SPAS + 'cloth_move_3', 0.52), ('shotgunreload', 0.78), (FOLEY + 'end', 1.1)]}),
})
STILL = [[0, RESTING, RESTING], [9, RESTING, RESTING]]
STG_PARTS = {'charging_handle': {'node': 'charging handle', 'role': 'charging_handle', 'about': RESTING}, 'bolt': {'node': 'bolt', 'role': 'bolt', 'about': RESTING}}
STG_SWAP = {  # a bullpup: butt low against the body, muzzle swung far over to the right, so its well opens between the stock and the right arm; sags while the left hand is away
    'poses': [[0.42, [22, -31, 20], [-0.03, -0.17, -0.365]], [0.6, [27, -39, 27], [-0.06, -0.162, -0.36]], [0.86, [34, -45, 33], [-0.08, -0.143, -0.35]], [1.3, [23, -38, 24], [-0.05, -0.18, -0.366]],
              [1.72, [28, -41, 28], [-0.065, -0.164, -0.36]], [1.98, [37, -46, 35], [-0.085, -0.138, -0.348]]],
    'hits': [[0.62, [-1.5, 0, 3], 4.0, 8], [1.7, [1.0, 0, -2.0], 4.5, 9], [1.94, [3.0, 1, -4], 4.0, 7]], 'kick': [1.94, 0.012],
    'hand': [[0.05, 'rest'], [0.5, 'old'], [1.06, 'old'], [1.2, 'round'], [2.02, 'round']]}
GUNS['stg77'] = {
    'grips': {}, 'holding': 'stg77/draw', 'mag': True, 'end': 2.9, 'first': [0.6, 1.18], 'last': [0.95, 2.04], 'commit': 1.95, 'spring': 4.0, 'damping': 0.75,
    'seat': [0, -0.25, 3.75], 'opening': [0, -1.2, 3.75], 'axis': [0, -1, 0], 'fetch': 0.44, 'reach': 0.03, 'bow': 0.05, 'pouch': [-0.36, -0.55, -0.32],
    'old': {'pull': [[0.52, 0], [0.62, 0.35], [0.84, 2.9]], 'gone': 1.12}, 'slide': [[1.5, 3.4], [1.68, 1.9], [1.8, 1.6], [1.94, 0]],
    'grab': [[0, 3.75]], 'hold': [-0.9, -3.2], 'lid_part': 'charging_handle', 'lid': [-1.0, 0.1, -2.3], 'lid_reach': -0.005, **STG_SWAP,
    'poses': [*STG_SWAP['poses'], [2.42, [12, -9, 0], [0.09, -0.22, -0.41]], [2.66, [-2.5, 0, 1], 'past']], 'hand': [*STG_SWAP['hand'], [2.52, 'rest']],
    'parts': {name: {**part, 'keys': STILL} for name, part in STG_PARTS.items()},
    'sounds': [('magremove', 0.5), ('maginsert', 1.82)],
    'rack': {'end': 4.1, 'poses': [*STG_SWAP['poses'], [2.46, [6, -2, 1], 'past'], [2.76, [3, 20, -19], [0.21, -0.228, -0.045]], [2.97, [9, 23, -24], [0.217, -0.214, -0.028]], [3.13, [0, 18, -16], [0.207, -0.236, -0.055]], [3.62, [-2.5, 0, 1], 'past']],
             'hits': [*STG_SWAP['hits'], [3.08, [-2.5, 0.5, 3], 4.0, 8]], 'hand': [*STG_SWAP['hand'], [2.68, 'lid'], [3.08, 'lid'], [3.62, 'rest']],
             'parts': {name: {**part, 'keys': [[2.72, RESTING, RESTING], [2.94, RESTING, [0, 0, 1.6]], [3.01, RESTING, [0, 0, 1.6]], [3.08, RESTING, RESTING]]} for name, part in STG_PARTS.items()},
             'sounds': [('magremove', 0.5), ('maginsert', 1.82), ('riflecock', 2.76)]}}
LOOKS['mas36'] = {'takedown': drawn(0.6), 'draw': {  # swung up across the chest, the left hand catching the fore-end; the bolt worked; into the shoulder
    'end': 1.5, 'from': [-40, 34, 46, 0.05, -0.12, 0.06], 'spring': [3.6, 0.6], 'kick': [1.0, 0.012], 'opening': [0.3, 1.2, 1.0],
    'right': [[0.34, 0], [0.58, 1], [1.08, 1], [1.32, 0]], 'hand': [[0.12, 'pouch'], [0.42, 'rest']],
    'keys': {'bolt': [[0.6, RESTING, RESTING], [0.7, [0, 0, 90], RESTING], [0.8, [0, 0, 90], [0, 0, 1.5]], [0.88, [0, 0, 90], [0, 0, 1.5]], [0.99, [0, 0, 90], RESTING], [1.08, RESTING, RESTING]]},
    'sounds': [(FOLEY + 'raise', 0.0), (RELOAD + 'boltopen', 0.62), (RELOAD + 'boltclose', 0.86), (FOLEY + 'end', 1.15)],
    'poses': [[0.36, [30, 40, -30], 'see', [-0.03, -0.06, -0.36]], [0.6, [20, 38, 16], 'see', [0.02, -0.05, -0.31]], [0.82, [25, 42, 22], 'see', [0.015, -0.035, -0.30]],
              [1.0, [19, 36, 14], 'see', [0.025, -0.055, -0.32]], [1.24, [3, -4, -6], [0.0, 0.012, 0.0]]]},
    'inspect': {  # both sides, then the bolt drawn to see the chamber
    'end': 4.6, 'spring': [3.2, 0.62], 'kick': [3.42, 0.008], 'opening': [0.3, 1.2, 1.0], 'right': [[1.95, 0], [2.4, 1], [3.55, 1], [4.05, 0]],
    'keys': {'bolt': [[2.42, RESTING, RESTING], [2.58, [0, 0, 90], RESTING], [2.78, [0, 0, 90], [0, 0, 1.5]], [3.24, [0, 0, 90], [0, 0, 1.5]], [3.4, [0, 0, 90], RESTING], [3.54, RESTING, RESTING]]},
    'sounds': [(FOLEY + 'raise', 0.0), (FOLEY + 'twist', 1.2), (RELOAD + 'boltopen', 2.45), (RELOAD + 'boltclose', 3.2), (FOLEY + 'end', 3.95)],
    'poses': [[0.2, *WOUND], [0.65, [9, 34, -20], 'see', [-0.02, -0.13, -0.42]], [1.25, [12, 40, -25], 'see', [-0.03, -0.12, -0.41]], [1.9, [9, 10, 8], 'see', [0.0, -0.16, -0.52]],
              [2.4, [30, 22, 16], 'see', [-0.08, -0.05, -0.50]], [2.85, [34, 24, 19], 'see', [-0.09, -0.035, -0.49]], [3.3, [31, 22, 16], 'see', [-0.08, -0.045, -0.50]], [3.6, [22, 16, 10], 'see', [-0.04, -0.10, -0.50]], [4.15, *SETTLED]]}}
LOOKS['mas36'].update(loads(('reloadTactical', 'reloadEmpty', 'loadStart'),  # bolt open, a clip of seven set in its guide, the rounds thumbed down, the clip flicked off, bolt shut
    end=2.6, spring=[3.0, 0.65], opening=[0.3, 1.2, 1.0], kick=[2.27, 0.012],
    keys={'bolt': [[0.21, RESTING, RESTING], [0.31, [0, 0, 90], RESTING], [0.34, [0, 0, 90], RESTING], [0.5, [0, 0, 90], [0, 0, 1.5]], [2.12, [0, 0, 90], [0, 0, 1.5]], [2.26, [0, 0, 90], RESTING], [2.36, RESTING, RESTING]]},
    poses=[[0.25, [12, 18, 10], 'see', [0.05, -0.15, -0.38]], [0.52, [17, 24, 15], 'see', [0.05, -0.13, -0.35]], [0.88, [2, 28, 12], 'see', [0.08, -0.165, -0.34]], [1.25, [7, 32, 14], 'see', [0.075, -0.14, -0.33]],
           [1.64, [1, 30, 11], 'see', [0.08, -0.17, -0.33]], [1.88, [8, 30, 13], 'see', [0.075, -0.14, -0.33]], [2.2, [14, 23, 13], 'see', [0.055, -0.135, -0.36]], [2.44, *SETTLED]],
    right=[[0.02, 0], [0.2, 1], [0.56, 1], [0.8, 0], [1.86, 0], [2.08, 1], [2.37, 1], [2.58, 0]],
    charger={'thumb': [1.48, 1.74, 1.07], 'flick': 1.84, 'top': [0.0, 1.2, -0.75], 'side': [-0.3, 0.35, -0.2], 'reach': 0.0},
    carry={'seat': CLIP, 'stops': True, 'hold': [-0.047, -0.022, -0.045], 'reach': -0.015, 'keys': [
        [0.8, [-20, 0, 25], [-0.34, -0.55, -0.34], None], [1.12, RESTING, RESTING, [0, 2.9, 1.58], True], [1.3, RESTING, RESTING, CLIP, True], [2.3, RESTING, RESTING, CLIP, True]]},
    hand=[[0.56, 'rest'], [0.84, 'item'], [1.34, 'item'], [1.47, 'thumb'], [1.75, 'thumb'], [1.84, 'clip'], [2.0, 'clip'], [2.3, 'rest']],
    sounds=[(RELOAD + 'boltopen', 0.2), (RELOAD + 'riflecock', 1.28), (RELOAD + 'boltclose', 2.14)]))
WORKED = lambda at: [[at, RESTING, RESTING], [at + 0.1, [0, 0, 90], RESTING], [at + 0.24, [0, 0, 90], [0, 0, 1.5]], [at + 0.32, [0, 0, 90], [0, 0, 1.5]], [at + 0.46, [0, 0, 90], RESTING], [at + 0.56, RESTING, RESTING]]  # noqa: E731
LOOKS['mas36'].update({
    'cycle': {'end': 1.0, 'spring': [4.5, 0.65], 'kick': [0.68, 0.01], 'opening': [0.3, 1.2, 1.0], 'right': [[0.0, 0], [0.2, 1], [0.8, 1], [0.98, 0]], 'keys': {'bolt': WORKED(0.22)},
              'sounds': [(RELOAD + 'boltopen', 0.24), (RELOAD + 'boltclose', 0.5)],
              'poses': [[0.22, [10, 14, 9], 'see', [0.06, -0.165, -0.42]], [0.48, [15, 19, 14], 'see', [0.05, -0.15, -0.40]], [0.7, [9, 13, 8], 'see', [0.06, -0.17, -0.42]]]},
    'unjam': {'end': 2.15, 'spring': [3.6, 0.65], 'kick': [1.66, 0.012], 'opening': [0.3, 1.2, 1.0], 'right': [[0.05, 0], [0.38, 1], [1.8, 1], [2.1, 0]], 'keys': {'bolt': [*WORKED(0.42), *WORKED(1.2)]},
              'sounds': [(RELOAD + 'boltopen', 0.44), (RELOAD + 'boltclose', 0.72), (RELOAD + 'boltopen', 1.22), (RELOAD + 'boltclose', 1.5)],
              'poses': [[0.4, [12, 19, 10], 'see', [0.05, -0.15, -0.38]], [0.7, [18, 25, 16], 'see', [0.05, -0.13, -0.35]], [1.0, [11, 19, 9], 'see', [0.05, -0.155, -0.38]],
                        [1.45, [18, 25, 16], 'see', [0.05, -0.13, -0.35]], [1.72, [10, 17, 8], 'see', [0.055, -0.16, -0.39]], [1.98, *SETTLED]]}})
LOOKS['stg77'] = {'inspect': {  # the handle drawn right back and let go, then the magazine side
    'end': 5.0, 'spring': [2.8, 0.65], 'kick': [2.3, 0.008], 'opening': [0, -1.2, 3.75],
    'keys': {name: [[1.4, RESTING, RESTING], [1.72, RESTING, [0, 0, 1.8]], [2.2, RESTING, [0, 0, 1.8]], [2.3, RESTING, RESTING]] for name in STG_PARTS},
    'hand': [[0.45, 'rest'], [1.05, 'lid'], [2.3, 'lid'], [2.8, 'rest']],
    'sounds': [(FOLEY + 'raise', 0.0), (RELOAD + 'boltopen', 1.45), (RELOAD + 'boltclose', 2.16), (FOLEY + 'twist', 2.9), (FOLEY + 'end', 4.2)],
    'poses': [[0.2, *WOUND], [0.75, [2, 18, -16], 'see', [0.208, -0.232, -0.05]], [1.3, [4, 21, -20], 'see', [0.21, -0.226, -0.045]], [1.8, [10, 24, -25], 'see', [0.217, -0.212, -0.028]], [2.1, [7, 23, -23], 'see', [0.215, -0.218, -0.035]],
              [2.42, [0, 18, -15], 'see', [0.207, -0.238, -0.055]], [2.85, *SETTLED], [3.4, [9, -6, 10], 'see', [0.09, -0.23, -0.27]], [3.95, [12, -8, 14], 'see', [0.085, -0.22, -0.26]], [4.5, *SETTLED]]}}
HAULED = lambda *keys: {name: [[t, RESTING, [0, 0, 1.7 * f]] for t, f in keys] for name in STG_PARTS}  # noqa: E731
LOOKS['stg77'].update({
    'charge': {'end': 1.2, 'spring': [4.2, 0.65], 'kick': [0.72, 0.01], 'opening': [0, -1.2, 3.75], 'keys': HAULED((0.42, 0), (0.6, 1), (0.66, 1), (0.72, 0)),
               'hand': [[0.03, 'rest'], [0.38, 'lid'], [0.72, 'lid'], [1.08, 'rest']], 'sounds': [(RELOAD + 'riflecock', 0.44)],
               'poses': [[0.36, [3, 20, -19], 'see', [0.21, -0.23, -0.045]], [0.62, [9, 23, -24], 'see', [0.217, -0.214, -0.028]], [0.76, [0, 18, -16], 'see', [0.207, -0.238, -0.055]], [1.0, *SETTLED]]},
    'unjam': {  # the handle hauled back twice, held the second time to shake the case out
               'end': 2.1, 'spring': [4.0, 0.62], 'kick': [1.56, 0.014], 'opening': [0, -1.2, 3.75], 'keys': HAULED((0.44, 0), (0.6, 1), (0.66, 1), (0.73, 0), (0.92, 0), (1.08, 1), (1.48, 1), (1.56, 0)),
               'hand': [[0.03, 'rest'], [0.38, 'lid'], [1.57, 'lid'], [1.98, 'rest']], 'sounds': [(RELOAD + 'boltopen', 0.44), (RELOAD + 'boltclose', 0.6), (RELOAD + 'boltopen', 0.92), (RELOAD + 'boltclose', 1.43)],
               'poses': [[0.36, [3, 20, -19], 'see', [0.21, -0.23, -0.045]], [0.62, [9, 23, -24], 'see', [0.217, -0.214, -0.028]], [0.78, [1, 19, -17], 'see', [0.208, -0.236, -0.053]], [1.08, [10, 24, -10], 'see', [0.217, -0.212, -0.028]],
                         [1.24, [7, 24, 8], 'see', [0.213, -0.222, -0.035]], [1.4, [10, 25, -6], 'see', [0.216, -0.212, -0.03]], [1.6, [0, 18, -14], 'see', [0.207, -0.24, -0.055]], [1.86, *SETTLED]]}})
SPAS_PARTS = {'pump': {'node': 'pomp', 'role': 'pump', 'about': RESTING}, 'bolt': {'node': 'bolt', 'role': 'bolt', 'about': RESTING}}
PUMPED = lambda *keys: {name: [[t, RESTING, [0, 0, 1.3 * f]] for t, f in keys] for name in SPAS_PARTS}  # noqa: E731
LOOKS['spas12'] = {'loadStartEmpty': {  # pump back, laid over with the port up, the first shell dropped in, pump shut, over into the load
    'end': 1.6, 'into': True, 'spring': [4.0, 0.7], 'opening': [0.3, 1.6, -2.9], 'kick': [1.16, 0.01], 'parts': SPAS_PARTS, 'keys': PUMPED((0.12, 0), (0.25, 1), (1.02, 1), (1.14, 0)),
    'poses': [[0.24, [15, 30, 30], 'see', [0.03, -0.165, -0.42]], [0.5, [17, 40, 58], 'see', [0.01, -0.175, -0.38]], [0.8, [21, 42, 64], 'see', [0.01, -0.155, -0.375]],
              [1.0, [15, 38, 48], 'see', [0.02, -0.18, -0.39]], [1.16, [20, 38, 26], 'see', [0.03, -0.16, -0.40]]],
    'carry': {'seat': SHELL, 'stops': True, 'hold': [0.0, -0.01, 0.07], 'reach': 0.0, 'keys': [
        [0.46, [-14, 0, 22], [-0.27, -0.58, -0.37], None], [0.68, RESTING, RESTING, [1.6, 2.2, -2.7], True], [0.8, RESTING, RESTING, [0.8, 1.75, -2.9], True], [0.88, RESTING, RESTING, [0.2, 1.5, -2.95], True]]},
    'hand': [[0.05, 'rest'], [0.24, 'rest'], [0.45, 'item'], [0.8, 'item'], [0.98, 'rest'], [1.18, 'rest'], [1.56, 'pouch']],
    'sounds': [(RELOAD + 'shotguncockopen', 0.12), (SPAS + 'cloth_move_3', 0.42), (RELOAD + 'shotgunreload', 0.8), (RELOAD + 'shotguncockclose', 1.02)]},
    'fire': {'end': 0.25, 'sounds': [], 'poses': [[0.12, RESTING, RESTING]], 'kick': [0.05, 0.034]},  # shoved back and up; MineAssault's own recoil hardly moves a gun this heavy
    'cycle': {  # the kick ridden back, the pump hauled with it and driven home
    'end': 0.7, 'spring': [5.0, 0.6], 'kick': [0.44, 0.016], 'parts': SPAS_PARTS, 'keys': PUMPED((0.1, 0), (0.24, 1), (0.29, 1), (0.43, 0)),
    'sounds': [(RELOAD + 'shotguncockopen', 0.1), (RELOAD + 'shotguncockclose', 0.3)],
    'poses': [[0.12, [5, 4, -5], [0.0, 0.004, 0.012]], [0.25, [9, 7, -10], [0.004, 0.0, 0.03]], [0.42, [1, 2, -3], [0.0, -0.006, -0.008]], [0.56, [-1, -0.5, 1], [0.0, 0.002, 0.0]]]},
    'unjam': {  # port up: racked hard, looked into, racked again
    'end': 1.8, 'spring': [4.2, 0.65], 'opening': [0.3, 1.6, -2.9], 'kick': [1.12, 0.012], 'parts': SPAS_PARTS,
    'keys': PUMPED((0.36, 0), (0.48, 1), (0.82, 1), (0.9, 0.8), (0.96, 1), (1.02, 1), (1.12, 0)),
    'sounds': [(RELOAD + 'shotguncockopen', 0.36), (RELOAD + 'shotguncockopen', 0.9), (RELOAD + 'shotguncockclose', 1.02)],
    'poses': [[0.34, [16, 32, 30], 'see', [0.03, -0.17, -0.41]], [0.5, [21, 37, 44], 'see', [0.02, -0.15, -0.39]], [0.8, [18, 36, 50], 'see', [0.02, -0.16, -0.385]],
              [0.97, [24, 40, 52], 'see', [0.015, -0.145, -0.38]], [1.13, [12, 30, 30], 'see', [0.03, -0.18, -0.41]], [1.55, *SETTLED]]}}
LOOKS['spas12']['inspect'] = {  # left side, the pump drawn half back to see the shell, shut; then the port under it
    'end': 4.8, 'spring': [2.8, 0.65], 'kick': [2.42, 0.01], 'opening': [0, 1.0, -2.4], 'parts': SPAS_PARTS,
    'keys': {name: [[1.45, RESTING, RESTING], [1.7, RESTING, [0, 0, 0.9]], [2.28, RESTING, [0, 0, 0.9]], [2.42, RESTING, RESTING]] for name in ('pump', 'bolt')},
    'sounds': [(FOLEY + 'raise', 0.0), (RELOAD + 'shotguncockopen', 1.5), (RELOAD + 'shotguncockclose', 2.28), (FOLEY + 'twist', 2.75), (FOLEY + 'end', 4.0)],
    'poses': [[0.2, *WOUND], [0.7, [12, 34, -20], 'see', [0.02, -0.155, -0.40]], [1.35, [16, 38, -25], 'see', [0.02, -0.14, -0.39]], [1.8, [18, 26, 12], 'see', [0.03, -0.145, -0.385]], [2.25, [20, 28, 15], 'see', [0.03, -0.135, -0.38]],
              [2.5, [14, 25, 8], 'see', [0.04, -0.175, -0.375]], [3.1, [18, 42, -46], 'see', [0.01, -0.15, -0.39]], [3.7, [22, 45, -52], 'see', [0.01, -0.135, -0.385]], [4.35, *SETTLED]]}
# the flamethrowers' tank: in its two hoops, slid forward till its foot is out of the front one, out to the side past the hoop's tip, away below the screen
TANK, AHEAD, ASIDE = [0, -1.0, 3.5], [0, -1.05, -2.5], [-2.5, -2.0, -2.8]
AWAY = [[25, 10, 40], [-0.46, -1.0, -0.3], None]
for gun in ('flamer', 'flamer_topaz', 'flamer_daybreaker'):
    LOOKS[gun].update(loads(('reloadTactical', 'reloadEmpty'),  # rolled over to show the tank: twisted loose, drawn forward out of its hoops, dropped away; a full one slid back in and turned home
        end=4.7, spring=[2.0, 0.6], opening=[0, -2.0, 2.6], kick=[3.24, 0.022],
        poses=[[0.4, [6, 5, -36], 'see', [0.03, -0.215, -0.40]], [0.7, [13, 4, -52], 'see', [0.02, -0.195, -0.39]], [1.12, [17, 3, -60], 'see', [0.0, -0.18, -0.38]],  # drops as the left hand leaves it
               [1.5, [22, 2, -58], 'see', [0.0, -0.165, -0.38]], [1.78, [33, 0, -55], 'see', [0.0, -0.135, -0.375]], [2.3, [19, 2, -57], 'see', [0.0, -0.185, -0.38]],  # springs up as the weight comes off, sags on the one arm
               [2.75, [23, 1, -59], 'see', [0.0, -0.165, -0.38]], [3.24, [9, 4, -52], 'see', [0.01, -0.225, -0.37]], [3.55, [18, 2, -61], 'see', [0.0, -0.185, -0.38]],  # borne down by the full one
               [3.95, [9, 4, -44], 'see', [0.03, -0.215, -0.39]], [4.4, *SETTLED]],
        carry={'part': 'magazine', 'role': 'mag_socket', 'seat': TANK, 'stops': True, 'hold': [-0.05, -0.10, 0.0], 'keys': [
            [0.9, RESTING, RESTING, TANK, True], [1.12, [0, 0, 28], RESTING, TANK, True], [1.5, [0, 0, 28], RESTING, AHEAD, True], [1.68, [-8, 8, 28], RESTING, ASIDE, True], [2.02, *AWAY],
            [2.28, *AWAY], [2.66, [-8, 8, 28], RESTING, ASIDE, True], [2.86, [0, 0, 28], RESTING, AHEAD, True], [3.24, [0, 0, 28], RESTING, TANK, True], [3.42, [0, 0, 28], RESTING, TANK, True], [3.7, RESTING, RESTING, TANK, True]]},
        hand=[[0.05, 'rest'], [0.85, 'item'], [3.75, 'item'], [4.35, 'rest']],
        sounds=[(RELOAD + 'openlatch', 0.95), (RELOAD + 'impact', 1.95), (RELOAD + 'insertcanister', 3.1), (RELOAD + 'revolverclose', 3.6), (RELOAD + 'pressurevalve', 3.65)]))
LOOKS['pepperbox'] = {'inspect': {  # both sides, the barrels flicked round and left to run down; six, so every 60 degrees looks alike
    'end': 4.4, 'spring': [3.6, 0.62], 'kick': [1.75, 0.004], 'keys': {'cylinder': spun(1.75, (0.1, 80), (0.5, 420), (1.0, 640), (1.5, 710), (1.8, 720))},
    'hand': [[0.5, 'rest'], [1.55, [-1.3, 1.2, -3.6]], [1.75, [-1.5, 0.1, -3.6]], [1.9, [-1.6, -1.2, -3.4]], [2.2, 'pouch'], [2.9, 'pouch'], [3.5, 'rest']],
    'sounds': [(FOLEY + 'raise', 0.0), (RELOAD + 'revolverspin', 1.75), (FOLEY + 'twist', 2.7), (FOLEY + 'end', 3.6)],
    'opening': [0, 0, -2.5],
    'poses': [[0.2, *WOUND], [0.7, [10, 52, -14], 'see', [-0.05, -0.075, -0.36]], [1.6, [13, 58, -18], 'see', [-0.06, -0.065, -0.35]], [1.85, [10, 55, -14], 'see', [-0.06, -0.075, -0.35]],
              [2.6, [14, 60, -20], 'see', [-0.06, -0.065, -0.34]], [3.2, [9, 14, 20], 'see', [0.05, -0.09, -0.46]], [3.95, *SETTLED]]}}
# 0.25 and 0.2 s showed nothing but the gun already there
for gun, end in (*((gun, 0.5) for gun in ('congolake', 'double_barrel', 'double_barrel_sacred_dragon', 'spas12', 'liberator', 'stg77', 'fliegerfaust', 'panzerschreck', 'quadro', 'stinger')),
                 ('pepperbox', 0.55), ('missile_launcher', 1.0)):
    LOOKS.setdefault(gun, {})['draw'] = drawn(end, () if end == 0.55 else [[end * 0.15, 'pouch']])


def own_rounds(file, names):
    """Each loaded round's mesh on a child: MineAssault draws WFLib's cartridge at a round node that has none."""
    doc, binary = glb_pivot.load(file)
    for node in [n for n in doc['nodes'] if n.get('name') in names and 'mesh' in n]:
        doc['nodes'].append({'name': f'{node["name"]}_mesh', 'mesh': node.pop('mesh')})
        node.setdefault('children', []).append(len(doc['nodes']) - 1)
    glb_pivot.save(file, doc, binary)


def single_walls(file, name, lo, hi):
    """A box of thin walls modelled as an outer and an inner face in one place: drops the inner ones, which flicker
    through the outer (the material already draws both sides)."""
    doc, binary = glb_pivot.load(file)
    prim, = doc['meshes'][next(n for n in doc['nodes'] if n.get('name') == name)['mesh']]['primitives']

    def read(i, count):
        a = doc['accessors'][i]
        view = doc['bufferViews'][a['bufferView']]
        kind = np.dtype({5126: '<f4', 5123: '<u2', 5125: '<u4'}[a['componentType']])
        start = view.get('byteOffset', 0) + a.get('byteOffset', 0)
        step = view.get('byteStride', kind.itemsize * count)
        return np.array([np.frombuffer(binary, kind, count, start + k * step) for k in range(a['count'])]), a, start

    points = read(prim['attributes']['POSITION'], 3)[0].astype(float)
    index, accessor, start = read(prim['indices'], 1)
    faces = index.reshape(-1, 3)
    t = points[faces]
    inside = ((t >= lo) & (t <= hi)).all((1, 2))
    outward = np.einsum('ij,ij->i', np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0]), t.mean(1) - np.add(lo, hi) / 2) > 0
    if (inside & outward).any() and not (inside & ~outward).any():
        return  # done on an earlier build
    assert (inside & outward).sum() >= (inside & ~outward).sum() > 0, f'{name}: no doubled walls there'  # its floor is single
    kept = faces[~inside | outward].astype(index.dtype).tobytes()
    binary[start:start + len(kept)] = kept
    accessor['count'] = len(kept) // index.dtype.itemsize
    glb_pivot.save(file, doc, binary)


def loaded_round(file, base, metres):
    """The empty round node where the hand leaves the round: MineAssault draws its model there in metres, tail first."""
    doc, binary = glb_pivot.load(file)
    nodes = {n.get('name'): n for n in doc['nodes']}
    held = nodes['ma_held_round']
    held['extras'].update(mineassaultRoundBase=[0.0, 0.0, base], mineassaultRoundNose=[0.0, 0.0, base - 1])
    x, y, z = held['translation']
    nodes['ma_round'].update(translation=[x, y, z + base], rotation=[0, 1, 0, 0], scale=[1 / metres] * 3)
    glb_pivot.save(file, doc, binary)


class Load:
    def __init__(self, spec, k, hold, pose):
        self.s, self.k, self.m, self.hold = spec, k, k.metres, hold
        self.joints = {s: np.array(j) for s, j in (PISTOL_JOINTS if pose == 'pistol' else JOINTS).items()}
        self.grip = k.roles['grip_right'][:3, 3]
        if pose in ('pistol', 'hip'):
            self.eye = self.grip - {'pistol': PISTOL, 'hip': HIP}[pose]
        else:
            self.eye = np.array([*k.roles['sight_rear'][:2, 3], k.roles['butt'][2, 3]]) - SHOULDER
        self.eye = self.eye - spec.get('hip', [0, 0, 0])
        self.axis = np.array(spec.get('axis', [0, 0, 1]), float)
        self.seat = np.multiply(spec['seat'], self.m)
        opening = np.multiply(spec['opening'], self.m) - self.grip
        keys = [[0, [0.0] * 6]]
        for t, turn, view in spec['poses']:
            if isinstance(view, str):
                keys.append([t, [*turn, *{'past': PAST, 'up': UP}[view]]])
                continue
            keys.append([t, [*turn, *(self.eye + view - self.grip - keyed.rotation(turn) @ opening)]])
        self.poses = keys + [[spec['end'], [0.0] * 6]]
        if 'spring' in spec:  # the curve through the keys halts at each one where a value turns back: a spring carries on
            self.poses = self.sprung(self.poses, spec['spring'], spec.get('damping', 1.0), spec['end'])
            if 'each' in spec:  # every round starts from where the last one left the gun
                times, late = zip(*self.poses)
                late, (a, b) = np.array(late), spec['each']
                off = late[round(b * keyed.RATE)] - late[round(a * keyed.RATE)]
                late = late + np.outer([smooth((x - a + 0.4) / 0.4) if x < a else 1 - smooth((x - a) / (b - a)) for x in times], off)
                self.poses = [[t, pose] for t, pose in zip(times, late)]

    @staticmethod
    def sprung(keys, hz, damping, end):
        times, values = zip(*keys)
        late = [spring([0, *np.add(times[1:-1], lag), end], [[v[i]] for v in values], hz, damping, end)
                for i, lag in enumerate(STAGGER)]
        return [[i / keyed.RATE, pose] for i, pose in enumerate(np.hstack(late))]

    def weapon(self, t):
        pose = spline(self.poses, t)
        turn, move = pose[:3], pose[3:]
        at, size = self.s['kick']
        if t > at - 0.05:  # shoved along the bore, then a damped return
            x = t - at + 0.05
            push = size * smooth(x / 0.06) * np.exp(-6 * max(0, x - 0.06)) * np.cos(9 * max(0, x - 0.06))
            push *= 1 - smooth((t - at - min(0.35, self.s.get('each', [0, self.s['end']])[1] - at - 0.3)) / 0.3)  # still by the clip's end
            move = move + keyed.rotation(turn) @ self.axis * -push
            turn = turn + [push * 250, 0, 0]
        for at, knock, hz, decay in self.s.get('hits', ()):
            if t > at:
                x = t - at
                over = next((x for x in self.s.get('each', ()) if at < x), self.s['end'])
                still = 1 - smooth((t - over + 0.2) / 0.2)
                turn = turn + np.multiply(knock, np.exp(-decay * x) * np.sin(2 * np.pi * hz * x) * still)
        wind = (self.s['end'] > 0.26) * np.sin(np.pi * np.clip(t / 0.26, 0, 1)) ** 2  # MineAssault's clips all dip into the move first
        return turn + wind * np.array([-5, 0, 2.0]), move + wind * np.array([0, -0.012, 0])

    def back(self, t):  # player -> gun directions
        return keyed.rotation(self.weapon(t)[0]).T

    def from_view(self, t, view):
        """A point in view -> gun frame."""
        turn, move = self.weapon(t)
        return keyed.rotation(turn).T @ (self.eye + view - self.grip - move) + self.grip

    def part(self, name, t):
        """(turn deg, move m) of a moving part; its slide goes along the part's own turned axes."""
        keys = self.s['parts'][name]['keys']
        ease = spline if self.s['parts'][name].get('flows') else path
        turn, move = ease([[k, r] for k, r, _ in keys], t), ease([[k, v] for k, _, v in keys], t)
        if 'on' in self.s['parts'][name]:  # a lever on barrels that swing: its own turn, then theirs
            own, theirs = (np.multiply(self.s['parts'][n]['about'], self.m) for n in (name, self.s['parts'][name]['on']))
            r = keyed.rotation(self.part(self.s['parts'][name]['on'], t)[0])
            return euler(r @ keyed.rotation(turn)), theirs + r @ (own + move * self.m - theirs) - own
        return turn, move * self.m if name != 'chamber' else keyed.rotation(turn) @ move * self.m

    def mounted(self, t, point):
        """A point and rotation of what the round goes into, moved with it."""
        if 'mount' not in self.s:
            return point, np.eye(3)
        about = np.multiply(self.s['parts'][self.s['mount']]['about'], self.m)
        r = keyed.rotation(self.part(self.s['mount'], t)[0])
        return r @ (point - about) + about, r

    def pouch(self, t):
        return self.from_view(t, self.s.get('pouch', [-0.32, -0.75, -0.42]))

    def along(self, keys, t):
        off = spline(keys, t)
        return (off if off.ndim else self.axis * float(off)) * self.m

    def twisted(self, t):
        return keyed.rotation(self.axis * float(spline(self.s['twist'], t))) if 'twist' in self.s else np.eye(3)

    def round(self, t):
        """(centre, rotation) of the carried round, gun frame."""
        slide, fetch = self.s['slide'], self.s.get('fetch', FETCH)
        start = slide[0][0]
        lined, r = self.mounted(t, self.seat + self.along(slide, max(t, start)))
        r = r @ self.twisted(t)
        f = smooth((t - start + fetch) / fetch)
        if 'float' in self.s:
            lined = lined + [0, float(spline(self.s['float'], t)) * self.m, 0]
        if f >= 1:
            return lined, r
        pouch = self.pouch(t)
        # over the opening's rim, not straight across it
        rim = self.s.get('rim', [0, 0.05, 0]) if np.ndim(slide[0][1]) else self.axis * np.sign(slide[0][1]) * self.s.get('over', 0.05)
        over = r @ rim * np.sin(np.pi * f)
        centre = pouch + (lined - pouch) * f + over
        if self.s.get('gripped'):
            first, hand = self.round(start), self.on('round', start)[:3, :3]
            return centre, self.gripping(t, centre)[:3, :3] @ hand.T @ first[1]
        return centre, r @ keyed.rotation((1 - f) * np.array(POUCH_TURN))

    def gripping(self, t, centre):
        """The hand on a round on its way up, holding it just as it does at the gun: `gripped` rounds never move in the fingers."""
        start = self.s['slide'][0][0]
        first = self.on('round', start)
        inside = first[:3, :3].T @ (first[:3, 3] + self.grip - self.round(start)[0])
        out = first
        for _ in range(6):
            out = self.reach(t, centre + out[:3, :3] @ inside, reach=0)
        return out

    def old(self, t):
        """(centre, rotation) of the spent drum or box: drawn off, then down to the pouch."""
        pull = self.s['old']['pull']
        off, r = self.mounted(t, self.seat + self.along(pull, t))
        r = r @ self.twisted(t)
        f = smooth((t - pull[-1][0] + 0.08) / (self.s['old']['gone'] - pull[-1][0] + 0.08))
        return off + (self.pouch(t) - off) * f, r @ keyed.rotation(f * np.array(POUCH_TURN))

    def held(self, t, at):
        """Left hand on something carried."""
        centre, r = at
        local = np.array([*self.s['hold'], float(spline(self.s['grab'], t)) if len(self.s['grab']) > 1
                          else self.s['grab'][0][1]]) * self.m - [0, 0, self.seat[2]]
        return self.reach(t, centre + r @ local, reach=self.s.get('reach', REACH))

    def view(self, t, point):
        """A gun frame point -> metres from the eye."""
        turn, move = self.weapon(t)
        return keyed.rotation(turn) @ (point - self.grip) + move + self.grip - self.eye

    def reach(self, t, point, side='left', reach=REACH):
        """A hand with its fingers on `point` (gun frame), the forearm as the game's own arm brings it there."""
        y = self.back(t) @ forearm(self.view(t, point), self.joints[side], np.array(POLES[side]), reach)[0]
        x = np.cross(self.back(t) @ [0, 1.0, 0], y)
        x /= np.linalg.norm(x)
        out = np.eye(4)
        out[:3, :3] = np.column_stack((x, y, np.cross(x, y)))
        out[:3, 3] = point - reach * y - self.grip
        return out

    def loose_arms(self):
        """(t, side) where an arm is stretched so far that its shoulder end shows on screen."""
        out = []
        for t in np.linspace(0, self.s['end'], 60):
            for side, frame in (('right', (self.right(t)[:3, 3] if {'right', 'lever'} & self.s.keys() else 0) + self.grip), ('left', self.left(t)[:3, 3] + self.grip)):
                wrist = self.view(t, frame)
                line = wrist - self.joints[side]
                x, y, z = wrist - line / np.linalg.norm(line) * min(np.linalg.norm(line), (UPPER + LOWER) * STRAIGHT)
                if z < -0.05 and abs(y) < -z * 1.43 + 0.06 and abs(x) < -z * 1.43 * 16 / 9 + 0.06:
                    out.append((round(float(t), 2), side))
        return out

    def on(self, what, t):
        if not isinstance(what, str):
            return self.reach(t, np.multiply(what, self.m), reach=self.s.get('reach', REACH))
        if what == 'round':
            if self.s.get('gripped') and t < self.s['slide'][0][0]:
                return self.gripping(t, self.round(t)[0])
            return self.held(t, self.round(t))
        if what == 'old':
            return self.held(t, self.old(t))
        if what in ('mouth', 'pull', 'feed'):  # the belt's end: at the box, in the tray
            return self.reach(t, np.multiply(self.s['belt'].get('hands', self.s['belt'])[what], self.m))
        if what == 'lid':  # the cover's free end
            lid = self.s.get('lid_part', 'cover')
            turn, move = self.part(lid, t)
            hinge = np.multiply(self.s['parts'][lid]['about'], self.m)
            return self.reach(t, keyed.rotation(turn) @ (np.multiply(self.s['lid'], self.m) - hinge) + hinge + move,
                              reach=self.s.get('lid_reach', self.s.get('reach', REACH)))
        if what == 'pouch':  # as it will hold the round there: the next loop starts from this very pose
            return self.gripping(t, self.pouch(t)) if self.s.get('gripped') else self.reach(t, self.pouch(t))
        if what == 'work':  # the breech ring's rim: the hand turns it part of the way round
            turn, move = self.part('cover', t)
            centre = np.multiply(self.s['parts']['cover']['about'], self.m)
            rim = keyed.rotation(turn * 0.5) @ (np.multiply(self.s['work'], self.m) - centre) + centre + move
            return self.reach(t, rim)
        out = np.eye(4)
        at, r = self.mounted(t, self.k.roles['grip_left'][:3, 3])
        if self.s.get('carried') in self.s.get('parts', {}):
            at = at + self.part(self.s['carried'], t)[1]
        out[:3, :3], out[:3, 3] = r @ self.hold['left'], at - self.grip
        return out

    def left(self, t):
        keys = self.s['hand']
        if t <= keys[0][0]:
            return self.on(keys[0][1], t)
        for (t0, a), (t1, b) in zip(keys, keys[1:]):
            if t <= t1:
                if a == b:
                    return self.on(a, t)
                f = smooth((t - t0) / (t1 - t0))
                out = keyed.blend(self.on(a, t), self.on(b, t), f)
                if 'rest' in (a, b):
                    out[:3, 3] += self.back(t) @ [-self.s.get('bow', 0) * np.sin(np.pi * f), 0, 0]
                return out
        return self.on(keys[-1][1], t)

    def right(self, t):
        """The right hand: on its grip, or over the top to `pipe`, which it can reach without going through the gun."""
        if self.s.get('lever') in self.s.get('parts', {}):  # swings with it, the wrist giving half the turn
            turn, _ = self.part(self.s['lever'], t)
            pivot, out = np.multiply(self.s['parts'][self.s['lever']]['about'], self.m), np.eye(4)
            out[:3, :3] = keyed.rotation(turn * 0.5) @ self.hold['right']
            slip = np.multiply(self.s.get('slip', RESTING), self.m) * min(abs(turn[0]) / 62, 1)  # the fist drawn into the loop as it opens
            out[:3, 3] = keyed.rotation(turn) @ (self.grip + slip - pivot) + pivot - self.grip
            return out
        frames = {}
        pipe = np.multiply(self.s['pipe'], self.m)
        if 'pulls' in self.s:
            turn, move = self.part(self.s['pulls'], t)
            hinge = np.multiply(self.s['parts'][self.s['pulls']]['about'], self.m)
            pipe = (keyed.rotation(turn) @ (pipe - hinge) + hinge if self.s.get('righty') else pipe) + move
        for what, point in (('grip', self.grip), ('pipe', pipe)):
            frames[what] = self.reach(t, point, 'right', self.s.get('grasp', REACH))
        frames['grip'][:3, :3], frames['grip'][:3, 3] = self.hold['right'], 0
        keys = self.s['right']
        f = float(path([[k, [w]] for k, w in keys], t)[0])
        out = keyed.blend(frames['grip'], frames['pipe'], f)
        out[:3, 3] += np.multiply(self.s['lift'] if np.ndim(self.s['lift']) else [0, self.s['lift'], 0], self.m) * np.sin(np.pi * f)
        return out

    def moved(self, at):
        centre, r = at
        return {'turn': vec(euler(r)), 'move': vec(centre - self.seat)}

    def shown(self, t):
        if t < self.s['slide'][0][0] - self.s.get('fetch', FETCH):
            return {'hidden': True}
        centre, r = self.round(t)
        if 'spin' in self.s:  # once let go
            a, b = self.s['float'][0][0], self.s['float'][-1][0]
            r = r @ keyed.rotation(np.array(self.s['spin']) * smooth((t - a) / (b - a)))
        return self.moved((centre, r))

    def clip(self, start, stop, points, orients, rounds):
        """Keys of the time line from start to stop; `rounds`: whether the carried round is drawn."""
        times = np.linspace(start, stop, int(round((stop - start) * 60)) + 1)

        def hand(t):
            f, name = self.left(t), f'l{len(points)}'
            points[name] = {'role': 'grip_right', 'offset': vec(f[:3, 3])}
            orients[name] = {'forearm': vec(f[:3, 1]), 'palm': vec(-f[:3, 0])}
            return {'at': name, 'orient': name}

        line = lambda f: [[round(float(t - start), 6), f(t), 'linear'] for t in times]  # noqa: E731
        gone = self.s['old']['gone'] if 'old' in self.s else 0
        points['seat'] = {'role': 'grip_right', 'offset': vec(self.seat - self.grip)}
        clip = {'end': round(stop - start, 6), 'hand_left': line(hand),
                'weapon': line(lambda t: dict(zip(('turn', 'move'), map(vec, self.weapon(t)))))}
        if {'right', 'lever'} & self.s.keys():
            def right(t):
                f, name = self.right(t), f'r{len(points)}'
                points[name] = {'role': 'grip_right', 'offset': vec(f[:3, 3])}
                orients[name] = {'forearm': vec(f[:3, 1]), 'palm': vec(f[:3, 0])}
                return {'at': name, 'orient': name}
            clip['hand_right'] = line(right)
        parts = {}
        if 'round' in self.s:
            clip['round'], parts['round'] = line(self.shown if rounds else lambda t: {'hidden': True}), {'role': 'load_socket'}
        if gone:
            after = self.shown if 'swap' in self.s or 'mag' in self.s else lambda t: {'hidden': True}
            channel = 'magazine' if 'belt' in self.s or 'mag' in self.s else 'cover'
            clip[channel] = line(lambda t: {**(self.moved(self.old(t)) if t < gone else after(t)), 'about': 'seat'})
            parts[channel] = {'role': 'mag_socket' if channel == 'magazine' else 'feed_cover'}
        for channel, part in self.s.get('parts', {}).items():
            pivot = f'{channel}_hinge'  # a role's own name (chamber, bolt) would find the role's node instead
            assert pivot not in self.k.roles
            points[pivot] = {'role': 'grip_right', 'offset': vec(np.multiply(part['about'], self.m) - self.grip)}
            clip[channel] = line(lambda t, c=channel, p=pivot: {**dict(zip(('turn', 'move'), map(vec, self.part(c, t)))), 'about': p})
            parts[channel] = {'role': part['role']}
        return clip, parts



class Cans(Load):
    """Canisters swapped one after another, each on its own part. Times from where the hand closes on a cap: two turns of the
    wrist bring it off its thread, it is drawn out and dropped in the pouch, a full one comes back and goes in the same way."""
    LIFT = [[0, 0], [0.3, 0.1], [0.42, 0.1], [0.7, 0.2], [1.05, 1.45]]  # t, units out along the axis
    SEAT = [[1.65, 1.45], [2.0, 0.2], [2.3, 0.1], [2.42, 0.1], [2.7, 0]]
    TURN = [[0, 0], [0.3, 100], [0.42, 100], [0.7, 200], [2.0, 200], [2.3, 100], [2.42, 100], [2.7, 0]]
    WRIST = [[-0.15, 0], [0, -25], [0.3, 25], [0.42, -25], [0.7, 25], [1.05, 0], [1.68, 0], [2.0, 25], [2.3, -25], [2.42, 25], [2.7, -25], [2.85, 0]]
    DROP, FULL, CAP = 0.98, 1.33, 0.6  # leaves for the pouch, is a full one; its cap above its middle (units)

    def about(self, keys, x):
        return Rotation.from_rotvec(self.axis * np.radians(float(spline(keys, x)))).as_matrix()

    def can(self, name, t):
        """(centre, rotation) of a canister, gun frame."""
        x, seat = t - self.s['cans'][name], np.multiply(self.s['parts'][name]['about'], self.m)
        out = seat + self.along(self.LIFT if x < self.FULL else self.SEAT, x)
        f = smooth((x - self.DROP) / (self.FULL - self.DROP)) if x < self.FULL else 1 - smooth((x - self.FULL) / (self.SEAT[0][0] + 0.06 - self.FULL))
        return out + (self.pouch(t) - out) * f, self.about(self.TURN, x) @ keyed.rotation(f * np.array(POUCH_TURN))

    def part(self, name, t):
        centre, r = self.can(name, t)
        return euler(r), centre - np.multiply(self.s['parts'][name]['about'], self.m)

    def on(self, what, t):
        if what not in self.s['cans']:
            return super().on(what, t)
        centre, r = self.can(what, t)
        out = self.reach(t, centre + r @ self.axis * self.CAP * self.m, reach=self.s['reach'])
        wrist = self.about(self.WRIST, t - self.s['cans'][what])
        cap = out[:3, 3] + self.s['reach'] * out[:3, 1]
        out[:3, :3] = wrist @ out[:3, :3]
        out[:3, 3] = cap - self.s['reach'] * out[:3, 1]
        return out


class Look(Load):
    """An inspect or a jam cleared: the gun turned about in both hands."""

    def __init__(self, spec, look, *at):
        keys = look.get('keys', {})
        super().__init__({**{k: v for k, v in spec.items() if k not in ('round', 'old', 'swap', 'belt', 'each', 'parts', 'right', 'spring', 'hits')
                             and not (k in ('lever', 'mount') and v not in keys)},
                          'end': look['end'], 'hand': look.get('hand', [[0, 'rest']]), 'kick': look.get('kick', [look['end'] + 9, 0]),
                          **{k: look[k] for k in ('right', 'old', 'work', 'reach') if k in look},
                          'parts': {name: {**part, 'keys': keys[name]} for name, part in {**spec.get('parts', {}), **look.get('parts', {})}.items()
                                    if name in keys}}, *at)
        if 'carry' in look:
            self.s['carry'] = look['carry']
        if 'toy' in look:
            self.s.update(round=['toy'], toy=look['toy'], tall=spec['toy'][1], squeeze=look['squeeze'])
        opening = np.multiply(look.get('opening', spec['opening']), self.m) - self.grip
        self.poses = [[0, look.get('from', [0.0] * 6)], *([t, [*turn, *(at if at != 'see' else
                                                      self.eye + view[0] - self.grip - keyed.rotation(turn) @ opening)]]
                                        for t, turn, at, *view in look['poses']), [look['end'], look.get('to', [0.0] * 6)]]
        if 'toss' in look:
            self.s.update(toss=look['toss'], right=True)
        if 'whip' in look:  # sprung about the opening, not the grip: a turn's wobble would swing a far one off the eye
            keys = [[t, [*turn, *view[0]]] for t, turn, _, *view in look['poses']]
            rest = [0, 0, 0, *(self.grip + opening - self.eye)]
            self.poses = [[t, [*pose[:3], *(self.eye + pose[3:] - self.grip - keyed.rotation(pose[:3]) @ opening)]]
                          for t, pose in self.sprung([[0, rest], *keys, [look['end'], rest]], *look['whip'], look['end'])]
        elif 'spring' in look:
            self.poses = self.sprung(self.poses, *look['spring'], look['end'])

    def weapon(self, t):
        """Thrown up (`toss`: from, to, turns, height m, a point of the gun it turns about) it flies free of the hand's own move."""
        if 'toss' not in self.s or not self.s['toss'][0] < t < self.s['toss'][1]:
            return super().weapon(t)
        a, b, turns, height, middle = self.s['toss']
        (turn_a, move_a), (turn_b, move_b), f = super().weapon(a), super().weapon(b), (t - a) / (b - a)
        base, about = keyed.rotation(turn_a + (turn_b - turn_a) * f), np.multiply(middle, self.m) - self.grip
        r = base @ keyed.rotation([360 * turns * f, 0, 0])
        return euler(r), move_a + (move_b - move_a) * f + [0, 4 * height * f * (1 - f), 0] + base @ about - r @ about

    def right(self, t):
        if 'toss' not in self.s:
            return super().right(t)
        out = np.eye(4)
        out[:3, :3] = self.hold['right']
        if self.s['toss'][0] < t < self.s['toss'][1]:  # stays where its own move has it
            (turn, move), (own, at) = self.weapon(t), super().weapon(t)
            out[:3, :3] = keyed.rotation(turn).T @ keyed.rotation(own) @ self.hold['right']
            out[:3, 3] = keyed.rotation(turn).T @ (at - move)
        return out

    def held_toy(self, t):
        """(centre, rotation) of what the left hand brings up; its keys are turn and place in view, face to the player."""
        turn, view = (spline([[k, v[i]] for k, *v in self.s['toy']], t) for i in (0, 1))
        r = self.back(t) @ keyed.rotation(turn)
        return self.from_view(t, view) - r[:, 1] * self.s['tall'] * SQUASH[1] / 2 * -pressed(t, self.s['squeeze']), r  # its foot stays in the hand

    def shown(self, t):
        keys = self.s['toy']
        return self.moved(self.held_toy(t)) if keys[0][0] <= t <= keys[-1][0] else {'hidden': True}

    def carried(self, t):
        """(centre, rotation), gun frame, of what the left hand takes to or from the gun. Keys: time, turn, offset (m, as seen) from
        a point of the gun, or from the eye if that is None; with a fifth, `True`, turned with the gun: it sits in it."""
        keys, back = self.s['carry']['keys'], self.back(t)
        at = [[k, (np.multiply(point, self.m) + back @ np.array(off, float)) if point is not None else self.from_view(t, off)] for k, _, off, point, *_ in keys]
        turns = [(np.eye(3) if seated else back) @ keyed.rotation(turn) for _, turn, _, _, *seated in keys]
        i = int(np.clip(np.searchsorted([k[0] for k in keys], t) - 1, 0, len(keys) - 2))
        f = smooth((t - keys[i][0]) / (keys[i + 1][0] - keys[i][0]))
        step = Rotation.from_matrix(turns[i].T @ turns[i + 1]).as_rotvec()
        return path(at, t) if self.s['carry'].get('stops') else spline(at, t), turns[i] @ Rotation.from_rotvec(step * f).as_matrix()

    def clip(self, *args):
        clip, parts = super().clip(*args)
        if 'carry' in self.s:
            start, stop, points = args[:3]
            channel, keys = self.s['carry'].get('part', 'round'), self.s['carry']['keys']
            seat = np.multiply(self.s['carry'].get('seat', RESTING), self.m)
            points[f'{channel}_carried'] = {'role': 'grip_right', 'offset': vec(seat - self.grip)}

            def at(t):
                if channel == 'round' and not keys[0][0] <= t <= keys[-1][0]:
                    return {'hidden': True}
                centre, r = self.carried(float(np.clip(t, keys[0][0], keys[-1][0])))
                return {'turn': vec(euler(r)), 'move': vec(centre - seat), **({} if channel == 'round' else {'about': f'{channel}_carried'})}

            clip[channel] = [[round(float(t - start), 6), at(t), 'linear'] for t in np.linspace(start, stop, int(round((stop - start) * 60)) + 1)]
            parts[channel] = {'role': 'load_socket' if channel == 'round' else self.s['carry']['role']}
        return clip, parts

    def on(self, what, t):
        if what == 'item':
            keys = self.s['carry']['keys']
            centre, r = self.carried(float(np.clip(t, keys[0][0], keys[-1][0])))
            return self.reach(t, centre + r @ np.array(self.s['carry']['hold'], float), reach=self.s['carry'].get('reach', REACH))
        if what != 'round' or 'toy' not in self.s:
            return super().on(what, t)
        return self.reach(t, self.from_view(t, spline([[k, view] for k, _, view in self.s['toy']], t) + [-0.015, -0.085, 0.01]))  # sat on the hand


class Charger(Look):
    """A bolt rifle loaded from a stripper clip: the left hand brings it (`carry`), thumbs the rounds down (`thumb`: from, to, units)
    and flicks the empty clip off (`flick`). The right hand would do it across the player's view."""

    def __init__(self, spec, look, *at):
        super().__init__(spec, look, *at)
        self.s['charger'] = look['charger']

    def push(self, t):
        a, b, down = self.s['charger']['thumb']
        return down * self.m * smooth((t - a) / (b - a))

    THROW = 0.16  # s the hand has the empty clip before it lets it fly

    def carried(self, t):
        centre, r = super().carried(t)
        s = max(t - self.s['charger']['flick'], 0.0)
        pulled = s ** 2 / (2 * self.THROW) if s < self.THROW else s - self.THROW / 2  # gathers speed in the hand, keeps it in the air
        free = max(s - self.THROW, 0.0)
        return centre + np.array([0.5, 1.0, 0.1]) * pulled - [0, 4.9 * free ** 2, 0], r @ keyed.rotation(np.array([-260, 90, -520]) * free + np.array([0, 0, -160]) * (pulled - free))

    def stack(self, t):
        centre, r = self.carried(min(t, self.s['charger']['flick']))
        return centre + r @ ((ROUNDS - CLIP) * self.m - [0, self.push(t), 0]), r

    def on(self, what, t):
        if what == 'clip':
            centre, r = self.carried(min(t, self.s['charger']['flick'] + self.THROW))
            return self.reach(t, centre + r @ (np.array(self.s['charger']['side'], float) * self.m), reach=self.s['charger']['reach'])
        if what != 'thumb':
            return super().on(what, t)
        centre, r = self.stack(t)
        return self.reach(t, centre + r @ (np.array(self.s['charger']['top'], float) * self.m), reach=self.s['charger']['reach'])

    def clip(self, start, stop, points, *args):
        clip, parts = super().clip(start, stop, points, *args)
        first, done = self.s['carry']['keys'][0][0], self.s['charger']['thumb'][1]
        points['stowed'] = {'role': 'grip_right', 'offset': vec(STOWED * self.m - self.grip)}

        def cover(t):
            if not first <= t < done:
                return {'hidden': True}
            centre, r = self.stack(t)
            return {'turn': vec(euler(r)), 'move': vec(centre - STOWED * self.m), 'about': 'stowed'}

        times = np.linspace(start, stop, int(round((stop - start) * 60)) + 1)
        clip['cover'] = [[round(float(t - start), 6), cover(t), 'linear'] for t in times]
        clip['hammer'] = [[round(float(t - start), 6), {'hidden': True} if t < done else {}, 'linear'] for t in times]  # the chambered round
        return clip, {**parts, 'cover': {'role': 'feed_cover'}, 'hammer': {'role': 'hammer'}}


def obj_toy(file, picture):
    """(corners, normals, uv, picture) of one of NTM's OBJ models, its front (+x) turned to the player."""
    table, corners = {'v': [], 'vt': [], 'vn': []}, []
    for row in (line.split() for line in (NTM / 'models' / file).read_text().splitlines() if line.strip()):
        if row[0] in table:
            table[row[0]].append([float(x) for x in row[1:]])
        elif row[0] == 'f':
            corners += [[int(x) - 1 for x in c.split('/')] for i in range(2, len(row) - 1) for c in (row[1], row[i], row[i + 1])]
    at, uv, normal = (np.array([table[k][c[i]] for c in corners]) for i, k in enumerate(('v', 'vt', 'vn')))
    face = lambda v: np.column_stack((-v[:, 2], v[:, 1], v[:, 0]))  # noqa: E731
    return face(at), face(normal), np.column_stack((uv[:, 0], 1 - uv[:, 1])), picture


def flat_toy(picture, thick=2.5):
    """An item's picture with thickness, as the game draws it in the hand. Mirrored: a canister's spout is then on the right."""
    solid = np.asarray(Image.open(NTM / 'textures' / picture).convert('RGBA'))[..., 3] > 0
    n, at, normal, uv = len(solid), [], [], []

    def quad(corners, facing, st):
        for i in (0, 1, 2, 0, 2, 3):
            at.append(corners[i]), normal.append(facing), uv.append(st[i])

    for y, x in np.argwhere(solid):
        l, r, t, b, z, c = n - x - 1, n - x, n - y, n - y - 1, thick / 2, [((x + 0.5) / n, (y + 0.5) / n)] * 4
        quad([(l, b, z), (r, b, z), (r, t, z), (l, t, z)], (0, 0, 1), c)
        quad([(r, b, -z), (l, b, -z), (l, t, -z), (r, t, -z)], (0, 0, -1), c)
        open_at = lambda v, u: not (0 <= v < n and 0 <= u < n and solid[v, u])  # noqa: E731
        if open_at(y, x + 1):
            quad([(l, b, -z), (l, b, z), (l, t, z), (l, t, -z)], (-1, 0, 0), c)
        if open_at(y, x - 1):
            quad([(r, b, z), (r, b, -z), (r, t, -z), (r, t, z)], (1, 0, 0), c)
        if open_at(y - 1, x):
            quad([(l, t, z), (r, t, z), (r, t, -z), (l, t, -z)], (0, 1, 0), c)
        if open_at(y + 1, x):
            quad([(l, b, -z), (r, b, -z), (r, b, z), (l, b, z)], (0, -1, 0), c)
    return np.array(at, float), np.array(normal, float), np.array(uv, float), picture


TOYS = {
    'chuddie': lambda: obj_toy('mobs/chuddie.obj', 'models/chuddie.png'),  # the infinite battery's figure; its energy ball is a shader, not in here
    'canister': lambda: flat_toy('items/canister_empty.png'),
}


def raised_post(doc, binary, node, above, ahead, top):
    """The front sight's top corners (over `above`, ahead of `ahead`) lifted to `top`: the SPAS-12's folded stock stands higher than NTM's sight."""
    for primitive in doc['meshes'][node['mesh']]['primitives']:
        a = doc['accessors'][primitive['attributes']['POSITION']]
        v = doc['bufferViews'][a['bufferView']]
        start, step = v.get('byteOffset', 0) + a.get('byteOffset', 0), v.get('byteStride', 12)
        at = [struct.unpack_from('<3f', binary, start + i * step) for i in range(a['count'])]
        for i, (x, y, z) in enumerate(at):
            if y > above and z < ahead:
                at[i] = (x, top, z)
                struct.pack_into('<3f', binary, start + i * step, *at[i])
        a['min'], a['max'] = ([f(c) for c in zip(*at)] for f in (min, max))


def looks_model(file, spec, gun_def):
    """What the looks need of a gun whose model is otherwise left alone: a role on the parts they move, and the toy."""
    doc, binary = glb_pivot.load(file)
    nodes = doc['nodes']
    find = lambda name: next((i for i, n in enumerate(nodes) if n.get('name') == name), None)  # noqa: E731
    if find('tau_rotor_pivot') is not None and find('tau_rotor_hand') is None:  # the pivot itself is turned by the charge-up layer
        parent = next(n for n in nodes if find('tau_rotor_pivot') in n.get('children', []))
        parent['children'][parent['children'].index(find('tau_rotor_pivot'))] = len(nodes)
        nodes.append({'name': 'tau_rotor_hand', 'children': [find('tau_rotor_pivot')]})
    for part in spec.get('parts', {}).values():
        nodes[find(part['node'])].setdefault('extras', {})['mineassaultRole'] = part['role']
    if 'post' in spec:
        raised_post(doc, binary, nodes[find(spec['post'][0])], *spec['post'][1:])
        for name in ('ma_sight_front', 'ma_sight_rear', 'ma_cheek'):
            nodes[find(name)]['translation'][1] = spec['post'][-1]
    if any(part['role'] == 'bolt' for part in spec.get('parts', {}).values()) and 'bolt' not in (d := json.loads(gun_def.read_text()))['operations']:
        d['operations'].append('bolt')
        gun_def.write_text(json.dumps(d, indent=2) + '\n')
    if 'toy' in spec and find('ma_held_round') is None:
        kind, height = spec['toy']
        at, normal, uv, picture = TOYS[kind]()
        at = (at - (at.max(0) + at.min(0)) / 2) * height / np.ptp(at[:, 1]) / keyed.metres_per_unit(keyed.load_def(gun_def))
        sheet = f'textures/sketchfab/{kind}.png'  # the pack only takes its own images
        shutil.copy(NTM / 'textures' / picture, PACK / 'assets/wfntm' / sheet)
        doc['images'].append({'uri': f'../{sheet}', 'mimeType': 'image/png', 'extras': {'resourceLocation': f'wfntm:{sheet}'}})
        d = json.loads(gun_def.read_text())
        if 'single_round_load' not in d['operations']:  # what a load socket has to be declared with; the feed stays as it is
            d['operations'].append('single_round_load')
            gun_def.write_text(json.dumps(d, indent=2) + '\n')
        doc['textures'].append({**doc['textures'][0], 'source': len(doc['images']) - 1})
        doc['materials'].append({'name': kind, 'pbrMetallicRoughness': {'baseColorTexture': {'index': len(doc['textures']) - 1}, 'metallicFactor': 0.0, 'roughnessFactor': 1.0},
                                 'alphaMode': 'MASK', 'doubleSided': True})
        doc['meshes'].append({'name': kind, 'primitives': [{'attributes': attributes(doc, binary, {
            'POSITION': at, 'NORMAL': normal, 'TEXCOORD_0': uv}), 'material': len(doc['materials']) - 1}]})
        root = next(n for n in nodes if (n.get('extras') or {}).get('mineassaultRole') == 'root')
        for node in ({'name': 'ma_load_socket', 'extras': {'mineassaultRole': 'load_socket'}},
                     {'name': 'ma_held_round', 'mesh': len(doc['meshes']) - 1, 'extras': {'mineassaultRole': 'held_round'}}):
            nodes.append({**node, 'translation': [float(v) for v in spec['seat']]})
            root['children'].append(len(nodes) - 1)
    glb_pivot.save(file, doc, binary)


def regrip(model, gun_def, spec):
    """`grips` of a gun whose model is otherwise left alone, and the other players' view moved along."""
    if not spec.get('looks_only') or not spec['grips']:
        return
    doc, binary = glb_pivot.load(str(model))
    node = {n.get('name'): n for n in doc['nodes']}
    before = np.array(node['ma_grip_right']['translation'], float)
    for name, at in (*((f'ma_grip_{side}', at) for side, at in spec['grips'].items()), *([('trigger', spec['trigger'])] if 'trigger' in spec else [])):
        node[name]['translation'] = [float(v) for v in at]
    glb_pivot.save(str(model), doc, binary)
    moved, d = np.array(node['ma_grip_right']['translation']) - before, json.loads(gun_def.read_text())
    third = d['display']['thirdPerson']
    third['translate'] = [round(v - o * third['scale'][0] * 0.1, 5) for v, o in zip(third['translate'], (-moved[0], -moved[2], -moved[1]))]
    if 'hip' in spec:
        d.setdefault('pose', {})['hip'] = {'offset': spec['hip']}
    gun_def.write_text(json.dumps(d, indent=2) + '\n')


SQUASH = [0.3, -0.5, 0.3]  # a soft toy pressed flat, at most


def pressed(t, times):
    """How far the toy is squashed at t: shut fast, held, let go with a wobble past its own height."""
    out = 0.0
    for at in times:
        x = t - at
        out += smooth(x / 0.09) if 0 < x <= 0.26 else np.exp(-7 * (x - 0.26)) * np.cos(24 * (x - 0.26)) if x > 0.26 else 0
    return float(np.clip(out, -0.35, 1))


def squeezed(file, times):
    """The toy in a finished clip squashed and let go."""
    doc, binary = glb_pivot.load(file)
    node = next(i for i, n in enumerate(doc['nodes']) if n.get('name') == 'motion_round')
    for clip in doc['animations']:
        channel = next(c for c in clip['channels'] if c['target'] == {'node': node, 'path': 'scale'})
        sampler = clip['samplers'][channel['sampler']]
        t, scale = floats_1(doc, binary, sampler['input']), floats(doc, binary, sampler['output']).copy()
        scale *= 1 + np.outer([pressed(at, times) for at in t], SQUASH)
        view = doc['bufferViews'][doc['accessors'][sampler['output']]['bufferView']]
        start = view.get('byteOffset', 0) + doc['accessors'][sampler['output']].get('byteOffset', 0)
        binary[start:start + scale.nbytes] = scale.astype('<f4').tobytes()
    glb_pivot.save(file, doc, binary)


def stripped(spec):
    """The same moves with a belt still in the gun: `strip` goes in after its `at`."""
    if 'strip' not in spec:
        return spec
    strip = spec['strip']
    late = lambda t: round(t + strip['for'], 3) if t >= strip['at'] else t  # noqa: E731
    keys = lambda rows: [[late(t), *rest] for t, *rest in rows]  # noqa: E731
    return {**spec, 'end': late(spec['end']), 'commit': late(spec['commit']), 'last': [late(t) for t in spec['last']],
            'poses': keys(spec['poses']), 'slide': keys(spec['slide']), 'kick': [late(spec['kick'][0]), spec['kick'][1]],
            'old': {'pull': keys(spec['old']['pull']), 'gone': late(spec['old']['gone'])},
            'parts': {c: {**p, 'keys': keys(p['keys'])} for c, p in spec['parts'].items()},
            'hand': sorted(keys(spec['hand']) + strip['hand'], key=lambda k: k[0]),
            'belt': {**spec['belt'], 'held': [late(t) for t in spec['belt']['held']], 'drawn': strip['drawn']},
            'sounds': sorted([(event, late(t)) for event, t in spec['sounds']] + strip['sounds'], key=lambda one: one[1])}


def timeline(spec, action):
    if action == 'reloadEmpty' and 'rack' in spec:
        return {**spec, **spec['rack']}
    return {'reloadTactical': stripped, 'loadStart': first_mag, 'unload': unload_mag}.get(action, dict)(spec) if 'mag' in spec else spec


def segments(spec):
    """action -> (clip file, from, to, carried round drawn)."""
    if 'hand' not in spec:
        return {}
    if 'each' not in spec:
        return {'reloadEmpty': ('reload_empty', 0, timeline(spec, 'reloadEmpty')['end'], True), 'reloadTactical': ('reload_tactical', 0, timeline(spec, 'reloadTactical')['end'], True)}
    a, b = spec['each']
    return {'loadStart': ('load_start', 0, a, False), 'loadLoop': ('load_loop', a, b, True),
            'loadEnd': ('load_end', b, spec['end'], False)}


def first_mag(spec):
    """The reload of a gun with no magazine in it: the same moves without the ones that take the old one out."""
    cut, taken = spec['first']
    later = lambda keys: [[round(t - cut, 3), *rest] for t, *rest in keys if t >= taken]  # noqa: E731
    before = spec['old']['pull'][0][0] - 0.3
    return {**spec, 'end': spec['end'] - cut, 'commit': spec['commit'] - cut, 'old': {'gone': -1},  # never drawn
            'poses': [k for k in spec['poses'] if k[0] < before] + later(spec['poses']),
            'hand': [k for k in spec['hand'] if k[0] < before] + later(spec['hand']),
            'slide': later(spec['slide']), 'kick': [spec['kick'][0] - cut, spec['kick'][1]],
            **({'hits': [k for k in spec['hits'] if k[0] < before] + later(spec['hits'])} if 'hits' in spec else {}),
            'parts': {c: {**p, 'keys': [k for k in p['keys'] if k[0] < before] + later(p['keys'])} for c, p in spec.get('parts', {}).items()},
            **({'belt': {**spec['belt'], 'held': [round(t - cut, 3) for t in spec['belt']['held']]}} if 'belt' in spec else {}),
            'sounds': [one for one in spec['sounds'] if one[1] < before] + [(event, at - cut) for event, at in spec['sounds'] if at >= taken]}


def unload_mag(spec):
    """The reload without the moves that bring the new one."""
    spec = stripped(spec)
    cut, back = spec['last']
    later = lambda keys: [[round(t - cut, 3), *rest] for t, *rest in keys if t >= back]  # noqa: E731
    gone = spec['old']['gone']
    return {**spec, 'end': spec['end'] - cut, 'slide': [[99, 0]], 'kick': [99, 0],
            **({'hits': [k for k in spec['hits'] if k[0] < gone] + later(spec['hits'])} if 'hits' in spec else {}),
            'parts': {c: {**p, 'keys': [k for k in p['keys'] if k[0] < gone] + later(p['keys'])} for c, p in spec.get('parts', {}).items()},
            **({'belt': {**spec['belt'], 'held': spec['belt']['drawn']}} if 'belt' in spec else {}),
            'poses': [k for k in spec['poses'] if k[0] < gone] + later(spec['poses']),
            'hand': [k for k in spec['hand'] if k[0] < gone] + later(spec['hand']),
            'sounds': [one for one in spec['sounds'] if one[1] < gone] + [(event, at - cut) for event, at in spec['sounds'] if at >= back]}


class Run(Load):
    """The sprint loop, swung about the front handle: about the rear one, behind the eye, the gun leaves the screen."""

    def __init__(self, spec, *at):
        super().__init__({k: v for k, v in spec.items() if k not in ('round', 'old', 'swap', 'mag', 'parts', 'mount')} |
                         {'end': 0.8, 'hand': [[0, 'rest']]}, *at)

    def weapon(self, t):
        a = 2 * np.pi * t / self.s['end']
        turn = np.array(self.s['run']) + [1.2 * np.sin(2 * a), 3 * np.sin(a), 2 * np.sin(a)]
        arm = self.k.roles['grip_left'][:3, 3] - self.grip
        return turn, arm + [0.018 * np.sin(a), 0.012 * np.cos(2 * a) + 0.02, 0] + self.s.get('low', np.zeros(3)) - keyed.rotation(turn) @ arm


def actions(look, spec, looks=()):
    """What a look is played for; one of its own (`inspectUnloaded`) goes before the shared one."""
    every = ('inspect', 'inspectEmpty', *(['inspectUnloaded'] if 'mag' in spec else [])) if look == 'inspect' else (look,)
    return [a for a in every if a == look or a not in looks]


def look_sounds(d, spec, looks):
    gone = tuple(f'{a}.' for look in looks if looks[look]['sounds'] for a in actions(look, spec))
    d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith(gone)}
    for name, look in looks.items():
        for action in actions(name, spec, looks):
            for i, (event, at) in enumerate(look['sounds']):
                d['sounds'][f'{action}.0.{i}'] = {'event': f'wfntm:{event}', 'range': 16, 'delay': at}


def definition(file, spec, moved):
    d = json.loads(file.read_text())
    if 'only' in spec:
        d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith(tuple(f'{a}.' for a in spec['only']))}
        for action, sounds in spec['only'].items():
            for i, (event, at) in enumerate(sounds):
                d['sounds'][f'{action}.0.{i}'] = {'event': f'wfntm:{event}', 'range': 16, 'delay': at}
        file.write_text(json.dumps(d, indent=2) + '\n')
        return
    each = segments(spec)
    if each:
        d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith(('load', 'reload'))}
    look_sounds(d, spec, LOOKS.get(file.stem[4:], {}))
    count = {}
    for action, (_, start, stop, _) in each.items():
        for event, at in timeline(spec, action).get('sounds', ()):
            for name in (action, *(['loadStart'] if action == 'reloadEmpty' and 'internal' in d['feed'] else [])):
                if start <= at < stop:
                    i = count[name] = count.get(name, -1) + 1
                    d['sounds'][f'{name}.0.{i}'] = {
                        'event': f'wfntm:{event}' if '.' in event or '/' in event else f"wfntm:ntm.weapon.{event if event == 'coilgunreload' else f'reload.{event}'}",
                        'range': 16, 'delay': round(at - start, 3)}
    if 'mag' in spec:
        d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith('unload.')}
        for name, i, event, at in ((name, i, *sound) for name, one in (('loadStart', first_mag(spec)), ('unload', unload_mag(spec)))
                                   for i, sound in enumerate(one['sounds'])):
            d['sounds'][f'{name}.0.{i}'] = {'event': f'wfntm:ntm.weapon.reload.{event}', 'range': 16, 'delay': round(at, 3)}
    if 'round' in spec and 'single_round_load' not in d['operations']:
        d['operations'].append('single_round_load')
    if file.stem[4:] in NO_CHAMBER:
        d['action'] = 'open'
    if 'each' in spec:
        d['feed']['internal']['perRound'] = True
    if spec.get('round'):
        d['roundNodes'] = spec.get('rounds') or {n: 0 for n in spec['round']}
    if 'turning' in spec:
        parts = [('', i) for i in range(len(spec['turning']))] + [('held', 0)]
        for shown in [d, *(p for one in d.get('slots', {}).values() for p in one.get('placement', {}).values())]:
            for key in {'hide', 'show'} & shown.keys():  # the other skin's shells, now a node each
                shown[key] = [n for name in shown[key] for n in
                              ([skin_part(name, *p) for p in parts] if name in ('shells_sacred_base', 'shells_sacred') else [name])]
    if 'hip' in spec:
        assert max(map(abs, spec['hip'])) <= 0.1, f'{file.stem}: MineAssault refuses a hip offset over 0.1 m'
        d.setdefault('pose', {})['hip'] = {'offset': spec['hip']}
    if 'dome' in spec:
        d['flash'] = 'none'  # NtmCoilgunClient draws its own
        d['recoil']['feel'] = 0.16  # the heavy slug's physics threw it over backwards
    third = d['display']['thirdPerson']  # the other players' hand stays on the handle too
    third['translate'] = [round(v - o * third['scale'][0] * 0.1, 5) for v, o in
                          zip(third['translate'], (-moved[0], -moved[2], -moved[1]))]
    file.write_text(json.dumps(d, indent=2) + '\n')
    if 'belt' in spec and 'mag' in spec:
        accepts = (d['feed'].get('magazine') or d['feed']['belt'])['accepts']
        d['feed'] = {'belt': {'accepts': accepts}}
        file.write_text(json.dumps(d, indent=2) + '\n')
        for one in accepts:
            mag = PACK / f"mineassault/wfntm/magazines/{one.split(':')[1]}.json"
            m = json.loads(mag.read_text())
            m.update(feed='belt', belt={**belt_models(m['model']), 'pitch': round(spec['belt']['pitch'] * 0.09375 * spec['scale'], 5)})
            mag.write_text(json.dumps(m, indent=2) + '\n')
    elif 'belt' in spec:
        name = f'{file.stem[4:]}_box'
        mag = PACK / f'mineassault/wfntm/magazines/mag/{name}.json'
        m, scale, (x, y, z) = json.loads(mag.read_text()), third['scale'], spec['seat']
        m.update(model=f'wfntm:models/mag_{name}.glb', belt={**belt_models(f'wfntm:models/mag_{name}.glb'), 'pitch': round(0.01 * link_size(file.stem), 5)},
                 display={'thirdPerson': {'translate': [round(h - v * scale[0] * 0.1, 5) for h, v in
                                                        zip((-0.0625, 0.625, 0.0), (-x, -z, -y))],
                                          'rotate': [-90, 0, 180], 'scale': scale},
                          'gui': {'rotate': [-90.0, -45.0, -90.0], 'scale': [0.837] * 3}})
        mag.write_text(json.dumps(m, indent=2) + '\n')


def resize(gun_def, scale):
    """The gun and its magazines drawn ``scale`` instead of the size they have, about the hand."""
    feed = json.loads(gun_def.read_text())['feed']
    mags = (feed.get('magazine') or feed.get('belt') or {}).get('accepts', [])
    for file in (gun_def, *(PACK / f"mineassault/wfntm/magazines/{m.split(':')[1]}.json" for m in mags)):
        d = json.loads(file.read_text())
        third = d['display']['thirdPerson']
        ratio = scale / third['scale'][0]
        third['translate'] = [round(h + (v - h) * ratio, 5) for h, v in zip((-0.0625, 0.625, 0.0), third['translate'])]
        third['scale'] = [scale] * 3
        for other in ('ground', 'frame'):
            if other in d['display']:
                d['display'][other]['scale'] = [round(v * ratio, 5) for v in d['display'][other]['scale']]
        file.write_text(json.dumps(d, indent=2) + '\n')


def carry(file, magazine, name, seat):
    """Hand a mesh of the gun to its magazine, which shares the gun's sheet."""
    doc, binary = glb_pivot.load(file)
    node = next((n for n in doc['nodes'] if n.get('name') == name), None)
    if node is None or 'mesh' not in node:
        return
    gun, (mag, data) = Gltf(file), glb_pivot.load(magazine)
    root = next(n for n in mag['nodes'] if (n.get('extras') or {}).get('mineassaultRole') == 'root')

    def put(values, kind, component, **bounds):
        data.extend(b'\0' * (-len(data) % 4))
        raw = values.astype('<u4' if component == 5125 else '<f4').tobytes()
        mag['bufferViews'].append({'buffer': 0, 'byteOffset': len(data), 'byteLength': len(raw)})
        data.extend(raw)
        mag['accessors'].append({'bufferView': len(mag['bufferViews']) - 1, 'componentType': component, 'count': len(values), 'type': kind, **bounds})
        return len(mag['accessors']) - 1

    primitives = []
    for q in doc['meshes'][node['mesh']]['primitives']:
        attributes = {}
        for key, accessor in q['attributes'].items():
            v = np.asarray(gun.accessor(accessor), 'f4')
            v = v - np.array(seat, 'f4') if key == 'POSITION' else v
            bounds = {'min': v.min(0).tolist(), 'max': v.max(0).tolist()} if key == 'POSITION' else {}
            attributes[key] = put(v, f'VEC{v.shape[1]}', 5126, **bounds)
        out = {'attributes': attributes, 'material': 0}
        if 'indices' in q:
            out['indices'] = put(np.ravel(gun.accessor(q['indices'])), 'SCALAR', 5125)
        primitives.append(out)
    mag['meshes'].append({'name': name, 'primitives': primitives})
    mag['nodes'].append({'name': name, 'mesh': len(mag['meshes']) - 1})
    root['children'].append(len(mag['nodes']) - 1)
    data.extend(b'\0' * (-len(data) % 4))
    mag['buffers'][0]['byteLength'] = len(data)
    del node['mesh']
    glb_pivot.save(magazine, mag, data)
    glb_pivot.save(file, doc, binary)


def build(gun, looks_only=False):
    """`looks_only`: just the clips in LOOKS; the model, hold and reloads stay as they are."""
    spec = GUNS[gun]
    looks_only = looks_only or spec.get('looks_only', False)
    target, gun_def = PACK / f'assets/wfntm/models/gun_{gun}.glb', PACK / f'mineassault/wfntm/guns/gun_{gun}.json'
    own = json.loads(gun_def.read_text())['animationFamily'].split(':')[1]  # shared by the guns that move alike
    out, family = PACK / f'assets/wfntm/models/motions/{own}', PACK / f'mineassault/wfntm/motions/{own}'
    out.mkdir(parents=True, exist_ok=True)

    def right():
        node = next(n for n in glb_pivot.load(str(target))[0]['nodes'] if n.get('name') == 'ma_grip_right')
        return np.array(node['translation'], float)

    if 'scale' in spec and not looks_only:
        resize(gun_def, spec['scale'])
    if 'stance' in spec and (not looks_only or spec.get('looks_only')):
        d = json.loads(gun_def.read_text())
        d.setdefault('pose', {})['hold'] = spec['stance']
        gun_def.write_text(json.dumps(d, indent=2) + '\n')
    before = right()
    if 'carried_by' in spec and not looks_only:
        carry(str(target), str(PACK / f"assets/wfntm/models/{spec['carried_by'][0]}.glb"), *spec['carried_by'][1:])
    if looks_only:
        regrip(target, gun_def, spec)
        looks_model(str(target), {**spec, 'parts': {} if spec.get('looks_only') is None else spec.get('parts', {})}, gun_def)
    else:
        model(str(target), spec)
        own_rounds(str(target), spec.get('rounds') or spec.get('round', ()))
    if 'base' in spec and not looks_only:
        loaded_round(str(target), spec['base'], keyed.metres_per_unit(keyed.load_def(gun_def)))
    if 'thin' in spec and not looks_only:
        single_walls(str(target), *spec['thin'])
    donor = Gltf(PACK / f"assets/wfntm/models/motions/{spec['holding']}.glb" if 'holding' in spec else HOLD)
    hold = {s: donor.nodes[donor.slot(f'contact_grip_{s}')].get('rotation', [0, 0, 0, 1]) for s in ('right', 'left')}
    config = {'gun': {'model': str(target), 'def': str(gun_def)}}
    held = (keyed.Keyed({'keyed': config}), {s: quaternion_matrix(q)[:3, :3] for s, q in hold.items()},
            (json.loads(gun_def.read_text()).get('pose') or {}).get('hold'))
    if held[2] is None and 'butt' not in held[0].roles:
        held = (*held[:2], 'pistol')  # as MineAssault takes it
    load, looks = (Cans if 'cans' in spec else Load)({**spec, 'hand': spec.get('hand', [[0, 'rest']]), 'kick': spec.get('kick', [99, 0])}, *held), []
    # shipped seated and settled, or the round and gun jump as the clip ends
    last = spec.get('each', [0, spec['end']])[1]
    assert 'slide' not in spec or np.allclose(load.round(last)[0], load.mounted(last, load.seat)[0], atol=1e-3) and np.allclose(load.weapon(spec['end']), 0, atol=1e-3)
    if 'each' in spec:  # and every round starts from where the last one left off
        assert np.allclose(load.weapon(spec['each'][0]), load.weapon(last), atol=2e-3)
        assert np.allclose(load.left(spec['each'][0]), load.left(last), atol=2e-3)
    points, orients, clips, each, parts = {}, {}, {'idle': {'end': 0.1}}, {} if looks_only and 'each' not in spec else segments(spec), {}
    for action, (name, start, stop, rounds) in each.items():
        one = load
        if {'reloadTactical': 'strip', 'reloadEmpty': 'rack'}.get(action) in spec:
            looks.append(one := Load(timeline(spec, action), *held))
            assert np.allclose(one.weapon(stop), 0, atol=1e-3)
        clips[name], parts = one.clip(start, stop, points, orients, rounds)
    if 'mag' in spec and not looks_only:
        for name, action, one in (('load_start', 'loadStart', first_mag(spec)), ('unload', 'unload', unload_mag(spec))):
            looks.append(Load(one, *held))
            assert np.allclose(looks[-1].weapon(one['end']), 0, atol=1e-3)
            clips[name], _ = looks[-1].clip(0, one['end'], points, orients, True)
            each[action] = (name,)
    if 'run' in spec and not looks_only:
        looks.append(Run(spec, *held))
        clips['sprint'], _ = looks[-1].clip(0, looks[-1].s['end'], points, orients, False)
        each['sprint'] = ('sprint',)
    for name, look in LOOKS.get(gun, {}).items():
        if look.get('into'):  # ends where the round after round begins
            look = {**look, 'to': [*np.ravel(load.weapon(spec['each'][0]))]}
        looks.append((Charger if 'charger' in look else Look)(spec, look, *held))
        assert np.allclose(np.ravel(looks[-1].weapon(look['end'])), look.get('to', 0), atol=1e-3)
        clips[name], moving = looks[-1].clip(0, look['end'], points, orients, 'toy' in look)
        parts = {**parts, **moving}
        for action in actions(name, spec, LOOKS[gun]):
            file = {'modeSwitch': 'mode_switch', 'idleEmpty': 'idle_empty', 'inspectEmpty': 'inspect_empty', 'inspectUnloaded': 'inspect_unloaded',
                    'reloadTactical': 'reload_tactical', 'reloadEmpty': 'reload_empty', 'loadStart': 'load_start', 'loadStartEmpty': 'load_start_empty', 'loadEnd': 'load_end'}.get(action, name)
            clips[file], each[action] = clips[name], (file,)
    for name in {clip[0] for clip in each.values()} if 'round' in parts else ():  # or it lies in its seat through every move that never touches it
        clips[name].setdefault('round', [[0.0, {'hidden': True}], [clips[name]['end'], {'hidden': True}]])
    each = {a: clip for a, clip in each.items() if a in spec.get('only', each)}
    contacts = {'round': 'load_socket', 'magazine': 'mag_socket'}
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        keyed.build({
            'motion': {'pack': str(tmp), 'family': f'wfntm:{own}'}, 'realLengthM': 1.0,
            'source': {'model': str(tmp / 'source.glb'), 'def': str(tmp / 'source.json'), 'forward': '-Z', 'up': '+Y',
                       'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                       'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'},
                       'contacts': {'grip_right': {'hand': 'hand_right'}, 'grip_left': {'hand': 'hand_left'},
                                    **{role: {'node': role} for c, role in contacts.items() if c in parts}},
                       'parts': {c: {'node': c, 'origin': 'mag_socket'} if c == 'magazine' else c for c in parts}},
            'actions': {a: [{'clip': c, 'start': 0.0, 'end': clips[c]['end']}] for a, (c, *_) in each.items()},
            'keyed': {**config, 'hold': hold, 'parts': parts, 'points': points, 'orient': orients, 'clips': clips}})
        for name, *_ in each.values():
            shutil.copy(tmp / f'assets/wfntm/models/motions/{own}/{name}.glb', out / f'{name}.glb')
            if 'squeeze' in LOOKS.get(gun, {}).get(name.removesuffix('_empty'), {}):
                squeezed(str(out / f'{name}.glb'), LOOKS[gun][name.removesuffix('_empty')]['squeeze'])
    for action, (name, *_) in each.items():
        d = {'family': f'wfntm:{own}', 'action': action, 'model': f'wfntm:models/motions/{own}/{name}.glb', 'clip': action,
             'start': 0.0, 'end': clips[name]['end'], 'speed': 1.0}
        if action == 'takedown':
            d['reverse'] = True
        if 'commit' in spec and action.startswith('reload'):
            d['commit'] = timeline(spec, action)['commit']  # the full drum counts from here
        if action.startswith('reload') and ('belt' in spec or 'mag' in spec):
            d['swap'] = timeline(spec, action)['old']['gone']  # and shows from here, out of view
        if 'belt' in spec and action.startswith(('reload', 'load', 'unload')):
            b = timeline(spec, action)['belt']
            d['belt'] = {k: b[k] for k in ('held', 'drawn') if k in b and (k == 'held' or action.startswith('reload'))}
        (family / f'{name}.json').write_text(json.dumps(d, indent=2) + '\n')
    if 'draw' in each and 'takedown' not in each and (away := family / 'takedown.json').exists():  # the draw run backwards
        away.write_text(json.dumps({**json.loads((family / 'draw.json').read_text()), 'action': 'takedown', 'reverse': True}, indent=2) + '\n')
    if looks_only:
        d = json.loads(gun_def.read_text())
        look_sounds(d, spec, LOOKS[gun])
        gun_def.write_text(json.dumps(d, indent=2) + '\n')
        if 'each' in spec:
            definition(gun_def, spec, np.zeros(3))
        for one in looks:
            loose = one.loose_arms()
            print(gun, one.s['end'], f'ARM END ON SCREEN {loose}' if loose else '')
        return
    if 'each' in spec:  # the whole-load clips these replace
        for name in CLIPS:
            (family / f'{name}.json').unlink(missing_ok=True)
            (out / f'{name}.glb').unlink(missing_ok=True)
    elif 'hand' in spec and 'mag' not in spec and (family / 'load_start.json').exists():
        d = json.loads((family / 'load_start.json').read_text())
        d['end'] = spec['end']
        (family / 'load_start.json').write_text(json.dumps(d, indent=2) + '\n')
    definition(gun_def, spec, right() - before)
    for one in [load] * ('hand' in spec) + looks:
        loose = one.loose_arms()
        print(gun, one.s['end'], f'ARM END ON SCREEN {loose}' if loose else '')


if __name__ == '__main__':
    looks_only = '--looks' in sys.argv
    for name in [a for a in sys.argv[1:] if a != '--looks'] or GUNS:
        build(name, looks_only)
        sound_check.fix([name])
    rig_standard.standard()
