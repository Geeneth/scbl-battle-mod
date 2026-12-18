"""MOD-60: a non-200 model reply keeps its status in the log, and 429/5xx is retried once within the deadline."""
import json
import os
import sys
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import brain

MARKER = "SECRET-MARKER-7f3a9c"
REPLY = json.dumps({"choices": [{"message": {"content": '{"choice": "move 1", "reasoning": "model said so"}'}}]}).encode()
STATE = {"script": [], "default": 200, "requests": 0}  # script: statuses to answer in order, then default
LOCK = threading.Lock()


class Fake(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length", 0)))
        with LOCK:
            STATE["requests"] += 1
            status = STATE["script"].pop(0) if STATE["script"] else STATE["default"]
        if status == "silent":
            time.sleep(5)
            return
        data = REPLY if status == 200 else json.dumps({"error": {"message": MARKER}}).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("X-Debug", MARKER)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


srv = ThreadingHTTPServer(("127.0.0.1", 0), Fake)
srv.daemon_threads = True
threading.Thread(target=srv.serve_forever, daemon=True).start()
cfg = {"model": "m", "base_url": f"http://127.0.0.1:{srv.server_address[1]}"}
REQ = {"active": [{"moves": [{"id": "tackle", "move": "Tackle", "pp": 10, "maxpp": 10, "disabled": False}]}],
       "side": {"pokemon": [{"ident": "p1: A", "details": "A, L50", "condition": "100/100", "active": True}]}}

tmp = tempfile.mkdtemp()
orig_models, orig_dir = brain.MODELS, brain.MATCH_DIR
brain.MODELS, brain.MATCH_DIR = {"fake": cfg}, Path(tmp)


def run(script, default, deadline_ms=10000, match="t"):
    with LOCK:
        STATE["script"], STATE["default"], STATE["requests"] = list(script), default, 0
    t = time.monotonic()
    res = brain.decide({"match_id": match, "seat": "p1", "model": "fake", "turn": 1, "request": REQ, "log": [],
                        "deadline_ms": deadline_ms})
    took = time.monotonic() - t
    rec = json.loads((Path(tmp) / f"{match}.jsonl").read_text().splitlines()[-1])
    return res, rec, STATE["requests"], took


try:
    # 429 once, then 200: the model's reply is used and the 429 is kept.
    res, rec, n, took = run([429], 200, match="a")
    assert res["fallback"] is False and res["choice"] == "move 1" and res["reasoning"] == "model said so", res
    assert rec["fallback"] is False and rec["http_errors"] == [429], rec
    assert n == 2 and 0.9 <= took < 3, (n, took)

    # A clean 200 has no http_errors field.
    res, rec, n, _ = run([], 200, match="b")
    assert res["fallback"] is False and "http_errors" not in rec and n == 1, rec

    # Always 500: one retry, then fallback with the status.
    res, rec, n, _ = run([], 500, match="c")
    assert res["fallback"] is True and res["reasoning"] == "fallback: HTTP 500", res
    assert res["choice"] == "move 1"  # the only legal option
    assert rec["reasoning"] == "fallback: HTTP 500" and rec["http_errors"] == [500, 500] and n == 2, (rec, n)

    # 401 (and other non-temporary statuses): no retry.
    for status in (401, 402, 403, 404):
        res, rec, n, took = run([], status, match=f"d{status}")
        assert n == 1 and took < 0.9, (status, n, took)
        assert res["fallback"] is True and res["reasoning"] == f"fallback: HTTP {status}", res
        assert rec["http_errors"] == [status], rec

    # Short deadline with 429: no room for the 1 s pause, so no retry, and it ends by the deadline.
    res, rec, n, took = run([], 429, deadline_ms=500, match="e")
    assert took < 0.5 + 0.1 and n == 1, (took, n)
    assert res["fallback"] is True and res["reasoning"] == "fallback: HTTP 429", res

    # Room for the pause but the retry hangs: the whole decision still ends by the deadline.
    res, rec, n, took = run([429], "silent", deadline_ms=1500, match="f")
    assert 1.4 <= took < 1.5 + 0.2 and n == 2, (took, n)
    assert res["fallback"] is True and res["reasoning"] == "fallback: deadline" and rec["http_errors"] == [429], res

    # The error body and headers never reach the log or the reply to the mod.
    for f in Path(tmp).iterdir():
        assert MARKER not in f.read_text(), f
    res, _, _, _ = run([], 503, match="g")
    assert MARKER not in json.dumps(res) and MARKER not in (Path(tmp) / "g.jsonl").read_text()
finally:
    brain.MODELS, brain.MATCH_DIR = orig_models, orig_dir
    srv.shutdown()

if __name__ == "__main__":
    print("ok")
