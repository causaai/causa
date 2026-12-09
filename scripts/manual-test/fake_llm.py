import json
from http.server import BaseHTTPRequestHandler, HTTPServer
class H(BaseHTTPRequestHandler):
    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers['Content-Length'])))
        open('' + __import__('os').environ.get('CHECK_DIR','/tmp') + '/last_request.json', 'w').write(json.dumps(body, indent=2))
        names = [t['function']['name'] for t in body.get('tools', [])]
        done = any(m['role'] == 'tool' for m in body['messages'])
        if 'pods_list' in names and not done:
            msg = {"role": "assistant", "content": None, "tool_calls": [{"id": "call_1", "type": "function",
                   "function": {"name": "pods_list", "arguments": "{\"namespace\":\"shop\"}"}}]}
            fin = "tool_calls"
        else:
            msg = {"role": "assistant", "content": "{\"rootCause\":\"stub\"}"}; fin = "stop"
        out = json.dumps({"id": "x", "object": "chat.completion", "created": 0, "model": "fake",
            "choices": [{"index": 0, "finish_reason": fin, "message": msg}],
            "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2}}).encode()
        self.send_response(200); self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(out))); self.end_headers(); self.wfile.write(out)
    def log_message(self, *a): pass
HTTPServer(('127.0.0.1', 9099), H).serve_forever()
