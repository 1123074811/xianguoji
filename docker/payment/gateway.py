"""Local test wallet. The ledger, refund limits and durable notification queue live outside the shop."""
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import threading
import time
import urllib.request
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SECRET = os.environ["PAYMENT_SECRET"].encode()
if len(SECRET) < 32:
    raise RuntimeError("missing gateway key")
TEST = os.getenv("PAYMENT_TEST") == "1"
LEDGER = "/ledger/wallet.db"
CALLBACK = "http://app:8080/api/pub/payment/mock"
with closing(sqlite3.connect(LEDGER)) as db:
    db.executescript("""
        CREATE TABLE IF NOT EXISTS wallet (
          ref TEXT PRIMARY KEY, parent TEXT, cents INTEGER, state TEXT, trade TEXT UNIQUE,
          due INTEGER, deliveries INTEGER DEFAULT 0
        );
        CREATE INDEX IF NOT EXISTS due ON wallet(due);
        CREATE TABLE IF NOT EXISTS fault (kind TEXT PRIMARY KEY);
    """)


def encode(data):
    return json.dumps(data, separators=(",", ":")).encode()


def sign(timestamp, body, kind):
    return hmac.new(SECRET, kind.encode()+b"\n"+timestamp.encode()+b"\n"+body, hashlib.sha256).hexdigest()


def entry(db, ref):
    return db.execute("SELECT ref,parent,cents,state,trade FROM wallet WHERE ref=?", (ref,)).fetchone()


def execute(db, request):
    op = request["op"]
    if op == "bill":
        rows = db.execute("SELECT ref,parent,cents,state,trade FROM wallet WHERE ref>? AND state='PAID' ORDER BY ref LIMIT 500",
                          (request.get("ref", ""),))
        return {"rows": [dict(r) for r in rows]}
    ref, cents = request["ref"], request["cents"]
    if not re.fullmatch("[a-zA-Z0-9]{1,32}", ref) or type(cents) is not int or not 0 <= cents < 10**12:
        raise ValueError()
    parent = request.get("parent", "")
    old = entry(db, ref)
    if old and (old["cents"] != cents or old["parent"] != parent):
        raise ValueError()
    if op == "query":
        return dict(old) if old else dict(ref=ref, parent=parent, cents=cents, state="MISSING", trade="")
    if op not in ("pay", "refund", "close") or bool(parent) != (op == "refund"):
        raise ValueError()
    if old:
        return dict(old)
    if parent:
        original = entry(db, parent)
        used = db.execute("SELECT COALESCE(SUM(cents),0) FROM wallet WHERE parent=?", (parent,)).fetchone()[0]
        if not original or original["parent"] or original["state"] != "PAID" or used + cents > original["cents"]:
            raise ValueError()
    state = "CLOSED" if op == "close" else "PAID"
    due = int(time.time()) if state == "PAID" else None
    if TEST:
        fault = db.execute("SELECT kind FROM fault LIMIT 1").fetchone()
        if fault and state == "PAID":
            db.execute("DELETE FROM fault")
            if fault[0] in ("drop","lost"):
                due = None
            if fault[0] == "delay":
                due += 10
            if fault[0] == "fail":
                return dict(ref=ref, parent=parent, cents=cents, state="FAILED", trade="")
    trade = ("MR" if parent else "MP") + secrets.token_hex(12)
    db.execute("INSERT INTO wallet(ref,parent,cents,state,trade,due) VALUES(?,?,?,?,?,?)",
               (ref, parent, cents, state, trade, due))
    result = dict(entry(db, ref))
    if TEST and state == "PAID" and fault and fault[0] == "lost":
        result["lose_response"] = True
    return result


class Gateway(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        self.send_response(200 if self.path == "/health" else 404)
        self.end_headers()

    def do_POST(self):
        try:
            length = int(self.headers["Content-Length"])
            if self.path != "/wallet" or not 0 < length <= 4096:
                raise ValueError()
            data = self.rfile.read(length)
            ts = self.headers["X-Time"]
            if abs(time.time()-int(ts)) > 120 or not hmac.compare_digest(sign(ts,data,"request"),self.headers["X-Signature"]):
                raise ValueError()
            req = json.loads(data)
            with closing(sqlite3.connect(LEDGER)) as db, db:
                db.row_factory = sqlite3.Row
                db.execute("BEGIN IMMEDIATE")
                result = execute(db, req)
            if TEST and result.pop("lose_response", False):
                self.send_error(503)
                return
            body = encode(dict(result, nonce=req["nonce"]))
        except (ValueError, TypeError, KeyError, sqlite3.Error):
            self.send_error(400)
            return
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("X-Signature", sign(ts, body, "response"))
        self.end_headers()
        self.wfile.write(body)


def notify():
    while True:
        time.sleep(.4)
        try:
            with closing(sqlite3.connect(LEDGER)) as db:
                db.row_factory = sqlite3.Row
                rows = db.execute("SELECT ref,deliveries FROM wallet WHERE due<=? ORDER BY due LIMIT 32", (time.time(),)).fetchall()
                for ref, attempts in rows:
                    body = encode(dict(entry(db, ref)))
                    ts = str(int(time.time()))
                    req = urllib.request.Request(CALLBACK, body, headers={
                        "Content-Type":"application/json","User-Agent":"FreshWallet/1",
                        "X-Time":ts,"X-Signature":sign(ts,body,"notify")})
                    retry = int(time.time()) + min(300, 2 ** min(9, attempts))
                    try:
                        with urllib.request.urlopen(req,timeout=4) as response:
                            if response.status==200 and json.load(response).get("code")==0:
                                retry = None
                    except (OSError, ValueError):
                        pass
                    with db:
                        db.execute("UPDATE wallet SET due=?,deliveries=deliveries+1 WHERE ref=?", (retry,ref))
        except sqlite3.Error:
            time.sleep(1)


if __name__ == "__main__":
    threading.Thread(target=notify, daemon=True).start()
    ThreadingHTTPServer(("0.0.0.0",8090), Gateway).serve_forever()
