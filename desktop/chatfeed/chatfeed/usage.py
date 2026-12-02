"""Read subscription snapshots and resolve the accounts used by local agents."""

from contextlib import closing
from datetime import datetime
from hashlib import sha256
from math import isfinite
import json
import os
from pathlib import Path
import re
import sqlite3
import subprocess
from threading import Lock
import time


PROVIDERS = (
    ("claude", "Claude Code"),
    ("codex", "Codex"),
    ("antigravity", "Antigravity (agy)"),
)
AGENTS = (
    ("claude", "Claude Code", "claude"),
    ("codex", "Codex", "codex"),
    ("pi", "Pi", "codex"),
    ("omp", "OMP", "codex"),
    ("antigravity", "agy", "antigravity"),
)
ORCA = Path("/opt/stably-orca/resources/bin/orca-ide")
CLAUDE_DEFAULT = "claude-system-default"
CODEX_DEFAULT = "codex-system-default"
LOG_TAIL = 4 * 1024 * 1024
LOG_TIME = re.compile(r"^[IWEF](\d{4} \d\d:\d\d:\d\d\.\d{1,6})\s")
LOG_EMAIL = re.compile(r"applyAuthResult: email=([^,\s]+), authMethod=")
LOG_QUOTA = re.compile(r"Individual quota reached.*?Resets in ((?:\d+h)?(?:\d+m)?(?:\d+s)?)\b")
LOG_CALL = "Calling LLM"
QUOTA_RETRY_MS = 60_000
SOURCE_ERRORS = (OSError, ValueError, TypeError, OverflowError, sqlite3.Error, subprocess.SubprocessError)
ORCA_ERRORS = SOURCE_ERRORS + (KeyError, AttributeError)


def run_orca(command, *, timeout):
    return json.loads(subprocess.check_output(command, timeout=timeout, stderr=subprocess.DEVNULL))


def mapping(value):
    return value if isinstance(value, dict) else {}


def field(value, *path):
    for name in path:
        value = mapping(value).get(name)
    return value


def read_id(path, *fields):
    try:
        with path.open(encoding="utf-8") as stream:
            return field(json.load(stream), *fields)
    except FileNotFoundError:
        return None


def provider(ident, title, source="none"):
    return {"id": ident, "title": title, "source": source,
            "updatedAt": None, "error": None, "accounts": []}


def number(value):
    return type(value) in (int, float) and isfinite(value)


def display(value):
    return value if isinstance(value, str) and value else None


def plan_name(value):
    """Orca and Codex report plans in lower case ("pro", "plus", "edu"): show them as names."""
    value = display(value)
    return value[0].upper() + value[1:] if value and value.islower() else value


def window(ident, percent, resets_at, scale=1):
    if not number(percent):
        return None
    return {"id": ident, "usedPercent": min(100, max(0, round(percent))),
            "resetsAt": int(resets_at * scale) if number(resets_at) else None}


def account(ident, stable_id, label=None, *, plan=None, seen=None, windows=(),
            error=None, profile=None, out_until=None, known=False):
    windows = [entry for entry in windows if entry is not None]
    if out_until is not None or any(entry["usedPercent"] == 100 for entry in windows):
        status = "out"
    elif error:
        status = "error"
    else:
        status = "ok" if windows or known else "unknown"
    return {
        "key": sha256(f"{ident}:{stable_id}".encode()).hexdigest()[:16],
        "label": display(label) or "System default",
        "plan": plan_name(plan),
        "active": False,
        "profile": profile,
        "seenAt": int(seen) if number(seen) else None,
        "status": status,
        "error": error,
        "windows": windows,
        "outUntil": out_until,
    }


def orca_entries(result, ident, default_id):
    data = result.get(ident)
    limits = result.get("rateLimits")
    if not isinstance(data, dict) or not isinstance(limits, dict):
        raise ValueError("Missing Orca provider data")
    inactive = "inactive" + ident.capitalize() + "Accounts"
    snapshots = {entry["accountId"]: entry.get("rateLimits")
                 for entry in (limits.get(inactive) or []) if "accountId" in entry}
    active_id = data.get("activeAccountId") or default_id
    if limits.get(ident) is not None:
        snapshots[active_id] = limits[ident]
    return data, snapshots


def orca_account(ident, stable_id, label, snapshot):
    snapshot = mapping(snapshot)
    windows = [
        window(ident, field(snapshot, name, "usedPercent"), field(snapshot, name, "resetsAt"))
        for name, ident in (("session", "5h"), ("weekly", "7d"))
    ]
    # Upstream error bodies may contain credential material.
    error = "Usage unavailable for this account." if snapshot.get("error") or snapshot.get("status") == "error" else None
    return account(ident, stable_id, label, plan=snapshot.get("planType"),
                   seen=snapshot.get("updatedAt"), windows=windows, error=error,
                   known=snapshot.get("status") == "ok")


def orca_claude(result):
    data, snapshots = orca_entries(result, "claude", CLAUDE_DEFAULT)
    entries = [(CLAUDE_DEFAULT, data.get("systemDefaultEmail"))]
    entries.extend((entry["id"], entry.get("email")) for entry in (data.get("accounts") or [])
                   if entry.get("id"))
    bindings, accounts = {}, []
    for local_id, email in entries:
        email = display(email)
        stable_id = email if email and email.casefold() not in bindings else local_id
        item = orca_account("claude", stable_id, email, snapshots.get(local_id))
        accounts.append(item)
        if email:
            bindings.setdefault(email.casefold(), item)
    return accounts, bindings


def orca_codex(result):
    data, snapshots = orca_entries(result, "codex", CODEX_DEFAULT)
    entries = [(entry["id"], entry) for entry in (data.get("accounts") or []) if entry.get("id")]
    default = mapping(data.get("systemDefault"))
    if default.get("providerAccountId") or default.get("email") or default.get("hasAuth") or snapshots.get(CODEX_DEFAULT):
        entries.insert(0, (CODEX_DEFAULT, default))
    groups = {}
    for local_id, entry in entries:
        provider_id = entry.get("providerAccountId")
        stable_id = provider_id or local_id
        groups.setdefault(stable_id, []).append((local_id, entry))
    accounts, bindings = [], {}
    for stable_id, entries in groups.items():
        label = next((entry["email"] for _, entry in entries if entry.get("email")), None)
        candidates = [orca_account("codex", stable_id, label, snapshots.get(local_id))
                      for local_id, _ in entries]
        selected = max(candidates, key=lambda item: (
            bool(item["windows"]), item["seenAt"] or 0, item["status"] != "unknown",
        ))
        accounts.append(selected)
        for _, entry in entries:
            if entry.get("providerAccountId"):
                bindings[entry["providerAccountId"]] = selected
    return accounts, bindings


def event_time(value):
    if isinstance(value, str):
        try:
            return int(datetime.fromisoformat(value.replace("Z", "+00:00")).timestamp() * 1000)
        except ValueError:
            pass
    return None


def codex_snapshot(sessions):
    newest = (0, 0)
    selected = None
    for path in sessions.rglob("*.jsonl"):
        modified = path.stat().st_mtime_ns
        with path.open(encoding="utf-8") as stream:
            for line in stream:
                try:
                    event = json.loads(line)
                except ValueError:
                    continue
                limits = field(event, "payload", "rate_limits")
                if not isinstance(limits, dict):
                    continue
                seen = event_time(field(event, "timestamp")) or modified // 1000000
                if (seen, modified) >= newest:
                    newest = seen, modified
                    selected = limits
    if selected is None:
        return None, None, []
    windows = {}
    for name in ("primary", "secondary"):
        data = mapping(selected.get(name))
        ident = {300: "5h", 10080: "7d"}.get(data.get("window_minutes"))
        if ident:
            entry = window(ident, data.get("used_percent"), data.get("resets_at"), 1000)
            if entry is not None:
                windows[ident] = entry
    return newest[0], selected.get("plan_type"), [windows[key] for key in ("5h", "7d") if key in windows]


def omp_connection(path):
    return closing(sqlite3.connect(path.absolute().as_uri() + "?mode=ro", uri=True))


def omp_id(path):
    if not path.exists():
        return None
    with omp_connection(path) as db:
        row = db.execute("""
            SELECT data FROM auth_credentials
            WHERE provider = 'openai-codex' AND disabled_cause IS NULL
            ORDER BY rowid DESC LIMIT 1
        """).fetchone()
    return field(json.loads(row[0]), "accountId") if row else None


def omp_snapshot(path, account_id):
    with omp_connection(path) as db:
        rows = db.execute("""
            SELECT limit_id, email, used_fraction, resets_at, recorded_at
            FROM usage_history
            WHERE account_id = ? AND limit_id IN ('openai-codex:primary', 'openai-codex:secondary')
            ORDER BY recorded_at DESC, id DESC
        """, (account_id,)).fetchall()
    latest = {}
    for limit_id, email, fraction, resets_at, recorded_at in rows:
        latest.setdefault(limit_id, (email, fraction, resets_at, recorded_at))
    windows = []
    for ident, suffix in (("5h", "primary"), ("7d", "secondary")):
        row = latest.get("openai-codex:" + suffix)
        if row and row[1] is not None:
            windows.append(window(ident, row[1] * 100, row[2]))
    return (next((row[0] for row in latest.values() if row[0]), None),
            max((row[3] for row in latest.values()), default=None), windows)


def file_codex(codex_home, omp_db, codex_id, omp_account_id):
    bindings, errors = {}, []
    if codex_id:
        try:
            seen, plan, windows = codex_snapshot(codex_home / "sessions")
        except SOURCE_ERRORS:
            seen, plan, windows = None, None, []
            errors.append("Could not read Codex session limits.")
        bindings[codex_id] = account("codex", codex_id, plan=plan, seen=seen, windows=windows)
    if omp_account_id:
        try:
            email, seen, windows = omp_snapshot(omp_db, omp_account_id)
        except SOURCE_ERRORS:
            email, seen, windows = None, None, []
            errors.append("Could not read OMP usage history.")
        previous = bindings.get(omp_account_id)
        if previous and (not windows or (previous["windows"] and (previous["seenAt"] or 0) >= (seen or 0))):
            previous["label"] = email or previous["label"]
        else:
            bindings[omp_account_id] = account(
                "codex", omp_account_id, email, seen=seen, windows=windows,
                plan=previous["plan"] if previous else None,
            )
    return list(bindings.values()), bindings, errors


def log_time(value, modified):
    year = datetime.fromtimestamp(modified).year
    # Include a leap year in the parse so February 29 can be rolled back.
    stamp = datetime.strptime("2000 " + value, "%Y %m%d %H:%M:%S.%f")
    for candidate in (year, year - 1):
        try:
            when = stamp.replace(year=candidate).timestamp()
        except ValueError:
            continue
        if when <= modified:
            return int(when * 1000)
    return None


def agy_profile(path, profile, now):
    files = [file for file in [path / "cli.log", *path.glob("log/*.log")] if file.is_file()]
    logs = sorted(((file.stat(), file) for file in files),
                  key=lambda entry: entry[0].st_mtime_ns, reverse=True)
    seen = None
    email_time, email = -1, None
    quota_time, out_until = -1, None
    latest_call = -1
    failed = False
    for metadata, file in logs:
        try:
            with file.open("rb") as stream:
                offset = max(0, metadata.st_size - LOG_TAIL)
                stream.seek(offset)
                lines = stream.read(LOG_TAIL).decode("utf-8", errors="replace").splitlines()
        except OSError:
            failed = True
            continue
        for line in lines:
            timestamp = LOG_TIME.match(line)
            if not timestamp:
                continue
            try:
                when = log_time(timestamp[1], metadata.st_mtime)
            except ValueError:
                continue
            if when is None:
                continue
            seen = max(seen or 0, when)
            auth = LOG_EMAIL.search(line)
            if auth and when >= email_time:
                email_time, email = when, auth[1]
            quota = LOG_QUOTA.search(line)
            if quota and quota[1] and when >= quota_time:
                duration = sum(int(value) * {"h": 3600, "m": 60, "s": 1}[unit]
                               for value, unit in re.findall(r"(\d+)([hms])", quota[1]))
                quota_time, out_until = when, when + duration * 1000
            if LOG_CALL in line:
                latest_call = max(latest_call, when)
    if (not email or out_until is None or out_until <= now
            or latest_call > quota_time + QUOTA_RETRY_MS):
        out_until = None
    return account("antigravity", email or profile, email, profile=profile,
                   seen=seen, out_until=out_until, known=bool(email)), failed


def orca_codex_runtime(result, home):
    """The OpenAI account Codex runs as when Orca starts it.

    Orca launches Codex panes with a per-account home (codex-accounts/<active id>/home), so
    ~/.codex/auth.json only holds the system default and says nothing about the running agent.
    Read that home's credential ID, or failing that the active account's providerAccountId.
    """
    codex = result.get("codex")
    if not isinstance(codex, dict):
        return None
    active = codex.get("activeAccountId")
    if not isinstance(active, str) or not re.fullmatch(r"[A-Za-z0-9-]+", active):
        return None
    try:
        runtime = display(read_id(home / ".config/orca/codex-accounts" / active / "home/auth.json",
                                  "tokens", "account_id"))
        if runtime:
            return runtime
    except SOURCE_ERRORS:
        pass
    for item in codex.get("accounts") or []:
        if isinstance(item, dict) and item.get("id") == active:
            return display(item.get("providerAccountId"))
    return None


def usage(*, home=None, codex_home=None, orca=None, runner=run_orca, now=None):
    """Build the protocol response using only display fields and credential IDs."""
    home = Path.home() if home is None else Path(home)
    codex_home_set = bool(codex_home or os.environ.get("CODEX_HOME"))
    codex_home = Path(codex_home or os.environ.get("CODEX_HOME") or home / ".codex")
    claude, codex, agy = providers = [provider(*entry) for entry in PROVIDERS]
    errors = {entry["id"]: [] for entry in providers}
    omp_db = home / ".omp/agent/agent.db"

    def credential(ident, label, read, *args):
        try:
            value = read(*args)
            return display(value)
        except SOURCE_ERRORS:
            errors[ident].append(f"Could not read {label} account ID.")
            return None

    claude_email = credential("claude", "Claude Code", read_id, home / ".claude.json",
                              "oauthAccount", "emailAddress")
    codex_id = credential("codex", "Codex", read_id, codex_home / "auth.json", "tokens", "account_id")
    pi_id = credential("codex", "Pi", read_id, home / ".pi/agent/auth.json", "openai-codex", "accountId")
    omp_account_id = credential("codex", "OMP", omp_id, omp_db)
    try:
        command = orca or (str(ORCA) if ORCA.is_file() else "orca")
        result = runner([command, "account", "list", "--json"], timeout=30)["result"]
        if not isinstance(result, dict):
            raise ValueError("Invalid Orca response")
    except ORCA_ERRORS:
        result = None

    if result is not None and not codex_home_set:
        codex_id = orca_codex_runtime(result, home) or codex_id

    bindings = {}
    for entry, parse in ((claude, orca_claude), (codex, orca_codex)):
        ident = entry["id"]
        try:
            if result is None:
                raise ValueError("Orca unavailable")
            entry["accounts"], bindings[ident] = parse(result)
            entry["source"] = "orca"
        except ORCA_ERRORS:
            errors[ident].append("Could not read Orca usage.")
            bindings[ident] = {}

    if claude["source"] == "none" and claude_email:
        item = account("claude", claude_email, claude_email)
        claude["accounts"], bindings["claude"] = [item], {claude_email.casefold(): item}
        claude["source"] = "files"
    if codex["source"] == "none":
        codex["accounts"], bindings["codex"], file_errors = file_codex(
            codex_home, omp_db, codex_id, omp_account_id,
        )
        errors["codex"].extend(file_errors)
        if codex["accounts"]:
            codex["source"] = "files"

    now = int(time.time() * 1000) if now is None else now
    bindings["antigravity"] = {}
    for profile in ("main", "sub1", "sub2", "sub3"):
        root = home if profile == "main" else home / ".agy-profiles" / profile
        path = root / ".gemini/antigravity-cli"
        try:
            if not path.is_dir():
                continue
            agy["source"] = "logs"
            item, log_failed = agy_profile(path, profile, now)
            if log_failed:
                errors["antigravity"].append("Could not read Antigravity logs.")
        except SOURCE_ERRORS:
            errors["antigravity"].append("Could not read Antigravity logs.")
            item = account("antigravity", profile, profile=profile)
        agy["accounts"].append(item)
        if item["status"] != "unknown":
            bindings["antigravity"][profile] = item

    agents = []
    ids = {"claude": claude_email.casefold() if claude_email else None,
           "codex": codex_id, "pi": pi_id, "omp": omp_account_id, "antigravity": "main"}
    for program, name, ident in AGENTS:
        bound = bindings[ident].get(ids[program])
        if bound is not None:
            bound["active"] = True
        agents.append({"program": program, "name": name, "accountKey": bound["key"] if bound else None})
    for entry in providers:
        entry["updatedAt"] = max((item["seenAt"] for item in entry["accounts"]
                                  if item["seenAt"] is not None), default=None)
        entry["error"] = " ".join(dict.fromkeys(errors[entry["id"]])) or None
    return {"protocol": 1, "generatedAt": now, "providers": providers, "agents": agents}


class UsageCache:
    def __init__(self, collect, clock=time.monotonic):
        self.collect = collect
        self.clock = clock
        self.lock = Lock()
        self.cached = None
        self.completed_at = 0

    def get(self, refresh=False):
        with self.lock:
            max_age = 10 if refresh else 60
            if self.cached is None or self.clock() - self.completed_at >= max_age:
                try:
                    self.cached = self.collect()
                except Exception:  # noqa: BLE001 - a bug in one source must not take the endpoint down
                    if self.cached is None:
                        self.cached = failed_usage()
                self.completed_at = self.clock()
            return self.cached


def failed_usage():
    providers = [provider(*entry) for entry in PROVIDERS]
    for entry in providers:
        entry["error"] = "Could not read usage."
    return {"protocol": 1, "generatedAt": int(time.time() * 1000), "providers": providers,
            "agents": [{"program": program, "name": name, "accountKey": None} for program, name, _ in AGENTS]}
