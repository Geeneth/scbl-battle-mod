"""Locked: the mod reports each fallback it applies to POST /fallback; the brain logs it (MOD-31).

Run from the repo root: python3 tests/locked/brain/test_brain_fallback_route.py
"""
import json
import os
import sys
import tempfile
import threading
import urllib.error
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "brain"))
os.environ["SCBL_BRIDGE_SECRET"] = "locked-test"
MATCH_DIR = Path(tempfile.mkdtemp(prefix="brain-fallback-"))
os.environ["BRAIN_MATCH_DIR"] = str(MATCH_DIR)

import brain  # noqa: E402

SERVER = brain.make_server("127.0.0.1", 0)
threading.Thread(target=SERVER.serve_forever, daemon=True).start()
BASE = f"http://127.0.0.1:{SERVER.server_address[1]}"


def post(body, auth="Bearer locked-test"):
    h = {"Content-Type": "application/json"}
    if auth:
        h["Authorization"] = auth
    req = urllib.request.Request(BASE + "/fallback", data=json.dumps(body).encode(), headers=h, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.status
    except urllib.error.HTTPError as e:
        return e.code


def lines(match):
    return [json.loads(x) for x in (MATCH_DIR / f"{match}.jsonl").read_text().splitlines()]


def test_requires_bearer():
    assert post({"match_id": "m0"}, auth=None) == 401
    assert post({"match_id": "m0"}, auth="Bearer wrong") == 401
    assert not (MATCH_DIR / "m0.jsonl").exists()


def test_logs_fallback_for_seat_and_turn():
    assert post({"match_id": "m1", "seat": "p1", "turn": 7, "reason": "HttpTimeoutException"}) == 200
    assert post({"match_id": "m1", "seat": "p2", "turn": 8, "reason": "request not accepted"}) == 200
    rec = [r for r in lines("m1") if r.get("mod_fallback")]
    assert [(r["seat"], r["turn"], r["reason"]) for r in rec] == [
        ("p1", 7, "HttpTimeoutException"), ("p2", 8, "request not accepted")]
    assert all(r["replaces_decision"] for r in rec)


def test_bad_field_type_is_400():
    assert post({"match_id": "m2", "seat": "p1", "turn": "x"}) == 400


if __name__ == "__main__":
    test_requires_bearer()
    test_logs_fallback_for_seat_and_turn()
    test_bad_field_type_is_400()
    print("ok")
