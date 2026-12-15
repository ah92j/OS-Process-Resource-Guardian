"""Small local HTTP tests for the OS Guardian desktop agent."""
from __future__ import annotations
import json, threading, unittest
from http.server import ThreadingHTTPServer
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from unittest.mock import patch
from typing import Optional
from guardian_agent import collect_metrics, make_handler
class AgentHttpTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.token = "test-token-1234567890"
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), make_handler(cls.token))
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True); cls.thread.start()
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}"
    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown(); cls.server.server_close(); cls.thread.join(timeout=2)
    def request(self, path: str, token: Optional[str] = None):
        headers = {}
        if token is not None: headers["Authorization"] = f"Bearer {token}"
        req = Request(self.base + path, headers=headers)
        try:
            with urlopen(req, timeout=3) as response: return response.status, json.loads(response.read().decode("utf-8"))
        except HTTPError as exc: return exc.code, json.loads(exc.read().decode("utf-8"))
    def test_health_is_public_and_non_sensitive(self):
        status, body = self.request("/health")
        self.assertEqual(status, 200); self.assertTrue(body["ok"]); self.assertNotIn("cpu", body)
    def test_metrics_rejects_invalid_token(self):
        status, body = self.request("/metrics", "incorrect-token")
        self.assertEqual(status, 401); self.assertEqual(body["error"], "unauthorized")

    def test_live_snapshot_has_fresh_timestamp_and_real_cpu_fields(self):
        first = collect_metrics()
        self.assertTrue(first["ok"])
        self.assertGreater(first["captured_unix"], 0)
        self.assertGreaterEqual(first["cpu"]["percent"], 0.0)
        self.assertLessEqual(first["cpu"]["percent"], 100.0)
        self.assertGreaterEqual(first["cpu"]["logical_cores"], 1)
        self.assertIn("total_bytes", first["memory"])
        self.assertIn("rx_bytes", first["network"])
        self.assertIsInstance(first["processes"], list)

    def test_metrics_returns_schema_after_authentication(self):
        fixture = {"ok": True, "cpu": {"percent": 12.5, "logical_cores": 4},
            "memory": {"total_bytes": 100, "available_bytes": 60, "used_bytes": 40, "percent": 40.0},
            "disk": {"mount": "/", "total_bytes": 100, "used_bytes": 50, "free_bytes": 50, "percent": 50.0},
            "network": {"rx_bytes": 1000, "tx_bytes": 500}, "uptime_seconds": 600, "processes": []}
        with patch("guardian_agent.collect_metrics", return_value=fixture): status, body = self.request("/metrics", self.token)
        self.assertEqual(status, 200)
        for field in ("cpu", "memory", "disk", "network", "uptime_seconds", "processes"): self.assertIn(field, body)
if __name__ == "__main__": unittest.main(verbosity=2)
