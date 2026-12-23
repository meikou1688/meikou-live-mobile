# weak-uplink.sh 的統計：畫面晚了幾秒、跳過幾秒、破掉幾格
import sys
n=sys.argv[1]; v=[]
for l in open(n+'.log'):
    p=l.split()
    if len(p)==5: v.append((float(p[0]),int(p[1]),int(p[2]),int(p[3]),int(p[4])))
v=[x for x in v if x[1]==9]; 
t0=v[0][0]; base=min(x[0]-x[2]/1000 for x in v[:60])
lag=[(x[0]-t0,x[0]-x[2]/1000-base) for x in v]
gaps=[(b[2]-a[2])/1000 for a,b in zip(v,v[1:]) if b[2]-a[2]>50]
# damaged: gap not followed by keyframe -> broken until next key
broken=0;bad=False;last=None
for x in v:
    if last is not None and x[2]-last>50 and not x[4]: bad=True
    if x[4]: bad=False
    broken+=bad; last=x[2]
print(f"{n:16} 最大延遲={max(l for _,l in lag):.1f}s  各段延遲: "+' '.join(f"{T}s={max([l for t,l in lag if T-2<=t<T] or [float('nan')]):.1f}" for T in range(10,71,10) )+f" | 收到格數={len(v)} 跳過={sum(gaps):.1f}s 破掉格數={broken}")
