# Draws each mob's head from the front with its own texture, then shrinks it to a small face
import zipfile,io,numpy as np
from PIL import Image,ImageDraw
Z=zipfile.ZipFile('/mnt/user-data/uploads/26.4.1/minecraft-merged.jar'); NAMES=set(Z.namelist()); mobs={}; cur=None
for l in open('/home/claude/mm/m/heads.txt'):
    p=l.split()
    if p[0]=='M': cur=p[1]; mobs[cur]=dict(tex=p[2],bad=p[3]=='true',polys=[])
    else: mobs[cur]['polys'].append((p[1],[tuple(map(float,v.split(','))) for v in p[3:]]))
S=8; BIG=10
SIDE={'horse','donkey','mule','skeleton_horse','zombie_horse','camel','camel_husk','cod','salmon','tropical_fish','dolphin','parrot','nautilus','zombie_nautilus','tadpole','ender_dragon'}
WHOLE={'cod','salmon','tropical_fish','tadpole'}
SKIP=('tentacle','tendril','hat3','hat4','left_head','right_head','feather','bristle','mole')
# Parts left out per mob, because they would make the face itself too small
LESS={'piglin':('ear',),'piglin_brute':('ear',),'zombified_piglin':('ear',),'strider':('leg',),'witch':('hat2',),'copper_golem':('antenna','lightning'),'hoglin':('ear',),'zoglin':('ear',)}
for h in ('horse','donkey','mule','skeleton_horse','zombie_horse'): LESS[h]=('mane',)
ONLY={'horse':1,'donkey':1,'mule':1,'skeleton_horse':1,'zombie_horse':1}   # without the neck, which is the first part itself
MOST=12
def parts(n):
    P=[q for q in mobs[n]['polys'] if not any(x in q[0] for x in SKIP+LESS.get(n,()))]
    if n in ONLY: P=[q for q in P if q[0].count('/')>1]
    if n=='wither': return [q for q in P if 'center_head' in q[0]]
    return P if n in WHOLE else [q for q in P if 'head' in q[0]] or P
def main(ps,th,tw):
    """The biggest cube: how it is turned, and how long one pixel of its texture is."""
    # Not the hat, which is a little bigger than its texture
    best=max([q for q in ps if 'hat' not in q[0] and 'outer' not in q[0]] or ps,key=lambda q:np.linalg.norm(np.cross(np.subtract(q[1][1][:3],q[1][0][:3]),np.subtract(q[1][3][:3],q[1][0][:3]))))
    i=ps.index(best); dirs=[]
    for name,q in ps[max(0,i-5):i+6]:
        if name!=best[0]: continue
        for k in (1,3):
            e=np.subtract(q[k][:3],q[0][:3]).astype(float); l=np.linalg.norm(e)
            if l>1e-3 and all(abs(e@d)/l<.9 for d in dirs) and len(dirs)<3: dirs.append(e/l)
    q=best[1]; e=np.linalg.norm(np.subtract(q[1][:3],q[0][:3])); t=np.hypot((q[1][3]-q[0][3])*tw,(q[1][4]-q[0][4])*th); unit=e/max(t,1e-6)
    R=np.eye(3)
    if len(dirs)==3:
        D=np.array(dirs); left=[0,1,2]; R=np.zeros((3,3))
        for ax in np.argsort(-abs(D).max(0)):
            j=max(left,key=lambda j:abs(D[j][ax])); left.remove(j); R[ax]=D[j]*np.sign(D[j][ax] or 1)
    return R,unit
def turn(ps): return [(p,[(v[2],v[1],v[0],v[3],v[4]) for v in q]) for p,q in ps]
def face(n):
    t=tex(mobs[n]['tex']).copy(); g=mobs[n]['tex']; ns,p=g.split(':')
    for x in (p.replace('.png','_eyes.png'),p.replace('cave_spider.png','spider_eyes.png'),p.rsplit('/',1)[0]+'/spider_eyes.png' if 'spider' in p else ''):
        if x and x!=p and f'assets/{ns}/{x}' in NAMES:
            e=tex(ns+':'+x); m=(e[...,3]>25)&(e[...,:3].sum(2)>0); t[m]=e[m]; break
    ps=parts(n); R,unit=main([q for q in ps if '/hat' not in q[0]] if n!='illusioner' else [(a.replace('hat','cap'),q) for a,q in ps],*t.shape[:2])
    ps=[(a,[(*(R@np.array(v[:3])/unit),v[3],v[4]) for v in q]) for a,q in ps]
    if n in SIDE: ps=turn(ps)
    im=render(ps,t); a=im[...,3]>0; ys=np.where(a.any(1))[0]; xs=np.where(a.any(0))[0]
    return shrink(im[ys.min():ys.max()+1,xs.min():xs.max()+1],n)
def render(polys,tex):
    P=np.array([[v[:2] for v in q] for _,q in polys]); lo=P.min((0,1)); hi=P.max((0,1)); w,h=np.ceil((hi-lo)*S).astype(int)+1
    im=np.zeros((h,w,4),np.uint8); zb=np.full((h,w),1e9); th,tw=tex.shape[:2]
    for _,q in polys:
        a,b,c,d=[np.array(v) for v in q]
        o=(a[:2]-lo)*S; e1=(b[:2]-a[:2])*S; e2=(d[:2]-a[:2])*S; det=e1[0]*e2[1]-e1[1]*e2[0]
        if abs(det)<.5: continue
        c4=np.array([(v[:2]-lo)*S for v in (a,b,c,d)]); x0,y0=np.floor(c4.min(0)).astype(int); x1,y1=np.ceil(c4.max(0)).astype(int)
        Y,X=np.mgrid[max(0,y0):min(h,y1+1),max(0,x0):min(w,x1+1)]
        if X.size==0: continue
        px=X+.5-o[0]; py=Y+.5-o[1]; s=(px*e2[1]-py*e2[0])/det; t=(e1[0]*py-e1[1]*px)/det
        z=a[2]+s*(b[2]-a[2])+t*(d[2]-a[2]); u=a[3]+s*(b[3]-a[3])+t*(d[3]-a[3]); v=a[4]+s*(b[4]-a[4])+t*(d[4]-a[4])
        ok=(s>=0)&(s<1)&(t>=0)&(t<1)
        c=tex[np.clip((v*th).astype(int),0,th-1),np.clip((u*tw).astype(int),0,tw-1)]; ok&=(c[...,3]>25)&(z<zb[Y,X]-1e-4)
        im[Y[ok],X[ok]]=c[ok]; zb[Y[ok],X[ok]]=z[ok]
    return im
def tex(n):
    ns,p=n.split(':'); return np.asarray(Image.open(io.BytesIO(Z.read(f'assets/{ns}/{p}'))).convert('RGBA'))
# Which piece of a head that is too big to show: columns from the left, middle or right, and rows from the top or bottom
CROP={'camel':('left','top'),'camel_husk':('left','top'),'creaking':('middle','top'),'llama':('middle','top'),'trader_llama':('middle','top'),'axolotl':('middle','top'),'panda':('middle','top'),'copper_golem':('middle','bottom'),'witch':('middle','bottom'),'salmon':('left','top'),'goat':('middle','top'),'bogged':('middle','bottom')}
ROWS={'copper_golem':8,'llama':10,'trader_llama':10}
WIDE={'panda':13}
def shrink(im,name):
    """One pixel of the texture is one pixel of the face where that fits. Huge heads are made smaller by a whole number, also exactly."""
    h,w=im.shape[:2]; W,H=max(1,round(w/S)),max(1,round(h/S)); k=1
    if name not in CROP:
        while W/k>MOST or H/k>MOST: k+=1
    W2,H2=-(-W//k),-(-H//k); out=np.zeros((H2,W2,4),np.uint8)
    for y in range(H2):
        for x in range(W2):
            b=im[y*k*S:(y+1)*k*S,x*k*S:(x+1)*k*S].reshape(-1,4); f=b[b[:,3]>0]
            if len(b) and len(f)*2>=len(b):
                c,n_=np.unique(f[:,:3],axis=0,return_counts=True)
                if k==1: col=c[n_.argmax()]
                else: # keep what stands out, which is mostly the eyes
                    mean=f[:,:3].mean(0); far=(abs(c-mean).sum(1)*(n_>=len(f)/(k*k)*.9)).argmax(); col=c[far] if n_[far]>=len(f)*.24 and abs(c[far]-mean).sum()>110 else mean.round()
                out[y,x]=(*col,255)
    # A tiny head grows in the middle and at its top and bottom, so the eyes keep their size
    H2,W2=out.shape[:2]
    if W2<=5 and H2<=5: out=out.repeat(2,0).repeat(2,1)
    elif W2<=6 and H2<=6 and name not in SIDE:
        m=W2//2; out=out[:,sorted([*range(W2),m-1,m])]; out=out[sorted([*range(H2),0]+([H2-1] if H2>5 else []))]
    if name in CROP:
        c,r=CROP[name]; m=WIDE.get(name,MOST); n=ROWS.get(name,MOST); H2,W2=out.shape[:2]
        x={'left':0,'middle':max(0,(W2-m)//2),'right':max(0,W2-m)}[c]; out=out[:,x:x+m]; out=out[-n:] if r=='bottom' else out[:n]
    return out
# These came out better when they were shrunk the simple way
KEEP={'ghast','happy_ghast','warden','ender_dragon','sulfur_cube','tropical_fish','tadpole','bat','nautilus','zombie_nautilus','elder_guardian','guardian','silverfish','skeleton_horse','bee','armadillo','parrot'}
OLD={l.split()[0]:l for l in open('/tmp/faces_before.txt')}
def squid(n):
    """Its real pixels without a few plain rows and columns, and the start of its tentacles."""
    t=tex(mobs[n]['tex']); ps=parts(n); R,u=main(ps,*t.shape[:2]); im=render([(a,[(*(R@np.array(v[:3])/u),v[3],v[4]) for v in q]) for a,q in ps],t)
    f=im[S//2:16*S:S,S//2:12*S:S][[0,1,3,4,5,6,7,8,9,12,15]]; f=np.delete(f,(5,6),1)
    legs=np.zeros((2,10,4),np.uint8); legs[:,[0,1,4,5,8,9]]=f[-1,[0,1,4,5,8,9]]; return np.concatenate([f,legs])
# A dolphin's head alone looks like a box, so this is a small whole one in its own colours
DOLPHIN=("......t......",".....tt.....t","...tttttt..tt","..tttttttttt.","mmmkwmmmmmtt.","llllllllll.tt","....llll....t",".....m.......")
def dolphin(): C=dict(t=(173,195,218),m=(138,154,180),l=(188,207,217),k=(5,5,24),w=(255,255,255)); return np.array([[(*C[c],255) if c in C else (0,0,0,0) for c in r] for r in DOLPHIN],np.uint8)
if __name__=='__main__':
    names=sorted(mobs); o=Image.new('RGB',(12*110,-(-len(names)//12)*120),(70,100,50)); d=ImageDraw.Draw(o)
    for i,n in enumerate(names):
        m=mobs[n]; f=squid(n) if 'squid' in n else dolphin() if n=='dolphin' else face(n); m['face']=f
        t=Image.fromarray(f).resize((f.shape[1]*8,f.shape[0]*8),0); o.paste(t,(i%12*110+8,i//12*120+8),t); d.text((i%12*110+4,i//12*120+102),n[:17],fill=(255,255,255))
    with open('/tmp/faces_new.txt','w') as out:
        for n in names:
            f=mobs[n]['face']
            if n in KEEP: out.write(OLD[n]); continue
            out.write(f"{n} {f.shape[1]} "+''.join('%02x%02x%02x'%tuple(c[:3]) if c[3] else '......' for c in f.reshape(-1,4))+'\n')
    o.save('/home/claude/mm/m/faces.png'); print({n:mobs[n]['face'].shape[:2][::-1] for n in names})
