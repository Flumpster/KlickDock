import sys,re
s=open(sys.argv[1],errors='replace').read()
m=re.search(r'----- pid \d+ at ([\d: .-]+)',s); print('=====',m.group(1) if m else sys.argv[1])
m=re.search(r'^"main".*?(?=\n\n)',s,re.S|re.M)
if m:
    l=[x.strip() for x in m.group(0).split('\n')]
    print(l[0][-60:]); print('\n'.join('  '+x for x in l if x.startswith(('at ','- ','native'))) [:3500])
m=re.search(r'^"RenderThread".*?(?=\n\n)',s,re.S|re.M)
if m: print('  RT '+'\n  RT '.join(x.strip() for x in m.group(0).split('\n') if 'native' in x or 'at ' in x)[:1500])
for t in ('AdBlock','pool-','Chrome_InProcGp','VizWebView','ThreadPool'):
    for q in re.findall(r'^"('+t+r'[^"]*)".*?\n((?:  .*\n)*)',s,re.M): 
        if 'state=R' in q[1] or 'Runnable' in q[1]: print('  RUN',q[0])
