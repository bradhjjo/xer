"""Read subscription snapshots and resolve the accounts used by local agents."""

from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from copy import deepcopy
from datetime import datetime
from hashlib import sha256
from math import isfinite
import json
import os
from pathlib import Path
import re
import shutil
import signal
import sqlite3
import subprocess
from threading import Lock
import time
import urllib.error
import urllib.request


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
CLAUDE_USAGE = "https://api.anthropic.com/api/oauth/usage"
CHATGPT_USAGE = "https://chatgpt.com/backend-api/wham/usage"
CHATGPT_WINDOWS = {18000: "5h", 604800: "7d"}
FETCH_TIMEOUT = 10
# Anthropic's usage endpoint answers 429 when asked often: ask each login at most this often.
CLAUDE_EVERY_MS = 2 * 60_000
CLAUDE_BACKOFF_MS = 10 * 60_000
LOG_TAIL = 4 * 1024 * 1024
LOG_TIME = re.compile(r"^[IWEF](\d{4} \d\d:\d\d:\d\d\.\d{1,6})\s")
LOG_EMAIL = re.compile(r"applyAuthResult: email=([^,\s]+), authMethod=")
LOG_QUOTA = re.compile(r"Individual quota reached.*?Resets in ((?:\d+h)?(?:\d+m)?(?:\d+s)?)\b")
LOG_CALL = "Calling LLM"
QUOTA_RETRY_MS = 60_000
AGY_PROFILES = ("main", "sub1", "sub2", "sub3")
AGY_WINDOWS = {"5h": "5h", "weekly": "7d"}
# The app gives up on the whole response after 15 seconds.
AGY_TIMEOUT = 12
AGY_EVERY_MS = 2 * 60_000
# Asking a sub profile locks it for a few seconds, during which agy can't be started on it.
AGY_SUB_EVERY_MS = 15 * 60_000
SOURCE_ERRORS = (OSError, ValueError, TypeError, OverflowError, sqlite3.Error)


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
    """Codex reports plans in lower case ("pro", "plus", "edu"): show them as names."""
    value = display(value)
    return value[0].upper() + value[1:] if value and value.islower() else value


def window(ident, percent, resets_at, scale=1):
    if not number(percent):
        return None
    return {"id": ident, "usedPercent": min(100, max(0, round(percent))),
            "resetsAt": int(resets_at * scale) if number(resets_at) else None}


def account(ident, stable_id, label=None, *, plan=None, seen=None, windows=(),
            error=None, profile=None, out_until=None, known=False, spend=None):
    windows = [entry for entry in windows if entry is not None]
    # Credits stop an account only when they are all it has, as on a seat with no plan windows.
    spent = spend is not None and not windows and spend["percent"] == 100
    if out_until is not None or spent or any(entry["usedPercent"] == 100 for entry in windows):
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
        "spend": spend,
    }


def money(value):
    """An amount given in minor units, such as {"amount_minor": 1600, "exponent": 2}, as a number."""
    value = mapping(value)
    amount, exponent = value.get("amount_minor"), value.get("exponent")
    if not number(amount) or type(exponent) is not int or not 0 <= exponent <= 6:
        return None
    return amount / 10 ** exponent


def claude_spend(data):
    """The monthly usage credits an account may spend, when they are on: Settings › Usage › Credits."""
    spend = mapping(data.get("spend"))
    if spend.get("enabled") is not True:
        return None
    used = money(spend.get("used"))
    if used is None:
        return None
    limit = money(spend.get("limit"))
    # A cap in credits rather than money is shown as credits, as the Claude app does.
    unit = "credits" if field(spend, "cap", "credits") is not None else display(field(spend, "used", "currency")) or "credits"
    percent = spend.get("percent")
    if not number(percent):
        percent = used / limit * 100 if limit else None
    if field(data, "extra_usage", "spend_limit_reached") is True:
        percent = 100
    return {"used": used, "limit": limit, "unit": unit,
            "percent": min(100, max(0, round(percent))) if number(percent) else None}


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


def agy_json(home, profile):
    """The output of `agy usage --json` for a profile, or None when it has no launcher."""
    env = dict(os.environ, HOME=str(home))
    if profile == "main":
        command = shutil.which("agy")
    else:
        command = shutil.which("agy", path=str(home / ".agy-profiles/bin"))
        env["AGY_ISOLATED_PROFILE"] = profile
    if command is None:
        return None
    # agy writes a log file per run unless told otherwise.
    process = subprocess.Popen([command, "--log-file", os.devnull, "usage", "--json"], cwd=home, env=env,
                               stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                               start_new_session=True)
    try:
        output, _ = process.communicate(timeout=AGY_TIMEOUT)
    except subprocess.TimeoutExpired:
        # The whole group: a sub profile's launcher runs agy and a keyring under it.
        os.killpg(process.pid, signal.SIGTERM)
        try:
            process.communicate(timeout=1)
        except subprocess.TimeoutExpired:
            os.killpg(process.pid, signal.SIGKILL)
            process.communicate()
        raise OSError("agy usage timed out") from None
    # A launcher may print lines of its own before the JSON.
    line = next((line for line in reversed(output.splitlines()) if line.startswith(b"{")), None)
    if process.returncode or line is None:
        raise OSError("agy usage failed")
    return json.loads(line)


def agy_windows(data):
    """Each model group's limits: agy counts Gemini apart from the Claude and GPT models."""
    windows = []
    groups = field(data, "command", "data", "groups")
    for group in groups if isinstance(groups, list) else []:
        name = (display(field(group, "name")) or "Models").removesuffix(" models").removesuffix(" Models")
        buckets = field(group, "buckets")
        found = {}
        for bucket in buckets if isinstance(buckets, list) else []:
            ident, left = AGY_WINDOWS.get(field(bucket, "window")), field(bucket, "remaining_fraction")
            if ident and number(left):
                found[ident] = {**window(ident, (1 - left) * 100, event_time(field(bucket, "reset_time"))),
                                "group": name}
        windows += [found[ident] for ident in ("5h", "7d") if ident in found]
    return windows


def agy_out(windows, now):
    """Whether every model group has a full window, and when the first group works again if known."""
    groups = {}
    for entry in windows:
        full = groups.setdefault(entry["group"], [])
        if entry["usedPercent"] == 100 and (entry["resetsAt"] is None or entry["resetsAt"] > now):
            full.append(entry["resetsAt"])
    if not groups or not all(groups.values()):
        return False, None
    return True, min((max(full) for full in groups.values() if None not in full), default=None)


def agy_account(path, home, profile, ask, now, asked):
    """A profile's account, with what `agy usage` reports or else what its logs say; and any errors."""
    errors = []
    with ThreadPoolExecutor(max_workers=1) as pool:
        previous = asked.get(profile)
        every = AGY_EVERY_MS if profile == "main" else AGY_SUB_EVERY_MS
        due = previous is None or now - previous["tried"] >= every
        answer = pool.submit(ask, home, profile) if due else None
        try:
            item, failed = agy_profile(path, profile, now)
        except SOURCE_ERRORS:
            item, failed = account("antigravity", profile, profile=profile), True
        if failed:
            errors.append("Could not read Antigravity logs.")
        # Another account may have signed in to this profile since it was last asked.
        live = previous if previous and previous["windows"] and previous["key"] == item["key"] else None
        if answer is not None:
            try:
                data = answer.result()
                if data is not None:
                    windows = agy_windows(data)
                    if not windows:
                        raise ValueError("agy reported no limits")
                    live = asked[profile] = {"at": now, "key": item["key"], "windows": windows,
                                              "tried": now, "failed": False}
            except SOURCE_ERRORS:
                # A failed try waits its turn too: asking is what locks the profile.
                asked[profile] = {**(previous or {"at": None, "key": None, "windows": None}),
                                  "tried": now, "failed": True}
        if live is None and mapping(asked.get(profile)).get("failed"):
            errors.append(f"Live usage unavailable for {profile}.")
    if live is not None:
        out, until = agy_out(live["windows"], now)
        item.update(windows=deepcopy(live["windows"]), seenAt=live["at"], outUntil=until,
                    status="out" if out else "ok")
    return item, errors


def http_json(url, headers):
    request = urllib.request.Request(url, headers={**headers, "User-Agent": "xer-chatfeed"})
    with urllib.request.urlopen(request, timeout=FETCH_TIMEOUT) as response:
        return json.loads(response.read())


def fetch_error(error, agent):
    if isinstance(error, urllib.error.HTTPError):
        # Close without reading: upstream bodies may echo credential material.
        error.close()
        if error.code in (401, 403):
            return f"Sign-in expired. Open {agent} with this account to renew it."
    return "Usage unavailable for this account."


def expired(expires, now):
    return number(expires) and expires <= now


def claude_logins(home, errors, *, default_email, default_profile_failed):
    """Each Claude Code login: ~/.claude and every ~/.claude-*/ used as CLAUDE_CONFIG_DIR."""
    default = home / ".claude"
    homes = [default]
    try:
        homes.extend(sorted(home.glob(".claude-*")))
    except OSError:
        errors.append("Could not list Claude Code sign-in directories.")
    logins = []
    for config in homes:
        try:
            if config != default and not config.is_dir():
                continue
            oauth = mapping(read_id(config / ".credentials.json", "claudeAiOauth"))
            if not display(oauth.get("accessToken")):
                continue
            if config == default:
                # A missing profile still allows the login; an unreadable one does not.
                if default_profile_failed:
                    continue
                email = default_email
            else:
                email = display(read_id(config / ".claude.json", "oauthAccount", "emailAddress"))
        except SOURCE_ERRORS:
            errors.append(f"Could not read Claude Code sign-in in {config.name}.")
            continue
        logins.append({"name": config.name, "email": email,
                       "token": oauth["accessToken"], "expires": oauth.get("expiresAt"),
                       "plan": oauth.get("subscriptionType")})
    return logins


def claude_account(login, fetch, now, memo, pause):
    stable_id = login["email"] or login["name"]
    key = account("claude", stable_id)["key"]
    if now < pause.get(key, 0):
        if key in memo:
            return deepcopy(memo[key])
        return account("claude", stable_id, login["email"], plan=login["plan"],
                       error="Anthropic is limiting usage checks. Trying again in a few minutes.")
    error, windows, known, spend = None, [], False, None
    if expired(login["expires"], now):
        error = "Sign-in expired. Open Claude Code with this account to renew it."
    else:
        try:
            data = mapping(fetch(CLAUDE_USAGE, {"Authorization": "Bearer " + login["token"],
                                                "anthropic-beta": "oauth-2025-04-20"}))
            windows = [window(ident, field(data, name, "utilization"),
                              event_time(field(data, name, "resets_at")))
                       for name, ident in (("five_hour", "5h"), ("seven_day", "7d"))]
            spend = claude_spend(data)
            known = True
            pause[key] = now + CLAUDE_EVERY_MS
        except SOURCE_ERRORS as caught:
            error = fetch_error(caught, "Claude Code")
            if isinstance(caught, urllib.error.HTTPError) and caught.code == 429:
                pause[key] = now + CLAUDE_BACKOFF_MS
    return account("claude", stable_id, login["email"], plan=login["plan"],
                   seen=now if known else None, windows=windows, error=error, known=known, spend=spend)


def read_codex_login(path):
    tokens = mapping(read_id(path, "tokens"))
    return tokens.get("account_id"), tokens.get("access_token"), None, None


def read_pi_login(path):
    pi = mapping(read_id(path, "openai-codex"))
    return pi.get("accountId"), pi.get("access"), pi.get("expires"), None


def read_omp_login(path):
    row = None
    if path.exists():
        with omp_connection(path) as db:
            row = db.execute("""
                SELECT data FROM auth_credentials
                WHERE provider = 'openai-codex' AND disabled_cause IS NULL
                ORDER BY rowid DESC LIMIT 1
            """).fetchone()
    omp = mapping(json.loads(row[0])) if row else {}
    return omp.get("accountId"), omp.get("access"), omp.get("expires"), omp.get("email")


def chatgpt_account(account_id, logins, fetch, now):
    label = next((email for _, _, _, email in logins if display(email)), None)
    error = None
    for _, token, expires, _ in logins:
        if expired(expires, now):
            error = error or "Sign-in expired. Open Codex, Pi or OMP with this account to renew it."
            continue
        try:
            data = mapping(fetch(CHATGPT_USAGE, {"Authorization": "Bearer " + token,
                                                 "ChatGPT-Account-Id": account_id}))
        except SOURCE_ERRORS as caught:
            error = fetch_error(caught, "Codex, Pi or OMP")
            continue
        windows = {}
        for name in ("primary_window", "secondary_window"):
            entry = mapping(field(data, "rate_limit", name))
            ident = CHATGPT_WINDOWS.get(entry.get("limit_window_seconds"))
            if ident:
                windows[ident] = window(ident, entry.get("used_percent"), entry.get("reset_at"), 1000)
        return account("codex", account_id, display(data.get("email")) or label,
                       plan=data.get("plan_type"), seen=now,
                       windows=[windows.get("5h"), windows.get("7d")], known=True)
    return account("codex", account_id, label, error=error)


def parallel(jobs):
    if not jobs:
        return []
    with ThreadPoolExecutor(max_workers=min(8, len(jobs))) as pool:
        return list(pool.map(lambda job: job(), jobs))


LAST_GOOD = {}
CLAUDE_PAUSE = {}
AGY_ASKED = {}


def usage(*, home=None, codex_home=None, now=None, fetch=http_json, memo=None, pause=None,
          ask_agy=agy_json, asked=None):
    """Build the protocol response using only display fields and credential IDs.

    Claude Code and ChatGPT limits are asked of Anthropic and OpenAI with each login's own
    access token; tokens go only to their issuer and never into the response. Expired tokens
    are not refreshed, so the agents keep sole ownership of their credential files. Antigravity
    limits come from `agy usage`, which signs in by itself.
    """
    home = Path.home() if home is None else Path(home)
    codex_home = Path(codex_home or os.environ.get("CODEX_HOME") or home / ".codex")
    now = int(time.time() * 1000) if now is None else now
    memo = LAST_GOOD if memo is None else memo
    pause = CLAUDE_PAUSE if pause is None else pause
    asked = AGY_ASKED if asked is None else asked
    claude, codex, agy = providers = [provider(*entry) for entry in PROVIDERS]
    errors = {entry["id"]: [] for entry in providers}
    omp_db = home / ".omp/agent/agent.db"
    pi_auth = home / ".pi/agent/auth.json"

    default_profile_failed = False
    try:
        claude_email = display(read_id(home / ".claude.json", "oauthAccount", "emailAddress"))
    except SOURCE_ERRORS:
        claude_email = None
        default_profile_failed = True
        errors["claude"].append("Could not read Claude Code account ID.")
    claude_list = claude_logins(home, errors["claude"], default_email=claude_email,
                                default_profile_failed=default_profile_failed)

    groups = {}
    ids = {"claude": claude_email.casefold() if claude_email else None, "antigravity": "main"}
    for program, label, read, path in (
        ("codex", "Codex", read_codex_login, codex_home / "auth.json"),
        ("pi", "Pi", read_pi_login, pi_auth),
        ("omp", "OMP", read_omp_login, omp_db),
    ):
        ids[program] = None
        try:
            login = read(path)
        except SOURCE_ERRORS:
            errors["codex"].append(f"Could not read {label} sign-in.")
            continue
        account_id = ids[program] = display(login[0])
        if account_id and display(login[1]):
            groups.setdefault(account_id, []).append(login)

    jobs = [lambda login=login: claude_account(login, fetch, now, memo, pause) for login in claude_list]
    jobs += [lambda ident=ident, logins=logins: chatgpt_account(ident, logins, fetch, now)
             for ident, logins in groups.items()]
    agy_paths = {}
    for profile in AGY_PROFILES:
        root = home if profile == "main" else home / ".agy-profiles" / profile
        path = root / ".gemini/antigravity-cli"
        try:
            if path.is_dir():
                agy_paths[profile] = path
        except OSError:
            errors["antigravity"].append("Could not read Antigravity logs.")
    jobs += [lambda profile=profile, path=path: agy_account(path, home, profile, ask_agy, now, asked)
             for profile, path in agy_paths.items()]
    results = parallel(jobs)

    def remember(item):
        # A failed request shows the account's last answer, marked by its older seenAt.
        if item["error"] is None:
            memo[item["key"]] = deepcopy(item)
            return item
        return deepcopy(memo[item["key"]]) if item["key"] in memo else item

    bindings = {"claude": {}, "codex": {}}
    for item in map(remember, results[:len(claude_list)]):
        # ~/.claude-*/ homes may repeat a login: keep one entry per email, preferring one that answered.
        email = item["label"].casefold()
        previous = bindings["claude"].get(email)
        if previous is not None:
            if previous["error"] is None or item["error"] is not None:
                continue
            claude["accounts"].remove(previous)
        claude["accounts"].append(item)
        bindings["claude"][email] = item
    if claude["accounts"]:
        claude["source"] = "api"
    elif claude_email:
        item = account("claude", claude_email, claude_email)
        claude["accounts"], bindings["claude"] = [item], {claude_email.casefold(): item}
        claude["source"] = "files"

    if groups:
        _, fallback, file_errors = file_codex(codex_home, omp_db, ids["codex"], ids["omp"])
        for ident, item in zip(groups, map(remember, results[len(claude_list):len(claude_list) + len(groups)])):
            local = fallback.get(ident)
            if item["error"] is not None and local is not None and local["windows"]:
                errors["codex"].append("Live usage unavailable; showing the last logged limits.")
                errors["codex"].extend(file_errors)
                local["label"] = item["label"] if item["label"] != "System default" else local["label"]
                item = local
            codex["accounts"].append(item)
            bindings["codex"][ident] = item
        codex["source"] = "api"

    bindings["antigravity"] = {}
    for profile, (item, agy_errors) in zip(agy_paths, results[len(claude_list) + len(groups):]):
        errors["antigravity"].extend(agy_errors)
        agy["accounts"].append(item)
        if item["status"] != "unknown":
            bindings["antigravity"][profile] = item
    if agy["accounts"]:
        agy["source"] = "cli" if any(item["windows"] for item in agy["accounts"]) else "logs"

    agents = []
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
