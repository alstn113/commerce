"""데모가 사용하는 SES v2 SendEmail 요청을 검증하고 메모리에 기록합니다."""
import argparse
import hashlib
import hmac
import json
import re
import threading
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SEND_PATH = "/v2/email/outbound-emails"
REGION = "ap-northeast-2"
SERVICE = "ses"
ACCESS_KEY = "local-access-key"
SECRET_KEY = "local-secret-key"


def signature_matches(headers, body):
    """고정된 데모 자격 증명으로 POST 본문과 SDK가 서명한 헤더를 검증합니다."""
    match = re.fullmatch(
        r"AWS4-HMAC-SHA256 Credential=([^/]+)/([^,]+),\s*SignedHeaders=([^,]+),\s*Signature=([0-9a-f]{64})",
        headers.get("Authorization", ""),
    )
    if not match:
        return False
    key, scope, signed, signature = match.groups()
    timestamp = headers.get("X-Amz-Date", "")
    day = timestamp[:8]
    if key != ACCESS_KEY or scope != f"{day}/{REGION}/{SERVICE}/aws4_request":
        return False
    names = signed.split(";")
    if names != sorted(set(names)) or not {"host", "x-amz-date"}.issubset(names):
        return False
    if any(name not in headers for name in names):
        return False
    canonical_headers = "".join(f"{name}:{' '.join(headers[name].split())}\n" for name in names)
    digest = hashlib.sha256(body).hexdigest()
    canonical = "\n".join(("POST", SEND_PATH, "", canonical_headers, signed, digest))
    string_to_sign = "\n".join(("AWS4-HMAC-SHA256", timestamp, scope, hashlib.sha256(canonical.encode()).hexdigest()))
    signing_key = ("AWS4" + SECRET_KEY).encode()
    for part in (day, REGION, SERVICE, "aws4_request"):
        signing_key = hmac.digest(signing_key, part.encode(), "sha256")
    expected = hmac.new(signing_key, string_to_sign.encode(), hashlib.sha256).hexdigest()
    return hmac.compare_digest(signature, expected)


class FakeSes(BaseHTTPRequestHandler):
    records = []
    lock = threading.Lock()

    def respond(self, status, payload, error=None):
        data = json.dumps(payload, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        if error:
            self.send_header("x-amzn-errortype", error)
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path != "/deliveries":
            return self.respond(404, {"message": "Unknown path"})
        with self.lock:
            deliveries = self.records.copy()
        self.respond(200, deliveries)

    def do_POST(self):
        if self.path != SEND_PATH:
            return self.respond(404, {"message": "Unknown path"})
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 1024 * 1024:
                raise ValueError()
            body = self.rfile.read(size)
            if not signature_matches(self.headers, body):
                return self.respond(403, {"message": "Invalid signature"}, "InvalidSignatureException")
            if self.headers.get_content_type() != "application/json":
                raise ValueError()
            payload = json.loads(body)
            recipients = payload["Destination"]["ToAddresses"]
            if not isinstance(recipients, list) or len(recipients) != 1 or "@" not in recipients[0]:
                raise ValueError()
            simple = payload["Content"]["Simple"]
            sender = payload["FromEmailAddress"]
            subject = simple["Subject"]["Data"]
            text = simple["Body"]["Text"]["Data"]
            if not all(isinstance(field, str) and field for field in (sender, subject, text)):
                raise ValueError()
        except (KeyError, IndexError, ValueError, TypeError):
            return self.respond(400, {"message": "Invalid SendEmail request"}, "BadRequestException")

        message_id = str(uuid.uuid4())
        with self.lock:
            self.records.append({"MessageId": message_id, "from": sender, "to": recipients,
                                 "subject": subject, "text": text})
        self.respond(200, {"MessageId": message_id})

    def log_message(self, fmt, *args):
        pass


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=18085)
    args = parser.parse_args()
    with ThreadingHTTPServer(("127.0.0.1", args.port), FakeSes) as server:
        print(server.server_port, flush=True)
        server.serve_forever()
