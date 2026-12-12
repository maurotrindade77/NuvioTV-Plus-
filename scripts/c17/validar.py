"""Controle de transporte e decodificação. Não executa o aplicativo Android."""
import hashlib, json, re, subprocess, threading, os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
os.chdir(Path(__file__).resolve().parent)
video = Path("c17-vod.mp4")
size = video.stat().st_size
requests = []
class Server(BaseHTTPRequestHandler):
    def log_message(self, *args): pass
    def do_GET(self):
        src = self.path.strip("/").split(".")[0]
        if src not in ("a","b","recusa"): return self.send_error(404)
        header = self.headers.get('Range','')
        match = re.fullmatch(r'bytes=(\d+)-(\d*)',header)
        if header and not match: return self.send_error(416)
        start = int(match[1]) if match else 0
        last = min(size-1,int(match[2])) if match and match[2] else size-1
        if start>last: return self.send_error(416)
        if src=='a':
            requests.append([src,start,302])
            self.send_response(302)
            self.send_header('Location', '/recusa.mp4')
            self.send_header('Content-Length','0')
            self.end_headers()
            return
        if src=='recusa' and start>size//3 and start<3*size//4:
            requests.append([src,start,406])
            self.send_error(406)
            return
        code = 206 if match else 200
        requests.append([src,start,code])
        self.send_response(code)
        self.send_header("Content-Type","video/mp4")
        self.send_header("Accept-Ranges","bytes")
        if match: self.send_header("Content-Range",f"bytes {start}-{last}/{size}")
        self.send_header("Content-Length",str(last-start+1))
        self.end_headers()
        with video.open("rb") as v:
            v.seek(start)
            try:
                while v.tell()<=last:
                    data=v.read(min(65536,last-v.tell()+1))
                    if not data: break
                    self.wfile.write(data)
            except (ConnectionResetError, BrokenPipeError): pass

def decode(src,ms):
    out=subprocess.run(["ffmpeg","-hide_banner","-v","warning","-xerror","-nostdin","-ss",str(ms/1000),"-i",str(src),"-t","2","-map","0:v:0","-map","0:a:0","-c:v","rawvideo","-c:a","pcm_s16le","-f","streamhash","-hash","sha256","-"],text=True,capture_output=True,timeout=15)
    lines=out.stdout.strip().splitlines()
    valid=out.returncode==0 and len(lines)==2 and all(hashlib.sha256(b'').hexdigest() not in x for x in lines)
    return lines if valid else None

def check(ok, msg):
    if not ok: raise RuntimeError(msg)
with ThreadingHTTPServer(("127.0.0.1",0),Server) as srv:
    threading.Thread(target=srv.serve_forever,daemon=True).start()
    base=f'http://127.0.0.1:{srv.server_port}'
    results=[]
    for dest in [593958,583531,575189,462259]:
        ref=decode(video,dest)
        check(ref and decode(base+'/a.mp4',690000)==decode(video,690000) is not None, 'controle A')
        first=len(requests)
        failed=decode(base+'/a.mp4',dest)
        fault=requests[first:]
        rejected=[p for _,p,c in fault if c==406]
        check(failed is None and rejected and all(['a',p,302] in fault for p in rejected), ('406',dest,fault))
        first=len(requests)
        recovered=decode(base+'/b.mp4',dest)
        check(recovered==ref and any(src=='b' and p in rejected and c==206 for src,p,c in requests[first:]), ('B',dest,requests[first:]))
        results.append(dict(target_ms=dest,A_start_ms=690000,A_result=406,B_result=206,range_start=rejected[0],av_match=True,hashes=ref))
    srv.shutdown()
print(json.dumps(dict(sha256=hashlib.sha256(video.read_bytes()).hexdigest(),cases=results),indent=2))
