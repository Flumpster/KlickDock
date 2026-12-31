import http.server,time,socketserver
class H(http.server.SimpleHTTPRequestHandler):
    def do_GET(s):
        if s.path.startswith('/slow'):
            time.sleep(14); s.send_response(200); s.send_header('Content-Type','image/gif'); s.end_headers(); return
        super().do_GET()
    def log_message(s,*a): pass
socketserver.ThreadingTCPServer.allow_reuse_address=True
socketserver.ThreadingTCPServer(('',8000),H).serve_forever()
