#!/usr/bin/env python3
"""Sounds of the guns, cut from public domain recordings (CC0, freesound.org) and the user's own collection; both in docs/gun-sounds.md.

gun_sounds.py cut <freesound folder> <collection folder>   the recordings as <id>.<wav|aiff|flac|ogg>, and the user's collected files:
                             cuts and masters every take, writes sounds.json and the list of files used (docs/gun-sounds-used.txt)
gun_sounds.py [gun...]       puts them in the guns' definitions (sound_check.py --fix does so too, so a rebuilt gun keeps them)

A lever, bolt, slide, cover or magazine is heard where its part in the clip gets to its stop (`PARTS`); what a hand does
without a part keeps its time and gets the new sound (`swapped`). Every event has several takes, all with their hit at the same time.
"""
import json
import re
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor
from functools import lru_cache
from pathlib import Path

import numpy as np
from scipy.spatial.transform import Rotation

import glb_pivot
from extinguisher_sounds import RATE, fade, loudness

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
SOUNDS = PACK / 'assets/wfntm/sounds'
HAND, CLOTH = -19, -30  # LUFS over 400 ms, as sound_check.py allows
RACK, HEAVY_RACK = -14, -12  # a bolt or pump thrown is meant to be felt
SHARPEST = -6  # dB, the loudest 5 ms: a short click is far sharper than its loudness says; NTM's own reach -14 to -6

HANDLED = 'Weapon handling and other effects/weapons'  # of the user's collection; a recording named by text is in here, one by number is freesound's
WIN = '../weapon/winchester1873'

# event: (loudness, lowest Hz, playback speed, [(recording, from, to)])
TAKES = {
    'lever.open': (RACK, 60, 1, [(f'{WIN}/lever', 0.44, 0.63), (f'{WIN}/win_add_cartridge_empty', 0.61, 0.92), (f'{WIN}/win_misfire', 0.78, 1.12)]),
    'lever.close': (RACK, 60, 1, [(f'{WIN}/lever', 0.62, 0.77), (f'{WIN}/win_add_cartridge_empty', 0.92, 1.3), (f'{WIN}/win_misfire', 1.14, 1.5)]),
    'tube.open': (HAND - 4, 200, 1.3, [(387190, 0.01, 0.31), (387190, 2.82, 3.1)]),
    'tube.close': (HAND - 4, 200, 1.3, [(387190, 0.34, 0.62), (387190, 3.21, 3.46)]),
    'pump.back': (RACK, 50, 1, [('ithacam37/pump', 0.38, 0.59), ('ithacam37/pump_t', 0.21, 0.42), ('remington870/rem870_pump', 0.48, 0.67), ('remington870/pump', 0.47, 0.70), ('winchestertco/pump', 0.35, 0.55)]),
    'pump.forward': (RACK, 50, 1, [('ithacam37/pump', 0.63, 0.94), ('ithacam37/pump_t', 0.43, 0.75), ('remington870/rem870_pump', 0.67, 0.78), ('remington870/pump', 0.70, 1.1), ('winchestertco/pump', 0.55, 0.89)]),
    'bolt.back': (RACK, 60, 1, [('k98/bolt', 0.91, 1.12), ('k98mod/bolt', 0.85, 1.08), ('mosin/bolt', 0.99, 1.24), ('mosin/bolt_new', 0.99, 1.22), ('mosin/mosin_unjam', 0.92, 1.14)]),
    'bolt.forward': (RACK, 60, 1, [('k98/bolt', 1.12, 1.55), ('k98mod/bolt', 1.09, 1.42), ('mosin/bolt', 1.25, 1.65), ('mosin/bolt_new', 1.23, 1.65), ('mosin/mosin_unjam', 1.15, 1.6)]),
    'handle.back': (RACK, 60, 1, [('ash12/ash12_reload_empty', 3.08, 3.42), ('saiga/saiga_reload_empty', 3.37, 3.6), ('saiga/saiga_unjam', 0.77, 1.01), ('sks/sks_unjam', 0.54, 0.75), ('g3/g3_reload_empty', 0.33, 0.49)]),
    'handle.forward': (RACK, 60, 1, [('ash12/ash12_reload_empty', 3.42, 3.8), ('saiga/saiga_reload_empty', 3.6, 3.95), ('saiga/saiga_unjam', 1.01, 1.3), ('sks/sks_unjam', 0.76, 1.1), ('g3/g3_reload_empty', 2.63, 2.84)]),
    'heavy_bolt.back': (HEAVY_RACK, 35, 0.85, [('librarian_m249/unjam_empty', 0.55, 0.86), ('librarian_m249/reload_empty', 0.46, 0.79), ('pkm_prince/pkm_unjam', 1.14, 1.56), ('librarian_hk21/unjam', 1.61, 1.93)]),
    'heavy_bolt.forward': (HEAVY_RACK, 35, 0.85, [('librarian_m249/unjam_empty', 0.86, 1.25), ('librarian_m249/reload_empty', 0.79, 1.15), ('pkm_prince/pkm_unjam', 1.57, 1.95), ('librarian_hk21/unjam', 1.94, 2.3)]),
    'smg_bolt.back': (RACK, 70, 1, [('uzi/uzi_reload_empty', 2.54, 2.81), ('uzi/uzi_unjam', 0.40, 0.75)]),
    'smg_bolt.forward': (RACK, 70, 1, [('uzi/uzi_reload_empty', 2.82, 3.25), ('uzi/uzi_unjam', 0.76, 1.15)]),
    'smg_mag.out': (HAND, 60, 1, [('uzi/uzi_reload_empty', 0.29, 0.65), ('uzi/uzi_reload', 0.37, 0.66), ('mac10/mac10_reload', 0.45, 0.8)]),
    'smg_mag.in': (HAND, 60, 1, [('uzi/uzi_reload_empty', 1.27, 1.80), ('uzi/uzi_reload', 1.35, 1.86), ('mac10/mac10_reload', 1.17, 1.7)]),
    'slide.back': (RACK - 2, 90, 1, [('glock/glock_unjam', 0.50, 0.67), ('glock/glock_reload_empty', 2.68, 2.82), ('hpsa/hpsa_reload_empty', 2.34, 2.58)]),
    'slide.forward': (RACK - 2, 90, 1, [('glock/glock_unjam', 0.67, 1.0), ('glock/glock_reload_empty', 2.82, 3.2), ('hpsa/hpsa_reload_empty', 2.59, 2.95), ('92fs/92fs_reload_empty', 2.31, 2.7), ('92fs/1911_reload_empty', 2.34, 2.75)]),
    'mag_pistol.out': (HAND, 80, 1, [('92fs/92fs_reload_empty', 0.48, 0.85), ('92fs/usp_reload_empty', 0.25, 0.46), ('glock/glock_reload_empty', 0.48, 0.67), ('hpsa/hpsa_reload_empty', 0.63, 1.0)]),
    'mag_pistol.in': (HAND, 80, 1, [('92fs/92fs_reload_empty', 2.03, 2.3), ('92fs/usp_reload_empty', 2.03, 2.31), ('glock/glock_reload_empty', 1.88, 2.3), ('hpsa/hpsa_reload_empty', 1.72, 2.1)]),
    'mag_rifle.out': (HAND, 60, 1, [('m14/m14_reload_empty', 0.45, 0.85), ('g3/g3_reload_empty', 0.95, 1.3), ('ash12/ash12_reload_empty', 0.91, 1.14), ('saiga/saiga_reload_empty', 0.38, 0.64)]),
    'mag_rifle.in': (HAND, 60, 1, [('m14/m14_reload_empty', 1.62, 2.2), ('g3/g3_reload_empty', 2.06, 2.55), ('ash12/ash12_reload_empty', 2.49, 2.9), ('saiga/saiga_reload_empty', 2.08, 2.7)]),
    'mag_heavy.out': (HAND, 40, 0.85, [('librarian_m249/reload_empty', 3.21, 3.8), ('librarian_hk21/reload_empty', 3.06, 3.7), ('saiga/saiga_reload_empty', 0.63, 1.0)]),
    'mag_heavy.in': (HAND, 40, 0.85, [('librarian_m249/reload_empty', 4.96, 5.24), ('librarian_hk21/reload_empty', 4.52, 5.0), ('saiga/saiga_reload_empty', 2.08, 2.7)]),
    'round_in': (HAND, 120, 1, [(675957, 1.9, 2.13), (675957, 4.06, 4.3), (675957, 6.06, 6.35), (675957, 8.39, 8.66), (675957, 12.22, 12.42), (675957, 15.11, 15.38)]),
    'shell_in': (HAND, 60, 1, [('spas/load1', 0.39, 0.79), ('spas/load2', 0.39, 0.81), ('spas/load4', 0.36, 0.80), ('spas/load6', 0.43, 0.78), ('remington870/remington870_load', 0.54, 0.79)]),
    'cylinder.open': (HAND, 70, 1, [('rsh12/rsh12_reload', 0.29, 0.75), ('rsh12/rsh12_unjam', 0.31, 0.7), (475421, 19.23, 19.46), (475421, 20.27, 20.48)]),
    'cylinder.close': (HAND, 70, 1, [('rsh12/rsh12_reload', 2.93, 3.35), ('rsh12/rsh12_unjam', 2.58, 3.0), (475421, 5.33, 5.62), (475421, 14.83, 15.12)]),
    'break.open': (HAND, 50, 1, [('bm16/bm16_reload_lr', 0.31, 0.62), ('toz34/handling/toz34_teivaz_unjam', 0.62, 1.0), ('toz34/handling/toz34_teivaz_reload_both', 0.48, 0.9), ('toz34/toz34_reload_lr_new', 0.60, 0.95)]),
    'break.close': (HAND, 50, 1, [('bm16/bm16_reload_l', 3.63, 4.1), ('toz34/handling/toz34_teivaz_unjam', 1.00, 1.45), ('toz34/handling/toz34_teivaz_reload_both', 3.75, 4.2), ('toz34/toz34_reload_lr_new', 3.61, 4.05)]),
    'cases_out': (HAND - 3, 100, 1, [('rsh12/rsh12_reload', 0.94, 1.45), (882739, 15.95, 16.5), (882739, 23.42, 23.85), (882739, 25.87, 26.3)]),
    'hammer.cock': (HAND, 100, 1, [('mp412/mp412_cock', 0.18, 0.46), ('rsh12/rsh12_cock', 0.49, 0.72), (508745, 3.0, 3.22), (508745, 10.72, 10.98)]),
    'hammer.fall': (HAND, 100, 1, [('_dryfire/revolver_dry', 0, 0.3), ('_dryfire/rsh12_dry', 0, 0.2), ('_dryfire/357_dry', 0, 0.2)]),
    'striker.fall': (HAND, 80, 1, [('_dryfire/k98_hammer', 0, 0.3), ('_dryfire/mosin_hammer', 0, 0.16), ('_dryfire/shotgun_hammer', 0, 0.3), ('_dryfire/sniper_dry', 0, 0.18)]),
    'latch.open': (HAND, 150, 1, [(545521, 0.58, 0.76), (545521, 4.45, 4.72), (545521, 8.16, 8.34)]),
    'latch.close': (HAND, 150, 1, [(545521, 2.23, 2.45), (545521, 6.23, 6.46), (545521, 9.74, 9.96), (545521, 11.31, 11.46)]),
    'lid.open': (HAND, 45, 1, [('librarian_m249/reload_empty', 1.71, 2.3), ('librarian_hk21/reload_empty', 1.68, 1.92), ('pkm_prince/pkm_reload_empty', 2.13, 2.45)]),
    'lid.close': (HAND, 45, 1, [('librarian_m249/reload_empty', 6.74, 7.2), ('librarian_hk21/reload_empty', 5.95, 6.3), ('pkm_prince/pkm_reload_empty', 7.39, 7.9)]),
    'belt.lift': (HAND - 3, 70, 1, [('librarian_m249/reload_empty', 4.33, 4.9), ('pkm_prince/pkm_reload_empty', 2.42, 3.0)]),
    'belt.lay': (HAND - 3, 70, 1, [('librarian_m249/reload_empty', 5.34, 6.1), ('pkm_prince/pkm_reload_empty', 3.14, 3.85)]),
    'topbreak.open': (HAND, 70, 1, [('mp412/mp412_reload_partial', 0.27, 0.7), ('mp412/mp412_reload_empty', 0.66, 1.1), ('mp412/mp412_ammocheck_partial', 0.80, 1.25)]),
    'topbreak.close': (HAND, 70, 1, [('mp412/mp412_reload_partial', 2.84, 3.25), ('mp412/mp412_reload_empty', 2.59, 3.0), ('mp412/mp412_ammocheck_partial', 1.70, 2.05), ('mp412/mp412_reload', 2.51, 2.95)]),
    'cartridge_in': (HAND, 80, 1, [(f'{WIN}/win_add_cartridge', 0.07, 0.42), (f'{WIN}/win_add_cartridge1', 0.06, 0.45), (f'{WIN}/win_add_cartridge2', 0.07, 0.42), (f'{WIN}/win_add_cartridge3', 0.07, 0.42)]),
    'rifle_round_in': (HAND, 80, 1, [('k98/kar98k_cartridge_1', 0.27, 0.72), ('k98/kar98k_cartridge_2', 0.23, 0.72), ('k98/kar98k_cartridge_3', 0.29, 0.72), ('k98/kar98k_cartridge_4', 0.33, 0.72)]),
    'breech_in': (HAND, 60, 1, [('bm16/bm16_reload_lr', 2.62, 3.0), ('bm16/bm16_reload_l', 2.61, 3.0), ('toz34/handling/toz34_teivaz_reload_both', 3.15, 3.5)]),
    'dry.pistol': (HAND, 80, 1, [('_dryfire/1911_hammer', 0, 0.17), ('_dryfire/beretta_hammer', 0, 0.21), ('_dryfire/glock_hammer', 0, 0.35)]),
    'dry.rifle': (HAND, 80, 1, [('_dryfire/ar_hammer', 0, 0.4), ('_dryfire/fal_hammer', 0, 0.4), ('_dryfire/sks_hammer', 0, 0.4)]),
    'dry.smg_bolt': (RACK, 60, 1, [('_dryfire/uzi_bolt', 0, 0.45), ('thompson/1921_new_reload_empty', 3.2, 3.6)]),
    'dry.heavy_bolt': (HEAVY_RACK, 40, 1, [('_dryfire/m249_bolt', 0, 0.47), ('_dryfire/pkm_bolt', 0, 0.6), ('_dryfire/rpd_bolt', 0, 0.51)]),
    'bolt.lift': (HAND, 80, 1, [('k98/bolt', 0.74, 0.90), ('k98mod/bolt', 0.64, 0.84), ('mosin/bolt', 0.77, 0.98), ('mosin/bolt_new', 0.77, 0.98), ('mosin/mosin_unjam', 0.70, 0.91)]),
    'tommy_bolt.back': (RACK, 50, 1, [('thompson/m1a1_new_unjam', 2.27, 2.6), ('thompson/1921_new_reload_empty', 3.05, 3.2), ('mac10/mac10_unjam', 0.95, 1.3)]),
    'tommy_bolt.forward': (RACK, 50, 1, [('thompson/m1a1_new_unjam', 2.81, 3.18), ('thompson/1921_new_reload_empty', 3.2, 3.6), ('mac10/mac10_reload_empty', 2.2, 2.6)]),
    'tommy_mag.out': (HAND, 50, 1, [('thompson/m1a1_new_reload', 0.65, 1.0), ('thompson/1921_new_reload_empty', 0.6, 0.95), ('thompson/1921_new_reload', 0.58, 0.86)]),
    'tommy_mag.in': (HAND, 50, 1, [('thompson/m1a1_new_reload', 1.6, 2.25), ('thompson/1921_new_reload_empty', 1.55, 2.0), ('thompson/1921_new_reload', 2.07, 2.6)]),
    'aug_handle.back': (RACK, 60, 1, [('wpn_aug_augmented/aug_new_reload_empty', 3.47, 3.67), ('wpn_aug_augmented/aug_new_unjam', 1.69, 1.86)]),
    'aug_handle.forward': (RACK, 60, 1, [('wpn_aug_augmented/aug_new_reload_empty', 3.67, 4.05), ('wpn_aug_augmented/aug_new_unjam', 1.86, 2.25)]),
    'aug_mag.out': (HAND, 50, 1, [('wpn_aug_augmented/aug_new_reload_empty', 0.88, 1.3), ('ash12/ash12_reload_empty', 0.91, 1.14)]),
    'aug_mag.in': (HAND, 50, 1, [('wpn_aug_augmented/aug_new_reload_empty', 2.5, 3.1), ('ash12/ash12_reload_empty', 2.49, 2.9)]),
    'light.raise': (CLOTH, 120, 1, [(458873, 8.62, 8.95), (458873, 13.52, 13.95), (458873, 19.15, 19.4)]),
    'light.turn': (CLOTH, 120, 1, [(567611, 6.88, 7.06), (567611, 7.12, 7.32), (567611, 5.8, 5.96), (567611, 15.0, 15.15), (567611, 2.35, 2.52)]),
    'light.settle': (CLOTH, 100, 1, [(458873, 9.46, 9.68), (458873, 15.51, 15.74), (458873, 20.22, 20.44)]),
    'light.rattle': (CLOTH, 120, 1, [(458873, 10.66, 10.84), (458873, 12.63, 12.8), (458873, 14.45, 14.64)]),
    'rifle.raise': (CLOTH, 80, 1, [(460850, 0.81, 1.18), (460850, 11.06, 11.42), (460850, 13.38, 13.75), (460850, 16.14, 16.48)]),
    'rifle.turn': (CLOTH, 80, 1, [(460850, 12.95, 13.34), (460850, 26.04, 26.43), (460850, 25.36, 25.6), (460850, 12.72, 12.9)]),
    'rifle.settle': (CLOTH, 60, 1, [(460850, 4.16, 4.36), (460850, 24.67, 24.86), (460850, 22.51, 22.7), (460850, 19.06, 19.24)]),
    'rifle.rattle': (CLOTH, 80, 1, [(460850, 16.73, 17.12), (460850, 17.26, 17.72), (460850, 21.83, 22.1)]),
    'heavy.raise': (CLOTH, 50, 0.72, [(460850, 11.06, 11.42), (460850, 13.38, 13.75), (460850, 16.14, 16.48)]),
    'heavy.turn': (CLOTH, 50, 0.72, [(460850, 12.95, 13.34), (460850, 26.04, 26.43), (460850, 25.36, 25.6)]),
    'heavy.settle': (CLOTH, 45, 0.72, [(460850, 4.16, 4.36), (460850, 24.67, 24.86), (460850, 22.51, 22.7), (460850, 19.06, 19.24)]),
    'heavy.rattle': (CLOTH, 50, 0.72, [(460850, 16.73, 17.12), (460850, 17.26, 17.72), (460850, 21.83, 22.1)]),
}
RACKING = re.compile(r'foley\.(heavy_bolt|smg_bolt|tommy_bolt|bolt|handle|aug_handle|pump|lever|slide)\.(?!lift)|foley\.dry\.\w+_bolt')
NAME = 'foley.'
QUIET = {'event': 'wfntm:foley.latch.close', 'range': 1, 'volume': 0.0}  # MineAssault's own magazine click, which knows nothing of the clip

LIST = Path(__file__).resolve().parents[1] / 'docs/gun-sounds-used.txt'
SHOT, CASE = 'weapon fire/weapons/_gunfire', 'Shell casings/casings'
QUIETED = 'Suppressed gunfire/weapons/_sd/stereo'


def both(name, want, near, far=None):
    """A gun's shot for who fires it, and for the others: that has to be mono to come from somewhere."""
    return {f'shot.{name}': (want, 2, [f'{SHOT}/stereo/{near}/[Cc]lose_[1-4].ogg']),
            f'shot_far.{name}': (want, 1, [f'{SHOT}/{f"mono/{far}" if far else f"stereo/{near}"}/[Cc]lose_[1-4].ogg'])}


# event: (loudness, channels, files). As loud as NTM's own shot was, the Uzi's and the M2's a little more
SHOTS = {
    **both('uzi', -11, 'mac10'), **both('tommy', -8, 'thompson', 'thompson'), **both('am180', -9, 'ppsh41', 'ppsh41'), **both('lever', -8, 'win'),
    **both('mas36', -6.5, 'k98', 'k98'), **both('amat', -5, 'm82', 'm82'), **both('spas12', -6.5, 'spas12', 'spas12'), **both('auto_shotgun', -8, 'usas12', 'usas12'),
    **both('double_barrel', -7, 'bm16', 'bm16'), **both('liberator', -6.5, 'toz34', 'toz34'), **both('maresleg', -7.5, 'Rem870'), **both('aug', -9, 'aug', 'aug'),
    **both('g3', -8.5, 'g3', 'g3'), **both('carbine', -8, 'm14', 'm14'), **both('light_pistol', -10.5, 'pm', 'pm'), **both('pistol', -8, 'beretta', 'beretta'),
    **both('light_revolver', -8, 'mp412', 'mp412'), **both('heavy_revolver', -7, 'rsh12'), **both('magnum', -8, 'deagle', 'deagle'), **both('rocket', -6.5, 'rpg', 'rpg'),
    'shot.m2': (-9, 2, ['weapon fire/mgun/mounted_weapon_[1-4].ogg']), 'shot_far.m2': (-9, 1, ['weapon fire/mgun/mounted_weapon_[1-4].ogg']),
    **{f'quieted.{name}': (want, 1, [f'{QUIETED}/{files}/sd_close_[1-4].ogg']) for name, want, files in (
        ('smg', -14, 'smg9'), ('smg45', -13, 'smg45'), ('pistol', -14, 'beretta'), ('magnum', -12, '357'), ('rifle', -12, '762_nato'), ('aug', -13, 'aug'),
        ('shotgun', -11, 'spas12'), ('auto_shotgun', -11, 'usas12'), ('amat', -10, 'm82'), ('machine_gun', -12, 'm249'))},
    **{f'casing.{name}': (-25, 1, [f'{CASE}/{name}_concrete_[1-4].ogg']) for name in ('9mm', '556mm', '762mm', '127mm', 'shotgun')},
}


# ---- cutting

def source(folders, name):
    return Path(folders[1], HANDLED, f'{name}.ogg') if isinstance(name, str) else next(Path(folders[0]).glob(f'{name}.*'))


@lru_cache(None)
def recording(folders, name):
    file = source(folders, name)
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', file, '-af', f'aresample={RATE}', '-ac', '1', '-f', 'f32le', '-'],
                         check=True, capture_output=True).stdout
    return np.frombuffer(raw, '<f4').astype(float)


@lru_cache(None)
def hiss(folders, name):
    """What the recording sounds like with nothing going on: power per frequency of its quietest tenth."""
    frames = spectra(recording(folders, name))
    power = np.abs(frames) ** 2
    level = power.sum(1)
    live = level > 1e-9
    return power[live][level[live] <= np.quantile(level[live], 0.1)].mean(0)


WIN = 1024
HANN = np.sqrt(np.hanning(WIN + 1)[:-1])


def spectra(x):
    x = np.pad(x, (WIN, WIN + -len(x) % (WIN // 4)))
    return np.fft.rfft(np.lib.stride_tricks.sliding_window_view(x, WIN)[::WIN // 4] * HANN)


def quieten(x, noise):
    """Takes the hiss down by up to 14 dB, no further: more makes it warble."""
    s = spectra(x)
    power = np.abs(s) ** 2
    gain = np.sqrt(np.clip(1 - 2 * noise / (power + 1e-15), 0.04, 1))
    kernel = np.ones(5) / 5
    gain = np.apply_along_axis(np.convolve, 1, gain, kernel, 'same')
    out, frames = np.zeros((len(s) + 3) * WIN // 4), np.fft.irfft(s * gain) * HANN
    for i, f in enumerate(frames):
        out[i * WIN // 4:i * WIN // 4 + WIN] += f / 2
    return out[WIN:WIN + len(x)]


def tone(x, change):
    """Applies `change`(Hz) in dB."""
    n = len(x) + 2048
    f = np.fft.rfftfreq(n, 1 / RATE)
    return np.fft.irfft(np.fft.rfft(x, n) * 10 ** (change(f) / 20), n)[:len(x)]


BANDS = np.array([120, 250, 500, 1000, 2000, 4000, 8000, 14000])


def bands(x):
    f, p = np.fft.rfftfreq(len(x), 1 / RATE), np.abs(np.fft.rfft(x)) ** 2
    return 10 * np.log10([p[(f > b / 1.5) & (f <= b * 1.5)].sum() / p.sum() + 1e-5 for b in BANDS])


def hit(x):
    level = np.sqrt(np.convolve(x ** 2, np.ones(441) / 441, 'same'))
    return int(np.argmax(level > level.max() * 0.6))


def takes(folders, low, speed, cuts):
    """The takes of one event: hiss out, tuned towards one another, hits at one time."""
    out = []
    for name, start, end in cuts:
        pad = int(0.1 * RATE)
        whole, a, b = recording(folders, name), int(start * RATE), int(end * RATE)
        x = whole[a:b] if isinstance(name, str) else quieten(whole[max(0, a - pad):b + pad], hiss(folders, name))[min(a, pad):][:b - a]
        x = np.interp(np.arange(0, len(x) - 1, speed), np.arange(len(x)), x)
        x = tone(x, lambda f: -12 * np.log2(np.maximum(1, low / np.maximum(f, 1))) - 3 * (f > 9000) * np.log2(np.maximum(f, 9000) / 9000))
        out.append(fade(x, 0.002, 0.06))
    shapes = np.array([bands(x) for x in out])
    middle = np.median(shapes, 0)
    out = [tone(x, lambda f, s=s: np.interp(np.log2(np.maximum(f, 1)), np.log2(BANDS), np.clip((middle - s) / 2, -4, 4))) for x, s in zip(out, shapes)]
    at = min(max(map(hit, out)), int(0.12 * RATE) + min(map(hit, out)))
    return [fade(np.pad(x, (at - hit(x), 0)) if hit(x) < at else x[hit(x) - at:], 0.002, 0.05) for x in out]


def loud(x):
    return loudness(np.pad(x, (0, RATE)))


def sharp(x):
    return 10 * np.log10(np.convolve(x ** 2, np.ones(220) / 220, 'same').max())


def write(name, x):
    file = SOUNDS / f'{name}.ogg'
    file.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'f32le', '-ar', str(RATE), '-ac', str(x.shape[1] if x.ndim > 1 else 1), '-i', '-', '-map_metadata', '-1', '-fflags',
                    '+bitexact', '-flags:a', '+bitexact', '-c:a', 'libvorbis', '-q:a', '6', file], input=x.astype('<f4').tobytes(), check=True)
    return f'wfntm:{name}'


def shot(file, channels, want):
    """One shot from 3 ms before its bang on, as loud as `want`, its tip rounded off."""
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', file, '-ar', str(RATE), '-ac', str(channels), '-f', 'f32le', '-'], check=True, capture_output=True).stdout
    x = np.frombuffer(raw, '<f4').astype(float).reshape(-1, channels)
    level = np.abs(x).max(1)
    x = x[max(0, int(np.argmax(level > 0.4 * level.max())) - 130):][:int(2.5 * RATE)]
    x = x * np.minimum(1, np.arange(len(x), 0, -1) / (0.3 * len(x)))[:, None] ** 2
    for _ in range(4):  # rounding the tip off takes some loudness with it
        y = x * 10 ** ((want - 10 * np.log10(sum(10 ** (loud(c) / 10) for c in x.T))) / 20)
        x = np.where(np.abs(y) > 0.6, np.sign(y) * (0.6 + 0.35 * np.tanh((np.abs(y) - 0.6) / 0.35)), y)
    return x


def handled(folders, event):
    """Cuts, masters and writes the takes of one event of `TAKES`; its files and a line about them."""
    want, low, speed, cuts = TAKES[event]
    done, names = [], []
    for x in takes(folders, low, speed, cuts):
        x = x * 10 ** ((want - loud(x)) / 20)
        x = np.where(np.abs(x) > 0.5, np.sign(x) * (0.5 + 0.38 * np.tanh((np.abs(x) - 0.5) / 0.38)), x)  # the very tip rounded off, never over 0.88
        done.append(x)
    level = min(min(map(loud, done)), min(SHARPEST + 2 * bool(RACKING.search(f'{NAME}{event}')) - sharp(x) + loud(x) for x in done))  # as loud as the one that has least room
    for i, x in enumerate(done):
        names.append(write(f'foley/{event.replace(".", "_")}/{i}', x * 10 ** ((level - loud(x)) / 20)))
    return names, (f'{event:20s}{len(done)} takes  {level:6.1f} LUFS  hit {hit(done[0]) / RATE:.3f} s  length {min(map(len, done)) / RATE:.2f}-{max(map(len, done)) / RATE:.2f}')


def fired(folders, event):
    want, channels, _ = SHOTS[event]
    files = shot_files(folders, event)
    return [write(f'foley/{event.replace(".", "_")}/{i}', shot(f, channels, want)) for i, f in enumerate(files)], f'{event:20s}{len(files)} takes'


def shot_files(folders, event):
    found = sorted({f for pattern in SHOTS[event][2] for f in Path(folders[1]).glob(pattern)})
    assert len(found) > 1, event
    return found


def cut(*folders):
    index = PACK / 'assets/wfntm/sounds.json'
    sounds = {k: v for k, v in json.loads(index.read_text()).items() if not k.startswith(NAME)}
    for old in (SOUNDS / 'foley').glob('*/*.ogg'):
        old.unlink()
    with ProcessPoolExecutor(6) as pool:
        for table, make in (TAKES, handled), (SHOTS, fired):
            for event, (names, line) in zip(table, pool.map(make, [folders] * len(table), table)):
                sounds[NAME + event] = {'sounds': names}
                print(line)
    index.write_text(json.dumps(sounds, indent=2) + '\n')
    used = {source(folders, name) for *_, cuts in TAKES.values() for name, *_ in cuts if isinstance(name, str)} | {f for event in SHOTS for f in shot_files(folders, event)}
    LIST.write_text(''.join(f'{f}\n' for f in sorted(str(f.resolve().relative_to(Path(folders[1]).resolve())) for f in used)))


# ---- placing

def of(names, value):
    return {name: value for name in names.split()}


HENRY, REVOLVER = 'henry henry_counter henry_lincoln', 'heavy_revolver heavy_revolver_lilmac heavy_revolver_protege'
TOP_BREAK, PISTOL = 'light_revolver light_revolver_atlas', 'aberrator lag star_f'
LASER, FLAMER = 'laser_pistol laser_pistol_morning_glory laser_pistol_pew_pew', 'flamer flamer_daybreaker flamer_topaz'
# gun: {part: sound}, `.open`/`.back`/`.out` at its far stop and `.close`/`.forward`/`.in` when home
PARTS = {
    **of(HENRY, {'charging_handle': 'lever', 'cover': 'tube'}), 'maresleg': {'charging_handle': 'lever'},
    'spas12': {'pump': 'pump'}, 'congolake': {'pump': 'pump'}, 'mas36': {'bolt': 'bolt'},
    **of(REVOLVER, {'chamber': 'cylinder'}), **of(TOP_BREAK, {'chamber': 'topbreak'}),
    **of('flaregun double_barrel double_barrel_sacred_dragon liberator', {'chamber': 'break'}),
    'aberrator': {'magazine': 'mag_pistol', 'charging_handle': 'slide'}, 'star_f': {'magazine': 'mag_pistol', 'charging_handle': 'slide'},
    'lag': {'magazine': 'mag_pistol', 'slide': 'slide'}, 'hangman': {'magazine': 'mag_rifle', 'cover': 'latch'},
    **of('carbine g3_zebra', {'magazine': 'mag_rifle', 'charging_handle': 'handle'}), 'stg77': {'magazine': 'aug_mag', 'charging_handle': 'aug_handle'},
    'uzi': {'magazine': 'smg_mag', 'charging_handle': 'smg_bolt'}, 'greasegun': {'magazine': 'tommy_mag', 'charging_handle': 'tommy_bolt'},
    'am180': {'magazine': 'tommy_mag', 'bolt': 'tommy_bolt'},
    **of('bolter autoshotgun', {'magazine': 'mag_rifle'}),
    **of('autoshotgun_heretic autoshotgun_sexy', {'magazine': 'mag_heavy', 'cover': 'lid'}),
    **of('autoshotgun_shredder minigun minigun_hell minigun_lacunae', {'magazine': 'mag_heavy'}),
    'm2': {'magazine': 'mag_heavy', 'cover': 'lid', 'charging_handle': 'heavy_bolt'}, 'mk108': {'magazine': 'mag_heavy', 'cover': 'lid'},
    'lasrifle': {'charging_handle': 'lid'}, 'coilgun': {'cover': 'lid'},
}
ENDS = {**dict.fromkeys(('lever', 'tube', 'cylinder', 'topbreak', 'break', 'latch', 'lid'), ('open', 'close')),
        **dict.fromkeys(('pump', 'bolt', 'handle', 'aug_handle', 'slide', 'heavy_bolt', 'smg_bolt', 'tommy_bolt'), ('back', 'forward')),
        **dict.fromkeys(('mag_pistol', 'mag_rifle', 'mag_heavy', 'smg_mag', 'tommy_mag', 'aug_mag'), ('out', 'in'))}
MAGS = ('mag_pistol', 'mag_rifle', 'mag_heavy', 'smg_mag', 'tommy_mag', 'aug_mag')
AT_ONCE = ('latch', 'lid', *MAGS)  # heard as they let go, not at the far end of their way
MECHANISM = re.compile(r'ntm\.weapon\.reload\.(levercock|pistolcock|riflecock|revolverclose|revolvercock|shotguncock\w*|boltopen|boltclose|openlatch|magremove|maginsert|'
                       r'magsmall\w+)$')
KEEP = {  # by a hand, not a part
    **of(f'{REVOLVER} {TOP_BREAK}', {'magsmallremove', 'magsmallinsert'}), **of('double_barrel double_barrel_sacred_dragon liberator', {'magsmallinsert'}),
    **of('m2 mk108', {'magsmallremove', 'magsmallinsert'}), 'lasrifle': {'magsmallremove', 'magsmallinsert', 'maginsert'},
    **of('minigun minigun_hell minigun_lacunae', {'revolvercock'}), 'flaregun': {'maginsert'}, 'mas36': {'riflecock'},
}
LIGHT = f'{REVOLVER} {TOP_BREAK} {PISTOL} {LASER} flaregun hangman liberator pepperbox uzi'.split()
HEAVY = (f'{FLAMER} chemthrower fireext coilgun charge_thrower egon fatman fliegerfaust folly m2 mk108 minigun minigun_hell minigun_lacunae missile_launcher '
         'missile_launcher_laser panzerschreck quadro stinger tau tesla_cannon zomg n_i_4_n_i bolter autoshotgun_heretic autoshotgun_sexy autoshotgun_shredder').split()
MOVES = {'m870_inspect_raise': 'raise', 'm870_inspect_twist': 'turn', 'm870_inspect_rotate': 'turn', 'm870_inspect_end': 'settle',
         'm870_inspect_rattle': 'rattle', 'm870_inspect_rattle3': 'rattle', 'm870_inspect_rattle4': 'rattle',
         'glock17_inspect_raise': 'raise', 'glock17_inspect_turn': 'turn', 'glock17_inspect_tilt': 'turn', 'glock17_inspect_end': 'settle'}
INSPECTS = ('inspect', 'inspectEmpty', 'inspectUnloaded')
# A gun turned in the hands makes no sound (user 2026-12-27). On these a hand taps or slaps it, or it is thrown and caught: only that is heard
TOUCHED = {
    **of(FLAMER, (1.65, 1.93)), 'chemthrower': (1.6, 1.88), 'egon': (1.75, 2.05), 'mk108': (2.5,), 'autoshotgun': (2.6,), 'autoshotgun_shredder': (2.6,),
    **of(f'{LASER} coilgun n_i_4_n_i', (1.22,)),
}
IDLE = re.compile(r'(awp|hk_g3)_(inspect|reload|reload_empty)_(raise1?|rattle|tilt|end|shoulder|fast_tilt|fast_mvmnt|xmag_mvt2)$')  # the same in MineAssault's own
SINGLES = f'{REVOLVER} {TOP_BREAK} pepperbox'.split()  # rounds go in one at a time
# (guns, action): [(s into the clip, sound)] where nothing was heard, or not what is seen
ADD = {
    **{(g, 'loadLoop'): [(0.37, 'cartridge_in')] for g in HENRY.split()},
    **{(g, 'unjam'): [(0.35, 'heavy.raise'), (1.65, 'heavy.settle')] for g in ('panzerschreck', 'stinger', 'quadro')},
    **{(g, 'unjam'): [(0.12, 'heavy.turn'), (0.72, 'heavy.settle')] for g in FLAMER.split()},
    ('liberator', 'unjam'): [(0.28, 'break.close'), (1.05, 'break.open'), (1.57, 'break.close')],
    ('quadro', 'loadStart'): [(0.32, 'heavy.raise')], ('quadro', 'loadEnd'): [(0.65, 'heavy.settle')],
    **{(g, a): [(t, 'rifle.rattle' if g == 'autoshotgun' else 'light.rattle' if g in LASER else 'heavy.rattle') for t in at] for g, at in TOUCHED.items() for a in INSPECTS},
}

AUTO_SHOTGUNS, AMAT = 'autoshotgun autoshotgun_heretic autoshotgun_sexy autoshotgun_shredder', 'amat amat_penance amat_subtlety'
DOUBLES = 'double_barrel double_barrel_sacred_dragon'
# What each real firearm shoots, sheds and does empty; energy weapons, black powder and NTM's odder guns keep NTM's own
SHOOTS = {**of(HENRY, 'lever'), **of('maresleg maresleg_broken', 'maresleg'), **of(AUTO_SHOTGUNS, 'auto_shotgun'), **of(DOUBLES, 'double_barrel'), **of('amat amat_subtlety', 'amat'),
          **of(REVOLVER, 'heavy_revolver'), **of(TOP_BREAK, 'light_revolver'), **of('panzerschreck stinger quadro missile_launcher', 'rocket'), 'uzi': 'uzi', 'greasegun': 'tommy',
          'am180': 'am180', 'mas36': 'mas36', 'spas12': 'spas12', 'liberator': 'liberator', 'stg77': 'aug', 'g3': 'g3', 'carbine': 'carbine', 'star_f': 'light_pistol',
          'lag': 'pistol', 'hangman': 'magnum', 'm2': 'm2'}
QUIETS = {**of('uzi am180', 'smg'), 'greasegun': 'smg45', **of(PISTOL, 'pistol'), **of(f'{HENRY} hangman', 'magnum'), **of('g3 g3_zebra', 'rifle'), 'stg77': 'aug',
          **of(f'maresleg maresleg_broken {DOUBLES} liberator spas12', 'shotgun'), **of(AUTO_SHOTGUNS, 'auto_shotgun'), **of(AMAT, 'amat'), **of('m2 minigun minigun_hell mk108', 'machine_gun')}
CASINGS = {**of(f'uzi greasegun am180 hangman {PISTOL}', '9mm'), 'stg77': '556mm', **of(f'{HENRY} carbine mas36 g3 g3_zebra minigun minigun_hell', '762mm'), **of(f'{AMAT} m2 mk108', '127mm'),
           **of(f'maresleg maresleg_broken {DOUBLES} liberator spas12 {AUTO_SHOTGUNS}', 'shotgun')}
DRY = {**of(' '.join(SINGLES), 'hammer.fall'), **of(f'{HENRY} maresleg maresleg_broken mas36 spas12 {DOUBLES} liberator flaregun {AMAT}', 'striker.fall'), **of(f'{PISTOL} hangman', 'dry.pistol'),
       **of(f'carbine g3 g3_zebra stg77 {AUTO_SHOTGUNS}', 'dry.rifle'), **of('uzi greasegun am180', 'dry.smg_bolt'), 'm2': 'dry.heavy_bolt'}


WHOLE = {('liberator', 'unjam')}  # nothing but what `ADD` says: this clip starts with the gun open
LEVEL = {'round_in': 0.6, 'cartridge_in': 0.6, 'rifle_round_in': 0.7, 'breech_in': 0.8, 'shell_in': 0.8, 'cases_out': 0.5, 'belt.lift': 0.7, 'belt.lay': 0.7}  # heard over and over, or many small things at once


def stops(path, clip, rest_last=()):
    """{part: ([(s, 'leaves' | 'far' | 'home')], how far)} of a clip. `rest_last`: parts whose place is where the clip leaves them."""
    doc, binary = glb_pivot.load(str(path))

    def read(i):
        a = doc['accessors'][i]
        view, width = doc['bufferViews'][a['bufferView']], {'SCALAR': 1, 'VEC3': 3, 'VEC4': 4}[a['type']]
        return np.frombuffer(bytes(binary), '<f4', a['count'] * width, view.get('byteOffset', 0) + a.get('byteOffset', 0)).reshape(-1, width).astype(float)

    out = {}
    for channel in next(a for a in doc['animations'] if a['name'] == clip)['channels']:
        name, kind = doc['nodes'][channel['target']['node']].get('name', ''), channel['target']['path']
        if not name.startswith('motion_') or kind == 'scale':
            continue
        sampler = next(a for a in doc['animations'] if a['name'] == clip)['samplers'][channel['sampler']]
        t, v = read(sampler['input'])[:, 0], read(sampler['output'])
        if len(t) < 2:
            continue
        rest = v[-1 if name[7:] in rest_last else 0]
        away = np.linalg.norm(v - rest, axis=1) if kind == 'translation' else (Rotation.from_quat(v) * Rotation.from_quat(rest).inv()).magnitude() * 0.05
        if away.max() < 0.004 or away.max() < out.get(name[7:], ((), 0))[1]:  # of a part that slides and turns, whichever goes further
            continue
        grid = np.arange(0, t[-1] + 0.005, 0.01)
        way = np.interp(grid, t, away) / away.max()
        seen, state = [], None
        for at, w in zip(grid, way):
            new = 'home' if w < 0.04 else 'far' if w > 0.96 and state != 'far' else None
            if state == 'home' and w >= 0.04:
                seen.append((at, 'leaves'))
                state = 'going'
            if new and new != state:
                if state:
                    seen.append((at, new))
                state = new
            state = state or 'far'
        out[name[7:]] = seen, away.max()
    return out


def gun_class(gun):
    return 'light' if gun in LIGHT else 'heavy' if gun in HEAVY else 'rifle'


def swapped(gun, action, name):
    """The new sound for an old one that keeps its time, or None: it stays as it is."""
    if name in MOVES:
        return f'{gun_class(gun)}.{MOVES[name]}'
    if name == 'magsmallinsert':
        return ('belt.lay' if action != 'unjam' else 'latch.close') if gun in ('m2', 'mk108') else 'round_in' if gun in SINGLES else \
            'breech_in' if gun in ('liberator', 'double_barrel', 'double_barrel_sacred_dragon') else 'latch.close' if action == 'unjam' else 'mag_pistol.in'
    if name == 'magsmallremove':
        return 'belt.lift' if gun in ('m2', 'mk108') else 'cases_out' if gun in SINGLES else 'mag_pistol.out'
    if gun == 'fatman' and name in ('boltopen', 'boltclose'):  # its big spring handle
        return 'heavy_bolt.back' if name == 'boltopen' else 'heavy_bolt.forward'
    if name == 'revolvercock':
        return 'hammer.cock' if gun == 'pepperbox' else 'latch.open'
    return {'shotgunreload': 'shell_in', 'maginsert': {'flaregun': 'shell_in', 'lasrifle': 'mag_pistol.in'}.get(gun, 'mag_heavy.in' if gun_class(gun) == 'heavy' else 'mag_rifle.in'), 'magremove': 'mag_heavy.out' if gun_class(gun) == 'heavy' else 'mag_rifle.out',
            'shotguncockopen': 'pump.back', 'shotguncockclose': 'pump.forward', 'riflecock': 'rifle_round_in' if gun == 'mas36' else 'handle.back',
            'revolverclose': 'lid.close' if gun_class(gun) == 'heavy' else 'latch.close', 'openlatch': 'lid.open' if gun_class(gun) == 'heavy' else 'latch.open',
            'dryfireclick': 'hammer.fall'}.get(name)


def place(gun, d):
    """Puts the sounds into a gun's definition. Safe to run again."""
    import sound_check as check  # it calls this at the end of its own --fix
    sounds, clips, table = d['sounds'], check.clips(d), PARTS.get(gun, {})
    if 'internal' not in d['feed']:
        sounds['magSeated'], sounds['magSeatedEmpty'] = dict(QUIET), dict(QUIET)
    if gun not in ('g3', 'amat', 'amat_penance', 'amat_subtlety'):  # those have MineAssault's own recordings, part by part
        lines, cued = {}, {k.split('.')[0] for k in sounds if check.HANDLING.match(k) and re.search(r'^\w+\.\d+$|^\w+\.[1-9]', k)}  # clip by clip
        for key, sound in list(sounds.items()):
            if key.count('.') == 2 and check.HANDLING.match(key):
                lines.setdefault(key.rsplit('.', 1)[0], []).append(sounds.pop(key))
        for (g, action) in ADD:
            if g == gun and action in clips:
                lines.setdefault(f'{action}.0', [])
        for action in clips:
            if table and check.HANDLING.match(action) and action not in cued:
                lines.setdefault(f'{action}.0', [])
        for line, had in lines.items():
            action = line.split('.')[0]
            if (gun, action) in WHOLE:
                had = []
            glb, clip, start, end, speed = clips.get(action, (None, None, 0, 0, 1))
            moved = stops(glb, clip, [p for p, k in table.items() if k in MAGS and action == 'loadStart']) if glb and table and action not in cued and (gun, action) not in WHOLE and glb.exists() else {}
            part_sounds, ruled = [], False
            for part, kind in table.items():
                seen, far = moved.get(part, ((), 0))
                shut = action == 'loadEnd'  # it starts open: its far stop is where it closes
                mag = kind in MAGS
                opens, closes = (f'{kind}.{e}' for e in ENDS[kind])
                ruled = ruled or bool(seen)
                full = 0.12 if kind == 'lever' else 0  # m: short of it the lever does not reach its stop
                once = kind in ('tube', 'cylinder', 'topbreak', 'break', 'latch', 'lid')
                for at, what in seen:
                    if not start - 0.01 <= at <= end + 0.01:
                        continue
                    if shut and once:
                        sound = closes if what == 'far' else None
                    elif what == 'home':
                        sound = closes
                    elif what == ('leaves' if kind in AT_ONCE else 'far'):
                        sound = opens
                    elif what == 'leaves' and kind == 'bolt':  # turned up out of its lock first
                        sound = 'bolt.lift'
                    else:
                        sound = None
                    if mag and action == 'loadStart' and sound == opens:
                        sound = None
                    if sound:
                        part_sounds.append((float(at), sound, 0.6 if full and far < full and sound == opens else 1))
            if action in INSPECTS:
                had = [s for s in had if not check.FOLEY.search(s['event']) and s['event'].split('/')[-1] not in MOVES]
            result = []
            for sound in had:
                name = sound['event'].split(':')[-1]
                last = name.split('.')[-1].split('/')[-1]
                if ruled and (MECHANISM.search(name) and last not in KEEP.get(gun, ()) or 'db_short_reload_empty' in name
                              or name.startswith(NAME) and name.split('.')[1] in table.values()):
                    continue
                new = swapped(gun, action, last)
                if new:
                    was = check.heard(sound['event'])
                    now = check.heard(f'wfntm:{NAME}{new}')
                    sound['event'] = f'wfntm:{NAME}{new}'
                    sound['delay'] = round(max(0.0, sound.get('delay', 0) + (was[1] - now[1]) / speed), 3)
                    sound['volume'] = 1.0 if RACKING.search(NAME + new) else LEVEL.get(new) or round(float(min(1, sound.get('volume', 1) * 10 ** ((was[0] - now[0]) / 20))), 2)
                result.append(sound)
            made = [] if any(s['event'].endswith(n) for s in had for _, n in ADD.get((gun, action), ())) else [(at, n, LEVEL.get(n, 1)) for at, n in ADD.get((gun, action), ())]
            for at, name, volume in part_sounds + made:
                event = f'wfntm:{NAME}{name}'
                result.append({'event': event, 'range': 16, 'delay': round(max(0.0, float((at - start) / speed - check.heard(event)[1])), 3), 'volume': float(volume)})
            for i, sound in enumerate(sorted(result, key=lambda s: s.get('delay', 0))):
                sounds[f'{line}.{i}'] = sound
    for key, sound in sounds.items():
        if key.startswith(INSPECTS) and IDLE.search(sound['event']):
            sound['volume'] = 0.0  # its place in the clip's own list has to stay
    for key, event in {'fire': f'shot.{SHOOTS.get(gun)}', 'fire3p': f'shot_far.{SHOOTS.get(gun)}', 'fireSuppressed': f'quieted.{QUIETS.get(gun)}',
                       'fireSuppressed3p': f'quieted.{QUIETS.get(gun)}', 'casing': f'casing.{CASINGS.get(gun)}', 'dryFire': DRY.get(gun)}.items():
        if key in sounds and event and not event.endswith('None'):
            sounds[key] = {**sounds[key], 'event': f'wfntm:{NAME}{event}'}
    if gun == 'g3_zebra':  # silenced for good
        sounds['fire'], sounds['fire3p'] = ({**sounds[key], 'event': f'wfntm:{NAME}quieted.rifle'} for key in ('fire', 'fire3p'))
    if gun == 'amat_penance':
        sounds['fire'], sounds['fire3p'] = ({**sounds[key], 'event': f'wfntm:{NAME}quieted.amat'} for key in ('fire', 'fire3p'))


def main(args):
    if args[:1] == ['cut']:
        return cut(*args[1:3])
    import sound_check as check
    for file, gun, d in check.guns(args):
        place(gun, d)
        file.write_text(json.dumps(d, indent=2) + '\n')


if __name__ == '__main__':
    main(sys.argv[1:])
