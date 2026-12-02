from contextlib import closing
from datetime import datetime
import json
import os
from pathlib import Path
import sqlite3
import subprocess
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from chatfeed.usage import UsageCache, plan_name, usage


def stamp(value):
    return int(datetime.fromisoformat(value).timestamp() * 1000)


class UsageTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.home = Path(directory.name)
        self.enter_codex_home(self.home / ".codex")

    def enter_codex_home(self, path):
        env = patch.dict(os.environ, {"CODEX_HOME": str(path)})
        env.start()
        self.addCleanup(env.stop)

    def write(self, name, value):
        path = self.home / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(value), encoding="utf-8")

    def credentials(self, codex_home=".codex"):
        self.write(".claude.json", {"oauthAccount": {
            "emailAddress": "main@example.com", "accessToken": "fixture-claude-access",
        }})
        self.write(codex_home + "/auth.json", {"tokens": {
            "account_id": "shared", "access_token": "fixture-access",
            "refresh_token": "fixture-refresh", "id_token": "fixture-id",
        }})
        self.write(".pi/agent/auth.json", {"openai-codex": {
            "accountId": "pi", "accessToken": "fixture-pi-access",
        }})
        path = self.home / ".omp/agent/agent.db"
        path.parent.mkdir(parents=True)
        with closing(sqlite3.connect(path)) as db, db:
            db.executescript("""
                CREATE TABLE auth_credentials (provider, disabled_cause, data);
                CREATE TABLE usage_history (id INTEGER PRIMARY KEY, account_id,
                    limit_id, email, used_fraction, resets_at, recorded_at);
            """)
            db.executemany("INSERT INTO auth_credentials VALUES (?, ?, ?)", [
                ("openai-codex", None, '{"accountId":"omp","accessToken":"fixture-omp-access"}'),
                ("openai-codex", "disabled", '{"accountId":"disabled"}'),
            ])
        return path

    def test_orca_deduplication_and_runtime_bindings(self):
        self.credentials()

        def snapshot(seen, percent):
            return {"updatedAt": seen, "status": "ok", "planType": "Pro",
                    "session": {"usedPercent": percent, "resetsAt": 5000}}

        def run(command, *, timeout):
            self.assertEqual(command, ["/fake/orca", "account", "list", "--json"])
            self.assertEqual(timeout, 30)
            return {"result": {
                "claude": {"systemDefaultEmail": "main@example.com",
                           "accounts": [{"id": "managed", "email": "claude@example.com"}]},
                "codex": {"activeAccountId": "managed-pi", "systemDefault": {
                    "email": "shared@example.com", "providerAccountId": "shared",
                }, "accounts": [
                    {"id": "managed-shared", "providerAccountId": "shared"},
                    {"id": "managed-pi", "providerAccountId": "pi", "email": "pi@example.com"},
                    {"id": "managed-omp", "providerAccountId": "omp", "email": "omp@example.com"},
                ]},
                "rateLimits": {
                    "claude": snapshot(100, 13.8),
                    "inactiveClaudeAccounts": [{"accountId": "managed", "rateLimits": {
                        "updatedAt": 101, "status": "error", "error": "fixture-upstream-secret",
                    }}],
                    "codex": snapshot(500, 100),
                    "inactiveCodexAccounts": [
                        {"accountId": "codex-system-default", "rateLimits": snapshot(200, 50)},
                        {"accountId": "managed-shared", "rateLimits": snapshot(300, 60)},
                        {"accountId": "managed-omp", "rateLimits": snapshot(400, 70)},
                    ],
                },
            }, "accessToken": "fixture-orca-access"}

        data = usage(home=self.home, orca="/fake/orca", runner=run, now=1000)
        claude, codex, agy = data["providers"]
        self.assertEqual([entry["id"] for entry in data["providers"]], ["claude", "codex", "antigravity"])
        self.assertEqual(claude["source"], "orca")
        self.assertEqual(claude["updatedAt"], 101)
        self.assertEqual(claude["accounts"][0]["windows"], [{"id": "5h", "usedPercent": 14, "resetsAt": 5000}])
        self.assertEqual(claude["accounts"][1]["status"], "error")
        self.assertTrue(claude["accounts"][1]["error"])
        self.assertFalse(claude["accounts"][1]["active"])
        self.assertEqual(len(codex["accounts"]), 3)
        shared, pi, omp = codex["accounts"]
        self.assertEqual(shared["seenAt"], 300)
        self.assertEqual(shared["windows"][0]["usedPercent"], 60)
        self.assertEqual(pi["status"], "out")
        self.assertTrue(all(item["active"] for item in codex["accounts"]))
        self.assertEqual([a["accountKey"] for a in data["agents"]],
                         [claude["accounts"][0]["key"], shared["key"], pi["key"], omp["key"], None])
        self.assertEqual(agy["accounts"], [])
        self.assertNotIn("fixture-", json.dumps(data))

    def test_codex_agent_follows_orcas_account_home_not_the_system_default(self):
        self.credentials()   # ~/.codex/auth.json holds the system default, "shared"
        env = patch.dict(os.environ)
        env.start()
        self.addCleanup(env.stop)
        os.environ.pop("CODEX_HOME", None)

        def run(command, *, timeout):
            return {"result": {"codex": {"activeAccountId": "managed-edu", "accounts": [
                {"id": "managed-shared", "providerAccountId": "shared", "email": "shared@example.com"},
                {"id": "managed-edu", "providerAccountId": "edu", "email": "edu@example.com"},
                {"id": "managed-omp", "providerAccountId": "omp", "email": "omp@example.com"},
            ]}, "rateLimits": {}}}

        def agents(data):
            codex = data["providers"][1]
            keys = {item["key"]: item for item in codex["accounts"]}
            return {a["program"]: keys[a["accountKey"]]["label"] if a["accountKey"] in keys else None
                    for a in data["agents"] if a["program"] in ("codex", "omp")}, codex

        # No credential in the account home yet: the active account's provider ID.
        bound, _ = agents(usage(home=self.home, orca="/fake/orca", runner=run, now=1000))
        self.assertEqual(bound, {"codex": "edu@example.com", "omp": "omp@example.com"})

        # The account home's credential wins.
        self.write(".config/orca/codex-accounts/managed-edu/home/auth.json",
                   {"tokens": {"account_id": "omp", "access_token": "fixture-access"}})
        bound, codex = agents(usage(home=self.home, orca="/fake/orca", runner=run, now=1000))
        self.assertEqual(bound, {"codex": "omp@example.com", "omp": "omp@example.com"})
        self.assertFalse(next(i for i in codex["accounts"] if i["label"] == "shared@example.com")["active"])

    def test_files_after_orca_timeout(self):
        db_path = self.credentials("custom-codex")
        self.write("custom-codex/sessions/old.jsonl", {"timestamp": "2026-01-01T00:00:00Z",
                   "payload": {"rate_limits": {"plan_type": "old"}}})
        self.write("custom-codex/sessions/nested/new.jsonl", {
            "timestamp": "2026-01-02T00:00:00Z",
            "payload": {"rate_limits": {
                "plan_type": "plus", "primary": {"window_minutes": 300,
                    "used_percent": 10.8, "resets_at": 5000},
                "secondary": {"window_minutes": 10080, "used_percent": 90, "resets_at": 6000},
            }},
        })
        with closing(sqlite3.connect(db_path)) as db, db:
            db.executemany("INSERT INTO usage_history VALUES (NULL, ?, ?, ?, ?, ?, ?)", [
                ("omp", "openai-codex:primary", "omp@example.com", 0.12, 4000, 800),
                ("omp", "openai-codex:primary", "omp@example.com", 0.23, 4500, 900),
                ("omp", "openai-codex:secondary", "omp@example.com", 0.30, 6000, 850),
                ("other", "openai-codex:secondary", "other@example.com", 0.44, 6000, 999),
            ])

        def unavailable(command, *, timeout):
            raise subprocess.TimeoutExpired(command, timeout, output="fixture-private-output")

        self.enter_codex_home(self.home / "custom-codex")
        data = usage(home=self.home, runner=unavailable)
        claude, codex, _ = data["providers"]
        self.assertEqual([claude["source"], codex["source"]], ["files", "files"])
        self.assertTrue(claude["error"])
        self.assertTrue(codex["error"])
        self.assertEqual(claude["accounts"][0]["windows"], [])
        local, omp = codex["accounts"]
        self.assertEqual(local["plan"], "Plus")
        self.assertEqual(local["windows"], [
            {"id": "5h", "usedPercent": 11, "resetsAt": 5000000},
            {"id": "7d", "usedPercent": 90, "resetsAt": 6000000},
        ])
        self.assertEqual(omp["label"], "omp@example.com")
        self.assertEqual(omp["seenAt"], 900)
        self.assertEqual([item["usedPercent"] for item in omp["windows"]], [23, 30])
        self.assertEqual([agent["accountKey"] for agent in data["agents"]],
                         [claude["accounts"][0]["key"], local["key"], None, omp["key"], None])
        self.assertNotIn("fixture-", json.dumps(data))

    def test_agy_rollover_quota_expiry_and_missing_profile(self):
        def log(root, name, lines):
            path = self.home / root / ".gemini/antigravity-cli" / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(lines, encoding="utf-8")
            modified = stamp("2026-01-01T12:00:00") / 1000
            os.utime(path, (modified, modified))

        log("", "log/old.log",
            "I1231 22:00:00.000000 applyAuthResult: email=old@example.com, authMethod=consumer\n")
        log("", "cli.log",
            "I1231 23:00:00.000000 applyAuthResult: email=main@example.com, authMethod=consumer\n"
            "E1231 23:30:00.000000 Individual quota reached. Resets in 13h5m3s\n"
            "I0101 08:00:00.000000 newest line\n")
        log(".agy-profiles/sub1", "cli.log",
            "I1231 23:00:00.000000 applyAuthResult: email=sub1@example.com, authMethod=consumer\n"
            "E0101 01:30:00.000000 Individual quota reached. Resets in 5m3s\n")
        log(".agy-profiles/sub3", "cli.log", "I0101 06:00:00.000000 no email\n")
        now = stamp("2026-01-01T10:00:00")
        data = usage(home=self.home, runner=lambda *a, **kw: {}, now=now)
        agy = data["providers"][2]
        self.assertEqual(agy["source"], "logs")
        self.assertEqual([item["profile"] for item in agy["accounts"]], ["main", "sub1", "sub3"])
        main, sub1, sub3 = agy["accounts"]
        self.assertEqual(main["label"], "main@example.com")
        self.assertEqual(main["seenAt"], stamp("2026-01-01T08:00:00"))
        self.assertEqual(main["outUntil"], stamp("2026-01-01T12:35:03"))
        self.assertEqual([a["status"] for a in (main, sub1, sub3)], ["out", "ok", "unknown"])
        self.assertIsNone(sub1["outUntil"])
        self.assertEqual(data["agents"][4]["accountKey"], main["key"])
        self.assertTrue(main["active"])

    def test_agy_quota_recovery(self):
        path = self.home / ".gemini/antigravity-cli"
        (path / "log").mkdir(parents=True)
        initial = path / "log/old.log"
        initial.write_text(
            "I0101 08:00:00.000000 applyAuthResult: email=main@example.com, authMethod=consumer\n"
            "E0101 09:00:00.000000 Individual quota reached. Resets in 8h\n",
            encoding="utf-8",
        )
        modified = stamp("2026-01-01T09:01:00") / 1000
        os.utime(initial, (modified, modified))
        recent = path / "cli.log"
        now = stamp("2026-01-01T10:00:00")
        for name, call_time, extra, status, reset in [
            ("recovered", "09:02:00", "", "ok", None),
            ("retry", "09:00:30", "", "out", "2026-01-01T17:00:00"),
            ("boundary", "09:01:00", "", "out", "2026-01-01T17:00:00"),
            ("new quota", "09:02:00",
             "E0101 09:04:00.000000 Individual quota reached. Resets in 2h\n",
             "out", "2026-01-01T11:04:00"),
        ]:
            with self.subTest(name=name):
                recent.write_text(
                    f"I0101 {call_time}.000000 LLM Monitor Calling LLM\n" + extra,
                    encoding="utf-8",
                )
                os.utime(recent, (now / 1000, now / 1000))
                data = usage(home=self.home, runner=lambda *a, **kw: {}, now=now)
                main = data["providers"][2]["accounts"][0]
                self.assertEqual(main["status"], status)
                self.assertEqual(main["outUntil"], stamp(reset) if reset else None)

    def test_cache_ages(self):
        clock = 0
        calls = []
        cache = UsageCache(lambda: calls.append(clock) or clock, clock=lambda: clock)
        self.assertEqual(cache.get(), 0)
        clock = 9
        self.assertEqual(cache.get(refresh=True), 0)
        clock = 10
        self.assertEqual(cache.get(refresh=True), 10)
        clock = 69
        self.assertEqual(cache.get(), 10)
        clock = 70
        self.assertEqual(cache.get(), 70)
        self.assertEqual(calls, [0, 10, 70])

    def test_cache_keeps_last_result_when_collecting_fails(self):
        clock = 0
        results = iter([{"ok": 1}])

        def collect():
            try:
                return next(results)
            except StopIteration:
                raise RuntimeError("boom") from None

        cache = UsageCache(collect, clock=lambda: clock)
        self.assertEqual(cache.get(), {"ok": 1})
        clock = 60
        self.assertEqual(cache.get(), {"ok": 1})

        failing = UsageCache(lambda: 1 / 0, clock=lambda: 0)
        data = failing.get()
        self.assertEqual([entry["id"] for entry in data["providers"]], ["claude", "codex", "antigravity"])
        self.assertTrue(all(entry["error"] for entry in data["providers"]))
        self.assertEqual(len(data["agents"]), 5)

    def test_plan_names(self):
        self.assertEqual([plan_name(p) for p in ("pro", "plus", "edu", "Personal (Plus)", "", None)],
                         ["Pro", "Plus", "Edu", "Personal (Plus)", None, None])
