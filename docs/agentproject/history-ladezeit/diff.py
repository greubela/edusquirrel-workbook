import json,sys,collections
def load(f):
  p=json.load(open(f)); nodes={n['id']:n for n in p['nodes']}; parent={}
  for n in p['nodes']:
    for c in n.get('children',[]): parent[c]=n['id']
  dt=collections.Counter()
  for s,d in zip(p['samples'],p['timeDeltas']): dt[s]+=d
  incl=collections.Counter(); self_=collections.Counter()
  key=lambda f:(f['functionName'] or '(anon)')+' '+f['url'].split('/')[-1]+':'+str(f['lineNumber'])
  for nid,t in dt.items():
    self_[key(nodes[nid]['callFrame'])]+=t; seen=set(); x=nid
    while x is not None:
      k=key(nodes[x]['callFrame'])
      if k not in seen: incl[k]+=t; seen.add(k)
      x=parent.get(x)
  busy=sum(t for nid,t in dt.items() if nodes[nid]['callFrame']['functionName'] not in ('(idle)','(program)'))
  return incl,self_,busy
a,sa,ba=load(sys.argv[1]); b,sb,bb=load(sys.argv[2])
print('busy ms',ba/1000,bb/1000)
d=collections.Counter({k:b[k]-a.get(k,0) for k in b})
print('--- inclusive diff'); [print(f"{t/1000:8.0f} ms {k}") for k,t in d.most_common(45)]
d=collections.Counter({k:sb[k]-sa.get(k,0) for k in sb})
print('--- self diff'); [print(f"{t/1000:8.0f} ms {k}") for k,t in d.most_common(20)]
