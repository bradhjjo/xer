from dataclasses import replace
import json
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from chatfeed.resolver import Process, Resolver, SessionFile, Unsupported, WaitingForCodex


class FakeProc:
    def __init__(self, *processes):
        self.processes = {p.pid: p for p in processes}
        self.descendants = {}
        self.descriptors = {}

    def process(self, pid):
        if pid not in self.processes:
            raise ProcessLookupError
        return self.processes[pid]

    def ticks(self, pid):
        return self.process(pid).ticks

    def children(self, pid):
        return self.descendants.get(pid, ())

    def fds(self, pid):
        return self.descriptors.get(pid, ())


class ResolverTest(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.home = Path(self.temp.name)
        self.cwd = self.home / "work"
        self.cwd.mkdir()
        self.shell = self.process(1, "bash")
        self.registry = []
        self.resume_records = None
        self.proc = FakeProc(self.shell)
        self.resolver = Resolver("/test/rex", self.proc, self.command)
        self.pane = "block:example"

    def process(self, pid, *argv, env=None):
        return Process(pid, self.cwd, 1, 1000, argv, {"HOME": str(self.home), **(env or {})},
                       Path(argv[0]))

    def command(self, args, env=None):
        if args[0] == "/test/rex":
            self.assertEqual(args[:-1], ["/test/rex", "block", "call", "-s", self.pane, "-b", self.pane])
            if args[-1] == "program_resume_records":
                if self.resume_records is None:
                    raise subprocess.CalledProcessError(1, args)
                return {"records": self.resume_records}
            self.assertEqual(args[-1], "process")
            return {"foreground": {"pid": 1, "cwd": str(self.cwd)}}
        self.assertEqual(args[-2:], ["agents", "--json"])
        return self.registry

    def launch(self, *argv, env=None):
        process = self.process(2, *argv, env=env)
        self.proc.processes[2] = process
        self.proc.descendants[1] = (2,)
        return process

    def file(self, name, head=None):
        path = self.home / name
        path.parent.mkdir(exist_ok=True, parents=True)
        path.write_text((json.dumps(head) if head else "") + "\n")
        return path

    def rollout(self, ident, cwd=None, stamp="2026-01-01T00:00:00Z"):
        return self.file(f".codex/sessions/rollout-{ident}.jsonl", {
            "type": "session_meta", "payload": {"id": ident, "cwd": str(cwd or self.cwd), "timestamp": stamp},
        })

    def test_shell_and_multiple_agent_processes(self):
        with self.assertRaisesRegex(Unsupported, "No supported"):
            self.resolver.resolve(self.pane)
        self.launch("claude")
        self.proc.processes[3] = self.process(3, "node", "/bin/pi.js")
        self.proc.descendants[1] = (2, 3)
        with self.assertRaisesRegex(Unsupported, "Ambiguous.*agent process"):
            self.resolver.resolve(self.pane)

    def test_claude_registry_requires_pid_cwd_and_start(self):
        self.launch("/bin/claude")
        import re
        project = re.sub(r"[^A-Za-z0-9]", "-", str(self.cwd))
        known = self.file(f".claude/projects/{project}/current.jsonl")
        self.file(f".claude/projects/{project}/other.jsonl")
        row = dict(kind="interactive", sessionId="current", pid=2, cwd=str(self.cwd), startedAt=1001200)
        self.registry = [row, {**row, "sessionId": "other", "pid": 9},
                         {**row, "sessionId": "other", "cwd": "/elsewhere"},
                         {**row, "sessionId": "other", "startedAt": 100000}]
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("claude", "current", known))
        self.registry = self.registry[1:]
        with self.assertRaisesRegex(Unsupported, "Ambiguous Claude"):
            self.resolver.resolve(self.pane)
        known.unlink()
        self.assertEqual(self.resolver.resolve(self.pane).session, "other")

    def test_codex_fd_in_child_takes_precedence(self):
        self.launch("/usr/bin/node", "--no-warnings", "/bin/codex.js")
        self.proc.processes[3] = self.process(3, "/bin/codex")
        self.proc.descendants[2] = (3,)
        path = self.rollout("active", self.home)
        other = self.rollout("other")
        self.proc.descriptors[3] = (path,)
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("codex", "active", path))
        self.proc.descriptors[2] = (other,)
        with self.assertRaisesRegex(Unsupported, "Ambiguous Codex open rollout"):
            self.resolver.resolve(self.pane)

    def test_codex_fallback_requires_cwd_and_creation_time(self):
        self.launch("codex")
        self.rollout("wrong-dir", self.home)
        self.rollout("too-old", stamp="1970-01-01T00:00:00Z")
        path = self.rollout("match")
        with patch.dict(os.environ, {"CODEX_HOME": str(self.home / "service-account")}):
            self.assertEqual(self.resolver.resolve(self.pane).path, path)
        self.rollout("duplicate")
        with self.assertRaisesRegex(Unsupported, "Ambiguous Codex session file"):
            self.resolver.resolve(self.pane)

    def test_restricted_codex_waits_for_its_own_exact_resume_record(self):
        agent = self.launch("/bin/codex")
        self.proc.processes[agent.pid] = replace(agent, cwd=None, executable=None)
        record = dict(program="codex", chosen=True, owner={"pid": agent.pid}, cwd=str(self.cwd),
                      command=["/bin/codex", "resume", "session-1"], reported_at="2026-01-01T00:00:00Z")
        self.resume_records = [{**record, "owner": {"pid": 9}},
                               {**record, "reported_at": "1970-01-01T00:00:00Z"},
                               {**record, "reported_at": {"invalid": True}}]
        with self.assertRaisesRegex(WaitingForCodex, "Send a message"):
            self.resolver.resolve(self.pane)
        self.resume_records.append(record)
        directory = ".codex/sessions/2026/01/01"
        self.file(f"{directory}/rollout-two-session-1.jsonl", {
            "type": "session_meta", "payload": {"id": "other", "cwd": str(self.cwd)},
        })
        with self.assertRaisesRegex(WaitingForCodex, "Waiting for the Codex transcript"):
            self.resolver.resolve(self.pane)
        path = self.file(f"{directory}/rollout-one-session-1.jsonl", {
            "type": "session_meta", "payload": {"id": "session-1", "cwd": str(self.cwd),
                                               "timestamp": "1970-01-01T00:00:00Z"},
        })
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("codex", "session-1", path))

    def test_pi_argv_precedes_environment_and_rejects_ambiguity(self):
        agent = self.launch("node", "/usr/lib/pi.js", "--session-dir", "picked",
                            env={"PI_CODING_AGENT_SESSION_DIR": "env-sessions"})
        header = {"type": "session", "id": "picked", "cwd": str(self.cwd)}
        argument = self.file("work/picked/a.jsonl", header)
        environment = self.file("work/env-sessions/b.jsonl", {**header, "id": "env"})
        self.file("work/picked/unrelated.jsonl", {**header, "cwd": str(self.home)})
        self.assertEqual(self.resolver.resolve(self.pane).path, argument)
        self.file("work/picked/ambiguous.jsonl", {**header, "id": "ambiguous"})
        with self.assertRaisesRegex(Unsupported, "Ambiguous Pi"):
            self.resolver.resolve(self.pane)
        self.proc.processes[2] = replace(agent, argv=agent.argv[:2])
        self.assertEqual(self.resolver.resolve(self.pane).path, environment)

    def test_pi_default_project_directory(self):
        self.launch("pi")
        escaped = str(self.cwd).lstrip("/").replace("/", "-")
        path = self.file(f".pi/agent/sessions/--{escaped}--/file.jsonl",
                         {"type": "session", "id": "p", "cwd": str(self.cwd)})
        self.assertEqual(self.resolver.resolve(self.pane).path, path)


if __name__ == "__main__":
    unittest.main()
