#!/usr/bin/env python3
"""Reloads for the guns whose NTM clip moved only the gun (launchers, miniguns, Shredder, coilgun): NTM's own rockets, drum,
box and shell go in from the end NTM feeds,
on its timeline, carried by the left hand. The gun leaves the shoulder and tips its loading end into view, the round
comes up from the pouch, lines up, slides home, the palm seats it. While empty the gun shows no round.
Rerun after ntm_gun_pack.py.

Positions: model units in the gun's frame (x right, y up, +z back); `view`: metres from the eye (x right, y up, -z ahead).
"""
import json
import shutil
import sys
import tempfile
from pathlib import Path

import numpy as np
from PIL import Image
from scipy.interpolate import PchipInterpolator

import glb_pivot
import ntm_gun_pack as ntm
from lever_reload import PACK, euler
from mas36_load import path, smooth
from pepperbox_reload import keyed, Gltf, vec
from malib.gltf import quaternion_matrix

NTM = PACK.parents[5] / 'NTM-Continuum/src/main/resources/assets/hbm'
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
CLIPS = ('reload_empty', 'reload_tactical')
NTM = PACK.parents[5] / 'NTM-Continuum/src/main/resources/assets/hbm'
COIL = 'coil_parts'  # the coilgun's breech, cradle and ball, which NTM's model does not have
COIL_CELLS = {'dark': (34, 33, 38), 'steel': (92, 92, 100), 'light': (150, 148, 150), 'stud': (255, 205, 40), 'green': (120, 255, 60)}

# opening = the end the round enters; poses = t, turn (deg: + muzzle up, left, top left), opening in view (m)
# slide = t, distance still to go (units, back along the bore); grab = t, where along the round the hand holds (z units)
# hold = side the fingers close on (units off the round's axis); kick = the seating's push on the gun (t, m)
# sounds = event, delay: the seating less the time the file takes to peak
# float = t, how far (units) a round let go in the air rises; spin = its turn meanwhile
# butt = where the gun rests on the shoulder (a launcher's pad, not the tube's tail: with the tail there the grips are out
# of reach and the shoulders get dragged into view); grips = its handles; hip = the whole hold moved (m)
# around = where the opening passes on its way from behind the head and back (view, m)
# hand = t, what the left hand is on; parts = node -> its role and t, turn (deg) about `about`, move (units)
RESTING = [0, 0, 0]
CHUTE = ([-2.9, -2.6, 3.05], [-1.49, 1.32, 3.95])  # the miniguns' painted belt, corners of its box (units)
GUNS = {
    'panzerschreck': {
        'grips': {'right': [0, -1.18, 1.9], 'left': [0, -1.1, -0.95]}, 'butt': [0, -1.0, 4.3], 'around': [0.30, -0.42, -0.14],
        'end': 2.5, 'round': ['rocket'], 'seat': [0, 0, 3.44], 'opening': [0, 0, 7.0],
        'poses': [[0.62, [-52, -34, 10], [-0.06, -0.20, -0.52]], [1.6, [-56, -30, 7], [-0.05, -0.22, -0.52]]],
        'slide': [[0.95, 5.9], [1.05, 4.6], [1.5, 0]], 'grab': [[0, 4.0], [1.05, 4.6], [1.4, 6.6]],
        'hold': [-0.15, 0.05], 'kick': [1.5, 0.018],
        'hand': [[0.05, 'rest'], [0.48, 'round'], [1.58, 'round'], [2.4, 'rest']],
        'sounds': [('insertrocket', 1.12)]},
    'stinger': {  # muzzle loaded: tail first, the hand by the nose
        'grips': {'right': [0, 2.25, -3.8], 'left': [0, 1.55, -5.7]}, 'butt': [0, 2.6, 1.0],
        'end': 2.5, 'round': ['rocket'], 'flip': True, 'seat': [0, 3.5, -6.44], 'opening': [0, 3.5, -10.38],
        'poses': [[0.62, [56, 22, -12], [-0.05, -0.21, -0.54]], [1.6, [59, 18, -9], [-0.04, -0.23, -0.54]]],
        'slide': [[0.95, -8.0], [1.05, -7.0], [1.5, 0]], 'grab': [[0, -5.6], [1.05, -5.9], [1.4, -9.6]],
        'hold': [-0.44, 0], 'kick': [1.5, -0.018],
        'hand': [[0.05, 'rest'], [0.48, 'round'], [1.58, 'round'], [2.4, 'rest']],
        'sounds': [('insertrocket', 1.12)], 'thin': ['stinger', [-0.78, 4.09, -9.43], [0.78, 5.54, -6.66]]},  # the antenna cage
    'quadro': {  # one rocket at a time, each to the next of the four tubes
        'grips': {'right': [0, 0.25, -0.1], 'left': [0, 0.25, -1.0]}, 'butt': [0, 0.7, 1.7], 'around': [0.30, -0.42, -0.14],
        'end': 2.4, 'each': [0.75, 1.75], 'round': ['rockets'], 'seat': [0, 1.0, 0.05], 'opening': [0, 1.0, 2.0],
        'turning': [([-0.1, 1.09, -9], [0.1, 1.3, 9]), ([-0.3, 0.9, -9], [-0.09, 1.1, 9]),
                    ([-0.1, 0.7, -9], [0.1, 0.91, 9]), ([0.09, 0.9, -9], [0.3, 1.1, 9])],
        'rounds': {f'rockets{i}': i - 1 for i in range(1, 5)},
        'poses': [[0.7, [-52, -24, 8], [-0.04, -0.20, -0.58]], [1.8, [-52, -24, 8], [-0.04, -0.20, -0.58]]],
        'slide': [[1.12, 2.6], [1.2, 2.2], [1.45, 0]], 'grab': [[1.12, 0.3], [1.4, 1.0]], 'fetch': 0.37,
        'hold': [0.08, 0.05], 'kick': [1.4, 0.01],
        'hand': [[0.05, 'rest'], [0.6, 'pouch'], [0.75, 'pouch'], [0.76, 'round'], [1.48, 'round'], [1.74, 'pouch'],
                 [1.8, 'pouch'], [2.32, 'rest']],
        'sounds': [('insertcanister', 1.17)]},
    'fliegerfaust': {  # nine rockets on a drum clipped to the back: the spent one comes off, a full one goes on
        'grips': {'right': [1.4, 0, 1.15], 'left': [-0.98, 0, -3.5]}, 'butt': [0, -0.5, 5.0], 'around': [0.30, -0.42, -0.14],
        'end': 4.25, 'round': ['drum', *(f'rocket{i}' for i in range(1, 10))], 'seat': [0, 0, 6.8],
        'rounds': {f'rocket{i}': i - 1 for i in range(1, 10)}, 'opening': [0, 0, 6.0],
        'poses': [[0.75, [-40, -24, 8], [-0.05, -0.17, -0.48]], [2.0, [-44, -28, 11], [-0.04, -0.19, -0.49]],
                  [3.35, [-46, -24, 7], [-0.04, -0.19, -0.48]]],
        'old': {'pull': [[1.0, 0], [1.35, 1.6]], 'gone': 1.9},
        'slide': [[2.65, 2.4], [2.8, 1.9], [3.2, 0]], 'grab': [[0, 7.2]], 'hold': [-0.3, 0.05], 'kick': [3.2, 0.018],
        'hand': [[0.1, 'rest'], [0.9, 'old'], [1.9, 'old'], [2.2, 'round'], [3.3, 'round'], [4.1, 'rest']],
        'sounds': [('boltopen', 0.98), ('insertcanister', 2.92), ('boltclose', 3.16)]},
    'missile_launcher': {  # the front swings down with its tube, the missile drops in from above, the hand swings it shut
        'grips': {'right': [1.36, 1.9, 0.4], 'left': [-1.6, 0, -4.85]}, 'butt': [0, 0.2, 3.8],
        'end': 2.55, 'round': ['missile'], 'seat': [0, 1.0, -4.69], 'opening': [0, 0.25, -2.44],
        'poses': [[0.3, [2, 38, -4], [0.08, -0.17, -0.5]], [0.62, [14, 58, -8], [0.1, -0.1, -0.42]],
                  [1.1, [10, 60, -10], [0.11, -0.09, -0.42]], [1.55, [3, 56, -5], [0.1, -0.13, -0.42]],
                  [1.8, [5, 55, -4], [0.1, -0.125, -0.42]], [2.12, [18, 36, 3], [0.06, -0.13, -0.5]]],
        'slide': [[1.0, 5.2], [1.1, 4.6], [1.5, 0]], 'grab': [[0, -5.2], [1.1, -4.8], [1.45, -2.0]],
        'hold': [-0.44, 0], 'kick': [2.2, 0.02], 'mount': 'cover',
        # side-on, the far side's bar is out of reach but through the housing: the hand goes over it to the pipe on this side
        'pipe': [-1.0, 0.49, 1.3], 'lift': 1.7, 'right': [[0.04, 0], [0.42, 1], [2.02, 1], [2.45, 0]],
        'parts': {'cover': {'node': 'front', 'role': 'feed_cover', 'about': [0, 0.25, -1.6875],
                            'keys': [[0.22, RESTING, RESTING], [0.62, [-90, 0, 0], RESTING],
                                     [1.75, [-90, 0, 0], RESTING], [2.15, RESTING, RESTING]]},
                  'chamber': {'node': 'chamber', 'role': 'chamber', 'about': [0, 0.25, -1.6875],
                              'keys': [[0.05, RESTING, RESTING], [0.22, RESTING, [0, 0, -1.5]],
                                       [0.62, [-90, 0, 0], [0, 0, -1.5]], [1.75, [-90, 0, 0], [0, 0, -1.5]],
                                       [2.15, RESTING, [0, 0, -1.5]], [2.28, RESTING, RESTING]]}},
        'hand': [[0.45, 'rest'], [0.62, 'round'], [1.54, 'round'], [1.8, 'rest']],
        'sounds': [('boltopen', 0.08), ('insertcanister', 1.22), ('boltclose', 2.11)]},
    'folly': {  # NTM's breech: the ring unscrews, the block drops clear, and goes back once the shell is in
        'grips': {'right': [0, -0.79, 2.8], 'left': [-2.06, -0.2, 2.0]}, 'butt': [0, -0.2, 6.8], 'hip': [-0.01, 0.04, 0],
        'aim': [2.75, 4.6, 1.0], 'run': [-8, 10, 6], 'low': [0.03, -0.15, -0.06],  # through the square window on its left, not over the tube
        'around': [0.30, -0.42, -0.14],
        'end': 8.0, 'round': ['shell'], 'seat': [0, 1.0, 1.5], 'opening': [0, 1.0, 4.0],
        'poses': [[1.0, [-34, -22, 8], [-0.03, -0.18, -0.56]], [3.2, [-40, -26, 11], [-0.02, -0.21, -0.57]],
                  [5.0, [-42, -24, 7], [-0.02, -0.21, -0.56]], [6.9, [-34, -20, 8], [-0.03, -0.19, -0.56]]],
        'slide': [[3.95, 5.0], [4.15, 4.2], [4.75, 0]], 'grab': [[0, 2.2], [4.15, 2.4], [4.7, 3.6]],
        'hold': [-0.75, 0], 'kick': [4.75, 0.022], 'fetch': 0.6,
        'parts': {'cover': {'node': 'cog', 'role': 'feed_cover', 'about': [0, 1.0, 4.0],
                            'keys': [[1.0, RESTING, RESTING], [2.0, [0, 0, 135], [0, 0, 0.5]],
                                     [2.9, [0, 0, 135], [0, -4, 0.5]], [5.2, [0, 0, 135], [0, -4, 0.5]],
                                     [6.0, [0, 0, 135], [0, 0, 0.5]], [6.9, RESTING, RESTING]]},
                  'bolt': {'node': 'bolt', 'role': 'bolt', 'about': [0, 1.0, 4.0],
                           'keys': [[1.0, RESTING, RESTING], [2.0, RESTING, [0, 0, 0.5]], [2.9, RESTING, [0, -4, 0.5]],
                                    [5.2, RESTING, [0, -4, 0.5]], [6.0, RESTING, [0, 0, 0.5]], [6.9, RESTING, RESTING]]}},
        'work': [-0.85, 1.85, 4.0],
        'hand': [[0.2, 'rest'], [0.95, 'work'], [2.9, 'work'], [3.4, 'round'], [4.83, 'round'], [5.2, 'work'],
                 [6.95, 'work'], [7.8, 'rest']],
        'sounds': [('screw', 1.0), ('insertrocket', 4.37), ('screw', 6.0)]},
    'autoshotgun_shredder': {  # the drum drops out below, a full one goes up
        'grips': {'right': [0, -1.2, 4.25], 'left': [0, -0.9, -2.6]},
        'end': 2.6, 'swap': ['magazine', 'shells'], 'seat': [0, -1.0, 0.44], 'opening': [0, 0.6, 0.44], 'axis': [0, -1, 0],
        'poses': [[0.5, [16, 20, -34], [0.05, -0.10, -0.46]], [1.3, [20, 16, -38], [0.06, -0.08, -0.46]],
                  [1.85, [17, 18, -34], [0.05, -0.10, -0.45]]],
        'old': {'pull': [[0.5, 0], [0.72, 1.8]], 'gone': 1.05}, 'fetch': 0.42,
        'slide': [[1.5, 2.4], [1.6, 2.0], [1.82, 0]], 'grab': [[0, 0.44]], 'hold': [-1.9, -1.5], 'kick': [1.82, 0.012],
        'hand': [[0.05, 'rest'], [0.45, 'old'], [1.02, 'old'], [1.12, 'round'], [1.92, 'round'], [2.45, 'rest']],
        'sounds': [('magremove', 0.38), ('maginsert', 1.71)]},
    # the box under the receiver is swapped, its belt drawn up and laid in the feed, then the barrels spin up as NTM's do
    **{gun: {
        'grips': {'right': [0, 3.5, 9.4], 'left': [-3.3, 0, 1.8]}, 'hip': [0, 0.02, -0.1],
        'end': 3.6, 'swap': ['ma_box'], 'split': ['gun', [-1.5, -4, 2.75], [1.5, -2, 5.25]], 'axis': [0, -1, 0],
        'belt': {'chute': CHUTE, 'feed': [-1.95, 1.15, 3.5], 'mouth': [-1.5, -2.37, 3.5], 'held': [2.3, 2.85], 'drawn': [0.25, 0.6],
                 'guides': [[-2.69, 0.44, 3.5], [-2.69, -1.69, 3.5]]},
        'seat': [0, -3, 4], 'opening': [0, -2, 4],
        'poses': [[0.55, [6, 42, -36], [-0.06, -0.275, -0.57]], [1.4, [9, 38, -40], [-0.05, -0.26, -0.57]],
                  [1.95, [7, 40, -36], [-0.06, -0.275, -0.56]], [2.85, [4, 40, -18], [-0.04, -0.285, -0.55]]],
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
        'poses': [[0.55, [6, 42, -36], [-0.06, -0.275, -0.57]], [1.4, [9, 38, -40], [-0.05, -0.26, -0.57]],
                  [1.95, [7, 40, -36], [-0.06, -0.275, -0.56]]],
        'old': {'pull': [[0.6, 0], [0.8, 2.2]], 'gone': 1.12}, 'fetch': 0.42,
        'slide': [[1.55, 2.8], [1.65, 2.3], [1.9, 0]], 'grab': [[0, 4]], 'hold': [-1.2, -0.8], 'kick': [1.9, 0.01],
        'parts': {'chamber': {'node': 'chamber', 'role': 'chamber', 'about': [0, 0, 0],
                              'keys': [[2.0, RESTING, RESTING], [2.75, [0, 0, 180], RESTING]]}},
        'hand': [[0.05, 'rest'], [0.55, 'old'], [1.1, 'old'], [1.17, 'round'], [2.0, 'round'], [2.6, 'rest']],
        'sounds': [('magremove', 0.45), ('maginsert', 1.79), ('revolverspin', 2.0)]},
    # carried by its two wooden handles, one behind and one in front; the drum is as long as an arm and drops out below.
    # The front handle is within reach only with the gun home, so the hand leaves it first and takes it last
    'mk108': {
        'grips': {'right': [0, 1.87, 5.8], 'left': [-0.45, 1.35, 0]}, 'butt': [0, 1.07, 8.6], 'hip': [-0.02, 0.03, -0.06],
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
        'poses': [[0.42, [5, 14, -14], [0.22, -0.35, -0.49]], [1.05, [9, 31, -37], [0.18, -0.285, -0.54]], [1.5, [10, 34, -41], [0.17, -0.27, -0.54]],
                  [2.3, [12, 30, -37], [0.18, -0.28, -0.54]], [3.15, [10, 34, -42], [0.17, -0.265, -0.54]], [4.12, [12, 31, -36], [0.175, -0.27, -0.54]],
                  [4.9, [8, 22, -24], [0.2, -0.31, -0.52]], [5.33, [6, 18, -19], [0.21, -0.335, -0.505]]],
        'old': {'pull': [[1.25, 0], [1.65, 1.4]], 'gone': 2.1}, 'fetch': 0.68,
        'slide': [[2.65, 2.0], [2.8, 1.6], [3.2, 0]], 'grab': [[0, 4.2]], 'hold': [-1.7, -1.35], 'kick': [3.2, 0.014],
        'hand': [[0.02, 'rest'], [0.38, 'lid'], [0.8, 'lid'], [1.12, 'old'], [2.0, 'old'], [2.14, 'round'], [3.28, 'round'], [3.5, 'mouth'], [3.58, 'mouth'],
                 [4.14, 'pull'], [4.2, 'pull'], [4.67, 'feed'], [4.77, 'feed'], [5.03, 'lid'], [5.35, 'lid'], [5.85, 'rest']],
        'sounds': [('revolverclose', 0.45), ('magremove', 1.23), ('maginsert', 3.1), ('magsmallremove', 3.66), ('magsmallinsert', 4.65), ('revolverclose', 5.27)]},
    'bolter': {  # the magazine drops out of the well below, a full one goes up
        'grips': {'right': [0, 0.95, 1.95], 'left': [0, 0.6, -0.95]}, 'trigger': [0, 1.15, 1.5], 'butt': [0, 1.5, 5.95], 'hip': [0.02, 0.0, -0.09],
        'scale': 1.15,
        'aim': [0.3, 5.2],
        'end': 2.4, 'mag': True, 'first': [0.5, 0.96], 'last': [0.75, 1.7], 'commit': 1.62,
        'seat': [0, 1.75, 0.12], 'opening': [0, 1.75, 0.12], 'axis': [0, -1, 0],
        'poses': [[0.4, [12, 16, -24], [0.12, -0.11, -0.62]], [0.8, [16, 20, -30], [0.11, -0.08, -0.63]],
                  [1.2, [14, 17, -26], [0.11, -0.095, -0.63]], [1.6, [17, 20, -30], [0.11, -0.08, -0.63]],
                  [1.88, [9, 12, -18], [0.12, -0.13, -0.6]]],
        'old': {'pull': [[0.45, 0], [0.68, 2.2]], 'gone': 0.95}, 'fetch': 0.45,
        'slide': [[1.22, 2.6], [1.34, 2.1], [1.6, 0]], 'grab': [[0, 0.3]], 'hold': [-0.4, -2.3], 'kick': [1.6, 0.012],
        'hand': [[0.05, 'rest'], [0.4, 'old'], [0.9, 'old'], [1.0, 'round'], [1.68, 'round'], [2.15, 'rest']],
        'sounds': [('magremove', 0.43), ('maginsert', 1.5)]},
    'coilgun': {  # Deep Rock Galactic's coil gun: the rear cap drops open, the ball is let go over the cradle, floats, snaps in
        'grips': {'right': [0, -0.37, 1.27], 'left': [0, -0.33, -1.01]}, 'hip': [0, 0, 0.03],
        'end': 2.1, 'round': [], 'dome': 1.69, 'seat': [0, 0.645, 1.42], 'opening': [0, 0.645, 1.7],
        'poses': [[0.32, [17, 20, 2], [0.06, -0.115, -0.34]], [0.62, [21, 23, 4], [0.03, -0.075, -0.32]],
                  [0.95, [24, 14, 10], [0.02, -0.07, -0.32]], [1.25, [17, 27, -8], [0.0, -0.085, -0.32]],
                  [1.47, [13, 22, -2], [0.03, -0.12, -0.32]], [1.7, [26, 17, 4], [0.05, -0.09, -0.32]]],
        'slide': [[0.92, 0.68], [1.02, 0.54], [1.44, 0.54], [1.58, 0]], 'grab': [[0, 1.44]], 'hold': [-0.19, 0.0], 'pouch': [-0.42, -0.42, -0.3],
        'float': [[1.04, 0], [1.27, 0.24], [1.45, 0]], 'spin': [40, 120, 0], 'kick': [1.58, 0.012], 'fetch': 0.38,
        'parts': {'cover': {'node': 'coil_cap', 'role': 'feed_cover', 'about': [0, 0.285, 1.7],
                            'keys': [[0.4, RESTING, RESTING], [0.58, [109, 0, 0], RESTING], [0.7, [97, 0, 0], RESTING],
                                     [0.82, [100, 0, 0], RESTING], [1.43, [100, 0, 0], RESTING], [1.58, RESTING, RESTING]]}},
        'hand': [[0.03, 'rest'], [0.5, 'round'], [1.04, 'round'], [1.36, 'pouch'], [1.42, 'pouch'], [2.0, 'rest']],
        'sounds': [('coilgunreload', 1.0)]},
}


def forearm(point, joint, pole):
    """MineAssault's arm with its fingers on `point`: (direction elbow -> hand, shoulder it ends up at), view space."""
    y = np.subtract(point, joint)
    y /= np.linalg.norm(y)
    for _ in range(12):
        wrist = point - REACH * y
        line = wrist - joint
        far = np.linalg.norm(line)
        line /= far
        reach = float(np.clip(far, LOWER - UPPER + 1e-3, (UPPER + LOWER) * STRAIGHT))
        along = (UPPER ** 2 - LOWER ** 2 + reach ** 2) / (2 * reach)
        out = pole - np.dot(pole, line) * line
        elbow = wrist - reach * line + along * line + np.sqrt(max(UPPER ** 2 - along ** 2, 0)) * out / np.linalg.norm(out)
        y = (wrist - elbow) / np.linalg.norm(wrist - elbow)
    return y, wrist - reach * line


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


def split(doc, binary, mesh, lo, hi):
    """Moves the triangles inside a box out of a mesh into a mesh of their own."""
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
    inside = ((corners >= np.array(lo) - 1e-3) & (corners <= np.array(hi) + 1e-3)).all((1, 2))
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
    if 'mount' in spec:  # what is loaded swings with it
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
        mesh, tubes = nodes[slot[spec['round'][0]]].pop('mesh'), []
        for i, (lo, hi) in enumerate(spec['turning']):
            tubes.append(add(root, name=f'{spec["round"][0]}{i + 1}', mesh=split(doc, binary, mesh, lo, hi) if i < len(spec['turning']) - 1 else mesh))
        add(root, name='ma_load_socket', translation=[float(v) for v in spec['seat']],
            extras={'mineassaultRole': 'load_socket'})
        held = add(root, name='ma_held_round', translation=[float(v) for v in spec['seat']],
                   extras={'mineassaultRole': 'held_round'})
        drum = add(held, name='ma_tube_turn', extras={'mineassaultRole': 'cylinder', 'mineassaultIndex': 90})
        add(drum, name='held_rocket', mesh=nodes[tubes[0]]['mesh'], translation=[-float(v) for v in spec['seat']])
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
                                                                 *spec['split'][1:]))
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
        add(held, name=f'held_{name}', mesh=nodes[slot[name]]['mesh'], **turned,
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
            'poses': [[0.7, [14, 22, 20], [-0.05, -0.02, -0.17]], [1.7, [17, 25, 25], [-0.05, -0.01, -0.18]],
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
LOOKS['missile_launcher_laser'] = LOOKS['missile_launcher']
GUNS['missile_launcher_laser'] = {k: GUNS['missile_launcher'][k] for k in  # fed from the inventory: no reload to load by hand
                                  ('grips', 'butt', 'end', 'seat', 'opening', 'poses', 'mount', 'parts', 'pipe', 'lift')}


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
    assert (inside & outward).sum() == (inside & ~outward).sum() > 0, f'{name}: not every wall there is doubled'
    kept = faces[~inside | outward].astype(index.dtype).tobytes()
    binary[start:start + len(kept)] = kept
    accessor['count'] = len(kept) // index.dtype.itemsize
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
            keys.append([t, [*turn, *(self.eye + view - self.grip - keyed.rotation(turn) @ opening)]])
        self.poses = keys + [[spec['end'], [0.0] * 6]]
        if 'around' in spec:  # the tail passes low on the right of the head, not through it
            first, last = spec['poses'][0], spec['poses'][-1]
            for at, near in ((first[0] * 0.5, first), (last[0] + (spec['end'] - last[0]) * 0.55, last)):
                turn = np.multiply(near[1], 0.5)
                self.poses.append([at, [*turn, *(self.eye + spec['around'] - self.grip - keyed.rotation(turn) @ opening)]])
            self.poses.sort(key=lambda key: key[0])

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
        wind = np.sin(np.pi * np.clip(t / 0.26, 0, 1)) ** 2  # MineAssault's clips all dip into the move first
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
        turn, move = path([[k, r] for k, r, _ in keys], t), path([[k, v] for k, _, v in keys], t)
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

    def round(self, t):
        """(centre, rotation) of the carried round, gun frame."""
        slide, fetch = self.s['slide'], self.s.get('fetch', FETCH)
        start = slide[0][0]
        lined, r = self.mounted(t, self.seat + self.axis * float(spline(slide, max(t, start))) * self.m)
        f = smooth((t - start + fetch) / fetch)
        if 'float' in self.s:
            lined = lined + [0, float(spline(self.s['float'], t)) * self.m, 0]
        if f >= 1:
            return lined, r
        pouch = self.pouch(t)
        # over the opening's rim, not straight across it
        over = r @ self.axis * np.sign(slide[0][1]) * 0.05 * np.sin(np.pi * f)
        return pouch + (lined - pouch) * f + over, r @ keyed.rotation((1 - f) * np.array(POUCH_TURN))

    def old(self, t):
        """(centre, rotation) of the spent drum or box: drawn off, then down to the pouch."""
        pull = self.s['old']['pull']
        off = self.seat + self.axis * float(spline(pull, t)) * self.m
        f = smooth((t - pull[-1][0] + 0.08) / (self.s['old']['gone'] - pull[-1][0] + 0.08))
        return off + (self.pouch(t) - off) * f, keyed.rotation(f * np.array(POUCH_TURN))

    def held(self, t, at):
        """Left hand on something carried."""
        centre, r = at
        local = np.array([*self.s['hold'], float(spline(self.s['grab'], t)) if len(self.s['grab']) > 1
                          else self.s['grab'][0][1]]) * self.m - [0, 0, self.seat[2]]
        return self.reach(t, centre + r @ local)

    def view(self, t, point):
        """A gun frame point -> metres from the eye."""
        turn, move = self.weapon(t)
        return keyed.rotation(turn) @ (point - self.grip) + move + self.grip - self.eye

    def reach(self, t, point, side='left'):
        """A hand with its fingers on `point` (gun frame), the forearm as the game's own arm brings it there."""
        y = self.back(t) @ forearm(self.view(t, point), self.joints[side], np.array(POLES[side]))[0]
        x = np.cross(self.back(t) @ [0, 1.0, 0], y)
        x /= np.linalg.norm(x)
        out = np.eye(4)
        out[:3, :3] = np.column_stack((x, y, np.cross(x, y)))
        out[:3, 3] = point - REACH * y - self.grip
        return out

    def loose_arms(self):
        """(t, side) where an arm is stretched so far that its shoulder end shows on screen."""
        out = []
        for t in np.linspace(0, self.s['end'], 60):
            for side, frame in (('right', (self.right(t)[:3, 3] if 'right' in self.s else 0) + self.grip), ('left', self.left(t)[:3, 3] + self.grip)):
                wrist = self.view(t, frame)
                line = wrist - self.joints[side]
                x, y, z = wrist - line / np.linalg.norm(line) * min(np.linalg.norm(line), (UPPER + LOWER) * STRAIGHT)
                if z < -0.05 and abs(y) < -z * 0.7 + 0.06 and abs(x) < -z * 0.7 * 16 / 9 + 0.06:
                    out.append((round(float(t), 2), side))
        return out

    def on(self, what, t):
        if what == 'round':
            return self.held(t, self.round(t))
        if what == 'old':
            return self.held(t, self.old(t))
        if what in ('mouth', 'pull', 'feed'):  # the belt's end: at the box, in the tray
            return self.reach(t, np.multiply(self.s['belt'].get('hands', self.s['belt'])[what], self.m))
        if what == 'lid':  # the cover's free end
            turn, move = self.part('cover', t)
            hinge = np.multiply(self.s['parts']['cover']['about'], self.m)
            return self.reach(t, keyed.rotation(turn) @ (np.multiply(self.s['lid'], self.m) - hinge) + hinge + move)
        if what == 'pouch':
            return self.reach(t, self.pouch(t))
        if what == 'work':  # the breech ring's rim: the hand turns it part of the way round
            turn, move = self.part('cover', t)
            centre = np.multiply(self.s['parts']['cover']['about'], self.m)
            rim = keyed.rotation(turn * 0.5) @ (np.multiply(self.s['work'], self.m) - centre) + centre + move
            return self.reach(t, rim)
        out = np.eye(4)
        at, r = self.mounted(t, self.k.roles['grip_left'][:3, 3])
        out[:3, :3], out[:3, 3] = r @ self.hold['left'], at - self.grip
        return out

    def left(self, t):
        keys = self.s['hand']
        if t <= keys[0][0]:
            return self.on(keys[0][1], t)
        for (t0, a), (t1, b) in zip(keys, keys[1:]):
            if t <= t1:
                return self.on(a, t) if a == b else keyed.blend(self.on(a, t), self.on(b, t), smooth((t - t0) / (t1 - t0)))
        return self.on(keys[-1][1], t)

    def right(self, t):
        """The right hand: on its grip, or over the top to `pipe`, which it can reach without going through the gun."""
        frames = {}
        for what, point in (('grip', self.grip), ('pipe', np.multiply(self.s['pipe'], self.m))):
            frames[what] = self.reach(t, point, 'right')
        frames['grip'][:3, :3], frames['grip'][:3, 3] = self.hold['right'], 0
        keys = self.s['right']
        f = float(path([[k, [w]] for k, w in keys], t)[0])
        out = keyed.blend(frames['grip'], frames['pipe'], f)
        out[:3, 3] += [0, self.s['lift'] * self.m * np.sin(np.pi * f), 0]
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
        if 'right' in self.s:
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



class Look(Load):
    """An inspect or a jam cleared: the gun turned about in both hands."""

    def __init__(self, spec, look, *at):
        keys = look.get('keys', {})
        super().__init__({**{k: v for k, v in spec.items() if k not in ('round', 'old', 'swap', 'belt', 'each', 'around', 'parts', 'right')},
                          'end': look['end'], 'hand': look.get('hand', [[0, 'rest']]), 'kick': look.get('kick', [look['end'] + 9, 0]),
                          **({'right': look['right']} if 'right' in look else {}),
                          'parts': {name: {**part, 'keys': keys[name]} for name, part in spec.get('parts', {}).items()
                                    if name in keys}}, *at)
        opening = np.multiply(spec['opening'], self.m) - self.grip
        self.poses = [[0, [0.0] * 6], *([t, [*turn, *(at if at != 'see' else
                                                      self.eye + view[0] - self.grip - keyed.rotation(turn) @ opening)]]
                                        for t, turn, at, *view in look['poses']), [look['end'], [0.0] * 6]]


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
    return {'reloadTactical': stripped, 'loadStart': first_mag, 'unload': unload_mag}.get(action, dict)(spec) if 'mag' in spec else spec


def segments(spec):
    """action -> (clip file, from, to, carried round drawn)."""
    if 'hand' not in spec:
        return {}
    if 'each' not in spec:
        return {'reloadEmpty': ('reload_empty', 0, spec['end'], True), 'reloadTactical': ('reload_tactical', 0, timeline(spec, 'reloadTactical')['end'], True)}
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
            'parts': {c: {**p, 'keys': [k for k in p['keys'] if k[0] < gone] + later(p['keys'])} for c, p in spec.get('parts', {}).items()},
            **({'belt': {**spec['belt'], 'held': spec['belt']['drawn']}} if 'belt' in spec else {}),
            'poses': [k for k in spec['poses'] if k[0] < gone] + later(spec['poses']),
            'hand': [k for k in spec['hand'] if k[0] < gone] + later(spec['hand']),
            'sounds': [one for one in spec['sounds'] if one[1] < gone] + [(event, at - cut) for event, at in spec['sounds'] if at >= back]}


class Run(Load):
    """The sprint loop, swung about the front handle: about the rear one, behind the eye, the gun leaves the screen."""

    def __init__(self, spec, *at):
        super().__init__({k: v for k, v in spec.items() if k not in ('round', 'old', 'swap', 'mag', 'parts')} |
                         {'end': 0.8, 'hand': [[0, 'rest']]}, *at)

    def weapon(self, t):
        a = 2 * np.pi * t / self.s['end']
        turn = np.array(self.s['run']) + [1.2 * np.sin(2 * a), 3 * np.sin(a), 2 * np.sin(a)]
        arm = self.k.roles['grip_left'][:3, 3] - self.grip
        return turn, arm + [0.018 * np.sin(a), 0.012 * np.cos(2 * a) + 0.02, 0] + self.s.get('low', np.zeros(3)) - keyed.rotation(turn) @ arm


def actions(look):
    return ('inspect', 'inspectEmpty') if look == 'inspect' else (look,)


def definition(file, spec, moved):
    d = json.loads(file.read_text())
    each = segments(spec)
    looks = LOOKS.get(file.stem[4:], {})
    gone = (*(('load', 'reload') if each else ()), *(f'{a}.' for look in looks for a in actions(look)))
    d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith(gone)}
    for name, look in looks.items():
        for action in actions(name):
            for i, (event, at) in enumerate(look['sounds']):
                d['sounds'][f'{action}.0.{i}'] = {'event': f'wfntm:{event}', 'range': 16, 'delay': at}
    count = {}
    for action, (_, start, stop, _) in each.items():
        for event, at in timeline(spec, action).get('sounds', ()):
            for name in (action, *(['loadStart'] if action == 'reloadEmpty' and 'internal' in d['feed'] else [])):
                if start <= at < stop:
                    i = count[name] = count.get(name, -1) + 1
                    d['sounds'][f'{name}.0.{i}'] = {
                        'event': f"wfntm:ntm.weapon.{event if event == 'coilgunreload' else f'reload.{event}'}",
                        'range': 16, 'delay': round(at - start, 3)}
    if 'mag' in spec:
        d['sounds'] = {k: v for k, v in d['sounds'].items() if not k.startswith('unload.')}
        for name, i, event, at in ((name, i, *sound) for name, one in (('loadStart', first_mag(spec)), ('unload', unload_mag(spec)))
                                   for i, sound in enumerate(one['sounds'])):
            d['sounds'][f'{name}.0.{i}'] = {'event': f'wfntm:ntm.weapon.reload.{event}', 'range': 16, 'delay': round(at, 3)}
    if 'round' in spec and 'single_round_load' not in d['operations']:
        d['operations'].append('single_round_load')
    if 'each' in spec:
        d['feed']['internal']['perRound'] = True
    if spec.get('round'):
        d['roundNodes'] = spec.get('rounds') or {n: 0 for n in spec['round']}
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


def build(gun):
    spec = GUNS[gun]
    target, gun_def = PACK / f'assets/wfntm/models/gun_{gun}.glb', PACK / f'mineassault/wfntm/guns/gun_{gun}.json'
    out, family = PACK / f'assets/wfntm/models/motions/{gun}', PACK / f'mineassault/wfntm/motions/{gun}'

    def right():
        node = next(n for n in glb_pivot.load(str(target))[0]['nodes'] if n.get('name') == 'ma_grip_right')
        return np.array(node['translation'], float)

    if 'scale' in spec:
        resize(gun_def, spec['scale'])
    if 'stance' in spec:
        d = json.loads(gun_def.read_text())
        d.setdefault('pose', {})['hold'] = spec['stance']
        gun_def.write_text(json.dumps(d, indent=2) + '\n')
    before = right()
    model(str(target), spec)
    own_rounds(str(target), spec.get('rounds') or spec.get('round', ()))
    if 'thin' in spec:
        single_walls(str(target), *spec['thin'])
    donor = Gltf(HOLD)
    hold = {s: donor.nodes[donor.slot(f'contact_grip_{s}')].get('rotation', [0, 0, 0, 1]) for s in ('right', 'left')}
    config = {'gun': {'model': str(target), 'def': str(gun_def)}}
    held = (keyed.Keyed({'keyed': config}), {s: quaternion_matrix(q)[:3, :3] for s, q in hold.items()},
            (json.loads(gun_def.read_text()).get('pose') or {}).get('hold'))
    load, looks = Load({**spec, 'hand': spec.get('hand', [[0, 'rest']]), 'kick': spec.get('kick', [99, 0])}, *held), []
    # shipped seated and settled, or the round and gun jump as the clip ends
    last = spec.get('each', [0, spec['end']])[1]
    assert 'slide' not in spec or np.allclose(load.moved(load.round(last))['move'], 0, atol=1e-3) and np.allclose(load.weapon(spec['end']), 0, atol=1e-3)
    if 'each' in spec:  # and every round starts from where the last one left off
        assert np.allclose(load.weapon(spec['each'][0]), load.weapon(last), atol=2e-3)
        assert np.allclose(load.left(spec['each'][0]), load.left(last), atol=2e-3)
    points, orients, clips, each, parts = {}, {}, {'idle': {'end': 0.1}}, segments(spec), {}
    for action, (name, start, stop, rounds) in each.items():
        one = load
        if 'strip' in spec and action == 'reloadTactical':
            looks.append(one := Load(stripped(spec), *held))
            assert np.allclose(one.weapon(stop), 0, atol=1e-3)
        clips[name], parts = one.clip(start, stop, points, orients, rounds)
    if 'mag' in spec:
        for name, action, one in (('load_start', 'loadStart', first_mag(spec)), ('unload', 'unload', unload_mag(spec))):
            looks.append(Load(one, *held))
            assert np.allclose(looks[-1].weapon(one['end']), 0, atol=1e-3)
            clips[name], _ = looks[-1].clip(0, one['end'], points, orients, True)
            each[action] = (name,)
    if 'run' in spec:
        looks.append(Run(spec, *held))
        clips['sprint'], _ = looks[-1].clip(0, looks[-1].s['end'], points, orients, False)
        each['sprint'] = ('sprint',)
    for name, look in LOOKS.get(gun, {}).items():
        looks.append(Look(spec, look, *held))
        assert np.allclose(looks[-1].weapon(look['end']), 0, atol=1e-3)
        clips[name], moving = looks[-1].clip(0, look['end'], points, orients, False)
        parts = {**parts, **moving}
        if 'round' in parts:  # the loaded ones stay on their own nodes
            clips[name]['round'] = [[0.0, {'hidden': True}], [look['end'], {'hidden': True}]]
        for action in actions(name):
            file = 'inspect_empty' if action == 'inspectEmpty' else name
            clips[file], each[action] = clips[name], (file,)
    contacts = {'round': 'load_socket', 'magazine': 'mag_socket'}
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        keyed.build({
            'motion': {'pack': str(tmp), 'family': f'wfntm:{gun}'}, 'realLengthM': 1.0,
            'source': {'model': str(tmp / 'source.glb'), 'def': str(tmp / 'source.json'), 'forward': '-Z', 'up': '+Y',
                       'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                       'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'},
                       'contacts': {'grip_right': {'hand': 'hand_right'}, 'grip_left': {'hand': 'hand_left'},
                                    **{role: {'node': role} for c, role in contacts.items() if c in parts}},
                       'parts': {c: {'node': c, 'origin': 'mag_socket'} if c == 'magazine' else c for c in parts}},
            'actions': {a: [{'clip': c, 'start': 0.0, 'end': clips[c]['end']}] for a, (c, *_) in each.items()},
            'keyed': {**config, 'hold': hold, 'parts': parts, 'points': points, 'orient': orients, 'clips': clips}})
        for name, *_ in each.values():
            shutil.copy(tmp / f'assets/wfntm/models/motions/{gun}/{name}.glb', out / f'{name}.glb')
    for action, (name, *_) in each.items():
        d = {'family': f'wfntm:{gun}', 'action': action, 'model': f'wfntm:models/motions/{gun}/{name}.glb', 'clip': action,
             'start': 0.0, 'end': clips[name]['end'], 'speed': 1.0}
        if 'commit' in spec and action.startswith('reload'):
            d['commit'] = timeline(spec, action)['commit']  # the full drum counts from here
        if action.startswith('reload') and ('belt' in spec or 'mag' in spec):
            d['swap'] = timeline(spec, action)['old']['gone']  # and shows from here, out of view
        if 'belt' in spec and action != 'sprint':
            b = timeline(spec, action)['belt']
            d['belt'] = {k: b[k] for k in ('held', 'drawn') if k in b and (k == 'held' or action.startswith('reload'))}
        (family / f'{name}.json').write_text(json.dumps(d, indent=2) + '\n')
    if 'each' in spec:  # the whole-load clips these replace
        for name in CLIPS:
            (family / f'{name}.json').unlink(missing_ok=True)
            (out / f'{name}.glb').unlink(missing_ok=True)
    elif 'mag' not in spec and (family / 'load_start.json').exists():
        d = json.loads((family / 'load_start.json').read_text())
        d['end'] = spec['end']
        (family / 'load_start.json').write_text(json.dumps(d, indent=2) + '\n')
    definition(gun_def, spec, right() - before)
    for one in [load] * ('hand' in spec) + looks:
        loose = one.loose_arms()
        print(gun, one.s['end'], f'ARM END ON SCREEN {loose}' if loose else '')


if __name__ == '__main__':
    for name in sys.argv[1:] or GUNS:
        build(name)
