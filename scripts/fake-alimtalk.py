"""알림톡 업체 접수, 멱등키, 발송 한도를 로컬에서 재현합니다."""
import argparse
import json
import threading
import time
import uuid
from collections import deque
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import unquote_plus


class AlimtalkHandler(BaseHTTPRequestHandler):
    def respond(self, status, payload, retry_after=None):
        data = json.dumps(payload, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        if retry_after is not None:
            self.send_header("Retry-After", str(retry_after))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        with self.server.lock:
            if self.path == "/deliveries":
                result = list(self.server.deliveries.values())
            elif self.path.startswith("/messages/"):
                key = unquote_plus(self.path.removeprefix("/messages/"))
                result = self.server.deliveries.get(key)
            else:
                result = None
        if result is None:
            return self.respond(404, {"error": "NOT_FOUND"})
        self.respond(200, result)

    def do_POST(self):
        if self.path != "/messages":
            return self.respond(404, {"error": "NOT_FOUND"})
        key = self.headers.get("Idempotency-Key", "")
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not key or not 0 < size <= 4096:
                raise ValueError()
            payload = json.loads(self.rfile.read(size))
            fields = {"recipient", "templateCode", "text"}
            if not isinstance(payload, dict) or payload.keys() != fields:
                raise ValueError()
            if not all(isinstance(value, str) and value for value in payload.values()):
                raise ValueError()
        except (ValueError, UnicodeError):
            return self.respond(400, {"error": "INVALID_REQUEST"})

        status, result = self.accept(key, payload)
        if status == 429:
            return self.respond(status, result, retry_after=1)
        self.respond(status, result)

    def accept(self, key, payload):
        with self.server.lock:
            previous = self.server.deliveries.get(key)
            if previous is not None:
                if any(previous[field] != value for field, value in payload.items()):
                    return 409, {"error": "IDEMPOTENCY_CONFLICT"}
                return 200, previous

            now = time.monotonic()
            timestamps = self.server.accepted_at
            while timestamps and timestamps[0] <= now - 1:
                timestamps.popleft()
            if len(timestamps) >= self.server.tps:
                return 429, {"error": "RATE_LIMITED"}

            record = {**payload, "messageId": str(uuid.uuid4()), "status": "ACCEPTED"}
            timestamps.append(now)
            self.server.deliveries[key] = record
            return 202, record

    def log_message(self, fmt, *args):
        pass


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=18085)
    parser.add_argument("--tps", type=int, default=200)
    args = parser.parse_args()
    if args.tps < 1:
        parser.error("--tps must be positive")
    with ThreadingHTTPServer(("127.0.0.1", args.port), AlimtalkHandler) as server:
        server.lock = threading.Lock()
        server.deliveries = {}
        server.accepted_at = deque()
        server.tps = args.tps
        print(server.server_port, flush=True)
        server.serve_forever()
