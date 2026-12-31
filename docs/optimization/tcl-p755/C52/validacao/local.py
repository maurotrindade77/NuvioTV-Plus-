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
