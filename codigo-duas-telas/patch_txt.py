import sys,re,pickle,struct; sys.path.insert(0,'/home/claude/txt')
from enc import *
def encode(t):
    out=bytearray();i=0
    while i<len(t):
        if t.startswith('\\n',i): out.append(0xFE); i+=2
        elif t.startswith('\\l',i): out.append(0xFA); i+=2
        elif t.startswith('\\p',i): out.append(0xFB); i+=2
        elif t.startswith('{B',i): out+=bytes([0xFD,int(t[i+2:i+4],16)]); i+=5
        elif t.startswith('[',i):
            j=t.index(']',i)+1; tok=t[i:j]; out.append({v:k for k,v in CM.items()}[tok]); i=j
        else: out.append(INV[t[i]]); i+=1
    return bytes(out)+b'\xff'
out=pickle.load(open('pref2.pkl','rb'))
multi=re.compile(r'(\\n|\\l|\\p)[A-ZÁ-Ú][\wÀ-ú\. ]{1,12}:')
jobs={}
def phone_region(s): return 0x0352000<=s<0x0360000 or 0x1F7D000<=s<0x1F89000
nphone=nintro=0
for s,n,t,k in out:
    ks=set(k.split(','))
    if multi.search(t) or 'Nena' in n: continue
    isphone=('call' in ks or 'mctable' in ks or (ks<= {'none','other'} and phone_region(s))) and 'msg' not in ks
    isintro=ks=={'intro'}
    if not (isphone or isintro): continue
    new=re.sub(r'^[^:]{1,16}: ','',t,count=1)
    jobs[s]=new; nphone+=isphone; nintro+=isintro
# name fixes (twins)
fix={}
for s,n,t,k in out:
    if 0x037EF00<=s<0x037F200:
        base=jobs.get(s,t)
        nt=base.replace('Jenn','Jeni').replace('Cléo','Quitéria')
        if nt!=t: jobs[s]=nt
jobs[0x037F074]='Jeni: Não se enche! A Quitéria\\né durona!'
jobs[0x037F11E]='Quitéria: Ocê é forte demais. Não tive\\nchance. Toma, merece isto.'
jobs[0x037EFB9]='Irene: A Quitéria te pega\\npor isso!'
print('phone',nphone,'intro',nintro,'total',len(jobs))
rom=bytearray(ROM); free=0x1FC9000; reloc=0
for s,new in sorted(jobs.items()):
    t,e=dec(s,600); old=ROM[s:e+1]
    assert encode(t)==old, ('roundtrip','%07X'%s,t)
    nb=encode(new)
    if len(nb)<=len(old):
        rom[s:s+len(old)]=nb+b'\xff'*(len(old)-len(nb))
    else:
        ps=ptrs(s)
        if not ps: print('SEM PONTEIRO %07X'%s, new[:60]); continue
        if not all(x==0xFF for x in rom[free:free+len(nb)+1]): print('NAO LIVRE','%07X'%s,'%X'%free,len(nb),bytes(rom[free:free+len(nb)+1]).hex()); raise SystemExit
        rom[free:free+len(nb)]=nb
        for p in ps: rom[p:p+4]=struct.pack('<I',0x08000000+free)
        reloc+=1; print('reloc %07X -> %07X (%d ptrs)'%(s,free,len(ps)))
        free=(free+len(nb)+4)&~3
open('/home/claude/txt/rom_txt.gba','wb').write(rom)
print('relocated',reloc)
for s in sorted(jobs):
    if 0x037EF00<=s<0x037F200 or s in(0x035EC54,0x0386CAD,0x02DFBA7): print('%07X'%s,jobs[s][:70])
