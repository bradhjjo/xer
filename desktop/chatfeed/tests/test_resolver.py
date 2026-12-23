from dataclasses import replace
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from chatfeed.resolver import Process, Resolver, SessionFile, Unsupported, WaitingForClaude, WaitingForCodex


class FakeProc:
    def __init__(self, *processes):
        self.processes = {p.pid: p for p in processes}
        self.descendants = {}
        self.descriptors = {}
        self.locks = {}
        self.nonlocal_pids = set()

    def local_namespaces(self, pid):
        return pid not in self.nonlocal_pids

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

    def flock_keys(self, pid):
        return self.locks.get(pid, set())

    def flock_matches(self, path, keys):
        info = path.stat()
        return (os.major(info.st_dev), os.minor(info.st_dev), info.st_ino) in keys


class ResolverTest(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.home = Path(self.temp.name)
        self.cwd = self.home / "work"
        self.cwd.mkdir()
        self.shell = self.process(1, "bash")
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
        self.fail(f"Unexpected command: {args}")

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

    def claude_file(self, session):
        project = re.sub(r"[^A-Za-z0-9]", "-", str(self.cwd))
        return self.file(f".claude/projects/{project}/{session}.jsonl")

    def claude_presence(self, process, session, **override):
        return self.file(f".claude/sessions/{process.pid}.json", {
            "kind": "interactive", "sessionId": session, "pid": process.pid,
            "cwd": str(process.cwd), "procStart": str(process.ticks), **override,
        })

    def test_claude_idle_then_first_message_never_uses_the_other_panes_file(self):
        agent = self.launch("claude")
        other = self.process(3, "claude")
        with self.assertRaisesRegex(WaitingForClaude, "send a message"):
            self.resolver.resolve(self.pane)
        self.claude_presence(other, "other")
        self.claude_file("other")
        with self.assertRaises(WaitingForClaude):
            self.resolver.resolve(self.pane)
        self.claude_presence(agent, "current")
        with self.assertRaises(WaitingForClaude):
            self.resolver.resolve(self.pane)
        path = self.claude_file("current")
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("claude", "current", path))

    def test_claude_ignores_stale_or_unrelated_presence(self):
        agent = self.launch("claude")
        self.claude_file("unrelated")
        for override in ({"pid": 99}, {"cwd": "/elsewhere"}, {"procStart": "0"}, {"kind": "background"}):
            with self.subTest(override=override):
                self.claude_presence(agent, "unrelated", **override)
                with self.assertRaises(WaitingForClaude):
                    self.resolver.resolve(self.pane)

    def test_claude_resume_and_continue_follow_owned_session_then_clear(self):
        original = self.claude_file("original")
        os.utime(original, (1, 1))
        self.claude_file("other")
        for args in (("--resume", "original"), ("--continue",)):
            with self.subTest(args=args):
                agent = self.launch("claude", *args)
                self.claude_presence(agent, "original")
                self.assertEqual(self.resolver.resolve(self.pane), SessionFile("claude", "original", original))
                self.claude_presence(agent, "cleared")
                with self.assertRaises(WaitingForClaude):
                    self.resolver.resolve(self.pane)
                cleared = self.claude_file("cleared")
                self.assertEqual(self.resolver.resolve(self.pane), SessionFile("claude", "cleared", cleared))
                cleared.unlink()

    def test_claude_teleport_uses_only_its_proven_local_session(self):
        agent = self.launch("claude", "--teleport", "remote-source")
        self.claude_file("remote-source")
        local = self.claude_file("local-session")
        self.claude_presence(agent, "local-session", procStart="0")
        with self.assertRaises(WaitingForClaude):
            self.resolver.resolve(self.pane)
        self.claude_presence(agent, "local-session")
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("claude", "local-session", local))

    def test_claude_rex_record_is_used_only_for_its_owner_and_never_overrides_current_presence(self):
        agent = self.launch("claude", "--continue")
        path = self.claude_file("resumed")
        record = dict(program="claude", chosen=True, trusted=True, owner={"pid": agent.pid}, cwd=str(self.cwd),
                      command=["claude", "--resume", "resumed"], reported_at="2026-01-01T00:00:00Z")
        for bad in ({"owner": {"pid": 3}}, {"trusted": False}, {"cwd": "/elsewhere"},
                    {"reported_at": "1970-01-01T00:00:00Z"}):
            with self.subTest(bad=bad):
                self.resume_records = [{**record, **bad}]
                with self.assertRaises(WaitingForClaude):
                    self.resolver.resolve(self.pane)
        self.resume_records = [record]
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("claude", "resumed", path))
        self.claude_presence(agent, "cleared")
        with self.assertRaises(WaitingForClaude):
            self.resolver.resolve(self.pane)

    def test_claude_attach_remote_and_container_are_not_idle_interactive_panes(self):
        self.claude_file("background")
        for args in (("attach", "background"), ("--cloud=background",), ("--remote", "background")):
            with self.subTest(args=args):
                agent = self.launch("claude", *args)
                self.claude_presence(agent, "background")
                with self.assertRaises(Unsupported):
                    self.resolver.resolve(self.pane)
        agent = self.launch("claude")
        self.proc.nonlocal_pids.add(agent.pid)
        self.claude_presence(agent, "background")
        with self.assertRaises(Unsupported):
            self.resolver.resolve(self.pane)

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

    def test_restricted_codex_writer_lock_must_belong_to_the_pane(self):
        agent = self.launch("codex")
        self.proc.processes[agent.pid] = replace(agent, cwd=None, executable=None)
        self.resume_records = []
        path = self.file(".codex/sessions/rollout-2026-example.jsonl", {
            "type": "session_meta", "payload": {"id": "example", "cwd": str(self.cwd)},
        })
        lock = self.file(".codex/thread-writer-locks/example.lock")
        info = lock.stat()
        key = os.major(info.st_dev), os.minor(info.st_dev), info.st_ino
        self.proc.locks[9] = {key}
        with self.assertRaises(WaitingForCodex):
            self.resolver.resolve(self.pane)
        self.proc.locks[agent.pid] = {key}
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("codex", "example", path))

    def test_codex_follows_active_rex_record_not_newest_locked_rollout(self):
        agent = self.launch("codex")
        self.proc.processes[agent.pid] = replace(agent, cwd=None, executable=None)
        keys = set()
        paths = {}
        for ident, stamp in (("old", 2000), ("new", 3000)):
            lock = self.file(f".codex/thread-writer-locks/{ident}.lock")
            info = lock.stat()
            keys.add((os.major(info.st_dev), os.minor(info.st_dev), info.st_ino))
            paths[ident] = self.file(f".codex/sessions/rollout-2026-{ident}.jsonl", {
                "type": "session_meta", "payload": {"id": ident, "cwd": str(self.cwd)},
            })
            os.utime(paths[ident], (stamp, stamp))
        self.proc.locks[agent.pid] = keys
        self.resume_records = []
        with self.assertRaisesRegex(WaitingForCodex, "send a message to start it.*codex resume"):
            self.resolver.resolve(self.pane)
        for ident in ("new", "old"):
            self.resume_records = [dict(program="codex", chosen=True, owner={"pid": agent.pid},
                                        cwd=str(self.cwd), command=["codex", "resume", ident],
                                        reported_at="2026-01-01T00:00:00Z")]
            self.assertEqual(self.resolver.resolve(self.pane), SessionFile("codex", ident, paths[ident]))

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

    def test_omp_old_explicit_resume_and_open_session_switch(self):
        agent = self.launch("bun", "/cli/oh-my-pi.js", "--session-dir=picked", "--resume=old")
        header = {"type": "session", "id": "old-id", "cwd": str(self.cwd),
                  "timestamp": "1970-01-01T00:00:01Z"}
        older = self.file("work/picked/old.jsonl", header)
        older.write_text('{"type":"title","title":"Example"}\n' + older.read_text())
        os.utime(older, (1, 1))
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("omp", "old-id", older))
        newer = self.file("work/picked/new.jsonl", {**header, "id": "new-id"})
        self.proc.descriptors[agent.pid] = [newer]
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("omp", "new-id", newer))
        self.proc.descriptors[agent.pid] = [older, newer]
        with self.assertRaisesRegex(Unsupported, "Ambiguous"):
            self.resolver.resolve(self.pane)

    def test_omp_cwd_and_start_fallback_never_uses_last_modified(self):
        self.launch("omp", env={"PI_CODING_AGENT_DIR": "data", "TMPDIR": str(self.home / "scratch")})
        directory = "work/data/sessions/-work"
        header = {"type": "session", "id": "old", "cwd": str(self.cwd),
                  "timestamp": "1970-01-01T00:00:01Z"}
        self.file(f"{directory}/old.jsonl", header)
        with self.assertRaises(Unsupported):
            self.resolver.resolve(self.pane)
        header["timestamp"] = "2026-01-01T00:00:00Z"
        first = self.file(f"{directory}/first.jsonl", {**header, "id": "first"})
        self.file(f"{directory}/wrong-cwd.jsonl", {**header, "id": "other", "cwd": str(self.home)})
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("omp", "first", first))
        self.file(f"{directory}/second.jsonl", {**header, "id": "second"})
        with self.assertRaisesRegex(Unsupported, "Ambiguous"):
            self.resolver.resolve(self.pane)

    def test_omp_directory_fallback_at_home_in_tmp_and_outside_home(self):
        home, tmp, outside = (self.home / name for name in ("owner", "temp", "outside"))
        for cwd, directory in ((home, "-"), (tmp, "-tmp"), (tmp / "task", "-tmp-task"),
                               (outside, f"--{str(outside).lstrip('/').replace('/', '-')}--")):
            with self.subTest(directory=directory):
                cwd.mkdir(parents=True, exist_ok=True)
                self.launch("omp", f"--cwd={cwd}", env={"HOME": str(home), "TMPDIR": str(tmp)})
                path = self.file(f"owner/.omp/agent/sessions/{directory}/sample.jsonl", {
                    "type": "session", "id": "sample", "cwd": str(cwd), "timestamp": "2026-01-01T00:00:00Z",
                })
                self.assertEqual(self.resolver.resolve(self.pane), SessionFile("omp", "sample", path))

    def test_agy_isolated_home_owned_presence_and_ambiguous_flocks(self):
        agent = self.launch("agy", env={"HOME": str(self.home / "isolated")})
        self.proc.processes[3] = self.process(3, "agy")
        self.proc.descendants[agent.pid] = (3,)
        root = "isolated/.gemini/antigravity-cli"
        current = self.file(f"{root}/brain/current/.system_generated/logs/transcript_full.jsonl")
        other = self.file(f"{root}/brain/other/.system_generated/logs/transcript_full.jsonl")
        lock = self.file(f"{root}/presence/current.lock")
        unrelated = self.file(f"{root}/presence/other.lock")
        self.proc.descriptors[3] = [other]
        self.proc.descriptors[agent.pid] = [unrelated]

        def key(file):
            info = file.stat()
            return os.major(info.st_dev), os.minor(info.st_dev), info.st_ino

        with self.assertRaises(Unsupported):
            self.resolver.resolve(self.pane)
        self.proc.locks[agent.pid] = {key(lock)}
        self.assertEqual(self.resolver.resolve(self.pane), SessionFile("antigravity", "current", current))
        self.proc.descriptors[agent.pid] = []
        self.proc.locks[agent.pid].add(key(unrelated))
        with self.assertRaisesRegex(Unsupported, "Ambiguous"):
            self.resolver.resolve(self.pane)

    def test_pi_default_project_directory(self):
        self.launch("pi")
        escaped = str(self.cwd).lstrip("/").replace("/", "-")
        path = self.file(f".pi/agent/sessions/--{escaped}--/file.jsonl",
                         {"type": "session", "id": "p", "cwd": str(self.cwd)})
        self.assertEqual(self.resolver.resolve(self.pane).path, path)


if __name__ == "__main__":
    unittest.main()
