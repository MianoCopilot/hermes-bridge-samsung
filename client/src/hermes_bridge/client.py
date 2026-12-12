import json
import os
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


class BridgeError(RuntimeError):
    pass


class BridgeClient:
    ALLOWED = {"/v1/health", "/v1/device", "/v1/battery"}

    def __init__(self, base_url=None, token=None, timeout=5.0):
        self.base_url = (base_url or os.getenv(
            "HERMES_BRIDGE_URL", "http://127.0.0.1:8765"
        )).rstrip("/")
        self.token = token or os.getenv("HERMES_BRIDGE_TOKEN")
        self.timeout = timeout
        if not self.token:
            raise BridgeError("HERMES_BRIDGE_TOKEN is not set")

    def get(self, path):
        if path not in self.ALLOWED:
            raise BridgeError("Endpoint is not in the read-only allowlist")
        request = Request(
            self.base_url + path,
            headers={
                "Authorization": f"Bearer {self.token}",
                "Accept": "application/json",
            },
            method="GET",
        )
        try:
            with urlopen(request, timeout=self.timeout) as response:
                return json.loads(response.read(65536).decode("utf-8"))
        except HTTPError as exc:
            if exc.code == 401:
                raise BridgeError("Authentication failed; check the local token") from exc
            raise BridgeError(f"Bridge returned HTTP {exc.code}") from exc
        except (URLError, TimeoutError, OSError) as exc:
            raise BridgeError(f"Cannot reach {self.base_url}: {exc}") from exc

    def health(self):
        return self.get("/v1/health")

    def device(self):
        return self.get("/v1/device")

    def battery(self):
        return self.get("/v1/battery")
