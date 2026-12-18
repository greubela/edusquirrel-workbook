import re,sys
lines=open('/home/user/edusquirrel-workbook/artifacts/newest/client.js').read().split('\n')
for l in open(sys.argv[1]):
    m=re.search(r'client\.js:(\d+)',l)
    if m and '(anon)' in l:
        n=int(m.group(1)); ctx=' '.join(lines[max(0,n-3):n+1])
        nm=re.findall(r'\$c_([A-Za-z0-9_$]+)\.prototype\.([A-Za-z0-9_]+)',ctx) or re.findall(r'function (\$[A-Za-z0-9_]+)',ctx)
        l=l.rstrip()+'   <= '+str(nm[-1] if nm else ctx[:120])[:150]+'\n'
    print(l,end='')
