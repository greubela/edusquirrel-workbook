import os, re, json, subprocess, sys
os.chdir(sys.argv[1])
names = {(a,b):c for a,b,c in json.load(open('/tmp/mv/names.json'))}
oldpkgs = {k[0] for k in names}
gone = {'it.evadid.util','it.evadid.util.logging','it.evadid.util.logging.derived'}
# moved file -> old package
moved_old = {}
for line in [] if os.environ.get('NOMOVED') else subprocess.check_output(['git','diff','--cached','--name-status','-M']).decode().splitlines():
  p = line.split('\t')
  if p[0].startswith('R'):
    m = re.search(r'scala/(it/evadid/.*)/[^/]+\.scala$', p[1]); moved_old[p[2]] = m.group(1).replace('/','.')
files = subprocess.check_output(['git','ls-files','*.scala']).decode().split()
files = [f for f in set(files)|set(moved_old) if os.path.exists(f)]
imp_re = re.compile(r'^([ \t]*)import[ \t]+(it\.evadid\.[\w.]+?)\.(\{[^}]*\}|\*|\w+)[ \t]*$', re.M)
pkg_names = {}
for (p,n),np in names.items(): pkg_names.setdefault(p,[]).append(n)
changed=0
for f in files:
  t = open(f).read(); orig = t
  m = re.search(r'^package\s+([\w.]+)', t, re.M); fpkg = m.group(1) if m else ''
  implicit = set()
  if f in moved_old: implicit.add(moved_old[f])
  if fpkg in oldpkgs: implicit.add(fpkg)
  explicit = set()
  def rew(m):
    ind, p, sel = m.groups()
    if p not in oldpkgs: return m.group(0)
    if sel == '*':
      implicit.add(p)
      return '' if p in gone else m.group(0)
    sels = [s.strip() for s in sel.strip('{}').split(',')] if sel.startswith('{') else [sel]
    groups = {}
    for s in sels:
      base = re.split(r'\s+as\s+|\.', s)[0].strip()
      if s == '*': implicit.add(p); np = None if p in gone else p
      else: np = names.get((p, base), p); explicit.add(base)
      if np: groups.setdefault(np, []).append(s)
    out=[]
    for np, ss in groups.items():
      out.append(f'{ind}import {np}.' + (ss[0] if len(ss)==1 and ' as ' not in ss[0] else '{'+', '.join(ss)+'}'))
    return '\n'.join(out)
  t = imp_re.sub(rew, t)
  t = re.sub(r'\n\n\n+(?=import|\S)', lambda m: m.group(0), t)
  # fully qualified references
  for (p,n),np in sorted(names.items(), key=lambda x:-len(x[0][0])):
    t = re.sub(r'(?<![\w.])'+re.escape(p)+r'\.'+n+r'\b', np+'.'+n, t)
  # unqualified uses through implicit packages
  add = []
  body = re.sub(r'^\s*(package|import)\s.*$', '', t, flags=re.M)
  for p in implicit:
    for n in pkg_names.get(p, []):
      np = names[(p,n)]
      if np == fpkg or n in explicit or re.search(r'^import '+re.escape(np)+r'\.(\{[^}]*\b'+n+r'\b|'+n+r'\b)', t, re.M): continue
      if re.search(r'\b'+n+r'\b', body): add.append(f'import {np}.{n}')
  if add:
    add = sorted(set(add))
    lines = t.split('\n')
    idx = max((i for i,l in enumerate(lines) if l.startswith('import ')), default=None)
    if idx is None:
      idx = next(i for i,l in enumerate(lines) if l.startswith('package '))
      lines[idx+1:idx+1] = ['']+add
    else: lines[idx+1:idx+1] = add
    t = '\n'.join(lines)
  if t != orig: open(f,'w').write(t); changed+=1
print('changed', changed)
