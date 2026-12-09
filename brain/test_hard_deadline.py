"""MOD-27: the model deadline caps the whole call (connect, send, read), not each socket read."""
import json
import os
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import brain

REPLY = json.dumps({"choices": [{"message": {"content": '{"choice": "move 1", "reasoning": "x"}'}}]}).encode()
MODE, CLOSED = {"m": "fast"}, threading.Event()


class Stub(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length", 0)))
        if MODE["m"] == "fast":
            self.send_response(200)
            self.send_header("Content-Length", str(len(REPLY)))
            self.end_headers()
            self.wfile.write(REPLY)
            return
        if MODE["m"] == "silent":
            try:
                self.connection.settimeout(10)
                while self.connection.recv(1024):  # until the brain closes
                    pass
                CLOSED.set()
            except OSError:
                CLOSED.set()
            return
        # drip: a valid header, then one byte every 0.2 s for far longer than the deadline
        self.send_response(200)
        self.send_header("Content-Length", "100000")
        self.end_headers()
        self.wfile.flush()
        try:
            for _ in range(100):
                self.wfile.write(b" ")
                self.wfile.flush()
                time.sleep(0.2)
        except OSError:
            CLOSED.set()


srv = ThreadingHTTPServer(("127.0.0.1", 0), Stub)
srv.daemon_threads = True
threading.Thread(target=srv.serve_forever, daemon=True).start()
cfg = {"model": "m", "base_url": f"http://127.0.0.1:{srv.server_address[1]}"}
MSGS = [{"role": "user", "content": "hi"}]


def timed(deadline_s):
    t = time.monotonic()
    try:
        return brain.call_model(cfg, MSGS, deadline_s), time.monotonic() - t
    except TimeoutError:
        return None, time.monotonic() - t


# Fast reply works.
MODE["m"] = "fast"
out, took = timed(5)
assert out and "move 1" in out and took < 1, (out, took)

# One byte every 0.2 s: ends by about the deadline, not later.
MODE["m"] = "drip"
CLOSED.clear()
out, took = timed(2)
assert out is None and 1.9 <= took <= 2.5, took
assert CLOSED.wait(2), "stub did not see the connection close"

# Never answers: ends at the deadline and the stub sees the close.
MODE["m"] = "silent"
CLOSED.clear()
out, took = timed(1)
assert out is None and 0.9 <= took <= 1.5, took
assert CLOSED.wait(2), "stub did not see the connection close"


# Through decide(): a cut-off call is a fallback with reason "deadline" in the log line.
logs = []
orig_log, orig_models = brain.append_log, brain.MODELS
brain.append_log = lambda mid, rec: logs.append(rec)
brain.MODELS = {"stub": cfg}
req = {"active": [{"moves": [{"id": "tackle", "move": "Tackle", "pp": 10, "maxpp": 10, "disabled": False}]}],
       "side": {"pokemon": [{"ident": "p1: A", "details": "A, L50", "condition": "100/100", "active": True}]}}
try:
    MODE["m"] = "drip"
    t = time.monotonic()
    res = brain.decide({"match_id": "t", "seat": "p1", "model": "stub", "turn": 1, "request": req, "log": [],
                        "deadline_ms": 1000})
    assert time.monotonic() - t < 1.6
    assert res["fallback"] is True and res["reasoning"] == "fallback: deadline", res
    assert logs[-1]["fallback"] is True and logs[-1]["reasoning"] == "fallback: deadline", logs[-1]
    MODE["m"] = "fast"
    res = brain.decide({"match_id": "t", "seat": "p1", "model": "stub", "turn": 2, "request": req, "log": [],
                        "deadline_ms": 5000})
    assert res["fallback"] is False, res
finally:
    brain.append_log, brain.MODELS = orig_log, orig_models

srv.shutdown()

if __name__ == "__main__":
    print("ok")
