#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""The phrase bank on the real model (docs/plans/test-depth.md §3, §8 B3), run on the Beelink by bank_run.sh.

  desk_bank.py <prompts.jsonl> <replies.tsv>

Reads the prompts BankModelTest wrote (one JSON object a line: id, messages as Prompt.kt builds them, tools as the
phone declares them: ToolSpecs.json, which --jinja renders as Gemma's own declarations), asks llama-server
(llama.cpp b11200 under ~/Robot/llama, run through its own loader and libraries since the Beelink's glibc is older; the
Pixel 8's GGUF under ~/Robot/models) with temperature 0, thinking off, the prompt cache on, one slot and a 4k context,
and writes each reply as a line of replies.tsv: id, ok or error, milliseconds, the reply with \\ \\n \\t escaped (a reply
that called tools: tool_calls: and the calls as JSON, name and arguments, as BankModelTest.calls reads them).
BankModelTest scores the replies; nothing is judged here. The server starts here and stops at the end, also on an error
or a signal. It waits while /home/user/Robot/RELEASE-BUILD-WAITING exists or less than 6 GB is free, and steps aside
(stops, waits, starts again) under 2.5 GB. Prints one line: rows, answered, errors, seconds, the server's peak memory.
Exits 0 when every row was answered, 3 when some weren't (bank_run.sh's gate then fails), and 69 with one line,
desk_bank: NOT RUN: <why>, when the model couldn't be asked: llama-server, its loader or the model missing (checked
before anything starts), no row answered, or another bank run holding the lock for an hour. One bank run at a time: it
holds an flock on ~/Robot/logs/bank-nightly/bank.lock from before llama-server starts until it has stopped.
"""
import fcntl
import json
import os
import signal
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

HOME = Path.home()
LLAMA = Path(os.environ.get("BANK_LLAMA", HOME / "Robot/llama"))
MODEL = Path(os.environ.get("BANK_MODEL", HOME / "Robot/models/gemma-4-E2B_q4_0-it.gguf"))
PORT = int(os.environ.get("BANK_PORT", "8095"))
URL = f"http://127.0.0.1:{PORT}"
FLAG = Path("/home/user/Robot/RELEASE-BUILD-WAITING")
LOCK = Path(os.environ.get("BANK_LOCK", HOME / "Robot/logs/bank-nightly/bank.lock"))
LOCK_WAIT, LOCK_POLL = 3600, 30  # seconds a run waits for another bank run, and how often it looks
NOT_RUN = 69  # bank_run.sh's NOT RUN: never 0, never the gate's FAIL (1)
WAIT_CAP = 4 * 3600  # seconds a run waits for memory or a release build before it gives up and says so


def free_mb():
    for line in Path("/proc/meminfo").read_text().splitlines():
        if line.startswith("MemAvailable:"):
            return int(line.split()[1]) // 1024
    return 0


class Server:
    def __init__(self):
        self.p, self.peak, self.dead = None, 0, None

    def cmd(self):
        lib = LLAMA / "lib"
        return [str(lib / "ld-linux-x86-64.so.2"), "--library-path", str(lib), str(LLAMA / "bin/llama-server"), "-m", str(MODEL),
                "--host", "127.0.0.1", "--port", str(PORT), "-c", "4096", "-np", "1", "-t", "6", "--jinja", "--no-webui"]

    def up(self):
        if self.dead:
            raise RuntimeError(self.dead)
        try:
            self.start()
        except RuntimeError as e:
            self.dead = str(e)  # never started: every row left is no-answer, at once
            raise

    def start(self):
        waited = 0
        while self.p is None:
            if FLAG.exists() or free_mb() < 6000:
                if waited >= WAIT_CAP:
                    raise RuntimeError(f"gave up after {waited // 60} min: a release build waits or less than 6 GB is free")
                time.sleep(30)
                waited += 30
                continue
            self.p = subprocess.Popen(self.cmd(), stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            for _ in range(300):
                if self.p.poll() is not None:
                    raise RuntimeError(f"llama-server exited with {self.p.returncode} before it was ready")
                try:
                    urllib.request.urlopen(URL + "/health", timeout=2)
                    return
                except Exception:
                    time.sleep(1)
            self.down()
            raise RuntimeError("llama-server wasn't ready in 300 s")

    def sample(self):
        if self.p is None:
            return
        try:
            for line in Path(f"/proc/{self.p.pid}/status").read_text().splitlines():
                if line.startswith("VmHWM:"):
                    self.peak = max(self.peak, int(line.split()[1]) // 1024)
        except OSError:
            pass

    def check(self):
        if self.p is not None and (free_mb() < 2500 or FLAG.exists()):
            print("stepping aside for a build or low memory", file=sys.stderr)
            self.down()
        self.up()

    def down(self):
        if self.p is not None:
            self.sample()
            self.p.terminate()
            try:
                self.p.wait(15)
            except subprocess.TimeoutExpired:
                self.p.kill()
                self.p.wait()
            self.p = None


def missing():
    """What a run needs and hasn't got, as one phrase, or None."""
    need = [("llama-server's loader", LLAMA / "lib/ld-linux-x86-64.so.2"), ("llama-server", LLAMA / "bin/llama-server"),
            ("the model", MODEL)]
    gone = [f"{what} ({path})" for what, path in need if not path.is_file()]
    return "missing " + ", ".join(gone) if gone else None


def take_lock():
    """The one-run-at-a-time lock (the port is shared), or None after LOCK_WAIT. Freed on close or at exit."""
    LOCK.parent.mkdir(parents=True, exist_ok=True)
    f, waited = open(LOCK, "a"), 0
    while True:
        try:
            fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB)
            return f
        except BlockingIOError:
            if waited >= LOCK_WAIT:
                f.close()
                return None
            time.sleep(LOCK_POLL)
            waited += LOCK_POLL


def not_run(why):
    print(f"desk_bank: NOT RUN: {why}")
    return NOT_RUN


def escape(s):
    return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t").replace("\r", "\\r")


TOOL_CALLS = "tool_calls:"  # BankModelTest.TOOL_CALLS


def reply_text(msg):
    """llama-server's message as Robot reads it: its tool calls if it made any, else its words."""
    calls = []
    for c in msg.get("tool_calls") or []:
        f = c.get("function") or {}
        a = f.get("arguments") or "{}"
        try:
            a = json.loads(a) if isinstance(a, str) else a
        except ValueError:
            a = {"unparsed": a}  # a call Robot can't read: its resolvers refuse it
        calls.append({"name": f.get("name") or "", "arguments": a if isinstance(a, dict) else {"unparsed": a}})
    return TOOL_CALLS + json.dumps(calls, ensure_ascii=False) if calls else msg.get("content") or ""


def ask(row):
    body = {"messages": row["messages"], "temperature": 0, "max_tokens": 256, "cache_prompt": True,
            "chat_template_kwargs": {"enable_thinking": False}}
    if row.get("tools"):
        body["tools"] = row["tools"]
    r = urllib.request.Request(URL + "/v1/chat/completions", data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(r, timeout=180) as resp:
        return reply_text(json.load(resp)["choices"][0]["message"])


def main(prompts, replies):
    rows = [json.loads(line) for line in Path(prompts).read_text().splitlines() if line.strip()]
    why = missing()
    if why:
        return not_run(why)
    lock = take_lock()
    if lock is None:
        return not_run(f"another bank run held {LOCK} for {LOCK_WAIT // 60} min: gave up waiting")
    try:
        return run(rows, replies)
    finally:
        lock.close()  # only once llama-server has stopped (run's finally)


def run(rows, replies):
    server, start, answered, errors = Server(), time.time(), 0, 0
    signal.signal(signal.SIGTERM, lambda *_: (server.down(), sys.exit(143)))
    Path(replies).parent.mkdir(parents=True, exist_ok=True)
    note = ""
    with open(replies, "w") as out:
        try:
            for row in rows:
                t = time.time()
                try:
                    server.check()
                    text, status = ask(row), "ok"
                    answered += 1
                except Exception as e:  # a model that doesn't answer: the row is no-answer, never a pass
                    text, status = "", "error"
                    errors += 1
                    if not note:
                        note = f"{type(e).__name__}: {e}"[:200]
                server.sample()
                out.write(f"{row['id']}\t{status}\t{int((time.time() - t) * 1000)}\t{escape(text)}\n")
                out.flush()
        finally:
            server.down()
        secs = int(time.time() - start)
        line = f"desk_bank: rows {len(rows)}, answered {answered}, errors {errors}, {secs} s, peak memory {server.peak} MB"
        out.write(f"# {line}\n" + (f"# first error: {escape(note)}\n" if note else ""))
    print(line + (f"; first error: {note}" if note else ""))
    if rows and answered == 0:
        return not_run(f"the model answered none of {len(rows)} rows" + (f"; first error: {note}" if note else ""))
    return 0 if errors == 0 else 3


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    sys.exit(main(sys.argv[1], sys.argv[2]))
