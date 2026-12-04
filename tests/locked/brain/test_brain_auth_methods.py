"""Locked: pins invariant 5 (401 to any call without the bearer) for every HTTP method, not just GET/POST (MOD-23).

Run from the repo root: python3 tests/locked/brain/test_brain_auth_methods.py
Before MOD-23, HEAD/PUT/DELETE/OPTIONS/PATCH fell through to BaseHTTPRequestHandler's HTML 501 with no auth check.
"""
import http.client
import json
import os
import sys
import tempfile
import threading
from pathlib import Path

BRAIN_DIR = Path(__file__).resolve().parents[3] / "brain"
sys.path.insert(0, str(BRAIN_DIR))

os.environ["SCBL_BRIDGE_SECRET"] = "locked-test"
os.environ["BRAIN_MATCH_DIR"] = tempfile.mkdtemp(prefix="brain-locked-")

import brain  # noqa: E402

SERVER = brain.make_server("127.0.0.1", 0)
threading.Thread(target=SERVER.serve_forever, daemon=True).start()
PORT = SERVER.server_address[1]

METHODS = ("HEAD", "PUT", "DELETE", "OPTIONS", "PATCH", "TRACE", "CONNECT", "FOO")
GOOD = {"Authorization": "Bearer locked-test"}
BAD_HEADERS = ({}, {"Authorization": "Bearer wrong"}, {"Authorization": "locked-test"}, {"Authorization": "Bearer "})


def call(method, path, headers):
    conn = http.client.HTTPConnection("127.0.0.1", PORT, timeout=10)
    try:
        conn.request(method, path, headers=headers)
        r = conn.getresponse()
        return r.status, r.getheader("Content-Type"), r.read()
    finally:
        conn.close()


def test_other_methods_401_without_bearer():
    for method in METHODS:
        for path in ("/decide", "/health", "/result", "/nope"):
            for headers in BAD_HEADERS:
                status, ctype, body = call(method, path, headers)
                assert status == 401, (method, path, headers, status)
                assert ctype == "application/json", (method, ctype)
                if method == "HEAD":
                    assert body == b"", body
                else:
                    assert json.loads(body) == {"error": "unauthorized"}, body


def test_other_methods_405_json_with_bearer():
    for method in METHODS:
        status, ctype, body = call(method, "/decide", GOOD)
        assert status == 405, (method, status)
        assert ctype == "application/json", (method, ctype)
        if method == "HEAD":
            assert body == b"", body
        else:
            assert json.loads(body) == {"error": "method not allowed"}, body


def test_get_and_post_still_work():
    assert call("GET", "/health", GOOD)[0] == 200
    assert call("GET", "/health", {})[0] == 401


if __name__ == "__main__":
    try:
        test_other_methods_401_without_bearer()
        test_other_methods_405_json_with_bearer()
        test_get_and_post_still_work()
    finally:
        SERVER.shutdown()
    print("ok")
