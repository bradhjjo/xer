"""Resolve Rex foreground processes to local, unambiguous session files."""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import time

from .images import open_log


class Unsupported(Exception):
    pass


class WaitingForCodex(Exception):
    """The foreground Codex is known, but its rollout is not available yet."""


class WaitingForClaude(Exception):
    """A local Claude pane has not published its active transcript yet."""


@dataclass(frozen=True)
class Process:
    pid: int
    cwd: Path | None
    ticks: int
    started: float
    argv: tuple
    env: dict
    executable: Path | None
    env_readable: bool = True

    @property
    def agent(self):
        name = Path(self.argv[0]).name
        if name in {"node", "nodejs", "bun"}:
            args = iter(self.argv[1:])
            for arg in args:
                if arg in {"-e", "--eval", "-p", "--print"}:
                    return None
                if arg in {"-r", "--require", "--import", "--loader", "--conditions"}:
                    next(args, None)
                elif not arg.startswith("-"):
                    name = Path(arg).stem
                    break
        name = {"oh-my-pi": "omp", "agy": "antigravity"}.get(name, name)
        return name if name in {"claude", "codex", "pi", "omp", "antigravity"} else None

    def option(self, *names):
        for index, arg in enumerate(self.argv[1:], 1):
            if arg == "--":
                break
            name, sep, value = arg.partition("=")
            if name in names:
                if sep:
                    return value
                return self.argv[index + 1] if index + 1 < len(self.argv) else None
        return None

    def directory(self, value):
        value = os.fspath(value)
        path = self.home / value[2:] if value.startswith("~/") else Path(value).expanduser()
        return path.resolve() if path.is_absolute() else (self.cwd / path).resolve()

    @property
    def home(self):
        return Path(self.env.get("HOME") or Path.home())


@dataclass(frozen=True)
class SessionFile:
    agent: str
    session: str
    path: Path


class Proc:
    def __init__(self):
        self.hz = os.sysconf("SC_CLK_TCK")
        self.boot = time.time() - time.clock_gettime(time.CLOCK_BOOTTIME)

    def directory(self, pid):
        return Path("/proc") / str(pid)

    def ticks(self, pid):
        fields = (self.directory(pid) / "stat").read_text().rpartition(")")[2].split()
        return int(fields[19])

    def process(self, pid):
        root = self.directory(pid)
        if root.stat().st_uid != os.getuid():
            raise PermissionError
        ticks = self.ticks(pid)
        argv = tuple(os.fsdecode(arg) for arg in (root / "cmdline").read_bytes().rstrip(b"\0").split(b"\0"))
        try:
            pairs = (root / "environ").read_bytes().split(b"\0")
        except PermissionError:
            pairs = None
        env = dict(os.fsdecode(pair).split("=", 1) for pair in pairs or () if b"=" in pair)
        try:
            cwd = Path(os.readlink(root / "cwd"))
            executable = Path(os.readlink(root / "exe"))
        except PermissionError:
            # Recent Codex builds restrict these links. Keep only the same-user process
            # identity; use its Rex resume record rather than guessing a working directory.
            if Path(argv[0]).name != "codex":
                raise
            cwd = executable = None
        if self.ticks(pid) != ticks:
            raise ProcessLookupError
        return Process(pid, cwd, ticks, self.boot + ticks / self.hz, argv, env, executable,
                       env_readable=pairs is not None)

    def local_namespaces(self, pid):
        return all(os.path.samefile(self.directory(pid) / "ns" / name, Path("/proc/self/ns") / name)
                   for name in ("pid", "mnt"))

    def children(self, pid):
        for task in (self.directory(pid) / "task").glob("*"):
            try:
                children = (task / "children").read_text()
            except OSError:
                continue
            yield from map(int, children.split())

    def fds(self, pid):
        for fd in (self.directory(pid) / "fd").glob("*"):
            try:
                target = Path(os.readlink(fd))
                if target.is_absolute():
                    yield target
            except OSError:
                continue


    def flock_matches(self, path, keys):
        info = path.stat()
        if not stat.S_ISREG(info.st_mode) or not any(key[2] == info.st_ino for key in keys):
            return False
        if (os.major(info.st_dev), os.minor(info.st_dev), info.st_ino) in keys:
            return True
        # On btrfs stat reports the subvolume's anonymous device, whereas
        # /proc/locks uses the underlying superblock device from mountinfo.
        with open_log(path) as source:
            current = os.fstat(source.fileno())
            if (current.st_dev, current.st_ino) != (info.st_dev, info.st_ino):
                return False
            with (Path("/proc/self/fdinfo") / str(source.fileno())).open() as fdinfo:
                mount = next((line.split()[1] for line in fdinfo if line.startswith("mnt_id:")), None)
            with Path("/proc/self/mountinfo").open() as mounts:
                for line in mounts:
                    data, _, filesystem = line.partition(" - ")
                    fields = data.split()
                    if fields[0] != mount or not filesystem.startswith("btrfs "):
                        continue
                    major, minor = map(int, fields[2].split(":"))
                    return (major, minor, info.st_ino) in keys
        return False

    def flock_keys(self, pid):
        keys = set()
        with Path("/proc/locks").open() as locks:
            for line in locks:
                parts = line.split()
                if len(parts) >= 8 and parts[1] == "FLOCK" and parts[4] == str(pid):
                    major, minor, inode = parts[5].split(":")
                    keys.add((int(major, 16), int(minor, 16), int(inode)))
        return keys


def run_json(args, env=None):
    result = subprocess.run(args, env=env, check=True, capture_output=True, timeout=1.5)
    return json.loads(result.stdout)


def head(path):
    try:
        if not stat.S_ISREG(path.stat().st_mode):
            return {}
        with path.open("rb") as source:
            record = json.loads(source.readline(1024 * 1024))
    except (OSError, ValueError, RecursionError):
        return {}
    return record if isinstance(record, dict) else {}


def omp_header(path):
    # OMP can reserve its first line for the mutable title.
    try:
        with open_log(path) as source:
            if not stat.S_ISREG(os.fstat(source.fileno()).st_mode):
                return {}
            for _ in range(2):
                line = source.readline(1024 * 1024)
                if not line.endswith(b"\n"):
                    return {}
                record = json.loads(line)
                if not isinstance(record, dict) or record.get("type") not in ("session", "title"):
                    return {}
                if record["type"] == "session":
                    return record
    except (OSError, ValueError, RecursionError):
        pass
    return {}


def mtime(path):
    try:
        info = path.stat()
        if stat.S_ISREG(info.st_mode):
            return info.st_mtime
    except OSError:
        pass
    return float("-inf")


def epoch(value):
    if isinstance(value, str):
        try:
            stamp = datetime.fromisoformat(value.replace("Z", "+00:00"))
            if stamp.tzinfo is not None:
                return stamp.timestamp()
        except (ValueError, OSError, OverflowError):
            pass
    return float("-inf")


def safe_id(value):
    return isinstance(value, str) and re.fullmatch(r"[A-Za-z0-9_-]+", value)


def unique(candidates, agent, kind="session file"):
    iterator = iter(candidates)
    candidate = next(iterator, None)
    if candidate is not None and next(iterator, None) is not None:
        raise Unsupported(f"Ambiguous {agent} {kind}")
    return candidate


class Resolver:
    def __init__(self, rex="rex", proc=None, command=run_json):
        self.rex = rex
        self.proc = Proc() if proc is None else proc
        self.command = command

    def tree(self, root, stop_at_agent=False):
        pending = [root]
        seen = set()
        while pending:
            pid = pending.pop()
            if pid in seen:
                continue
            seen.add(pid)
            try:
                process = self.proc.process(pid)
                yield process
                if not (stop_at_agent and process.agent):
                    pending.extend(self.proc.children(pid))
            except (OSError, ValueError, IndexError):
                continue

    def resolve(self, pane):
        try:
            info = self.command([self.rex, "block", "call", "-s", pane, "-b", pane, "process"])
            foreground = info.get("foreground") or {}
            if not isinstance(foreground.get("pid"), int):
                raise Unsupported("No foreground process in Rex pane")
        except (OSError, ValueError, subprocess.SubprocessError, AttributeError):
            raise Unsupported("Rex pane unavailable") from None
        pid = foreground["pid"]
        try:
            process = self.proc.process(pid)
        except (OSError, ValueError, IndexError):
            raise Unsupported("Foreground process is unavailable on this host") from None
        if process.cwd is not None and foreground.get("cwd") and Path(foreground["cwd"]) != process.cwd:
            raise Unsupported("Rex foreground process changed")

        # Rex can identify a foreground tool; its agent may be an ancestor in this pane.
        candidates = []
        for ref in info.get("ancestors") or []:
            try:
                ancestor = self.proc.process(ref["pid"])
            except (OSError, KeyError, ValueError, IndexError):
                continue
            if ancestor.agent:
                candidates.append(ancestor)
                break
        if not candidates:
            candidates = (child for child in self.tree(pid, stop_at_agent=True) if child.agent)
        agent = unique(candidates, "foreground", "agent process")
        if agent is None:
            raise Unsupported("No supported agent in Rex pane")

        try:
            if agent.agent == "codex":
                result = self.codex(agent, pane)
            elif agent.agent == "claude":
                result = self.claude(agent, pane)
            else:
                result = getattr(self, agent.agent)(agent)
            if self.proc.ticks(agent.pid) != agent.ticks:
                raise Unsupported("Agent process changed")
        except (OSError, ValueError, IndexError):
            raise Unsupported(f"{agent.agent} process or session became unavailable") from None
        return result

    def claude(self, process, pane):
        if not self.proc.local_namespaces(process.pid) or not process.env_readable:
            raise Unsupported("Claude process is not available in the feed's local environment")
        args = process.argv[1:]
        if any(arg.partition("=")[0] in {"--remote", "--cloud", "--teleport"} for arg in args):
            raise Unsupported("Remote Claude has no local transcript")
        if args and args[0] == "attach":
            # The attach client is not the background agent, and can leave or switch
            # that view without changing its argv. An ID or name on argv is not proof.
            raise Unsupported("Claude attach does not identify the active background transcript")

        config = process.directory(process.env.get("CLAUDE_CONFIG_DIR") or process.home / ".claude")
        presence = head(config / "sessions" / f"{process.pid}.json")
        # procStart is Linux's /proc/<pid>/stat start tick, not the time when
        # onboarding completed. The current ID can change on /resume or /clear.
        session = presence.get("sessionId")
        if not (presence.get("kind") == "interactive" and presence.get("pid") == process.pid
                and presence.get("procStart") == str(process.ticks)
                and presence.get("cwd") == str(process.cwd) and safe_id(session)):
            session = self.claude_resume_record(process, pane)
        if session is not None:
            project = config / "projects" / re.sub(r"[^A-Za-z0-9]", "-", str(process.cwd))
            path = project / (session + ".jsonl")
            if path.is_file() and not path.is_symlink():
                return SessionFile("claude", session, path)
        raise WaitingForClaude(
            "Rex has not identified the active Claude transcript. You can send a message to start it."
        )

    def claude_resume_record(self, process, pane):
        try:
            info = self.command([self.rex, "block", "call", "-s", pane, "-b", pane, "program_resume_records"])
        except (OSError, ValueError, subprocess.SubprocessError):
            return None
        if not isinstance(info, dict) or not isinstance(rows := info.get("records"), list):
            return None

        def chosen():
            for row in rows:
                if (not isinstance(row, dict) or row.get("program") != "claude"
                        or row.get("chosen") is not True or row.get("trusted") is not True):
                    continue
                owner, command = row.get("owner"), row.get("command")
                if (not isinstance(owner, dict) or owner.get("pid") != process.pid
                        or epoch(row.get("reported_at")) + 1 < process.started
                        or row.get("cwd") != str(process.cwd)):
                    continue
                if (isinstance(command, list) and len(command) == 3
                        and isinstance(command[0], str) and Path(command[0]).name == "claude"
                        and command[1] == "--resume" and safe_id(command[2])):
                    yield command[2]

        return unique(chosen(), "Claude", "Rex resume record")

    def codex_resume(self, process, pane):
        try:
            info = self.command([self.rex, "block", "call", "-s", pane, "-b", pane, "program_resume_records"])
        except (OSError, ValueError, subprocess.SubprocessError):
            return False, None  # Older Rex versions don't expose resume records.
        if not isinstance(info, dict) or not isinstance(rows := info.get("records"), list):
            return False, None

        def chosen():
            for row in rows:
                if not isinstance(row, dict) or row.get("program") != "codex" or row.get("chosen") is not True:
                    continue
                owner, command, cwd = row.get("owner"), row.get("command"), row.get("cwd")
                if not isinstance(owner, dict) or owner.get("pid") != process.pid:
                    continue
                if epoch(row.get("reported_at")) + 1 < process.started:
                    continue
                if (not isinstance(command, list) or len(command) != 3
                        or not isinstance(command[0], str) or Path(command[0]).name != "codex"
                        or command[1] != "resume" or not safe_id(command[2])
                        or not isinstance(cwd, str) or not Path(cwd).is_absolute()):
                    continue
                yield command[2], cwd

        return True, unique(chosen(), "Codex", "Rex resume record")

    def codex(self, process, pane):
        def read_rollout(path):
            record = head(path)
            meta = record.get("payload")
            if record.get("type") == "session_meta" and isinstance(meta, dict):
                session = meta.get("id") or meta.get("session_id")
                if safe_id(session):
                    return SessionFile("codex", session, path), meta
            return None, {}

        if process.option("--remote") is not None:
            raise Unsupported("Remote Codex has no local rollout")

        fds = {path for child in self.tree(process.pid)
               for path in self.proc.fds(child.pid)
               if path.name.startswith("rollout-") and path.suffix == ".jsonl"}
        if fds:
            path = unique(fds, "Codex", "open rollout")
            session, _ = read_rollout(path)
            if session is None:
                raise Unsupported("Open Codex rollout has no session metadata yet")
            return session
        has_resume_records, resume = self.codex_resume(process, pane)
        configured_home = (process.env if process.env_readable else os.environ).get("CODEX_HOME")
        home = Path(configured_home or process.home / ".codex").expanduser()
        if not home.is_absolute():
            if process.cwd is None:
                raise Unsupported("Chat feed needs an absolute CODEX_HOME")
            home = process.directory(home)

        def exact_rollouts(ident, cwd=None):
            for path in (home / "sessions").rglob(f"rollout-*-{ident}.jsonl"):
                session, meta = read_rollout(path)
                if session is not None and session.session == ident and (cwd is None or meta.get("cwd") == cwd):
                    yield session

        if resume is not None:
            ident, cwd = resume
            # The Rex command is metadata, never executed. Verify the log header against it.
            session = unique(exact_rollouts(ident, cwd), "Codex", "session file")
            if session is None:
                raise WaitingForCodex("Waiting for the Codex transcript. Check CODEX_HOME if chat stays empty.")
            return session
        if process.cwd is None:
            # Newer CLI builds can keep a per-thread writer lock even when
            # Rex has no resume record and procfs hides the rollout fd.
            keys = self.proc.flock_keys(process.pid)
            locked = (lock.stem for lock in (home / "thread-writer-locks").glob("*.lock")
                      if safe_id(lock.stem) and self.lock_matches(lock, keys))
            ident = next(locked, None)
            if next(locked, None) is not None:
                raise WaitingForCodex(
                    "Rex has not identified the active Codex thread. You can send a message to start it. "
                    "If the transcript stays unavailable, reopen the intended thread with codex resume <thread-id>."
                )
            if ident is not None:
                session = unique(exact_rollouts(ident), "Codex", "session file")
                if session is not None:
                    return session
            if has_resume_records:
                raise WaitingForCodex("Send a message to start the Codex transcript.")
            raise Unsupported("This Codex version needs Rex resume records to find its transcript")
        cwd = process.directory(process.option("--cd", "-C") or process.cwd)

        def fallbacks():
            for path in (home / "sessions").rglob("rollout-*.jsonl"):
                if mtime(path) < process.started:
                    continue
                session, meta = read_rollout(path)
                if (session is not None and meta.get("cwd") == str(cwd)
                        and epoch(meta.get("timestamp")) >= process.started):
                    yield session

        session = unique(fallbacks(), "Codex")
        if session is None:
            if has_resume_records:
                raise WaitingForCodex("Send a message to start the Codex transcript.")
            raise Unsupported("No Codex rollout matches the working directory and process start")
        return session

    def omp(self, process):
        if "--no-session" in process.argv:
            raise Unsupported("OMP was started without session logging")
        cwd = process.directory(process.option("--cwd") or process.cwd)
        configured = process.option("--session-dir") or process.env.get("PI_CODING_AGENT_SESSION_DIR")
        if configured:
            base = process.directory(configured)
            directories = (base,)
        else:
            root = process.home / (process.env.get("PI_CONFIG_DIR") or ".omp")
            profile = process.option("--profile") or process.env.get("OMP_PROFILE", process.env.get("PI_PROFILE"))
            if profile and profile != "default":
                if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]*", profile):
                    raise Unsupported("Invalid OMP profile")
                root = root / "profiles" / profile
            base = process.directory(process.env.get("PI_CODING_AGENT_DIR") or root / "agent") / "sessions"

            def relative_dir(prefix, root):
                relative = os.path.relpath(cwd, root.resolve())
                if relative == ".":
                    return prefix
                if relative.startswith(".."):
                    return None
                return prefix.rstrip("-") + "-" + re.sub(r"[/\\:]", "-", relative)

            tmp = next((process.env[key] for key in ("TMPDIR", "TMP", "TEMP") if process.env.get(key)), "/tmp")
            escaped = re.sub(r"[/\\:]", "-", str(cwd).lstrip("/\\"))
            # OMP prefers temp-relative names, then home-relative names; retain
            # both lookup forms when HOME is itself under the temp directory.
            names = (relative_dir("-tmp", process.directory(tmp)), relative_dir("-", process.home),
                     f"--{escaped}--", re.sub(r"[/\\:]", "-", str(cwd)))
            directories = tuple(base / name for name in names if name is not None)

        resume = process.option("--resume", "-r", "--restore")
        pinned = process.option("--session-id")
        explicit_path = None
        if resume and resume.endswith(".jsonl"):
            explicit_path = process.directory(resume)

        def session(path, require_cwd=True):
            meta = omp_header(path)
            if safe_id(meta.get("id")) and (not require_cwd or meta.get("cwd") == str(cwd)):
                return SessionFile("omp", meta["id"], path), meta
            return None, {}

        opened = unique((path for path in set(self.proc.fds(process.pid)) if path.suffix == ".jsonl"
                         and (path == explicit_path or base in path.parents) and omp_header(path)),
                        "OMP", "open session file")
        if opened:
            return session(opened, require_cwd=False)[0] or self.no_omp()
        if explicit_path:
            return session(explicit_path, require_cwd=False)[0] or self.no_omp()

        exact = pinned or resume
        if exact and not safe_id(exact):
            raise Unsupported("Invalid OMP resume identifier")

        def candidates():
            for directory in dict.fromkeys(directories):
                for path in directory.glob("*.jsonl"):
                    found, meta = session(path)
                    if not found:
                        continue
                    if exact:
                        if found.session == pinned or (not pinned and found.session.startswith(exact)):
                            yield found
                    elif epoch(meta.get("timestamp")) >= process.started and mtime(path) >= process.started:
                        yield found

        return unique(candidates(), "OMP") or self.no_omp()

    @staticmethod
    def no_omp():
        raise Unsupported("No OMP session matches the process")

    def lock_matches(self, path, keys):
        if not keys:
            return False
        try:
            return self.proc.flock_matches(path, keys)
        except OSError:
            return False

    def antigravity(self, process):
        root = process.home / ".gemini/antigravity-cli"
        brain, presence = root / "brain", root / "presence"
        if "--remote-agent" in process.argv:
            raise Unsupported("Remote Antigravity has no local transcript")

        def opened_conversations():
            for path in self.proc.fds(process.pid):
                if path.parent == presence and path.suffix == ".lock" and safe_id(path.stem):
                    if self.lock_matches(path, keys):
                        yield path.stem
                    continue
                if path.name not in ("transcript.jsonl", "transcript_full.jsonl"):
                    continue
                logs = path.parent
                if logs.name == "logs" and logs.parent.name == ".system_generated":
                    conversation = logs.parent.parent
                    if conversation.parent == brain and safe_id(conversation.name):
                        yield conversation.name

        keys = self.proc.flock_keys(process.pid)
        opened = set(opened_conversations())

        def conversations():
            yield from opened
            if keys:
                for lock in presence.glob("*.lock"):
                    if lock.stem not in opened and safe_id(lock.stem) and self.lock_matches(lock, keys):
                        yield lock.stem

        ident = unique(conversations(), "Antigravity", "owned conversation")
        if ident:
            logs = brain / ident / ".system_generated" / "logs"
            # Both are live; the full projection omits fewer fields. Never join chunks
            # because the projected transcript already includes their records.
            for name in ("transcript_full.jsonl", "transcript.jsonl"):
                path = logs / name
                if mtime(path) != float("-inf"):
                    return SessionFile("antigravity", ident, path)
        raise Unsupported("No Antigravity transcript is owned by the pane process")

    def pi(self, process):
        if "--no-session" in process.argv:
            raise Unsupported("Pi was started without session logging")
        configured = process.option("--session-dir") or process.env.get("PI_CODING_AGENT_SESSION_DIR")
        if configured:
            directory = process.directory(configured)
        else:
            base = process.directory(process.option("--agent-dir") or
                                     process.env.get("PI_CODING_AGENT_DIR") or process.home / ".pi/agent")
            escaped = re.sub(r"[/\\:]", "-", str(process.cwd).lstrip("/\\"))
            directory = base / "sessions" / f"--{escaped}--"

        def fallbacks():
            for path in directory.glob("*.jsonl"):
                if mtime(path) < process.started:
                    continue
                meta = head(path)
                if (meta.get("type") == "session" and meta.get("cwd") == str(process.cwd)
                        and safe_id(meta.get("id"))):
                    yield SessionFile("pi", meta["id"], path)

        session = unique(fallbacks(), "Pi")
        if session is None:
            raise Unsupported("No Pi session matches the working directory and process start")
        return session
