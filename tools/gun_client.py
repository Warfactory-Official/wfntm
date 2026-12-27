#!/usr/bin/env python3
"""Standalone gun-testing client: `gradlew runGunClient` in run/guns/minecraft (wfntm and its dependencies only, no
Prism), muted, on Hyprland workspace 15, breathing sway off so frame captures are steady. Live pack = src/main/resources.

  gun_client.py start   boot, open the range world (copied from run/world once), build a platform in the sky
  gun_client.py stop    stop the client this tool started
  GUN_HEADLESS=1 gun_client.py start    in its own headless gamescope: no window on any desktop
  GUN_WAV=out.wav gun_client.py start   unmuted, but OpenAL writes to that file instead of any sound device
  then: WFNTM_INSTANCE=<printed path> for anim_test / anim_capture-based scripts
"""
import gzip
import os
import re
import shutil
import signal
import socket
import subprocess
import sys
import time
from pathlib import Path

from checkouts import checkout

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / 'run/guns'
GAME = BASE / 'minecraft'  # ma_mcp's --instance takes this parent as an absolute path
PID = BASE / 'client.pid'
LOG = BASE / 'client.log'
WORLD = 'wf_showcase_guns'
PORT = 25592  # not the Prism harness port, nor another worktree's gun client (25591)
PLAYER = 'SilentYeti69'

sys.path.insert(0, str(checkout('MineAssault') / 'tools'))
import ma_mcp  # noqa: E402


def write(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text)


def patch(path, key, value, sep):
    """Set `key<sep>value` in a config the game may already have written."""
    text = path.read_text() if path.exists() else ''
    text, n = re.subn(rf'(?m)^(\s*{re.escape(key)}\s*{sep.strip()}\s*).*$', rf'\g<1>{value}', text)
    write(path, text if n else text + f'{key}{sep}{value}\n')


WAV = os.environ.get('GUN_WAV')
HEADLESS = ['gamescope', '--backend', 'headless', '-W', '1920', '-H', '1080', '-w', '1920', '-h', '1080', '-r', '60',
            '--force-windows-fullscreen', '--'] if os.environ.get('GUN_HEADLESS') else []


def audio_env():
    """OpenAL Soft's wave writer as the only driver: nothing can reach the speakers (no backend => silence)."""
    if not WAV:
        return {}
    conf = BASE / 'alsoft.conf'
    write(conf, f'[wave]\nfile = {Path(WAV).resolve()}\n')
    return {'ALSOFT_DRIVERS': 'wave', 'ALSOFT_CONF': str(conf)}


def prepare():
    options = GAME / 'options.txt'
    # vsync off: the compositor shows a hidden window about one frame a second
    for key, value in (('soundCategory_master', '1.0' if WAV else '0.0'), ('soundCategory_music', '0.0'),
                       ('soundCategory_ambient', '0.0'), ('soundCategory_weather', '0.0'), ('pauseOnLostFocus', 'false'), ('onboardAccessibility', 'false'),
                       ('tutorialStep', 'none'), ('fov', '1.0'),  # 110, the FOV the user plays at: guns are drawn at it
                       ('skipMultiplayerWarning', 'true'), ('renderDistance', os.environ.get('GUN_VIEW', '6')),
                       ('enableVsync', 'false'), ('maxFps', '60')):
        patch(options, key, value, ':')
    neo = GAME / 'config/neoforge-client.toml'  # a load warning screen would stall the harness before the title
    if not neo.exists():
        write(neo, '')
    patch(neo, 'showLoadWarnings', 'false', ' = ')
    # quiet mutes the master volume: off for a GUN_WAV recording, which only ever reaches the file
    write(GAME / 'mineassault/harness.json', f'{{"mcp": {PORT}, "quiet": {"false" if WAV else "true"}}}')
    systems = GAME / 'config/mineassault/systems.toml'
    if not systems.exists():
        write(systems, '[systems]\n\tharness = true\n')
    patch(systems, 'harness', 'true', ' = ')
    server = GAME / 'config/mineassault/server.toml'
    if not server.exists():
        write(server, '[sway]\n\tscale = 0.0\n')
    patch(server, 'scale', '0.0', ' = ')
    if not (GAME / 'saves' / WORLD).exists():
        shutil.copytree(ROOT / 'run/world', GAME / 'saves' / WORLD, ignore=shutil.ignore_patterns('session.lock'))
        rename(GAME / 'saves' / WORLD / 'level.dat', WORLD)


def rename(level, name):
    """The harness only stages worlds whose level name (not folder) starts wf_showcase_."""
    data = gzip.decompress(level.read_bytes())
    at = data.index(b'\x08\x00\x09LevelName') + 12
    end = at + 2 + int.from_bytes(data[at:at + 2])
    level.write_bytes(gzip.compress(data[:at] + len(name).to_bytes(2) + name.encode() + data[end:]))


def alive():
    try:
        os.killpg(int(PID.read_text()), 0)
        return True
    except (OSError, ValueError):
        return False


def windows():
    """This client's Hyprland windows, by working directory: the game is the Gradle daemon's child, not ours."""
    return [c for c in ma_mcp.clients()
            if os.path.realpath(f'/proc/{c["pid"]}/cwd') == os.path.realpath(GAME)]


def stage(command, as_player=True):
    ma_mcp.tool(PORT, 'stage_command', {'command': command, **({'as_player': PLAYER} if as_player else {})})


def start():
    if alive():
        sys.exit('already running')
    with socket.socket() as probe:  # else we would drive whoever's client holds it
        if probe.connect_ex(('127.0.0.1', PORT)) == 0:
            sys.exit(f'port {PORT} is in use: another client is running')
    prepare()
    if not HEADLESS:
        ma_mcp.harness_rule(True)  # open on workspace 15 without focus
    try:
        with LOG.open('w') as log:
            p = subprocess.Popen([*HEADLESS, './gradlew', '--offline', '-PlocalAhf', 'runGunClient'], cwd=ROOT, stdout=log, stderr=log,
                                 env={**os.environ, **audio_env(), 'JAVA_HOME': '/usr/lib/jvm/java-21-openjdk'}, start_new_session=True)
        PID.write_text(str(p.pid))
        deadline, reports = time.time() + 600, ROOT / 'run/guns/minecraft/crash-reports'
        crashed = set(reports.glob('*'))
        while True:
            if p.poll() is not None or time.time() > deadline or set(reports.glob('*')) - crashed:
                stop()
                sys.exit(f'the client did not start, see {LOG}')
            try:
                if ma_mcp.status(PORT).get('ready'):
                    break
            except Exception:
                pass
            time.sleep(2)
        for c in windows():
            if c['workspace']['name'] != ma_mcp.WS:
                subprocess.run(['hyprctl', 'dispatch', f'hl.dsp.window.move({{ workspace = {ma_mcp.WS}, follow = false, '
                                f'window = "address:{c["address"]}" }})'], capture_output=True)
        time.sleep(1)  # a fixed size: tiled beside another test client it comes out half width
        for c in windows():
            at = f'window = "address:{c["address"]}"'
            for dispatch in (f'float({{ action = "on", {at} }})', f'resize({{ x = 1920, y = 1036, {at} }})'):
                subprocess.run(['hyprctl', 'dispatch', f'hl.dsp.window.{dispatch}'], capture_output=True)
    finally:
        if not HEADLESS:
            ma_mcp.harness_rule(False)
    ma_mcp.tool(PORT, 'open_stage_world', {'name': WORLD})
    for _ in range(120):
        time.sleep(3)
        if ma_mcp.status(PORT).get('levelLoaded'):
            break
    else:
        sys.exit('the range world did not open')
    time.sleep(8)
    for command in ('gamemode creative', 'gamerule doDaylightCycle false', 'gamerule doWeatherCycle false',
                    'gamerule doMobSpawning false', 'time set noon', 'weather clear', 'tp @s 0.5 250 0.5 0 0'):
        stage(command)
    time.sleep(3)
    stage('fill -12 249 -12 12 249 40 smooth_stone')
    stage('tp @s 0.5 250 0.5 0 0')
    print(f'ready. WFNTM_INSTANCE={BASE}')


def stop():
    if alive():
        group = int(PID.read_text())
        os.killpg(group, signal.SIGTERM)
        for _ in range(30):
            if not alive():
                break
            time.sleep(1)
        else:
            os.killpg(group, signal.SIGKILL)
    PID.unlink(missing_ok=True)
    for _ in range(30):  # the game is the Gradle daemon's child: it outlives the wrapper for a few seconds
        if not windows():
            break
        time.sleep(1)
    print('stopped')


if __name__ == '__main__':
    {'start': start, 'stop': stop}[sys.argv[1]]()
