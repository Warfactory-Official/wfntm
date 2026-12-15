#!/usr/bin/env python3
"""Cheap harness checks that answer in a few lines of text (no screenshots unless --img).

  qa.py cycle                     build, and restart the harness only if the installed jar differs or the game is down
  qa.py reload GUN AMMO [--img]   reload once; reports feed change, clip length, hand NDC boxes, and when node `ma_round` is
                                  visible (scale of its palette matrix, from gun_trace watch). --img saves one 4-frame 960px strip.
"""
import hashlib, json, math, shutil, subprocess, sys, time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import anim_capture as ac, anim_test as t

ROOT = Path(__file__).resolve().parents[1]
MA = Path.home() / 'Codebases/MineAssault'
MC = Path.home() / '.local/share/PrismLauncher/instances/WFLib Continuum Test/minecraft'
JAR = ROOT / 'build/libs/wfntm-0.1.0.jar'
GRADLE = ['./gradlew', '--no-daemon', '-q', 'build', '-x', 'test', '-Pwflib_version=1.8.49', '--init-script', str(Path.home() / '.gradle/wfntm-local-ca.gradle')]


def sh(*a, **k):
    return subprocess.run(a, capture_output=True, text=True, **k)


def up():
    r = sh('python3', str(MA / 'tools/ma_mcp.py'), '--instance', t.INSTANCE, 'call', 'get_status', '{}')
    return 'levelLoaded":true' in r.stdout


def md5(p):
    return hashlib.md5(Path(p).read_bytes()).hexdigest() if Path(p).exists() else ''


def cycle():
    b = subprocess.run(GRADLE, cwd=ROOT, env={**__import__('os').environ, 'JAVA_HOME': '/usr/lib/jvm/java-21-openjdk'}, capture_output=True, text=True)
    if b.returncode:
        print('BUILD FAIL', *[l for l in b.stdout.splitlines() + b.stderr.splitlines() if 'error' in l][:5], sep='\n'); return 1
    dst = MC / 'mods/wfntm-0.1.0.jar'
    same, alive = md5(JAR) == md5(dst), up()
    if same and alive:
        print('cycle: jar unchanged, game up'); return 0
    if alive:
        sh('python3', str(MA / 'tools/ma_mcp.py'), '--instance', t.INSTANCE, 'stop'); time.sleep(6)
    if 'EntryPoint' in sh('ps', '-eo', 'args').stdout:
        print('ABORT: another Java (the user\'s game?) is running'); return 1
    shutil.copy(JAR, dst)
    (MC / 'mineassault/harness-session.json').unlink(missing_ok=True)
    s = sh('python3', str(MA / 'tools/ma_mcp.py'), '--instance', t.INSTANCE, '--keep', '--timeout', '400', 'start', timeout=480)
    if 'ready' not in s.stdout:
        log = (MC / 'logs/latest.log').read_text(errors='replace')
        i = log.find('PackException')
        print('START FAIL', log[i:i + 400] if i >= 0 else s.stdout[-300:]); return 1
    t.call('open_stage_world', {'name': 'wf_showcase_wfntm'})
    while not up():
        time.sleep(3)
    time.sleep(12)
    print('cycle: restarted, world up'); return 0


def sc(c):
    return t.call('stage_command', {'command': c, 'as_player': 'SilentYeti69'})


def reload(gun, ammo, img):
    sc('clear SilentYeti69'); sc(f'give SilentYeti69 wfntm:gun_{gun}'); sc(f'give SilentYeti69 {ammo} 4')
    sc('tp SilentYeti69 700.5 -59 -2680.5 0 10'); time.sleep(1)
    ac.clear_screens(t.INSTANCE); ac.key(t.INSTANCE, 'key.hotbar.1', 'click'); time.sleep(2)
    before = t.state(reset=True)
    t.call('gun_trace', {'watch': 'ma_round'})
    ac.key(t.INSTANCE, 'key.mineassault.reload', 'click')
    shots, t0, busy = [], time.time(), None
    while time.time() - t0 < 9:
        time.sleep(0.25)
        if img and len(shots) < 4 and time.time() - t0 > 0.4 + len(shots) * 0.9:
            p = f'/tmp/claude-1000/qa{len(shots)}.png'; t.call('screenshot', {'file': p, 'max_width': 480}); shots.append(p)
        s = t.state()
        if s.get('busy'): busy = s.get('clipLength')
        if busy and not s.get('busy'): break
    after = t.state()
    raw = t.call('gun_trace', {'read_watch': True}); t.call('gun_trace', {'watch': ''})
    rows = json.loads(raw[raw.find('['):raw.rfind(']') + 1].replace('\\"', '"') or '[]')
    vis = [(r[0], math.sqrt(r[1] ** 2 + r[2] ** 2 + r[3] ** 2)) for r in rows]
    on = [m for m, sc_ in vis if sc_ > 1e-3]
    out = {'feed': f"{t.rounds(before)[1]}->{t.rounds(after)[1]}", 'clip_s': busy,
           'round_frames': f'{len(on)}/{len(vis)}', 'round_visible_s': round((on[-1] - on[0]) / 1000, 2) if on else 0,
           'hands': {r: h['ndcBox'] for r, h in after.get('hands', {}).items() if h['framesOutside']}}
    print(json.dumps(out))
    if shots:
        from PIL import Image
        W = Image.new('RGB', (960, 540))
        for i, p in enumerate(shots): W.paste(Image.open(p).resize((480, 270)), ((i % 2) * 480, (i // 2) * 270))
        W.save('/tmp/claude-1000/qa.jpg', quality=60); print('img /tmp/claude-1000/qa.jpg')


if __name__ == '__main__':
    a = sys.argv[1:]
    if a[:1] == ['cycle']: sys.exit(cycle())
    elif a[:1] == ['reload']: reload(a[1], a[2], '--img' in a)
