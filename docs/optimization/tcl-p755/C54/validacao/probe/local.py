import ssl, http.server as h, pathlib
data=pathlib.Path("sample.mp4").read_bytes()
class Local(h.BaseHTTPRequestHandler):
 def do_GET(self):
  p=self.path
  if p in ('/forward','/unsafe'):
   self.send_response(302)
   self.send_header('Location','/good' if p=='/forward' else 'http://127.0.0.1:18020/test')
   self.end_headers()
   return
  if p in ('/pause','/resume','/changed','/overlap','/whole','/stop'):
   r=self.headers.get("Range")
   if r:
    start=int(r.split('=')[1].rstrip('-'))
    assert 12<=start<len(data) and self.headers['If-Range']=='"v1"'
    if p!='/pause': assert start==32768
    if p=='/overlap': start-=1
    if p=='/whole': start=0
    self.send_response(206 if start else 200)
    if start: self.send_header("Content-Range",f"bytes {start}-{len(data)-1}/{len(data)}")
    body=data[start:]
    self.send_header('Content-Length',str(len(body)))
   else:
    body=data if p=='/pause' else data[:32768]
    self.send_response(200)
    self.send_header('Content-Length',str(len(data)))
   self.send_header('Content-Type','video/mp4')
   self.send_header('Accept-Ranges','bytes')
   self.send_header('ETag','"v2"' if r and p=='/changed' else '"v1"')
   self.end_headers()
   try: self.wfile.write(body)
   except (BrokenPipeError,ConnectionError,ssl.SSLError): pass
   return
  self.send_response(206 if p=='/half' else 502 if p=='/gateway' else 200)
  self.send_header('Content-Type','video/mp4')
  if p!='/unknown': self.send_header('Content-Length',str(len(data)))
  self.end_headers()
  try: self.wfile.write(data[:64] if p=='/short' else data)
  except (BrokenPipeError,ConnectionError,ssl.SSLError): pass
http=h.ThreadingHTTPServer(('127.0.0.1',18472),Local)
c=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
c.load_cert_chain("server.crt","server.key")
http.socket=c.wrap_socket(http.socket,server_side=True)
http.serve_forever()
