"""Erzeugt assets/sfx/wind.wav und water.wav (nahtlose 12-s-Schleifen, 48 kHz Stereo)."""
import numpy as np, wave
from scipy.signal import butter, sosfilt, sosfiltfilt
SR=48000; T=12.0; n=int(SR*T); t=np.arange(n)/SR
rng=np.random.default_rng(11)
def bp(x,lo,hi,o=2): return sosfilt(butter(o,[lo,hi],btype='band',fs=SR,output='sos'),x)
def lp(x,f,o=2): return sosfilt(butter(o,f,btype='low',fs=SR,output='sos'),x)
def loop(x, fade=1.5):
    # nahtlos: Ende in den Anfang überblenden
    f=int(SR*fade); head=x[:f].copy(); tail=x[-f:]
    w=np.linspace(0,1,f); x=x[:-f].copy(); x[:f]=head*w+tail*(1-w); return x
def save(name,l,r):
    m=max(np.max(np.abs(l)),np.max(np.abs(r))); l=l/m*0.8; r=r/m*0.8
    st=np.stack([l,r],1)
    with wave.open(name,'wb') as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes((st*32767).astype('<i2').tobytes())
# ---- Wind: Rauschen durch wandernde Bandpässe, Böen-Hüllkurve, leises Pfeifen ----
def wind(seed):
    r=np.random.default_rng(seed); noise=r.standard_normal(n+SR)
    gust=0.55+0.25*np.sin(2*np.pi*0.11*t+seed)+0.2*np.sin(2*np.pi*0.23*t+1.7*seed)
    g2=np.convolve(r.standard_normal(n),np.ones(SR//2)/(SR//2),'same'); g2/=np.max(np.abs(g2)); gust=np.clip(gust+0.35*g2,0.15,1.3)
    out=np.zeros(n)
    # Blockweise Filter mit gleitender Mittenfrequenz
    blk=2400
    for i in range(0,n,blk):
        c=250+650*gust[i]
        seg=bp(noise[i:i+blk+800],c*0.6,c*1.6)[800:800+blk] if i+blk+800<=len(noise) else np.zeros(min(blk,n-i))
        out[i:i+len(seg)]=seg[:min(blk,n-i)]
    rumble=lp(r.standard_normal(n),120)*1.2
    whistle=bp(r.standard_normal(n),1100,1250,o=3)*0.35*np.clip(gust-0.8,0,1)*3
    x=(out*1.0+rumble*0.6+whistle)*gust
    return lp(x,4000)
wl=loop(wind(1)); wr=loop(wind(2))
save('wind.wav',wl,wr)
# ---- Wasser: fließender Bach mit leichtem Plätschern ----
def brook(seed):
    r=np.random.default_rng(seed)
    # fließendes Rauschen: weich, tieftonig, langsam wogend
    flow=lp(bp(r.standard_normal(n),150,2200),1800)*0.35
    sw=0.75+0.15*np.sin(2*np.pi*0.17*t+seed)+0.1*np.sin(2*np.pi*0.41*t+2*seed)
    x=flow*sw
    # leichtes Plätschern: Tröpfchen in kleinen Gruppen, weich ausklingend
    k=0
    while k<int(T*9):
        st0=r.integers(0,n-SR//2); grp=r.integers(1,4)
        for g in range(grp):
            st=st0+int(r.uniform(0,0.12)*SR); f0=r.uniform(600,1600); dur=r.uniform(0.03,0.08); m=int(dur*SR)
            tt=np.arange(m)/SR
            f=f0*(1+tt/dur*r.uniform(0.3,0.9))
            env=np.exp(-tt/(dur*0.45))*np.minimum(1,tt*SR/120)
            x[st:st+m]+=np.sin(2*np.pi*np.cumsum(f)/SR)*env*r.uniform(0.05,0.16)
        k+=1
    return lp(x,5000)
save('water.wav',loop(brook(3)),loop(brook(4))); print('ok')
