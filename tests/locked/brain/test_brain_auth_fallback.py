"""Locked: pins invariant 5 (secrets, bearer auth) and invariant 2 (fallback) for brain/brain.py (MOD-12).

Run from the repo root: python3 tests/locked/brain/test_brain_auth_fallback.py
No network call to any model is made; call_model is replaced with a fake.
"""
import json
import os
import subprocess
import sys
import tempfile
import threading
import urllib.error
import urllib.request
from pathlib import Path

BRAIN_DIR = Path(__file__).resolve().parents[3] / "brain"
sys.path.insert(0, str(BRAIN_DIR))

os.environ["SCBL_BRIDGE_SECRET"] = "locked-test"
os.environ["BRAIN_MATCH_DIR"] = tempfile.mkdtemp(prefix="brain-locked-")

import brain  # noqa: E402

SIDE = {"pokemon": [{"ident": "p1: Charizard", "details": "Charizard, L50", "condition": "100/100", "active": True},
                    {"ident": "p1: Blastoise", "details": "Blastoise, L50", "condition": "100/100", "active": False}]}
REQ = {"active": [{"moves": [{"move": "Flamethrower", "id": "flamethrower", "pp": 15, "maxpp": 15, "disabled": False}]}],
       "side": SIDE}
brain.MODELS["locked-fake"] = {"name": "Fake", "base_url": "http://127.0.0.1:9/v1", "model": "fake"}

SERVER = brain.make_server("127.0.0.1", 0)
threading.Thread(target=SERVER.serve_forever, daemon=True).start()
BASE = f"http://127.0.0.1:{SERVER.server_address[1]}"


def status_of(path, headers, body=None):
    req = urllib.request.Request(BASE + path, data=None if body is None else json.dumps(body).encode(),
                                 headers=headers, method="GET" if body is None else "POST")
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, None


def test_401_without_or_with_wrong_bearer():
    decide = {"match_id": "auth", "seat": "p1", "model": "random", "turn": 1, "request": REQ, "log": []}
    for path, body in (("/health", None), ("/decide", decide), ("/result", {"match_id": "auth"})):
        for headers in ({}, {"Authorization": "Bearer wrong"}, {"Authorization": "locked-test"},
                        {"Authorization": "Bearer "}):
            assert status_of(path, headers, body)[0] == 401, (path, headers)
    assert status_of("/health", {"Authorization": "Bearer locked-test"})[0] == 200


def test_refuses_to_start_without_secret():
    env = {k: v for k, v in os.environ.items() if k != "SCBL_BRIDGE_SECRET"}
    env["BRAIN_HOST"], env["BRAIN_PORT"] = "127.0.0.1", "0"
    p = subprocess.run([sys.executable, str(BRAIN_DIR / "brain.py")], env=env, cwd=BRAIN_DIR,
                       capture_output=True, timeout=20)
    assert p.returncode != 0


def test_two_illegal_replies_fall_back_to_legal():
    calls = []
    orig = brain.call_model
    brain.call_model = lambda cfg, messages, timeout_s: calls.append(1) or '{"choice": "move 4"}'
    try:
        status, body = status_of("/decide", {"Authorization": "Bearer locked-test"},
                                 {"match_id": "fallback", "seat": "p1", "model": "locked-fake", "turn": 1,
                                  "request": REQ, "log": [], "deadline_ms": 5000})
    finally:
        brain.call_model = orig
    assert status == 200 and len(calls) == 2
    assert body["choice"] in ("move 1", "switch 2") and body["fallback"] is True


if __name__ == "__main__":
    try:
        test_401_without_or_with_wrong_bearer()
        test_refuses_to_start_without_secret()
        test_two_illegal_replies_fall_back_to_legal()
    finally:
        SERVER.shutdown()
    print("ok")
