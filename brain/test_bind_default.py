"""The brain binds to 127.0.0.1 unless BRAIN_HOST says otherwise. No socket is opened."""
import os
import re
import sys
from pathlib import Path
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import brain


def test_default_is_loopback():
    with mock.patch.dict(os.environ):
        os.environ.pop("BRAIN_HOST", None)
        assert brain.resolve_host() == "127.0.0.1"


def test_env_overrides():
    with mock.patch.dict(os.environ, {"BRAIN_HOST": "0.0.0.0"}):
        assert brain.resolve_host() == "0.0.0.0"


def test_main_binds_resolved_host():
    seen = []

    class Stop(Exception):
        pass

    def fake_make_server(host, port):
        seen.append(host)
        raise Stop

    with mock.patch.dict(os.environ, {"SCBL_BRIDGE_SECRET": "x"}), mock.patch.object(brain, "make_server", fake_make_server):
        os.environ.pop("BRAIN_HOST", None)
        try:
            brain.main()
        except Stop:
            pass
        os.environ["BRAIN_HOST"] = "0.0.0.0"
        try:
            brain.main()
        except Stop:
            pass
    assert seen == ["127.0.0.1", "0.0.0.0"], seen


def test_dockerfile_sets_all_interfaces():
    text = (Path(__file__).parent / "Dockerfile").read_text()
    assert re.search(r"^ENV BRAIN_HOST=0\.0\.0\.0\s*$", text, re.M)


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_"):
            fn()
    print("ok")
