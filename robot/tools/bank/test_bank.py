#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""desk_bank.py and bank_run.sh against stubs: a stub loader that serves llama-server's two endpoints, stub ssh, rsync,
git and beelink-gradle. Never the real llama-server, model or Beelink. Stdlib only: python3 robot/tools/bank/test_bank.py
"""
import contextlib
import fcntl
import io
import json
import os
import socket
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import desk_bank  # noqa: E402

STUB_SERVER = r'''#!%s
import fcntl, json, os, sys
from http.server import BaseHTTPRequestHandler, HTTPServer
mode, port = os.environ["STUB_MODE"], int(sys.argv[sys.argv.index("--port") + 1])
open(os.environ["STUB_STARTED"], "a").write("started\n")
if mode == "dead":
    sys.exit(1)
asked = [0]
class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass
    def reply(self, code, body):
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(json.dumps(body).encode())
    def do_GET(self):
        self.reply(200, {"status": "ok"})
    def do_POST(self):
        self.rfile.read(int(self.headers["Content-Length"]))
        os.makedirs(os.path.dirname(os.environ["STUB_LOCK"]), exist_ok=True)
        with open(os.environ["STUB_LOCK"], "a") as f:  # is the run's lock held while it asks?
            try:
                fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB)
                held = "free"
            except BlockingIOError:
                held = "held"
        open(os.environ["STUB_STARTED"], "a").write(held + "\n")
        asked[0] += 1
        if mode == "half" and asked[0] > 1:
            return self.reply(500, {"error": "stub"})
        self.reply(200, {"choices": [{"message": {"content": "hi"}}]})
HTTPServer(("127.0.0.1", port), H).serve_forever()
''' % sys.executable


def free_port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


class DeskBankTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="test_bank_"))
        self.addCleanup(subprocess.run, ["rm", "-rf", str(self.tmp)])
        self.llama = self.tmp / "llama"
        (self.llama / "lib").mkdir(parents=True)
        (self.llama / "bin").mkdir()
        loader = self.llama / "lib/ld-linux-x86-64.so.2"
        loader.write_text(STUB_SERVER)
        loader.chmod(0o755)
        (self.llama / "bin/llama-server").write_text("stub")
        self.model = self.tmp / "model.gguf"
        self.model.write_text("stub")
        self.lock = self.tmp / "logs/bank.lock"
        self.started = self.tmp / "started"
        port = free_port()
        saved = {k: getattr(desk_bank, k, None) for k in ("LLAMA", "MODEL", "PORT", "URL", "FLAG", "free_mb", "LOCK", "LOCK_WAIT", "LOCK_POLL")}
        self.addCleanup(lambda: [setattr(desk_bank, k, v) for k, v in saved.items()])
        desk_bank.LLAMA, desk_bank.MODEL, desk_bank.PORT, desk_bank.URL = self.llama, self.model, port, f"http://127.0.0.1:{port}"
        desk_bank.FLAG, desk_bank.free_mb = self.tmp / "no-flag", lambda: 99999
        desk_bank.LOCK, desk_bank.LOCK_WAIT, desk_bank.LOCK_POLL = self.lock, 0.3, 0.1
        os.environ.update(STUB_STARTED=str(self.started), STUB_LOCK=str(self.lock), STUB_MODE="ok")
        self.prompts = self.tmp / "prompts.jsonl"
        self.prompts.write_text("".join(json.dumps({"id": f"r{i}", "messages": [{"role": "user", "content": "hi"}]}) + "\n" for i in range(2)))
        self.replies = self.tmp / "out/replies.tsv"

    def run_desk(self, mode="ok"):
        os.environ["STUB_MODE"] = mode
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            code = desk_bank.main(str(self.prompts), str(self.replies))
        return code, buf.getvalue()

    def log(self):
        return self.started.read_text().split() if self.started.exists() else []

    def test_missing_model_is_not_run_and_starts_nothing(self):
        self.model.unlink()
        code, out = self.run_desk()
        self.assertEqual(69, code)
        self.assertEqual(f"desk_bank: NOT RUN: missing the model ({self.model})\n", out)
        self.assertEqual([], self.log())

    def test_missing_loader_and_server_are_named(self):
        (self.llama / "lib/ld-linux-x86-64.so.2").unlink()
        (self.llama / "bin/llama-server").unlink()
        code, out = self.run_desk()
        self.assertEqual(69, code)
        self.assertIn("NOT RUN: missing llama-server's loader (", out)
        self.assertIn(", llama-server (", out)
        self.assertEqual([], self.log())

    def test_server_that_never_answers_is_not_run(self):
        code, out = self.run_desk("dead")
        self.assertEqual(69, code)
        self.assertIn("desk_bank: NOT RUN: the model answered none of 2 rows; first error: RuntimeError: llama-server exited with 1", out.splitlines()[-1])

    def test_some_rows_answered_stays_a_fail(self):
        code, out = self.run_desk("half")
        self.assertEqual(3, code)
        self.assertNotIn("NOT RUN", out)
        self.assertTrue(out.startswith("desk_bank: rows 2, answered 1, errors 1,"), out)

    def test_normal_run_unchanged_and_holds_the_lock_while_asking(self):
        code, out = self.run_desk()
        self.assertEqual(0, code)
        self.assertEqual(1, len(out.splitlines()), out)
        self.assertTrue(out.startswith("desk_bank: rows 2, answered 2, errors 0,"), out)
        self.assertEqual(["started", "held", "held"], self.log())
        self.assertEqual(["r0\tok", "r1\tok"], [l.split("\t", 2)[0] + "\t" + l.split("\t", 2)[1] for l in self.replies.read_text().splitlines()[:2]])
        with open(self.lock, "a") as f:  # freed once the run is over
            fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB)

    def test_second_run_waits_then_gives_up_without_starting_the_server(self):
        self.lock.parent.mkdir(parents=True, exist_ok=True)
        with open(self.lock, "a") as held:
            fcntl.flock(held, fcntl.LOCK_EX)
            code, out = self.run_desk()
        self.assertEqual(69, code)
        self.assertIn(f"desk_bank: NOT RUN: another bank run held {self.lock} for ", out)
        self.assertIn("gave up waiting", out)
        self.assertEqual([], self.log())


class BankRunTest(unittest.TestCase):
    """bank_run.sh from a stub worktree; its Beelink commands run here through a stub ssh."""

    def setUp(self):
        script = (HERE / "bank_run.sh").read_text()
        # without these seams the script would call the real Beelink: fail before running it
        self.assertTrue("BANK_GRADLE" in script, "bank_run.sh has no BANK_GRADLE seam")
        self.assertTrue("BANK_LOGS" in script, "bank_run.sh has no BANK_LOGS seam")
        self.tmp = Path(tempfile.mkdtemp(prefix="test_bank_run_"))
        self.addCleanup(subprocess.run, ["rm", "-rf", str(self.tmp)])
        self.robot = self.tmp / "wt/robot"
        (self.robot / "tools/bank").mkdir(parents=True)
        self.bin = self.tmp / "bin"
        self.bin.mkdir()
        self.calls = self.tmp / "gradle-calls"
        stubs = {
            "ssh": 'while [ "${1#-}" != "$1" ]; do shift 2; done; shift; exec bash -c "$1"',
            "rsync": "exit 0",
            "git": "echo abc123456",
            "gradle": f'echo "$*" >> {self.calls}; case "$*" in *--rerun*) d=core/build/test-results/bank-model; mkdir -p $d; '
                      'printf "rows 2\\ngate FAIL: 1 newly failing\\n" > $d/summary.txt; : > $d/verdicts.tsv; exit 1;; esac',
        }
        for name, body in stubs.items():
            (self.bin / name).write_text("#!/bin/bash\n" + body + "\n")
            (self.bin / name).chmod(0o755)

    def run_bank(self, desk_out, desk_exit):
        desk = self.robot / "tools/bank/desk_bank.py"
        desk.write_text(f"import sys\nprint({desk_out!r})\nsys.exit({desk_exit})\n")
        env = dict(os.environ, PATH=f"{self.bin}:{os.environ['PATH']}", BANK_GRADLE=str(self.bin / "gradle"), BANK_LOGS=str(self.tmp / "logs"))
        p = subprocess.run([str(HERE / "bank_run.sh")], cwd=self.robot, env=env, stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=60)
        return p.returncode, p.stdout, self.calls.read_text().splitlines()

    def test_not_run_is_one_line_its_own_code_and_no_scoring(self):
        code, out, calls = self.run_bank("desk_bank: NOT RUN: missing the model (/m.gguf)", 69)
        self.assertEqual(69, code)
        self.assertEqual("bank-model: NOT RUN: missing the model (/m.gguf)\n", out)
        self.assertEqual(1, len(calls), calls)

    def test_some_rows_unanswered_is_still_the_gate_fail(self):
        code, out, calls = self.run_bank("desk_bank: rows 2, answered 1, errors 1, 3 s, peak memory 0 MB", 3)
        self.assertEqual(1, code)
        self.assertEqual(["desk_bank: rows 2, answered 1, errors 1, 3 s, peak memory 0 MB", "rows 2", "gate FAIL: 1 newly failing"], out.splitlines())
        self.assertEqual(2, len(calls), calls)


if __name__ == "__main__":
    unittest.main()
