"""MOD-40: a deadline_ms of 0, NaN, inf, negative or huge is rejected with 400 and never reaches the model."""
import json
import os
import sys
import threading
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import tempfile
os.environ["SCBL_BRIDGE_SECRET"] = "test"
os.environ["BRAIN_MATCH_DIR"] = tempfile.mkdtemp(prefix="brain-test-")
import brain

brain.MODELS["fake"] = {"name": "Fake", "base_url": "http://127.0.0.1:9/v1", "model": "fake", "api_key_env": "SCBL_TEST_NO_KEY"}
MOVES = [{"move": "Fire Spin", "id": "firespin", "pp": 15, "maxpp": 15, "disabled": False}]
SIDE = {"pokemon": [{"ident": "p1: Charizard", "details": "Charizard, L50", "condition": "100/100", "active": True}]}
REQ = {"active": [{"moves": MOVES}], "side": SIDE}

SERVER = brain.make_server("127.0.0.1", 0)
threading.Thread(target=SERVER.serve_forever, daemon=True).start()
URL = f"http://127.0.0.1:{SERVER.server_address[1]}/decide"


def post(deadline_json):
    """deadline_json is raw JSON text, so NaN and 1e999 reach the server as a hand-made request would send them."""
    raw = ('{"match_id": "bad-deadline", "seat": "p1", "model": "fake", "turn": 1, "log": [], "request": '
           + json.dumps(REQ) + (', "deadline_ms": ' + deadline_json if deadline_json else "") + "}").encode()
    req = urllib.request.Request(URL, data=raw, method="POST")
    req.add_header("Authorization", "Bearer " + os.environ["SCBL_BRIDGE_SECRET"])
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.status
    except urllib.error.HTTPError as e:
        return e.code


calls = []
orig = brain.call_model
brain.call_model = lambda cfg, messages, t: (calls.append(t), '{"choice": "move 1", "reasoning": "x"}')[1]
try:
    for bad in ["0", "0.0", "-5", "NaN", "Infinity", "-Infinity", "1e999", "1" + "0" * 400]:
        assert post(bad) == 400, bad
    assert not calls, "the model must not be called for a bad deadline"
    assert post("5000") == 200 and len(calls) == 1  # a good deadline still works
    assert post("") == 200 and len(calls) == 2  # a missing one uses the default
finally:
    brain.call_model = orig
    SERVER.shutdown()

if __name__ == "__main__":
    print("ok")
