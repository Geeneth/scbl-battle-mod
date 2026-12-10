"""Tests for brain/brain.py: the HTTP service. Run: python3 brain/test_brain.py

The server runs in a thread on 127.0.0.1 with a test secret. call_model is always monkeypatched
or unused (random model), so no test makes a network call to a model or needs an API key.
"""
import hashlib
import json
import os
import sys
import tempfile
import threading
import urllib.error
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

MATCH_DIR = tempfile.mkdtemp(prefix="brain-test-")
os.environ["SCBL_BRIDGE_SECRET"] = "test"
os.environ["BRAIN_MATCH_DIR"] = MATCH_DIR
os.environ.pop("OPENROUTER_API_KEY", None)

import brain  # noqa: E402

MON = lambda name, active=False, cond="100/100": {"ident": f"p1: {name}", "details": f"{name}, L50", "condition": cond, "active": active}
MOVES = [{"move": "Fire Spin", "id": "firespin", "pp": 15, "maxpp": 15, "disabled": False},
         {"move": "Flamethrower", "id": "flamethrower", "pp": 0, "maxpp": 15, "disabled": False},
         {"move": "Slash", "id": "slash", "pp": 20, "maxpp": 20, "disabled": True}]
SIDE = {"pokemon": [MON("Charizard", True), MON("Blastoise"), MON("Venusaur", cond="0 fnt")]}
REQ = {"active": [{"moves": MOVES}], "side": SIDE}
LEGAL = ["move 1", "switch 2"]

# A fake paid model so tests exercise the call path; its key env var is never set.
brain.MODELS["fake"] = {"name": "Fake", "base_url": "http://127.0.0.1:9/v1", "model": "fake", "api_key_env": "SCBL_TEST_NO_KEY"}

SERVER = brain.make_server("127.0.0.1", 0)
threading.Thread(target=SERVER.serve_forever, daemon=True).start()
BASE = f"http://127.0.0.1:{SERVER.server_address[1]}"


def call(path, body=None, token="test"):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method="GET" if body is None else "POST")
    if token is not None:
        req.add_header("Authorization", f"Bearer {token}")
    req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, None


def decide(model="fake", match_id="m1", request=REQ, **extra):
    body = {"match_id": match_id, "seat": "p1", "model": model, "opponent_model": "random", "turn": 3,
            "request": request, "log": ["|switch|p2a: Snorlax|Snorlax, L50|100/100"], "deadline_ms": 5000}
    body.update(extra)
    return call("/decide", body)


class Patch:
    """Swap brain.call_model for a fake and count calls."""
    def __init__(self, fn):
        self.fn, self.calls = fn, []

    def __enter__(self):
        self.orig = brain.call_model
        def fake(cfg, messages, timeout_s):
            self.calls.append((cfg, messages, timeout_s))
            return self.fn(len(self.calls))
        brain.call_model = fake
        return self

    def __exit__(self, *a):
        brain.call_model = self.orig


def read_log(match_id):
    with open(os.path.join(MATCH_DIR, f"{match_id}.jsonl")) as f:
        return [json.loads(line) for line in f]


def test_auth():
    assert call("/health", token=None)[0] == 401
    assert call("/health", token="wrong")[0] == 401
    assert call("/decide", {"match_id": "x"}, token=None)[0] == 401
    assert call("/result", {"match_id": "x"}, token="nope")[0] == 401
    status, body = call("/health")
    assert status == 200 and body["ok"] is True
    assert body["models"]["random"] == "Random"


def test_random_decide():
    status, body = decide(model="random", match_id="rand")
    assert status == 200
    assert body["choice"] in LEGAL and body["fallback"] is False


def test_good_reply():
    with Patch(lambda n: 'Sure! {"choice": "Switch 2", "reasoning": "Water beats fire."}') as p:
        status, body = decide(match_id="good")
    assert status == 200 and len(p.calls) == 1
    assert body == {"choice": "switch 2", "reasoning": "Water beats fire.", "fallback": False}


def test_illegal_once_then_legal():
    with Patch(lambda n: '{"choice": "move 9"}' if n == 1 else '{"choice": "move 1", "reasoning": "ok"}') as p:
        _, body = decide(match_id="retry")
    assert len(p.calls) == 2
    assert body["choice"] == "move 1" and body["fallback"] is False
    retry_msg = p.calls[1][1][-1]
    assert retry_msg["role"] == "user" and "Illegal or unreadable" in retry_msg["content"]
    assert "move 1" in retry_msg["content"] and "switch 2" in retry_msg["content"]
    assert read_log("retry")[-1]["retried"] is True


def test_illegal_twice_falls_back():
    with Patch(lambda n: '{"choice": "move 9"}') as p:
        status, body = decide(match_id="illegal")
    assert status == 200 and len(p.calls) == 2
    assert body["choice"] in LEGAL and body["fallback"] is True


def test_model_error_falls_back():
    def boom(n):
        raise TimeoutError("slow")
    with Patch(boom) as p:
        _, body = decide(match_id="timeout")
    assert body["choice"] in LEGAL and body["fallback"] is True
    assert len(p.calls) == 1


def test_missing_key_falls_back():
    # The real call_model with an unset api_key_env must not touch the network; it raises and we fall back.
    _, body = decide(match_id="nokey")
    assert body["choice"] in LEGAL and body["fallback"] is True


def test_unknown_model_falls_back():
    _, body = decide(model="no-such-model", match_id="unknown")
    assert body["choice"] in LEGAL and body["fallback"] is True


def test_wait_request():
    with Patch(lambda n: '{"choice": "move 1"}') as p:
        _, body = decide(match_id="wait", request={"wait": True, "side": SIDE})
    assert body["choice"] is None and body["fallback"] is False and not p.calls


def test_logs():
    with Patch(lambda n: '{"choice": "move 1", "reasoning": "hit it"}'):
        decide(match_id="logged")
    assert call("/result", {"match_id": "logged", "winner": "p1", "reason": "victory", "turns": 12, "duration_s": 300})[1] == {"ok": True}
    lines = read_log("logged")
    assert len(lines) == 2
    d, r = lines
    for key in ("time", "seat", "model", "turn", "options", "prompt_sha", "messages", "raw", "choice", "reasoning",
                "latency_ms", "usage", "retried", "fallback"):
        assert key in d, key
    assert d["choice"] == "move 1" and d["usage"] is None and d["retried"] is False and d["fallback"] is False
    assert [o[0] for o in d["options"]] == LEGAL
    msgs = brain.build_messages(REQ, ["|switch|p2a: Snorlax|Snorlax, L50|100/100"], "p1", brain.legal_options(REQ))
    assert d["prompt_sha"] == hashlib.sha256(json.dumps(msgs).encode()).hexdigest()
    assert d["messages"] == msgs
    assert r["winner"] == "p1" and r["reason"] == "victory" and r["turns"] == 12 and "time" in r
    assert r["winner_name"] is None and r["seats"] is None  # old-style result still parses


def test_result_names():
    body = {"match_id": "named", "winner": "p2", "winner_name": "Steve",
            "seats": {"p1": "random", "p2": "Steve"}, "reason": "victory", "turns": 3, "duration_s": 4}
    assert call("/result", body)[1] == {"ok": True}
    r = read_log("named")[-1]
    assert r["winner_name"] == "Steve" and r["seats"] == {"p1": "random", "p2": "Steve"}


def test_log_holds_retry_messages():
    replies = iter(['nonsense', '{"choice": "move 1"}'])
    with Patch(lambda n: next(replies)):
        decide(match_id="retrylog")
    d = read_log("retrylog")[0]
    assert d["retried"] is True and len(d["messages"]) == 4
    assert d["messages"][2] == {"role": "assistant", "content": "nonsense"}
    assert "Legal options" in d["messages"][3]["content"]


def test_logs_never_hold_secrets():
    os.environ["SCBL_TEST_NO_KEY"] = "sk-should-never-be-logged"
    try:
        with Patch(lambda n: '{"choice": "move 1"}'):
            decide(match_id="secrets")
    finally:
        del os.environ["SCBL_TEST_NO_KEY"]
    text = Path(MATCH_DIR, "secrets.jsonl").read_text()
    assert "sk-should-never-be-logged" not in text and '"test"' not in text


def test_match_id_cannot_escape():
    with Patch(lambda n: '{"choice": "move 1"}'):
        decide(match_id="../../escape")
    assert not Path(MATCH_DIR).parent.joinpath("escape.jsonl").exists()
    assert not Path(MATCH_DIR, "..", "..", "escape.jsonl").resolve().exists()
    assert all(Path(p).resolve().parent == Path(MATCH_DIR).resolve() for p in Path(MATCH_DIR).glob("*.jsonl"))


def test_bad_json_is_400():
    req = urllib.request.Request(BASE + "/decide", data=b"not json", method="POST",
                                 headers={"Authorization": "Bearer test"})
    try:
        urllib.request.urlopen(req, timeout=5)
        assert False, "expected 400"
    except urllib.error.HTTPError as e:
        assert e.code == 400


def test_wrong_field_types_are_400():
    for field, bad in [("request", "x"), ("request", [1]), ("log", "x"), ("match_id", 123), ("model", 5),
                       ("seat", ["p1"]), ("turn", "3"), ("deadline_ms", "5"), ("deadline_ms", True)]:
        status, _ = decide(**{"model": "random", "match_id": "types", field: bad})
        assert status == 400, (field, bad, status)
    assert call("/decide", {"match_id": 123})[0] == 400
    assert decide(model="random", match_id="types")[0] == 200  # well-typed bodies still work
    assert call("/decide", {"match_id": "types"})[0] == 200  # a missing request is a wait: no choice


def _raw_post(content_length, token="test"):
    """Raw POST /decide that keeps the socket open, like the playtest repro; returns the status line."""
    import socket
    s = socket.create_connection(("127.0.0.1", SERVER.server_address[1]))
    s.settimeout(3)
    try:
        s.sendall(b"POST /decide HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer " + token.encode()
                  + b"\r\nContent-Length: " + content_length + b"\r\n\r\n{}")
        try:
            return s.recv(200).split(b"\r\n", 1)[0]
        except socket.timeout:
            return b"no reply: handler thread blocked"
    finally:
        s.close()


def test_bad_content_length_is_400():
    for cl in (b"-1", b"-100", b"abc", b"1.5", b""):
        line = _raw_post(cl)
        assert line.startswith(b"HTTP/1.0 400"), (cl, line)
    assert _raw_post(b"-1", token="wrong").startswith(b"HTTP/1.0 401")  # still needs the bearer


def test_deeply_nested_json_is_400():
    deep = b"[" * 100000 + b"]" * 100000  # under MAX_BODY; json.loads raises RecursionError, not ValueError
    req = urllib.request.Request(BASE + "/decide", data=deep, method="POST",
                                 headers={"Authorization": "Bearer test"})
    try:
        urllib.request.urlopen(req, timeout=10)
        assert False, "expected 400"
    except urllib.error.HTTPError as e:
        assert e.code == 400 and json.loads(e.read()) == {"error": "bad json"}
    assert call("/health")[0] == 200  # the server still answers afterwards


def test_models_ship_scbl10_fighters():
    slugs = {
        "claude-sonnet": "anthropic/claude-sonnet-5.5",
        "gpt-sol": "openai/gpt-6.2-sol",
        "gemini-carbon": "google/gemini-4-carbon",
        "grok": "x-ai/grok-4.7",
        "kimi-pro": "moonshotai/kimi-k3.1-pro",
        "muse-spark": "meta/muse-spark-1.2",
        "glm": "z-ai/glm-5.3",
        "deepseek-flash": "deepseek/deepseek-v4.1-flash",
    }
    shipped = json.loads((Path(brain.__file__).parent / "models.json").read_text())
    extra = {"deepseek-flash-nothink", "deepseek-flash-low"}  # MOD-42: same model, with params
    assert set(shipped) == set(slugs) | extra | {"random", "stub"}  # MOD-47: stub is offline
    assert shipped["stub"] == {"name": "Stub (offline)", "stub": True}
    assert shipped["random"] == {"name": "Random", "random": True}
    for mid, slug in slugs.items():
        cfg = shipped[mid]
        assert cfg["model"] == slug, mid
        assert cfg["base_url"] == "https://openrouter.ai/api/v1", mid
        assert cfg["api_key_env"] == "OPENROUTER_API_KEY", mid
        assert cfg["name"], mid


def _stub_provider(cfg_extra):
    """A local OpenAI-style endpoint that records each request body; returns (server, bodies, cfg)."""
    from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
    bodies = []

    class H(BaseHTTPRequestHandler):
        def do_POST(self):
            bodies.append(json.loads(self.rfile.read(int(self.headers["Content-Length"]))))
            out = json.dumps({"choices": [{"message": {"content": "hi"}}]}).encode()
            self.send_response(200)
            self.send_header("Content-Length", str(len(out)))
            self.end_headers()
            self.wfile.write(out)
        def log_message(self, *a):
            pass

    srv = ThreadingHTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    cfg = {"base_url": f"http://127.0.0.1:{srv.server_address[1]}/v1", "model": "stub", **cfg_extra}
    return srv, bodies, cfg


def test_params_merge_into_request_body():
    msgs = [{"role": "user", "content": "x"}]
    srv, bodies, cfg = _stub_provider({"params": {"reasoning": {"enabled": False}, "temperature": 0.2}})
    srv2, bodies2, plain = _stub_provider({})
    try:
        brain.call_model(cfg, msgs, 5)
        brain.call_model(plain, msgs, 5)
    finally:
        srv.shutdown()
        srv2.shutdown()
    assert bodies[0] == {"model": "stub", "messages": msgs, "reasoning": {"enabled": False}, "temperature": 0.2}
    assert bodies2[0] == {"model": "stub", "messages": msgs}  # no params: exactly the old body


def test_bad_params_refuse_to_start():
    ok = {"a": {"model": "m"}, "b": {"model": "m", "params": {"x": 1}}}
    brain.check_params(ok)
    for reserved in ("model", "messages", "stream"):
        try:
            brain.check_params({"a": {"model": "m"}, "bad-key": {"model": "m", "params": {reserved: 1}}})
            assert False, reserved
        except SystemExit as e:
            assert "bad-key" in str(e) and reserved in str(e), e
    for bad in ([], "low", 3, None):
        try:
            brain.check_params({"odd-key": {"model": "m", "params": bad}})
            assert False, bad
        except SystemExit as e:
            assert "odd-key" in str(e) and "object" in str(e), e
    brain.check_params(brain.MODELS)  # the shipped file is valid


def test_log_line_holds_params():
    brain.MODELS["withp"] = {"name": "P", "model": "stub", "base_url": "http://127.0.0.1:9", "params": {"reasoning": {"effort": "low"}}}
    try:
        with Patch(lambda n: '{"choice": "move 1"}'):
            decide(model="withp", match_id="params-log")
            decide(model="deepseek-flash", match_id="params-log")
    finally:
        brain.MODELS.pop("withp", None)
    a, b = read_log("params-log")
    assert a["params"] == {"reasoning": {"effort": "low"}} and b["params"] is None


def test_new_keys_not_player_models():
    # The mod's allow-list (ChallengePolicy.DEFAULT_PLAYER_MODELS) is matched with List.contains: exact keys only.
    src = (Path(brain.__file__).parent.parent / "mod/src/main/java/scbl/bridge/ChallengePolicy.java").read_text()
    assert 'DEFAULT_PLAYER_MODELS = List.of("deepseek-flash-low");' in src and "playerModels.contains(model)" in src


def test_redirect_never_forwards_key():
    # MOD-20: endpoint A answers 302 to B (another origin). The key must never reach B,
    # and a redirect counts as a model error, so the brain falls back to random.
    from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
    seen = []

    class Other(BaseHTTPRequestHandler):
        def _any(self):
            seen.append((self.command, self.headers.get("Authorization")))
            out = json.dumps({"choices": [{"message": {"content": '{"choice": "move 1"}'}}]}).encode()
            self.send_response(200)
            self.send_header("Content-Length", str(len(out)))
            self.end_headers()
            self.wfile.write(out)
        do_GET = do_POST = _any
        def log_message(self, *a):
            pass

    other = ThreadingHTTPServer(("127.0.0.1", 0), Other)
    threading.Thread(target=other.serve_forever, daemon=True).start()
    target = f"http://127.0.0.1:{other.server_address[1]}/v1/chat/completions"

    class Redir(BaseHTTPRequestHandler):
        def do_POST(self):
            self.rfile.read(int(self.headers.get("Content-Length") or 0))
            self.send_response(302)
            self.send_header("Location", target)
            self.send_header("Content-Length", "0")
            self.end_headers()
        def log_message(self, *a):
            pass

    redir = ThreadingHTTPServer(("127.0.0.1", 0), Redir)
    threading.Thread(target=redir.serve_forever, daemon=True).start()
    brain.MODELS["redir"] = {"name": "Redir", "base_url": f"http://127.0.0.1:{redir.server_address[1]}/redir",
                             "model": "stub", "api_key_env": "SCBL_TEST_FAKE_KEY"}
    os.environ["SCBL_TEST_FAKE_KEY"] = "fake-key-not-real"
    try:
        status, body = decide(model="redir", match_id="redirect")
    finally:
        os.environ.pop("SCBL_TEST_FAKE_KEY", None)
        brain.MODELS.pop("redir", None)
        other.shutdown()
        redir.shutdown()
    assert seen == [], seen  # the other origin got no request at all, so never the key
    assert status == 200 and body["choice"] in LEGAL and body["fallback"] is True, body


def test_malformed_nested_request_is_400():
    bad = [{"active": "x"}, {"active": [5]}, {"active": [{"moves": "x"}], "side": SIDE},
           {"active": [{"moves": [5]}], "side": SIDE}, {"side": "x"}, {"side": {"pokemon": ["x"]}},
           {"side": {"pokemon": None}},
           {"active": [{"moves": [dict(MOVES[0], pp="3")]}], "side": SIDE},
           {"active": [{"moves": [dict(MOVES[0], pp=None)]}], "side": SIDE},
           {"active": [{"moves": [dict(MOVES[0], pp=True)]}], "side": SIDE},
           {"forceSwitch": 5, "side": SIDE}, {"forceSwitch": "x", "side": SIDE},
           {"side": {"pokemon": [{"details": 5}]}}, {"side": {"pokemon": [{"ident": 5}]}},
           {"side": {"pokemon": [{"details": "Pikachu, L50", "condition": 5}]}}]
    for req in bad:
        status, _ = decide(model="random", request=req)
        assert status == 400, (req, status)
    status, body = decide(model="random")  # a valid request is unchanged
    assert status == 200 and body["choice"] in LEGAL, (status, body)


if __name__ == "__main__":
    try:
        for name, fn in list(globals().items()):
            if name.startswith("test_") and callable(fn):
                fn()
    finally:
        SERVER.shutdown()
    print("ok")
