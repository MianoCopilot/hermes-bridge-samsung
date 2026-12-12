import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer
from hermes_bridge.client import BridgeClient, BridgeError


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.headers.get("Authorization") != "Bearer test-token":
            self.send_response(401)
            self.end_headers()
            return
        body = json.dumps({"ok": True, "path": self.path}).encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *_):
        pass


def test_health_endpoint():
    server = HTTPServer(("127.0.0.1", 0), Handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        client = BridgeClient(f"http://127.0.0.1:{server.server_port}", "test-token")
        assert client.health() == {"ok": True, "path": "/v1/health"}
    finally:
        server.shutdown()
        thread.join()


def test_unknown_endpoint_is_blocked():
    client = BridgeClient("http://127.0.0.1:1", "test-token")
    try:
        client.get("/v1/exec")
    except BridgeError as exc:
        assert "allowlist" in str(exc)
    else:
        raise AssertionError("unknown endpoint was not blocked")
