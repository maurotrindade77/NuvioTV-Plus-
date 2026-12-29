"""Read one video packet using the local FFprobe demuxer. No decoding, no internet."""
import csv, re, time, threading, subprocess, json, itertools, os
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
env = dict(os.environ,OPENBLAS_NUM_THREADS='1',NO_PROXY='127.0.0.1',no_proxy='127.0.0.1')
files = {p.stem:p.read_bytes() for p in Path('.').glob('*.mp4')}
assert len(files)==4 and all(len(f)>0 for f in files.values())
runs = {}
class Server(BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def do_GET(self):
        _,n,route=self.path.split('/')
        data,reject,log = runs[n]
        delay = .015
        time.sleep(delay)
        if route=="bounce":
            log.append(307)
            self.send_response(307)
            self.send_header('Location', '/'+n+'/file')
            self.end_headers()
            return
        r=self.headers.get('Range')
        start=int(re.match(r'bytes=(\d+)-',r)[1]) if r else 0
        if reject and start:
            log.append(416)
            self.send_response(416)
            self.send_header("Content-Range","bytes */%d"%len(data))
            self.end_headers()
            return
        log.append(206 if r else 200)
        self.send_response(log[-1])
        if r: self.send_header("Content-Range",f"bytes {start}-{len(data)-1}/{len(data)}")
        self.send_header('Content-Length',str(len(data)-start))
        self.send_header('Accept-Ranges','bytes')
        self.send_header('Content-Type','video/mp4')
        self.end_headers()
        try:
            self.wfile.write(memoryview(data)[start:])
        except (BrokenPipeError,ConnectionResetError): pass

server=ThreadingHTTPServer(('127.0.0.1',0),Server)
threading.Thread(target=server.serve_forever,daemon=True).start()
with open("probe.csv","w",buffering=1) as stream:
    w=csv.writer(stream)
    w.writerow(('pass','file','seek_s','redirect','reject_nonzero','http','first_packet','ms'))
    conditions=list(itertools.product(sorted(files),[0,3],['file','bounce'],[False,True]))
    for i in range(4):
        for key,seek,route,reject in conditions[::1 if i%2==0 else -1]:
            n=str(len(runs))
            log=[]
            runs[n]=(files[key],reject,log)
            before=time.monotonic_ns()
            p=subprocess.run(['ffprobe','-loglevel','error','-threads','1','-select_streams','v:0','-show_packets','-show_entries','packet=pts_time','-of','json','-read_intervals',str(seek)+'%+#1','http://127.0.0.1:%s/%s/%s'%(server.server_port,n,route)],stdout=subprocess.PIPE, stderr=subprocess.PIPE,timeout=10,env=env)
            ms=round((time.monotonic_ns()-before)/1e6,2)
            result=json.loads(p.stdout or '{}').get("packets",[])
            w.writerow((i+1,key,seek,int(route=='bounce'),int(reject),' '.join(map(str,log)),result[0]['pts_time'] if result else '-',ms))
server.shutdown()
