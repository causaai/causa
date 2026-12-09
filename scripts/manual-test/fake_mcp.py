import json
from http.server import BaseHTTPRequestHandler, HTTPServer
TOOLS = [{"name": n, "description": n, "inputSchema": {"type": "object", "properties": {"namespace": {"type": "string"}}}}
         for n in ("pods_list", "pods_log", "secrets_get")]
import os
LOG = os.environ.get('CHECK_DIR', '/tmp') + '/mcp_calls.log'
class H(BaseHTTPRequestHandler):
    def do_POST(self):
        req = json.loads(self.rfile.read(int(self.headers['Content-Length'])))
        m, i = req.get("method"), req.get("id")
        open(LOG, "a").write(json.dumps({"method": m, "auth": self.headers.get("Authorization"),
                                         "params": req.get("params")}) + "\n")
        if i is None:                      # notification
            self.send_response(202); self.end_headers(); return
        if m == "initialize":
            res = {"protocolVersion": req["params"]["protocolVersion"], "capabilities": {"tools": {}},
                   "serverInfo": {"name": "fake", "version": "1"}}
        elif m == "tools/list":
            res = {"tools": TOOLS}
        elif m == "tools/call":
            res = {"content": [{"type": "text", "text": "pod cart-1 CrashLoopBackOff: OOMKilled"}]}
        else:
            res = {}
        out = json.dumps({"jsonrpc": "2.0", "id": i, "result": res}).encode()
        self.send_response(200); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(out))); self.end_headers(); self.wfile.write(out)
    def log_message(self, *a): pass
HTTPServer(("127.0.0.1", 9098), H).serve_forever()
