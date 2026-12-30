import zlib,struct,random,os
os.makedirs('.github/bars/p',exist_ok=True)
def png(w,h,c,f):
    random.seed(f); row=lambda y:b'\0'+b''.join(bytes(max(0,min(255,v+random.randint(-9,9))) for v in c) for x in range(w))
    d=b''.join(row(y) for y in range(h)); k=lambda t,b:struct.pack('>I',len(b))+t+b+struct.pack('>I',zlib.crc32(t+b))
    open(f,'wb').write(b'\x89PNG\r\n\x1a\n'+k(b'IHDR',struct.pack('>IIBBBBB',w,h,8,2,0,0,0))+k(b'IDAT',zlib.compress(d,1))+k(b'IEND',b''))
C=[(200,40,40),(40,140,40),(40,60,200),(180,120,20),(130,30,150),(20,140,150)]
n=0
for r in range(24):
    for c in range(6): png(360,240,C[(r+c)%6],'.github/bars/p/%d.png'%n); n+=1
h='<!DOCTYPE html><meta name=viewport content="width=device-width,initial-scale=1"><title>Pics</title><style>body{margin:0;background:#fff}.g{display:grid;grid-template-columns:repeat(6,1fr);gap:16px;padding:16px}img{width:100%;height:150px;display:block}.b{height:40px;background:#e0a}</style>'
for r in range(24): h+='<div class=g>'+''.join('<img loading=lazy src="p/%d.png">'%(r*6+c) for c in range(6))+'</div>'+('<div class=b></div>' if r%3==2 else '')
open('.github/bars/pics.html','w').write(h)
