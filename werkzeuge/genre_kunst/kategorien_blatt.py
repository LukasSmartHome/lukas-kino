"""Übersicht: neue Hintergründe mit neuen Schriftzügen und den hellen Verläufen, so wie es später aussehen soll. blatt.py [klein|gross] [Namen]"""
import json, os, sys, numpy as np, cv2
from PIL import Image
M=os.environ.get("NEU","neu/"); G=json.load(open(M+"genre.json"))["kategorien"]
art=sys.argv[1]; N=sys.argv[2:] or list(G); R=[]
D=np.array([8,6,5],np.float32); y,x=np.mgrid[0:1080,0:1920].astype(np.float32)
for n in N:
    k=G[n]; f=cv2.imread(M+k["datei"]+"_breit.jpg").astype(np.float32); T=k["titel"]
    a=np.interp(x[0]/1250,[0,.5,1],[.50,.30,0])[None,:,None]; f=f*(1-a)+D*a
    a=np.interp((1080-y[:,0])/600,[0,.5,1],[.92,.62,0])[:,None,None]; f=f*(1-a)+D*a
    t=np.asarray(Image.open(M+k["datei"]+"_titel.webp").convert("RGBA")).astype(np.float32); al=t[...,3:]/255
    t=np.dstack([t[...,:3]*al,t[...,3:]]); t=cv2.resize(t,(T["b"],T["h"]),interpolation=cv2.INTER_AREA); al=t[...,3:]/255
    X,Y=104-T["x"],330-T["y"]; h,w=t.shape[:2]; f[Y:Y+h,X:X+w]=f[Y:Y+h,X:X+w]*(1-al)+t[...,2::-1]
    f=np.clip(f,0,255).astype(np.uint8); R.append(f[110:440,30:1330] if art=="klein" else f)
if art=="klein":
    R=[cv2.resize(r,(975,248),interpolation=cv2.INTER_AREA) for r in R]
    while len(R)%2: R.append(R[0]*0)
    b=np.vstack([np.hstack(R[i:i+2]) for i in range(0,len(R),2)])
else: b=np.vstack([cv2.resize(r,(1280,720),interpolation=cv2.INTER_AREA) for r in R])
cv2.imwrite("blatt_%s.jpg"%art,b,[1,88]); print(b.shape)
