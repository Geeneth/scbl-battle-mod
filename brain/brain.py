"""The brain: an HTTP service the mod asks for each battle choice. Python stdlib only.

Routes (every one needs "Authorization: Bearer $SCBL_BRIDGE_SECRET", else 401):
  GET  /health  -> {"ok": true, "models": {id: display name}}
  POST /decide  -> {"choice": str|null, "reasoning": str, "fallback": bool}
  POST /result  -> {"ok": true}
  POST /fallback -> {"ok": true}   the mod replaced a decision (timeout, illegal choice, stall); logged as mod_fallback

Run: SCBL_BRIDGE_SECRET=... python3 brain.py   (BRAIN_HOST / BRAIN_PORT override 127.0.0.1:8765)
Keys only ever come from each model's api_key_env; nothing secret is logged.
"""
import hashlib
import http.client
import hmac
import json
import math
import os
import random
import re
import socket
import sys
import threading
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from battle import _first_object, build_messages, legal_options, move_aliases, parse_choice

HERE = Path(__file__).resolve().parent
MODELS: dict[str, dict] = json.loads((HERE / "models.json").read_text())
MATCH_DIR = Path(os.environ.get("BRAIN_MATCH_DIR") or HERE / "matches")
DEFAULT_DEADLINE_MS = 180000  # keep equal to BrainClient.DEFAULT_DEADLINE_MS in the mod
MAX_BODY = 4 * 1024 * 1024

_log_lock = threading.Lock()
_usage = threading.local()  # token usage of this thread's last call_model, for the log


def _secret() -> str:
    return os.environ.get("SCBL_BRIDGE_SECRET", "")


RESERVED_PARAMS = ("model", "messages", "stream")


def check_params(models: dict) -> None:
    """Refuse (SystemExit) a models.json whose params is not an object or tries to replace a reserved key."""
    for key, cfg in models.items():
        if "params" not in cfg:
            continue
        if not isinstance(cfg["params"], dict):
            sys.exit(f"models.json: params of model {key!r} must be a JSON object; refusing to start")
        bad = [k for k in RESERVED_PARAMS if k in cfg["params"]]
        if bad:
            sys.exit(f"models.json: params of model {key!r} must not set {', '.join(bad)}; refusing to start")


class HTTPStatusError(RuntimeError):
    """A non-200 reply from the provider. Carries the status number only: never the body or headers."""

    def __init__(self, status: int):
        super().__init__(f"HTTP {status}")
        self.status = status


RETRY_PAUSE_S = 1.0  # pause before the one retry of a 429 or 5xx reply


def _retryable(status: int) -> bool:
    return status == 429 or 500 <= status <= 599


def call_model(cfg: dict, messages: list[dict], timeout_s: float) -> str:
    """POST to an OpenAI-compatible /chat/completions and return the reply text.

    timeout_s is a hard cap on the whole call (connect, send, read): the reply is read in chunks, the
    monotonic clock is checked before each read, and a watchdog closes the connection at the deadline.
    """
    _usage.value = None
    headers = {"Content-Type": "application/json"}
    if cfg.get("api_key_env"):
        key = os.environ.get(cfg["api_key_env"])
        if not key:
            raise RuntimeError(f"{cfg['api_key_env']} is not set")
        headers["Authorization"] = f"Bearer {key}"
    body = json.dumps({**(cfg.get("params") or {}), "model": cfg["model"], "messages": messages}).encode()
    url = urllib.parse.urlsplit(cfg["base_url"].rstrip("/") + "/chat/completions")
    if url.scheme not in ("http", "https") or not url.hostname:
        raise ValueError("bad base_url")
    deadline = time.monotonic() + timeout_s
    cls = http.client.HTTPSConnection if url.scheme == "https" else http.client.HTTPConnection
    conn = cls(url.hostname, url.port, timeout=max(timeout_s, 0.001))
    expired = threading.Event()

    def cut():  # at the deadline: stop the provider sending and wake any blocked socket call
        expired.set()
        sock = conn.sock
        if sock is not None:
            try:
                sock.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass
        conn.close()

    watchdog = threading.Timer(max(timeout_s, 0.001), cut)
    watchdog.daemon = True
    watchdog.start()
    try:
        conn.request("POST", url.path + (f"?{url.query}" if url.query else ""), body=body, headers=headers)
        resp = conn.getresponse()
        if resp.status != 200:  # redirects are not followed (they would carry the key elsewhere)
            raise HTTPStatusError(resp.status)
        chunks = []
        while True:
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise TimeoutError("deadline")
            if conn.sock is not None:
                conn.sock.settimeout(remaining)
            chunk = resp.read1(65536)
            if not chunk:
                break
            chunks.append(chunk)
        data = json.loads(b"".join(chunks))
    except (OSError, http.client.HTTPException, ValueError) as e:
        if expired.is_set() or isinstance(e, TimeoutError):
            raise TimeoutError("deadline") from None
        raise
    finally:
        watchdog.cancel()
        conn.close()
    _usage.value = data.get("usage")
    return data["choices"][0]["message"]["content"]


def call_model_retry(cfg: dict, messages: list[dict], deadline: float, http_errors: list) -> str:
    """call_model, retried once after RETRY_PAUSE_S on a 429 or 5xx reply if that still fits before deadline
    (a time.monotonic() value). Each error status is appended to http_errors."""
    for attempt in range(2):
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError("deadline passed")
        try:
            return call_model(cfg, messages, remaining)
        except HTTPStatusError as e:
            http_errors.append(e.status)
            if attempt or not _retryable(e.status) or deadline - time.monotonic() <= RETRY_PAUSE_S:
                raise
            time.sleep(RETRY_PAUSE_S)
    raise AssertionError("unreachable")


def _safe_match_id(match_id) -> str:
    """A file name that can't leave MATCH_DIR: only [A-Za-z0-9._-], no leading dots."""
    name = re.sub(r"[^A-Za-z0-9._-]", "_", str(match_id or "unknown")).lstrip(".")
    return name[:128] or "unknown"


def append_log(match_id, record: dict) -> None:
    record = {"time": time.strftime("%Y-%m-%dT%H:%M:%S%z"), **record}
    line = json.dumps(record, ensure_ascii=False) + "\n"
    with _log_lock:
        if "seat" in record and not record.get("result") and not record.get("mod_fallback") and record.get("options") \
                and (_safe_match_id(match_id), record["seat"], record.get("turn")) in _mod_fallbacks:
            _mark_replaced(record)  # the mod already gave up on this decision before it was logged
            line = json.dumps(record, ensure_ascii=False) + "\n"
        MATCH_DIR.mkdir(parents=True, exist_ok=True)
        with open(MATCH_DIR / f"{_safe_match_id(match_id)}.jsonl", "a", encoding="utf-8") as f:
            f.write(line)


_mod_fallbacks: set = set()  # (match_id, seat, turn) the mod replaced; guarded by _log_lock


def _mark_replaced(rec: dict) -> dict:
    rec["fallback"], rec["replaced_by_mod"] = True, True
    return rec


def note_mod_fallback(match_id, seat, turn) -> None:
    """Marks the decision the mod replaced: now if it is already logged, else when it is (a late reply)."""
    key = (_safe_match_id(match_id), seat, turn)
    with _log_lock:
        _mod_fallbacks.add(key)
        path = MATCH_DIR / f"{key[0]}.jsonl"
        if not path.exists():
            return
        out = []
        for line in path.read_text(encoding="utf-8").splitlines():
            try:
                rec = json.loads(line)
            except ValueError:
                rec = None
            if (isinstance(rec, dict) and not rec.get("result") and not rec.get("mod_fallback") and rec.get("options")
                    and rec.get("seat") == seat and rec.get("turn") == turn):
                line = json.dumps(_mark_replaced(rec), ensure_ascii=False)
            out.append(line)
        tmp = path.with_suffix(".tmp")
        tmp.write_text("\n".join(out) + "\n", encoding="utf-8")
        os.replace(tmp, path)


def _reasoning(raw) -> str:
    obj = _first_object(raw) if isinstance(raw, str) else None
    r = obj.get("reasoning") if obj else None
    return r if isinstance(r, str) else ""


class BadRequest(ValueError):
    """The body is JSON but a field has the wrong type: the handler answers 400."""


_FIELD_TYPES = {"match_id": str, "model": str, "seat": str, "opponent_model": str,
                "request": dict, "log": list, "turn": int, "deadline_ms": (int, float),
                "move_data": dict, "species_types": dict}


def _check_request(request: dict) -> None:
    """The nested shape legal_options reads, so a hand-built request gets 400 rather than a 500."""
    def dicts(v, what, none_ok=False):
        if v is None and none_ok:
            return []
        if not isinstance(v, list) or not all(isinstance(x, dict) for x in v):
            raise BadRequest(f"{what} must be a list of objects")
        return v
    for a in dicts(request.get("active"), "request.active", none_ok=True):
        for m in dicts(a.get("moves", []), "request.active[].moves"):
            if "pp" in m and (not isinstance(m["pp"], int) or isinstance(m["pp"], bool)):
                raise BadRequest("move pp must be an integer")
    if "side" in request:
        side = request["side"]
        if not isinstance(side, dict):
            raise BadRequest("request.side must be an object")
        for mon in dicts(side.get("pokemon", []), "request.side.pokemon"):
            for key in ("details", "ident", "condition"):  # printed or split by _switch_label
                if key in mon and not isinstance(mon[key], str):
                    raise BadRequest(f"request.side.pokemon[].{key} must be a string")
    if request.get("forceSwitch") is not None and not isinstance(request["forceSwitch"], list):
        raise BadRequest("request.forceSwitch must be a list")


def _check_facts(body: dict) -> None:
    """MOD-47 optional fields: move_data {id: {type, category, power, name?}} and species_types {species: [type, ...]}."""
    for key, d in (body.get("move_data") or {}).items():
        if not isinstance(d, dict) or not all(isinstance(d.get(k), str) for k in ("type", "category")) \
                or isinstance(d.get("power"), bool) or not isinstance(d.get("power", 0), (int, float)):
            raise BadRequest(f"move_data[{key!r}] must have string type and category and a number power")
        if "name" in d and not isinstance(d["name"], str):
            raise BadRequest(f"move_data[{key!r}].name must be a string")
    for key, t in (body.get("species_types") or {}).items():
        if not isinstance(t, list) or not all(isinstance(x, str) for x in t):
            raise BadRequest(f"species_types[{key!r}] must be a list of strings")


def _check_types(body: dict) -> None:
    for name, want in _FIELD_TYPES.items():
        v = body.get(name)
        if v is not None and (not isinstance(v, want) or isinstance(v, bool)):
            raise BadRequest(f"field {name!r} has the wrong type")
    if isinstance(body.get("request"), dict):
        _check_request(body["request"])
    _check_facts(body)
    d = body.get("deadline_ms")
    try:
        ok = d is None or (math.isfinite(d) and d > 0)
    except OverflowError:  # an int too big for a float
        ok = False
    if not ok:
        raise BadRequest("field 'deadline_ms' must be a finite number above 0")


def decide(body: dict) -> dict:
    _check_types(body)
    request = body.get("request") or {}
    log = [str(x) for x in body.get("log") or []]
    seat, model_id = str(body.get("seat", "")), str(body.get("model", ""))
    options = legal_options(request)
    legal = [c for c, _ in options]
    record = {"seat": seat, "model": model_id, "turn": body.get("turn"), "options": options,
              "prompt_sha": None, "messages": None, "raw": None, "choice": None, "reasoning": "", "latency_ms": 0,
              "usage": None, "retried": False, "fallback": False, "params": (MODELS.get(model_id) or {}).get("params")}
    start = time.monotonic()
    if not legal:  # wait request: nothing to choose
        append_log(body.get("match_id"), record)
        return {"choice": None, "reasoning": "", "fallback": False}

    cfg = MODELS.get(model_id)
    choice, error = None, None
    if cfg and cfg.get("random"):
        choice, record["reasoning"] = random.choice(legal), "random"
    elif cfg is None:
        error = f"unknown model {model_id!r}"
    elif cfg.get("stub"):  # offline: builds and logs the full prompt, answers with the first legal option
        record["messages"] = build_messages(request, log, seat, options, body.get("move_data"), body.get("species_types"))
        record["prompt_sha"] = hashlib.sha256(json.dumps(record["messages"]).encode()).hexdigest()
        choice, record["reasoning"] = legal[0], "stub"
    else:
        messages = build_messages(request, log, seat, options, body.get("move_data"), body.get("species_types"))
        record["prompt_sha"] = hashlib.sha256(json.dumps(messages).encode()).hexdigest()
        record["messages"] = messages  # what the model saw; the retry turn is appended below
        deadline = start + float(body.get("deadline_ms") or DEFAULT_DEADLINE_MS) / 1000
        http_errors: list[int] = []
        try:
            for attempt in range(2):
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise TimeoutError("deadline passed")
                raw = call_model_retry(cfg, messages, deadline, http_errors)
                record["raw"] = raw if attempt == 0 else [record["raw"], raw]
                record["usage"] = getattr(_usage, "value", None)
                choice = parse_choice(raw, legal, move_aliases(request, options, body.get("move_data")))
                if choice:
                    record["reasoning"] = _reasoning(raw)
                    break
                if attempt == 0:
                    record["retried"] = True
                    messages = messages + [
                        {"role": "assistant", "content": raw if isinstance(raw, str) else ""},
                        {"role": "user", "content": "Illegal or unreadable. Legal options: " + ", ".join(legal)
                         + '. Reply with only JSON: {"choice": "<one option>", "reasoning": "..."}'}]
                    record["messages"] = messages
        except Exception as e:  # any model failure falls back; type only, so no secret can leak
            # an HTTPStatusError's text is only "HTTP <status>", never the body
            error = "deadline" if isinstance(e, TimeoutError) else str(e) if isinstance(e, HTTPStatusError) \
                else type(e).__name__
            choice = None
        if http_errors:
            record["http_errors"] = http_errors
    if choice is None:
        choice, record["fallback"] = random.choice(legal), True
        record["reasoning"] = f"fallback: {error}" if error else "fallback: illegal reply twice"
    record["choice"] = choice
    record["latency_ms"] = round((time.monotonic() - start) * 1000)
    append_log(body.get("match_id"), record)
    return {"choice": choice, "reasoning": record["reasoning"], "fallback": record["fallback"]}


def result(body: dict) -> dict:
    append_log(body.get("match_id"), {"result": True, **{k: body.get(k) for k in
               ("match_id", "winner", "winner_name", "seats", "reason", "turns", "duration_s")}})
    return {"ok": True}


def fallback(body: dict) -> dict:
    """The mod applied its own random choice for this seat and turn: the decision logged for it was NOT played."""
    _check_types(body)
    note_mod_fallback(body.get("match_id"), body.get("seat"), body.get("turn"))
    append_log(body.get("match_id"), {"mod_fallback": True, "replaces_decision": True,
               "seat": body.get("seat"), "turn": body.get("turn"), "reason": str(body.get("reason") or "")[:200]})
    return {"ok": True}


class Handler(BaseHTTPRequestHandler):
    def _send(self, status: int, obj, headers: dict | None = None) -> None:
        data = json.dumps(obj).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":  # a HEAD reply never carries a body
            self.wfile.write(data)

    def _authorized(self) -> bool:
        got = self.headers.get("Authorization", "")
        want = "Bearer " + _secret()
        return bool(_secret()) and hmac.compare_digest(got.encode(), want.encode())

    def do_GET(self):
        if not self._authorized():
            return self._send(401, {"error": "unauthorized"})
        if self.path == "/health":
            return self._send(200, {"ok": True, "models": {k: v.get("name", k) for k, v in MODELS.items()}})
        self._send(404, {"error": "not found"})

    def do_POST(self):
        if not self._authorized():
            return self._send(401, {"error": "unauthorized"})
        route = {"/decide": decide, "/result": result, "/fallback": fallback}.get(self.path)
        if route is None:
            return self._send(404, {"error": "not found"})
        raw_length = (self.headers.get("Content-Length") or "0").strip()
        if not (raw_length.isascii() and raw_length.isdigit()):  # rfile.read(-1) would block until the client hangs up
            return self._send(400, {"error": "bad content-length"})
        try:
            length = int(raw_length)
            if length > MAX_BODY:
                return self._send(413, {"error": "too large"})
            body = json.loads(self.rfile.read(length) or b"null")
            if not isinstance(body, dict):
                raise ValueError("body must be a JSON object")
        except (ValueError, RecursionError):  # deeply nested JSON raises RecursionError, not ValueError
            return self._send(400, {"error": "bad json"})
        try:
            reply = route(body)
        except BadRequest:
            return self._send(400, {"error": "bad field type"})
        except Exception as e:  # malformed request shape: the mod falls back on its side
            sys.stderr.write(f"{self.path} failed: {type(e).__name__}\n")
            return self._send(500, {"error": "internal"})
        self._send(200, reply)

    def _other_method(self):  # any method but GET/POST: auth first (invariant 5), then a JSON 405
        if not self._authorized():
            return self._send(401, {"error": "unauthorized"})
        self._send(405, {"error": "method not allowed"}, {"Allow": "GET, POST"})

    def __getattr__(self, name):  # handle_one_request looks up do_<METHOD>; without this, unknown ones get an HTML 501
        if name.startswith("do_"):
            return self._other_method
        raise AttributeError(name)

    def log_message(self, fmt, *args):  # default logs to stderr; keep it, it never includes headers
        sys.stderr.write("%s - %s\n" % (self.address_string(), fmt % args))


def make_server(host: str, port: int) -> ThreadingHTTPServer:
    return ThreadingHTTPServer((host, port), Handler)


def resolve_host() -> str:
    return os.environ.get("BRAIN_HOST", "127.0.0.1")


def main() -> None:
    if not _secret():
        sys.exit("SCBL_BRIDGE_SECRET is not set; refusing to start")
    check_params(MODELS)
    host = resolve_host()
    port = int(os.environ.get("BRAIN_PORT", "8765"))
    server = make_server(host, port)
    print(f"brain listening on {host}:{port} with models {', '.join(MODELS)}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
