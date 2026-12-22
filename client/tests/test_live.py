import importlib.util
import json
from pathlib import Path
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

import unittest
from contextlib import contextmanager

from hermes_bridge.live import LiveClient, LiveError

TOKEN = "a" * 43
SID = "12345678-1234-1234-1234-123456789abc"
PKG = "com.android.settings"

@contextmanager
def bridge():
    state = {"rev": 1, "ui": 1, "taps": 0, "label": "Połączenia", "active": True, "bad_frame": False, "restricted": False}
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass
        def send_json(self, value, code=200):
            body = json.dumps(value, ensure_ascii=False).encode()
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers(); self.wfile.write(body)
        def snapshot(self):
            return {"ok": True, "active": state["active"], "session": SID, "package": PKG, "revision": state["rev"],
                    "ui_revision": state["ui"], "sensitive": state["restricted"], "frame_id": 1,
                    "nodes": [{"text": state["label"]}]}
        def do_GET(self):
            if self.headers.get("Authorization") != "Bearer " + TOKEN: return self.send_json({"ok": False}, 401)
            path = urlparse(self.path)
            if path.path in ("/v1/live/status", "/v1/live/observe"):
                if path.path.endswith("/observe"): assert parse_qs(path.query)["session"] == [SID]
                return self.send_json(self.snapshot())
            if path.path == "/v1/live/frame":
                raw = b"bad" if state["bad_frame"] else b"\xff\xd8image\xff\xd9"
                self.send_response(200); self.send_header("Content-Type", "image/jpeg")
                self.send_header("X-Frame-Id","1"); self.send_header("Content-Length", str(len(raw)))
                self.end_headers(); self.wfile.write(raw); return
            self.send_json({"ok": False}, 404)
        def do_POST(self):
            assert self.headers["Authorization"] == "Bearer " + TOKEN
            v = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            assert v["session"] == SID
            if self.path.endswith("/stop"):
                state["active"] = False
                return self.send_json({"ok": True, "stopping": True})
            if v.get("ui_revision") != state["ui"]: return self.send_json({"ok": False, "error": "stale_or_restricted"})
            state["taps"] += 1
            if v.get("action") == "tap_text":
                state["label"] = "Wi-Fi"
            state["rev"] += 1; state["ui"] += 1
            self.send_json({"ok": True, "accepted": True, "confirmed": False})
    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True); thread.start()
    try:
        yield LiveClient(TOKEN, port=server.server_port), state
    finally:
        server.shutdown(); server.server_close(); thread.join()

class LiveTests(unittest.TestCase):
    def setUp(self):
        cm = bridge()
        self.bridge = cm.__enter__()
        self.addCleanup(cm.__exit__, None, None, None)

    def test_observation_and_frame(self):
        bridge = self.bridge
        c, _ = bridge
        obs = c.observe()
        assert obs["nodes"][0]["text"] == "Połączenia"
        assert c.frame(obs).startswith(b"\xff\xd8")

    def test_navigation_is_verified(self):
        bridge = self.bridge
        c, state = bridge
        result = c.execute([{"package": PKG, "action": "tap_text", "args": {"text": "Połączenia"},
                            "expect_package": PKG, "expect_text": "Wi-Fi"}])
        assert result["ok"] and result["steps"][0]["verified"] and state["taps"] == 1

    def test_failed_postcondition_stops_no_repeat(self):
        bridge = self.bridge
        c, state = bridge
        result = c.execute([{"package": PKG, "action": "tap_text", "args": {"text": "Połączenia"},
                            "expect_package": PKG, "expect_text": "Missing", "timeout_s": .08},
                            {"package": PKG, "action": "back", "expect_package": PKG, "expect_text": "Back"}])
        assert not result["ok"] and state["taps"] == 1

    def test_preexisting_postcondition_rejected(self):
        bridge = self.bridge
        c, state = bridge
        result = c.execute([{"package":PKG,"action":"tap_text","args":{"text":"Połączenia"},
                            "expect_package":PKG,"expect_text":"Połączenia"}])
        assert not result["ok"] and state["taps"] == 0

    def test_restricted_and_invalid_action(self):
        bridge = self.bridge
        c, state = bridge
        state["restricted"] = True
        obs = c.observe()
        with self.assertRaises(LiveError): c.act(obs, "tap_text", text="Połączenia")
        with self.assertRaises(LiveError): c.frame(obs)
        state["restricted"] = False
        with self.assertRaises(LiveError): c.act(c.observe(), "exec", command="id")
        assert state["taps"] == 0

    def test_stale_action_no_retry(self):
        bridge = self.bridge
        c, state = bridge
        obs = c.observe()
        state["ui"] += 1
        with self.assertRaisesRegex(LiveError, "stale"): c.act(obs, "tap_text", text="Połączenia")
        assert state["taps"] == 0

    def test_wrong_token(self):
        bridge = self.bridge
        c, _ = bridge
        with self.assertRaisesRegex(LiveError, "unauthorized"): LiveClient("b"*43, port=c.port).status()

    def test_bad_frame(self):
        bridge = self.bridge
        c, state = bridge
        state["bad_frame"] = True
        with self.assertRaisesRegex(LiveError, "Invalid JPEG"): c.frame(c.observe())

    def test_vision_only_one_frame(self):
        bridge = self.bridge
        c,_ = bridge
        state, messages = c.vision_messages("What is visible?")
        assert state["package"] == PKG
        assert messages[-1]["content"][-1]["image_url"]["url"].startswith("data:image/jpeg;base64,")

    def test_stop(self):
        bridge = self.bridge
        c,state = bridge
        assert c.stop()["stopping"] and not state["active"]
        with self.assertRaises(LiveError): c.observe()

    def test_plugin_registration(self):
        plugin = Path(__file__).resolve().parents[2] / "hermes/plugins/hermes-s23-live/__init__.py"
        spec = importlib.util.spec_from_file_location("s23_test_plugin", plugin, submodule_search_locations=[str(plugin.parent)])
        module = importlib.util.module_from_spec(spec)
        import sys
        sys.modules[spec.name] = module
        spec.loader.exec_module(module)
        class Context:
            def __init__(self): self.tools = {}
            def register_tool(self, **kw): self.tools[kw["name"]] = kw
        ctx=Context(); module.register(ctx)
        assert len(ctx.tools) == 7
        assert all(t["toolset"] == "s23-live" for t in ctx.tools.values())
