# 會變慢的 RTMP 收流端：照時間表限制收的速度，記下每一格什麼時候收到。
# 用法：SINK=<meikou-live-studio>/tools/rtmp_sink.py weak-sink.py <埠號> <紀錄檔> "秒:kbps,秒:kbps"
import importlib.util,os,socket,sys,time,struct,threading
sp=importlib.util.spec_from_file_location('rs',os.environ['SINK']);rs=importlib.util.module_from_spec(sp);sp.loader.exec_module(rs)
port,log,sched=int(sys.argv[1]),open(sys.argv[2],'w',buffering=1),[tuple(map(float,x.split(':'))) for x in sys.argv[3].split(',')]
T0=[None]
class Shaped:
    def __init__(s,k): s.s=k; s.tok=0; s.last=time.time()
    def sendall(s,b): s.s.sendall(b)
    def recv(s,n):
        if T0[0] is None: T0[0]=time.time()
        while True:
            now=time.time(); r=[k for t,k in sched if t<=now-T0[0]][-1]*125
            s.tok=min(s.tok+(now-s.last)*r, max(r*0.05,3000)); s.last=now
            if s.tok>=1500: break
            time.sleep(0.004)
        d=s.s.recv(min(n,int(s.tok))); s.tok-=len(d); return d
orig=rs.Conn.read_message
def rm(self):
    m=orig(self)
    if m[0] in(8,9) and len(m[3])>5 and not(m[0]==9 and m[3][1]==0): log.write(f"{time.time():.3f} {m[0]} {m[2]} {len(m[3])} {int(m[0]==9 and m[3][0]>>4==1)}\n")
    return m
rs.Conn.read_message=rm
srv=socket.socket(); srv.setsockopt(socket.IPPROTO_TCP,socket.TCP_MAXSEG,1360); srv.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); srv.setsockopt(socket.SOL_SOCKET,socket.SO_RCVBUF,65536); srv.bind(('127.0.0.1',port)); srv.listen(4)
def go(c):
    log.write("conn\n")
    try: rs.handle(Shaped(c))
    except Exception as e: log.write(f"end {e!r}\n")
while True:
    c,_=srv.accept(); threading.Thread(target=go,args=(c,),daemon=True).start()
