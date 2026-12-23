import json, sys, numpy as np, cv2
sys.path.insert(0,'../genre'); from titel import K, LI, OB, HO
J=json.load(open('titel.json')); N=sys.argv[1:] or list(K); R=[]
for n in N:
    d=K[n][0]; f=cv2.imread('../genre/aus3/%s_breit.jpg'%d).astype(np.float32); y,x=np.mgrid[0:1080,0:1920].astype(np.float32); D=np.array([8,6,5],np.float32)
    a=np.interp(x[0]/1250,[0,.5,1],[.50,.30,0])[None,:,None]; f=f*(1-a)+D*a; a=np.interp((1080-y[:,0])/600,[0,.5,1],[.92,.62,0])[:,None,None]; f=f*(1-a)+D*a
    from PIL import Image
    t=np.asarray(Image.open('aus/%s_titel.webp'%d).convert('RGBA')).astype(np.float32); t=cv2.resize(t*np.dstack([t[...,3:]/255]*3+[np.ones_like(t[...,3:])]),(t.shape[1]//2,t.shape[0]//2),interpolation=cv2.INTER_AREA)
    X,Y=104-LI,330-OB; h,w=t.shape[:2]; al=t[...,3:]/255; f[Y:Y+h,X:X+w]=f[Y:Y+h,X:X+w]*(1-al)+t[...,2::-1]
    f=np.clip(f,0,255).astype(np.uint8); cv2.putText(f,'59 Filme',(110,400),cv2.FONT_HERSHEY_SIMPLEX,.9,(230,230,230),2,cv2.LINE_AA)
    R.append(f[120:430,0:1200] if len(N)>4 else f[:660,0:1920])
if len(N)>4:
    R=[cv2.resize(r,(920,238),interpolation=cv2.INTER_AREA) for r in R]
    while len(R)%2: R.append(R[0]*0)
    b=np.vstack([np.hstack(R[i:i+2]) for i in range(0,len(R),2)])
else: b=np.vstack(R)
cv2.imwrite('blatt.jpg',b,[1,88]); print(b.shape)
