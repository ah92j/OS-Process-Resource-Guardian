#!/usr/bin/env python3
"""Read-only desktop telemetry agent for OS Guardian."""
from __future__ import annotations
import argparse, hmac, json, os, platform, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any
try:
    import psutil
except ImportError as exc:
    raise SystemExit("Missing dependency. Install it with: python -m pip install psutil") from exc
AGENT_VERSION = "1.0.0"
def _disk_root() -> str:
    if os.name == "nt":
        return os.environ.get("SystemDrive", "C:") + "\\"
    return os.path.abspath(os.sep)
def collect_metrics() -> dict[str, Any]:
    cpu_percent = psutil.cpu_percent(interval=0.25)
    memory, disk, network, boot = psutil.virtual_memory(), psutil.disk_usage(_disk_root()), psutil.net_io_counters(), psutil.boot_time()
    processes: list[dict[str, Any]] = []
    for proc in psutil.process_iter(attrs=["pid", "name", "memory_percent", "status"]):
        try:
            info = proc.info
            processes.append({"pid": int(info.get("pid") or 0), "name": str(info.get("name") or "Unknown")[:80],
                "cpu_percent": round(float(proc.cpu_percent(None) or 0.0), 1),
                "memory_percent": round(float(info.get("memory_percent") or 0.0), 2),
                "status": str(info.get("status") or "unknown")[:24]})
        except (psutil.NoSuchProcess, psutil.AccessDenied, psutil.ZombieProcess, OSError):
            continue
    processes.sort(key=lambda item: (item["cpu_percent"], item["memory_percent"]), reverse=True)
    return {"ok": True, "agent_version": AGENT_VERSION, "host": platform.node() or "Computer",
        "platform": platform.platform(), "captured_unix": time.time(),
        "cpu": {"percent": round(float(cpu_percent), 1), "logical_cores": psutil.cpu_count(logical=True)},
        "memory": {"total_bytes": int(memory.total), "available_bytes": int(memory.available),
            "used_bytes": int(memory.used), "percent": round(float(memory.percent), 1)},
        "disk": {"mount": _disk_root(), "total_bytes": int(disk.total), "used_bytes": int(disk.used),
            "free_bytes": int(disk.free), "percent": round(float(disk.percent), 1)},
        "network": {"rx_bytes": int(network.bytes_recv), "tx_bytes": int(network.bytes_sent)},
        "uptime_seconds": max(0, int(time.time() - boot)), "processes": processes[:12]}
def make_handler(token: str):
    class Handler(BaseHTTPRequestHandler):
        server_version = "OSGuardianAgent/" + AGENT_VERSION
        def log_message(self, fmt: str, *args: Any) -> None:
            print("[%s] %s" % (self.log_date_time_string(), fmt % args))
        def _send(self, status: int, payload: dict[str, Any]) -> None:
            raw = json.dumps(payload, separators=(",", ":")).encode("utf-8")
            self.send_response(status); self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw))); self.send_header("Cache-Control", "no-store")
            self.end_headers(); self.wfile.write(raw)
        def do_GET(self) -> None:
            if self.path == "/health":
                self._send(200, {"ok": True, "agent_version": AGENT_VERSION}); return
            if self.path != "/metrics":
                self._send(404, {"ok": False, "error": "not_found"}); return
            if not hmac.compare_digest(self.headers.get("Authorization", ""), "Bearer " + token):
                self._send(401, {"ok": False, "error": "unauthorized"}); return
            try: self._send(200, collect_metrics())
            except Exception: self._send(503, {"ok": False, "error": "metrics_unavailable"})
    return Handler
def main() -> None:
    parser = argparse.ArgumentParser(description="OS Guardian read-only desktop metrics agent")
    parser.add_argument("--host", default="127.0.0.1", help="Bind address; use 0.0.0.0 only on a trusted LAN")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--token", required=True, help="Shared bearer token; use a long random value")
    args = parser.parse_args()
    if len(args.token) < 16: parser.error("--token must contain at least 16 characters")
    if not 1 <= args.port <= 65535: parser.error("--port must be between 1 and 65535")
    server = ThreadingHTTPServer((args.host, args.port), make_handler(args.token))
    print(f"OS Guardian Agent {AGENT_VERSION} listening on {args.host}:{args.port}")
    print("Endpoint: /metrics (Bearer token required); /health (status only)")
    if args.host in ("0.0.0.0", "::"): print("WARNING: LAN mode enabled. Keep this on a trusted network; HTTP is not encrypted.")
    print("Press Ctrl+C to stop.")
    try: server.serve_forever(poll_interval=0.5)
    except KeyboardInterrupt: print("\nStopping OS Guardian Agent...")
    finally: server.server_close()
if __name__ == "__main__": main()
