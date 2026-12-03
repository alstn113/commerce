"""로컬 데모용 토스페이먼츠 카드 승인·취소·대사 HTTP 서버입니다."""

import argparse
import base64
import json
import threading
import time
import uuid
from collections import deque
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlsplit

SEOUL = timezone(timedelta(hours=9))
AUTHORIZATION = "Basic " + base64.b64encode(b"local-toss-secret:").decode()


class ApiError(Exception):
    def __init__(self, status, code):
        self.status = status
        self.code = code


class Ledger:
    def __init__(self):
        self.by_key = {}
        self.by_order = {}
        self.authenticated_at = {}
        self.transactions = []
        self.replays = {}
        self.faults = deque()
        self.confirm_calls = 0
        self.lock = threading.Lock()

    def authenticate(self, body):
        order, amount = body["orderId"], body["amount"]
        if not order or type(amount) is not int or amount <= 0:
            raise ApiError(400, "INVALID_REQUEST")
        key = "tpk_" + uuid.uuid4().hex
        payment = dict(paymentKey=key, orderId=order, status="IN_PROGRESS",
                       totalAmount=amount, balanceAmount=amount)
        self.by_key[key] = payment
        self.by_order[order] = payment
        self.authenticated_at[key] = time.monotonic()
        return {"paymentKey": key}

    def lookup(self, payment):
        if payment is None:
            raise ApiError(404, "NOT_FOUND_PAYMENT")
        if payment["status"] == "IN_PROGRESS" and time.monotonic() - self.authenticated_at[payment["paymentKey"]] >= 600:
            payment["status"] = "EXPIRED"
        return payment

    def record(self, payment, amount):
        payment["lastTransactionKey"] = uuid.uuid4().hex
        self.transactions.append(dict(paymentKey=payment["paymentKey"], orderId=payment["orderId"],
                                      transactionKey=payment["lastTransactionKey"], status=payment["status"],
                                      transactionAt=datetime.now(SEOUL).isoformat(), amount=amount))

    def confirm(self, body):
        try:
            payment = self.lookup(self.by_key.get(body["paymentKey"]))
        except ApiError:
            raise ApiError(404, "NOT_FOUND_PAYMENT_SESSION") from None
        if payment["orderId"] != body["orderId"] or payment["totalAmount"] != body["amount"]:
            raise ApiError(400, "INVALID_REQUEST")
        if payment["status"] == "EXPIRED":
            raise ApiError(404, "NOT_FOUND_PAYMENT_SESSION")
        if payment["status"] != "IN_PROGRESS":
            raise ApiError(400, "ALREADY_PROCESSED_PAYMENT")
        fault = self.faults.popleft() if self.faults else None
        if fault == "DECLINE":
            payment["status"] = "ABORTED"
            raise ApiError(403, "REJECT_CARD_PAYMENT")
        if fault == "RATE_LIMIT":
            raise ApiError(429, "TOO_MANY_REQUESTS")
        payment["status"] = "DONE"
        self.record(payment, payment["totalAmount"])
        return payment.copy(), fault == "TIMEOUT_AFTER_APPROVE"

    def cancel(self, key, body):
        payment = self.lookup(self.by_key.get(key))
        amount = body["cancelAmount"]
        if payment["status"] == "CANCELED":
            raise ApiError(400, "ALREADY_CANCELED_PAYMENT")
        if payment["status"] not in ("DONE", "PARTIAL_CANCELED"):
            raise ApiError(400, "NOT_CANCELABLE_PAYMENT")
        if type(amount) is not int or not 0 < amount <= payment["balanceAmount"] or not body["cancelReason"]:
            raise ApiError(400, "NOT_CANCELABLE_AMOUNT")
        payment["balanceAmount"] -= amount
        payment["status"] = "PARTIAL_CANCELED" if payment["balanceAmount"] else "CANCELED"
        self.record(payment, -amount)
        cancel = dict(transactionKey=payment["lastTransactionKey"], cancelStatus="DONE", cancelAmount=amount,
                      cancelReason=body["cancelReason"], refundableAmount=payment["balanceAmount"])
        payment["cancels"] = payment.get("cancels", []) + [cancel]
        return payment.copy(), False

    def write(self, path, body, key):
        confirm = path == "/v1/payments/confirm"
        if confirm:
            self.confirm_calls += 1
        if not key or len(key) > 300:
            raise ApiError(400, "INVALID_REQUEST")
        replay_key = path, key
        if replay_key in self.replays:
            previous, result = self.replays[replay_key]
            if previous != body:
                raise ApiError(409, "INVALID_REQUEST")
            if isinstance(result, ApiError):
                raise result
            return result
        try:
            result, lost_response = self.confirm(body) if confirm else self.cancel(path.split("/")[3], body)
        except ApiError as error:
            if error.status < 429:
                self.replays[replay_key] = body, error
            raise
        self.replays[replay_key] = body, result
        if lost_response:
            raise ApiError(504, "UNKNOWN_PAYMENT_ERROR")
        return result

    def list_transactions(self, query):
        start = datetime.fromisoformat(query["startDate"][0]).replace(tzinfo=SEOUL)
        end = datetime.fromisoformat(query["endDate"][0]).replace(tzinfo=SEOUL)
        rows = [row for row in self.transactions if start <= datetime.fromisoformat(row["transactionAt"]) < end + timedelta(seconds=1)]
        after = query.get("startingAfter", [None])[0]
        if after:
            keys = [row["transactionKey"] for row in rows]
            if after not in keys:
                raise ApiError(400, "INVALID_TRANSACTION_KEY")
            rows = rows[keys.index(after) + 1:]
        return rows[:int(query["limit"][0])]

    def settlements(self, query):
        start, end = query["startDate"][0], query["endDate"][0]
        page, size = int(query["page"][0]), int(query["size"][0])
        rows = []
        for transaction in self.transactions:
            date = transaction["transactionAt"][:10]
            if not start <= date < end or date >= datetime.now(SEOUL).date().isoformat():
                continue
            amount = transaction["amount"]
            fee = round(amount * 0.02)
            rows.append(dict(transaction, soldDate=date, fees=[{"type": "BASE", "fee": fee}], payOutAmount=amount-fee))
        return rows[(page-1)*size:page*size]


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        self.serve()

    def do_POST(self):
        self.serve()

    def read_json(self):
        if self.headers.get("Transfer-Encoding", "").lower() != "chunked":
            return json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        payload = bytearray()
        while True:
            line = self.rfile.readline()
            size = int(line.split(b";", 1)[0].strip(), 16)
            if size == 0:
                while self.rfile.readline() not in (b"\r\n", b""):
                    pass
                break
            payload.extend(self.rfile.read(size))
            if self.rfile.read(2) != b"\r\n":
                raise ValueError("올바르지 않은 청크입니다.")
        return json.loads(payload)

    def serve(self):
        path, query = urlsplit(self.path).path, parse_qs(urlsplit(self.path).query)
        try:
            if self.headers.get("Authorization") != AUTHORIZATION:
                raise ApiError(401, "UNAUTHORIZED_KEY")
            body = self.read_json() if self.command == "POST" else {}
            if self.command == "POST" and path == "/v1/payments/confirm":
                time.sleep(self.server.latency)
            with self.server.ledger.lock:
                result = self.dispatch(unquote(path), query, body)
                payload = json.dumps(result).encode()
            status = 200
        except ApiError as error:
            status, payload = error.status, json.dumps({"code": error.code, "message": error.code}).encode()
        except (ValueError, TypeError, KeyError):
            status, payload = 400, b'{"code":"INVALID_REQUEST"}'
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def dispatch(self, path, query, body):
        ledger = self.server.ledger
        if self.command == "POST":
            if path == "/dev/authenticate":
                return ledger.authenticate(body)
            if path == "/dev/faults":
                if body["fault"] not in ("DECLINE", "TIMEOUT_AFTER_APPROVE", "RATE_LIMIT"):
                    raise ApiError(400, "INVALID_REQUEST")
                ledger.faults.append(body["fault"])
                return len(ledger.faults)
            if path == "/v1/payments/confirm" or path.startswith("/v1/payments/") and path.endswith("/cancel"):
                return ledger.write(path, body, self.headers.get("Idempotency-Key"))
        if self.command == "GET":
            if path == "/dev/faults":
                return len(ledger.faults)
            if path == "/dev/confirm-count":
                return ledger.confirm_calls
            if path.startswith("/dev/canceled/"):
                payment = ledger.by_order.get(path.split("/")[-1])
                return payment["totalAmount"] - payment["balanceAmount"] if payment else 0
            if path.startswith("/v1/payments/orders/"):
                return ledger.lookup(ledger.by_order.get(path.split("/")[-1]))
            if path.startswith("/v1/payments/"):
                return ledger.lookup(ledger.by_key.get(path.split("/")[-1]))
            if path == "/v1/transactions":
                return ledger.list_transactions(query)
            if path == "/v1/settlements":
                return ledger.settlements(query)
        raise ApiError(404, "NOT_FOUND")

    def log_message(self, fmt, *args):
        pass


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=19091)
    parser.add_argument("--latency-ms", type=int, default=0)
    args = parser.parse_args()
    with ThreadingHTTPServer(("127.0.0.1", args.port), Handler) as server:
        server.ledger = Ledger()
        server.latency = args.latency_ms / 1000
        print(server.server_port, flush=True)
        server.serve_forever()
