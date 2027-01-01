# Recorta y achica las fotos de iconos.mjs al tamaño de los botones. Uso: recortar.py <carpeta con ico_*.png> ../app/res/drawable-nodpi (los deja en la primera carpeta)
import cv2,numpy as np,sys
S,D=sys.argv[1:];fila=[]
for k in["adelante","atras","izquierda","derecha","llantas","libre"]:
    a=cv2.imread(f"{S}/ico_{k}.png",-1);v=cv2.imread(f"{D}/vista_{k}.png",-1);h,w=v.shape[:2]
    if k!="llantas":
        y,x=np.where(a[...,3]>8);a=a[y.min():y.max()+1,x.min():x.max()+1]
    else:
        m=int((a.shape[1]-a.shape[0]*w/h)/2);a=a[:,m:a.shape[1]-m].copy();r=np.zeros(a.shape[:2],np.uint8);R=42;H,W=r.shape
        cv2.rectangle(r,(R,0),(W-R,H),255,-1);cv2.rectangle(r,(0,R),(W,H-R),255,-1)
        for p in((R,R),(W-R,R),(R,H-R),(W-R,H-R)):cv2.circle(r,p,R,255,-1)
        a[...,3]=np.minimum(a[...,3],r)
    print(k,a.shape,v.shape,round(a.shape[1]/a.shape[0],3),round(w/h,3))
    f=a.astype(np.float32);f[...,:3]*=f[...,3:]/255;f=cv2.resize(f,(w,h),interpolation=cv2.INTER_AREA);f[...,:3]/=np.maximum(f[...,3:],1)/255
    n=np.clip(f,0,255).astype(np.uint8);cv2.imwrite(f"{S}/vista_{k}.png",n)
    for i in(v,n):
        c=np.full((140,260,3),(30,26,23),np.float32);q=i[...,3:]/255.;c[6:6+h,5:5+w]=c[6:6+h,5:5+w]*(1-q)+i[...,:3]*q;fila.append(c)
cv2.imwrite(S+"/iconos.png",np.vstack([np.hstack(fila[::2]),np.hstack(fila[1::2])]))
