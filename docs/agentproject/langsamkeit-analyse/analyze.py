import json,sys,collections
p=json.load(open(sys.argv[1]))
nodes={n['id']:n for n in p['nodes']}
parent={}
for n in p['nodes']:
  for c in n.get('children',[]): parent[c]=n['id']
dt=collections.Counter()
for s,d in zip(p['samples'],p['timeDeltas']): dt[s]+=d
total=sum(dt.values())
self_=collections.Counter(); incl=collections.Counter()
for nid,t in dt.items():
  fn=nodes[nid]['callFrame']; self_[(fn['functionName'] or '(anon)')+' '+fn['url'].split('/')[-1]+':'+str(fn['lineNumber'])]+=t
  seen=set(); x=nid
  while x is not None:
    f=nodes[x]['callFrame']; k=(f['functionName'] or '(anon)')+' '+f['url'].split('/')[-1]+':'+str(f['lineNumber'])
    if k not in seen: incl[k]+=t; seen.add(k)
    x=parent.get(x)
print('total ms',total/1000)
print('--- self'); [print(f"{t/total*100:5.1f}% {k}") for k,t in self_.most_common(25)]
print('--- inclusive'); [print(f"{t/total*100:5.1f}% {k}") for k,t in incl.most_common(int(sys.argv[2]) if len(sys.argv)>2 else 60)]
