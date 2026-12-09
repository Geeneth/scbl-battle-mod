"""MOD-39: the brain filters private lines out of the mod-supplied log before building the prompt."""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import battle

REQ = {"side": {"pokemon": [{"ident": "p1: Me", "details": "Me, L50", "condition": "100/100", "active": True,
                             "moves": ["tackle"]}]},
       "active": [{"moves": [{"move": "Tackle", "id": "tackle"}]}]}
LEAKY = ["|split|p2", "|switch|p2a: Foe|Foe, L50|188/222", "|switch|p2a: Foe|Foe, L50|85/100",
         "|poke|p2|Hidden, L50|", '|request|{"secret":1}']
PUBLIC = ["|move|p1a: Me|Tackle|p2a: Foe", "|-damage|p2a: Foe|40/100", "|faint|p2a: Foe", "|win|p1", "|turn|3"]


def prompt(log):
    options = battle.legal_options(REQ)
    return battle.build_messages(REQ, log, "p1", options)[1]["content"]


def test_ticket_lines_are_dropped():
    p = prompt(LEAKY)
    log_part = p.split("Recent battle log:")[1].split("Legal options:")[0]
    for bad in ("188/222", "|poke|", "|request|", "|split|", "Hidden", "secret"):
        assert bad not in log_part, bad
    assert "85/100" in log_part  # the public redacted line stays


def test_other_private_lines_dropped():
    out = battle.public_log(["|t:|1700000000", "|pp_update|p2: Foe|tackle: 10/10", "|pp_update|p1: Me|tackle: 9/10",
                             "|error|x", "garbage"], "p1")
    assert out == ["|pp_update|p1: Me|tackle: 9/10"], out


def test_public_lines_pass():
    assert battle.public_log(PUBLIC, "p1") == PUBLIC
    assert "|-damage|p2a: Foe|40/100" in prompt(PUBLIC)


def test_via_http_prompt():
    """The bug as reported: POST /decide with the five lines; the model must not see them."""
    import tempfile
    import threading
    import urllib.request
    os.environ["SCBL_BRIDGE_SECRET"] = "test"
    os.environ["BRAIN_MATCH_DIR"] = tempfile.mkdtemp(prefix="brain-logfilter-")
    import brain
    brain.MODELS["fake"] = {"name": "Fake", "base_url": "http://127.0.0.1:9/v1", "model": "fake",
                            "api_key_env": "SCBL_TEST_NO_KEY"}
    seen = []
    orig = brain.call_model
    brain.call_model = lambda cfg, messages, t: seen.append(messages) or '{"choice": "move 1", "reasoning": "x"}'
    server = brain.make_server("127.0.0.1", 0)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        body = {"match_id": "mlf", "seat": "p1", "model": "fake", "opponent_model": "random", "turn": 3,
                "request": REQ, "log": LEAKY + PUBLIC, "deadline_ms": 5000}
        req = urllib.request.Request(f"http://127.0.0.1:{server.server_address[1]}/decide",
                                     data=json.dumps(body).encode(), method="POST")
        req.add_header("Authorization", "Bearer test")
        req.add_header("Content-Type", "application/json")
        urllib.request.urlopen(req, timeout=10).read()
    finally:
        brain.call_model = orig
        server.shutdown()
    assert seen, "model was not called"
    text = "\n".join(m["content"] for m in seen[0])
    for bad in ("188/222", "|poke|", "|request|", "Hidden"):
        assert bad not in text, bad
    assert "|-damage|p2a: Foe|40/100" in text and "|win|p1" in text


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_"):
            fn()
    print("ok")
