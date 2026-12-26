#!/usr/bin/env python3
"""Is a carried round in the hand? Reads the traces an `anim_scan.py --out DIR` run left (the game's own pose), prints per load clip the
cm from the round to the nearer drawn fist, worst gun first. Over ~1 cm reads as floating; later frames may be a round let go on purpose.
  python3 tools/carry_gap.py run/anim_scan [gun ...]"""
import json
import sys

import numpy as np

import anim_scan as A
from concurrent.futures import ProcessPoolExecutor
def one(a):
    d,m=a; g=A.Gltf(m['model']); mpu=m['mpu']
    try: x=json.load(open(f"{d}/traces/{m['gun']}__{m['action']}.json"))
    except FileNotFoundError: return
    n=x['nodeNames']; h=next((i for i in range(len(g.nodes)) if g.extras(i).get('mineassaultRole')=='held_round'),None)
    if h is None or g.nodes[h]['name'] not in n: return
    name=g.nodes[h]['name']; cl={k:v[0] for k,v in A.surface(m['model'],mpu,carried=True).items()}; e=g.extras(h); rad=0
    if not cl:
        b,t=(np.array(e.get(k,[0,0,0]),float) for k in('mineassaultRoundBase','mineassaultRoundNose')); cl={name:b+np.linspace(0,1,25)[:,None]*(t-b)}; rad=.5
    last=None; out=[]
    for f in x['frames']:
        v=A.matrix([f['view']])[0]; N=A.matrix(f['nodes']); arms={f'{s}_{A.JOINTS[-1]}':A.matrix([f['arms'][s][f'arm_{s}_'+A.JOINTS[-1]]]) for s in('left','right')}
        r=np.linalg.inv(N[n.index('ma_grip_right')])@N[n.index(name)]; moved=last is not None and np.abs(r[:3,3]-last[:3,3]).max()*mpu>.002; last=r
        if not moved: continue
        gap=[]
        for k,p in cl.items():
            M=v@N[n.index(k)]
            if abs(np.linalg.det(M[:3,:3]))<1e-12: continue
            q=p@M[:3,:3].T+M[:3,3]
            if A.in_view(q).mean()<.3: continue
            gap.append(min(max(100*A.to_fist(q,arms,s,0)-rad,0) for s in('left','right')))
        if gap: out.append((round(f['clipTime'],2),round(min(gap),1)))
    if out: return m['gun'],m['action'],out
if __name__=='__main__':
    d=sys.argv[1]; only=sys.argv[2:]
    M=[(d,m) for m in A.requests(A.PACK,only,A.Path(d).resolve())[1] if 'load' in m['action'].lower()]
    with ProcessPoolExecutor(6) as p: R=[r for r in p.map(one,M) if r]
    for g,a,o in sorted(R,key=lambda r:-np.median([v for _,v in r[2]])): print(g,a,'median',np.median([v for _,v in o]),'|',*(f'{t}:{v}' for t,v in (o if only else o[::3])))
