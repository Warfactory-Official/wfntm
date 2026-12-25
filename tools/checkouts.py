"""Sibling checkouts: $WFNTM_CHECKOUTS (os.pathsep list of parent folders), beside this repo (`-merge` twin first), ~/Codebases."""
import os
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SUFFIX = ROOT.name.removeprefix('wfntm')
ALIASES = {'WFLib': ('WFLib', 'WF-Ballistics')}


def checkout(name):
    parents = [*(Path(p) for p in os.environ.get('WFNTM_CHECKOUTS', '').split(os.pathsep) if p), ROOT.parent, Path.home() / 'Codebases']
    names = ALIASES.get(name, (name,))
    tried = [p / f'{n}{s}' for p in parents for s in dict.fromkeys((SUFFIX, '')) for n in names]
    return next((p for p in tried if p.exists()), tried[-1])
