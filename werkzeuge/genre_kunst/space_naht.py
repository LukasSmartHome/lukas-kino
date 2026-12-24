"""Space: der Nebel links lief gegen eine senkrechte Kante. Jetzt läuft er über 430 Pixel weich in den Nachthimmel des Bildes aus."""
import cv2, numpy as np, subprocess, sys
O="/home/claude/medien/orig/"; Z="/home/claude/medien/neu/"; X=735
f=cv2.imread(O+"weltraum_breit.jpg").astype(np.float32); H,B=f.shape[:2]
def weich(a,s):
    k=cv2.resize(a,(a.shape[1]//4,a.shape[0]//4),interpolation=cv2.INTER_AREA); k=cv2.GaussianBlur(k,(0,0),s/4,borderType=cv2.BORDER_REPLICATE); return cv2.resize(k,(a.shape[1],a.shape[0]),interpolation=cv2.INTER_CUBIC)
L=weich(f[:,:X+40],10)[:,:X]
x=np.arange(X,dtype=np.float32)
nacht=np.array([27,10,14],np.float32)*.9
# der Nebel wird zum Rand hin dünner, und zwar unregelmäßig (kein senkrechter Vorhang); direkt am Bild bleibt der alte Übergang mit der Glut
rz=np.random.default_rng(31); k=(H//8,X//8); n=np.zeros(k,np.float32)
for st,g in ((14,1.),(6,.5)):
    a=cv2.GaussianBlur(rz.normal(0,1,k).astype(np.float32),(0,0),st,borderType=cv2.BORDER_REFLECT); n+=g*(a-a.mean())/a.std()
n=cv2.resize(n,(X,H),interpolation=cv2.INTER_CUBIC); tn=np.clip((x[None,:]-190+n*42)/400,0,1); w=tn*tn*(3-2*tn)
v=np.clip((737-x)/84,0,1); v=(v*v*(3-2*v))[None,:]
w=(w*v)[:,:,None]; delta=(nacht-L)*w
def anwenden(im):
    im=im.astype(np.float32); im[:,:X]+=delta; return np.clip(im+0.0,0,255).astype(np.uint8)
g=anwenden(f); cv2.imwrite(Z+"weltraum_breit.jpg",g,[cv2.IMWRITE_JPEG_QUALITY,92])
cv2.imwrite("/home/claude/arbeit/blatt/naht2.jpg",np.vstack([cv2.resize(f[:760,:1200].astype(np.uint8),(900,570),interpolation=cv2.INTER_AREA),cv2.resize(g[:760,:1200],(900,570),interpolation=cv2.INTER_AREA)]),[1,90])
if "video" in sys.argv:
    d16=np.zeros((H,X,3),np.int16); d16[:]=np.round(delta).astype(np.int16)
    e=subprocess.Popen(["ffmpeg","-v","error","-i",O+"weltraum.mp4","-pix_fmt","bgr24","-vf","scale=in_color_matrix=bt709:in_range=tv","-f","rawvideo","-"],stdout=subprocess.PIPE)
    a=subprocess.Popen(["ffmpeg","-v","error","-y","-f","rawvideo","-pix_fmt","bgr24","-s","1920x1080","-r","24","-i","-","-an","-vf","scale=out_color_matrix=bt709:out_range=tv","-c:v","libx264","-preset","medium","-crf","19","-maxrate","9M","-bufsize","9M","-profile:v","high","-level","4.1","-pix_fmt","yuv420p","-g","66","-colorspace","bt709","-color_primaries","bt709","-color_trc","bt709","-movflags","+faststart",Z+"weltraum.mp4"],stdin=subprocess.PIPE)
    z=0
    while True:
        r=e.stdout.read(H*B*3)
        if len(r)<H*B*3: break
        im=np.frombuffer(r,np.uint8).reshape(H,B,3).copy(); im[:,:X]=np.clip(im[:,:X].astype(np.int16)+d16,0,255).astype(np.uint8); a.stdin.write(im.tobytes()); z+=1
    a.stdin.close(); a.wait(); print(z,"Bilder")
