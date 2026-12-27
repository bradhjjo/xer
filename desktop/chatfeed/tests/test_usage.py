from contextlib import closing
from datetime import datetime
import json
import os
from pathlib import Path
import sqlite3
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, patch
import urllib.error

from chatfeed.usage import CHATGPT_USAGE as CHATGPT, UsageCache, agy_json, plan_name, usage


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
            "accountId": "pi", "access": "fixture-pi-access", "expires": 5000,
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
                ("openai-codex", None, '{"accountId":"omp","access":"fixture-omp-access",'
                                       '"email":"omp@example.com"}'),
                ("openai-codex", "disabled", '{"accountId":"disabled"}'),
            ])
        return path

    def claude_login(self, config, token, *, email=None, expires=5000, plan="max"):
        self.write(config + "/.credentials.json", {"claudeAiOauth": {
            "accessToken": token, "refreshToken": "fixture-refresh", "expiresAt": expires,
            "subscriptionType": plan,
        }})
        if email:
            self.write(config + "/.claude.json", {"oauthAccount": {"emailAddress": email}})

    def test_api_accounts_logins_and_bindings(self):
        self.credentials()
        self.claude_login(".claude", "fixture-claude-main")
        self.claude_login(".claude-old", "fixture-claude-old", email="sub@example.com", expires=500)
        self.claude_login(".claude-sub", "fixture-claude-sub", email="sub@example.com", plan="enterprise")
        calls = []

        def chatgpt(email, percent):
            return {"email": email, "plan_type": "plus", "rate_limit": {
                "primary_window": {"used_percent": percent, "limit_window_seconds": 18000, "reset_at": 5},
                "secondary_window": {"used_percent": 20, "limit_window_seconds": 604800, "reset_at": 6},
            }}

        answers = {
            "fixture-claude-main": {"five_hour": {"utilization": 13.8, "resets_at": "2026-01-01T00:00:00Z"},
                                    "seven_day": {"utilization": 40, "resets_at": None}},
            "fixture-claude-sub": {"five_hour": None, "seven_day": None, "spend": {
                "enabled": True, "percent": 25, "used": {"amount_minor": 400, "currency": "USD", "exponent": 2},
                "limit": {"amount_minor": 1600, "currency": "USD", "exponent": 2},
                "cap": {"money": None, "credits": {"amount_minor": 1600, "exponent": 2}},
            }},
            "fixture-access": chatgpt("shared@example.com", 30),
            "fixture-pi-access": chatgpt("pi@example.com", 100),
        }

        def fetch(url, headers):
            token = headers["Authorization"].removeprefix("Bearer ")
            calls.append((url, token, headers.get("ChatGPT-Account-Id")))
            if token not in answers:
                raise urllib.error.HTTPError(url, 401, "fixture-upstream-secret", {}, None)
            return answers[token]

        memo, pause = {}, {}
        data = usage(home=self.home, fetch=fetch, now=1000, memo=memo, pause=pause)
        claude, codex, agy = data["providers"]
        self.assertEqual([entry["id"] for entry in data["providers"]], ["claude", "codex", "antigravity"])
        self.assertEqual([claude["source"], codex["source"]], ["api", "api"])
        self.assertNotIn("fixture-claude-old", [token for _, token, _ in calls])   # expired: not sent
        main, sub = claude["accounts"]
        self.assertEqual((main["label"], main["plan"], main["active"]), ("main@example.com", "Max", True))
        self.assertEqual(main["windows"], [
            {"id": "5h", "usedPercent": 14, "resetsAt": stamp("2026-01-01T00:00:00+00:00")},
            {"id": "7d", "usedPercent": 40, "resetsAt": None},
        ])
        self.assertEqual((sub["label"], sub["status"], sub["windows"], sub["active"]),
                         ("sub@example.com", "ok", [], False))
        self.assertEqual(sub["spend"], {"used": 4.0, "limit": 16.0, "unit": "credits", "percent": 25})
        self.assertIsNone(main["spend"])
        shared, pi, omp = codex["accounts"]
        self.assertIn((CHATGPT, "fixture-access", "shared"), calls)
        self.assertEqual((shared["label"], shared["plan"]), ("shared@example.com", "Plus"))
        self.assertEqual(shared["windows"], [{"id": "5h", "usedPercent": 30, "resetsAt": 5000},
                                             {"id": "7d", "usedPercent": 20, "resetsAt": 6000}])
        self.assertEqual((pi["label"], pi["status"]), ("pi@example.com", "out"))
        self.assertEqual((omp["label"], omp["status"]), ("omp@example.com", "error"))
        self.assertIn("Sign-in expired", omp["error"])
        self.assertEqual([a["accountKey"] for a in data["agents"]],
                         [main["key"], shared["key"], pi["key"], omp["key"], None])
        self.assertEqual(agy["accounts"], [])
        self.assertNotIn("fixture-", json.dumps(data))

        # Within two minutes Anthropic isn't asked again.
        calls.clear()
        usage(home=self.home, fetch=fetch, now=1000 + 60_000, memo=memo, pause=pause)
        self.assertFalse([token for _, token, _ in calls if token.startswith("fixture-claude")])

        # A later failure shows the last answer rather than nothing.
        answers.clear()
        again = usage(home=self.home, fetch=fetch, now=1000 + 3 * 60_000, memo=memo, pause=pause)
        self.assertEqual(again["providers"][0]["accounts"][0]["windows"], main["windows"])
        self.assertEqual(again["providers"][0]["accounts"][0]["seenAt"], 1000)

    def test_corrupt_pi_login_preserves_codex_account_and_fallback(self):
        self.write(".codex/auth.json", {"tokens": {
            "account_id": "codex-account", "access_token": "fixture-access",
        }})
        self.write(".codex/sessions/latest.jsonl", {"payload": {"rate_limits": {
            "primary": {"window_minutes": 300, "used_percent": 12},
        }}})
        pi_auth = self.home / ".pi/agent/auth.json"
        pi_auth.parent.mkdir(parents=True)
        pi_auth.write_text("{", encoding="utf-8")

        def available(url, headers):
            return {"rate_limit": {"primary_window": {
                "limit_window_seconds": 18000, "used_percent": 25,
            }}}

        def unavailable(url, headers):
            raise urllib.error.URLError("offline")

        for fetch, percent in ((available, 25), (unavailable, 12)):
            with self.subTest(percent=percent):
                data = usage(home=self.home, fetch=fetch, now=1000, memo={}, pause={})
                codex = data["providers"][1]
                account, = codex["accounts"]
                self.assertEqual(account["windows"][0]["usedPercent"], percent)
                self.assertEqual(data["agents"][1]["accountKey"], account["key"])
                self.assertIsNone(data["agents"][2]["accountKey"])
                self.assertIn("Could not read Pi sign-in.", codex["error"])

    def test_corrupt_default_claude_profile_reports_one_error_and_skips_login(self):
        (self.home / ".claude.json").write_text("{", encoding="utf-8")
        self.claude_login(".claude", "fixture-claude-main")
        fetch = Mock()

        data = usage(home=self.home, fetch=fetch, now=1000, memo={}, pause={})
        claude = data["providers"][0]
        self.assertEqual(claude["error"], "Could not read Claude Code account ID.")
        self.assertEqual(claude["accounts"], [])
        self.assertIsNone(data["agents"][0]["accountKey"])
        fetch.assert_not_called()

    def test_corrupt_claude_home_preserves_default_login(self):
        self.write(".claude.json", {"oauthAccount": {"emailAddress": "main@example.com"}})
        self.claude_login(".claude", "fixture-claude-main")
        credentials = self.home / ".claude-x/.credentials.json"
        credentials.parent.mkdir()
        credentials.write_text("{", encoding="utf-8")

        data = usage(home=self.home, fetch=lambda url, headers: {}, now=1000, memo={}, pause={})
        claude = data["providers"][0]
        account, = claude["accounts"]
        self.assertEqual(claude["source"], "api")
        self.assertEqual(account["label"], "main@example.com")
        self.assertEqual(data["agents"][0]["accountKey"], account["key"])
        self.assertIn("Could not read Claude Code sign-in in .claude-x.", claude["error"])

    def test_cached_account_does_not_keep_active_binding(self):
        self.write(".claude.json", {"oauthAccount": {"emailAddress": "first@example.com"}})
        self.claude_login(".claude-first", "fixture-claude-first",
                          email="first@example.com", expires=10**12)
        fetch = Mock(side_effect=[
            {"five_hour": {"utilization": 25}},
            urllib.error.URLError("offline"),
        ])
        memo, pause = {}, {}
        initial = usage(home=self.home, fetch=fetch, now=1000, memo=memo, pause=pause)
        account, = initial["providers"][0]["accounts"]
        key = account["key"]
        self.assertEqual(initial["agents"][0]["accountKey"], key)
        self.assertTrue(account["active"])
        account["windows"][0]["usedPercent"] = 80

        self.write(".claude.json", {"oauthAccount": {"emailAddress": "second@example.com"}})
        later = usage(home=self.home, fetch=fetch, now=181000, memo=memo, pause=pause)
        cached, = later["providers"][0]["accounts"]
        self.assertEqual(fetch.call_count, 2)
        self.assertIsNone(later["agents"][0]["accountKey"])
        self.assertEqual((cached["key"], cached["seenAt"]), (key, 1000))
        self.assertFalse(cached.get("active"))
        self.assertFalse(memo[key].get("active"))
        self.assertEqual(cached["windows"][0]["usedPercent"], 25)
        cached["windows"][0]["usedPercent"] = 90
        self.assertEqual(memo[key]["windows"][0]["usedPercent"], 25)

    def test_http_401_closes_claude_and_codex_responses_without_reading(self):
        self.claude_login(".claude", "fixture-claude-main", email="main@example.com")
        self.write(".codex/auth.json", {"tokens": {
            "account_id": "shared", "access_token": "fixture-access",
        }})
        claude_response, codex_response = Mock(), Mock()
        claude_error = urllib.error.HTTPError("claude", 401, "fixture-upstream-secret", {}, claude_response)
        codex_error = urllib.error.HTTPError(CHATGPT, 401, "fixture-upstream-secret", {}, codex_response)
        self.addCleanup(claude_error.close)
        self.addCleanup(codex_error.close)

        def fetch(url, headers):
            raise codex_error if url == CHATGPT else claude_error

        data = usage(home=self.home, fetch=fetch, now=1000, memo={}, pause={})
        for provider, agent, response in zip(
                data["providers"], ("Claude Code", "Codex, Pi or OMP"), (claude_response, codex_response)):
            with self.subTest(provider=provider["id"]):
                self.assertEqual(provider["accounts"][0]["error"],
                                 f"Sign-in expired. Open {agent} with this account to renew it.")
                response.close.assert_called_once_with()
                response.read.assert_not_called()
        self.assertNotIn("fixture-upstream-secret", json.dumps(data))

    def test_claude_backs_off_after_429(self):
        self.write(".claude.json", {"oauthAccount": {"emailAddress": "main@example.com"}})
        self.claude_login(".claude", "fixture-claude-main", expires=10**12)
        calls = []
        response = Mock()
        error = urllib.error.HTTPError("u", 429, "limited", {}, response)
        self.addCleanup(error.close)
        replies = [error, {"five_hour": {"utilization": 5, "resets_at": None}}]

        def fetch(url, headers):
            calls.append(url)
            reply = replies[0]
            if isinstance(reply, Exception):
                replies.pop(0)
                raise reply
            return reply

        memo, pause = {}, {}
        limited = usage(home=self.home, fetch=fetch, now=1000, memo=memo, pause=pause)
        self.assertEqual(limited["providers"][0]["accounts"][0]["status"], "error")
        response.close.assert_called_once_with()
        response.read.assert_not_called()
        # Ten minutes without asking, even with nothing to show.
        usage(home=self.home, fetch=fetch, now=1000 + 9 * 60_000, memo=memo, pause=pause)
        self.assertEqual(len(calls), 1)
        later = usage(home=self.home, fetch=fetch, now=1000 + 10 * 60_000, memo=memo, pause=pause)
        self.assertEqual(len(calls), 2)
        self.assertEqual(later["providers"][0]["accounts"][0]["windows"][0]["usedPercent"], 5)

    def test_expired_chatgpt_token_is_not_sent(self):
        self.credentials()
        calls = []

        def fetch(url, headers):
            calls.append(headers["Authorization"])
            raise urllib.error.URLError("offline")

        data = usage(home=self.home, fetch=fetch, now=9000, memo={}, pause={})
        self.assertNotIn("Bearer fixture-pi-access", calls)
        pi = next(item for item in data["providers"][1]["accounts"]
                  if item["key"] == data["agents"][2]["accountKey"])
        self.assertIn("Sign-in expired", pi["error"])

    def test_files_when_the_api_is_unreachable(self):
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

        def unavailable(url, headers):
            raise urllib.error.URLError("fixture-private-output")

        self.enter_codex_home(self.home / "custom-codex")
        data = usage(home=self.home, fetch=unavailable, now=1000, memo={}, pause={})
        claude, codex, _ = data["providers"]
        self.assertEqual([claude["source"], codex["source"]], ["files", "api"])
        self.assertTrue(codex["error"])
        self.assertEqual(claude["accounts"][0]["windows"], [])
        local, pi, omp = codex["accounts"]
        self.assertEqual(local["plan"], "Plus")
        self.assertEqual(local["windows"], [
            {"id": "5h", "usedPercent": 11, "resetsAt": 5000000},
            {"id": "7d", "usedPercent": 90, "resetsAt": 6000000},
        ])
        self.assertEqual(omp["label"], "omp@example.com")
        self.assertEqual(omp["seenAt"], 900)
        self.assertEqual([item["usedPercent"] for item in omp["windows"]], [23, 30])
        self.assertEqual([agent["accountKey"] for agent in data["agents"]],
                         [claude["accounts"][0]["key"], local["key"], pi["key"], omp["key"], None])
        self.assertEqual(pi["status"], "error")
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
        data = usage(home=self.home, now=now, memo={}, pause={}, ask_agy=lambda *_: None, asked={})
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
                data = usage(home=self.home, now=now, memo={}, pause={}, ask_agy=lambda *_: None, asked={})
                main = data["providers"][2]["accounts"][0]
                self.assertEqual(main["status"], status)
                self.assertEqual(main["outUntil"], stamp(reset) if reset else None)

    def agy_login(self, root, email):
        path = self.home / root / ".gemini/antigravity-cli/cli.log"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f"I0101 08:00:00.000000 applyAuthResult: email={email}, authMethod=consumer\n",
                        encoding="utf-8")
        modified = stamp("2026-01-01T08:01:00") / 1000
        os.utime(path, (modified, modified))

    @staticmethod
    def agy_answer(**groups):
        return {"command": {"data": {"groups": [
            {"name": name + " models", "buckets": [
                {"window": ident, "remaining_fraction": left, **({"reset_time": reset} if reset else {})}
                for ident, left, reset in buckets]}
            for name, buckets in groups.items()]}}}

    def test_agy_live_limits(self):
        self.agy_login("", "main@example.com")
        self.agy_login(".agy-profiles/sub1", "sub1@example.com")
        now = stamp("2026-01-01T10:00:00")
        week, soon = "2026-01-05T00:00:00Z", "2026-01-01T23:00:00Z"
        answers = {
            "main": self.agy_answer(Gemini=[("weekly", 0.95, week), ("5h", 0, soon)],
                                    Claude=[("weekly", 0.977, week), ("5h", 1, None)]),
            "sub1": self.agy_answer(Gemini=[("weekly", 0, week)]),
        }
        calls, asked = [], {}

        def ask(home, profile):
            calls.append(profile)
            if answers[profile] is None:
                raise OSError("fixture")
            return answers[profile]

        def collect(at):
            calls.clear()
            return usage(home=self.home, now=at, memo={}, pause={}, ask_agy=ask, asked=asked)["providers"][2]

        agy = collect(now)
        self.assertEqual((agy["source"], agy["error"]), ("cli", None))
        main, sub1 = agy["accounts"]
        self.assertEqual([(w["group"], w["id"], w["usedPercent"], w["resetsAt"]) for w in main["windows"]], [
            ("Gemini", "5h", 100, stamp(soon)), ("Gemini", "7d", 5, stamp(week)),
            ("Claude", "5h", 0, None), ("Claude", "7d", 2, stamp(week))])
        # Claude still works on main; sub1 has nothing else.
        self.assertEqual((main["status"], main["outUntil"], main["seenAt"]), ("ok", None, now))
        self.assertEqual((sub1["status"], sub1["outUntil"]), ("out", stamp(week)))

        collect(now + 60_000)
        self.assertEqual(calls, [])
        answers["main"] = None
        agy = collect(now + 3 * 60_000)
        self.assertEqual(calls, ["main"])
        self.assertEqual((agy["accounts"][0]["seenAt"], agy["error"]), (now, None))
        self.assertEqual(agy["accounts"][0]["windows"], main["windows"])

        # Another sign-in never shows the previous account's limits.
        self.agy_login("", "other@example.com")
        agy = collect(now + 6 * 60_000)
        self.assertEqual(agy["accounts"][0]["windows"], [])
        self.assertEqual(agy["error"], "Live usage unavailable for main.")

    def test_agy_failures_wait_as_long_as_answers(self):
        self.agy_login("", "main@example.com")
        self.agy_login(".agy-profiles/sub1", "sub1@example.com")
        now, minute = stamp("2026-01-01T10:00:00"), 60_000
        calls, asked = [], {}

        def ask(home, profile):
            calls.append((profile, (at - now) // minute))
            raise OSError("fixture")

        for at in range(now, now + 16 * minute, minute):
            agy = usage(home=self.home, now=at, memo={}, pause={}, ask_agy=ask, asked=asked)["providers"][2]
            # Still said while the next try waits.
            self.assertEqual(agy["error"], "Live usage unavailable for main. Live usage unavailable for sub1.")
        self.assertEqual([when for profile, when in calls if profile == "sub1"], [0, 15])
        self.assertEqual([when for profile, when in calls if profile == "main"], list(range(0, 16, 2)))

    def test_agy_command(self):
        launcher = self.home / ".agy-profiles/bin/agy"
        launcher.parent.mkdir(parents=True)
        self.assertIsNone(agy_json(self.home, "sub1"))
        launcher.write_text('#!/bin/sh\necho "keyring ready"\n'
                            'echo "{\\"args\\": \\"$AGY_ISOLATED_PROFILE $*\\"}"\n', encoding="utf-8")
        launcher.chmod(0o755)
        self.assertEqual(agy_json(self.home, "sub1"), {"args": "sub1 --log-file /dev/null usage --json"})
        launcher.write_text("#!/bin/sh\nexit 1\n", encoding="utf-8")
        with self.assertRaises(OSError):
            agy_json(self.home, "sub1")
        launcher.write_text("#!/bin/sh\nsleep 30\n", encoding="utf-8")
        with patch("chatfeed.usage.AGY_TIMEOUT", 0.2), self.assertRaises(OSError):
            agy_json(self.home, "sub1")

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

    def test_claude_spend(self):
        from chatfeed.usage import claude_spend
        dollars = {"enabled": True, "percent": None, "used": {"amount_minor": 250, "currency": "USD", "exponent": 2},
                   "limit": {"amount_minor": 1000, "currency": "USD", "exponent": 2}, "cap": {"money": {}, "credits": None}}
        self.assertEqual(claude_spend({"spend": dollars}), {"used": 2.5, "limit": 10.0, "unit": "USD", "percent": 25})
        self.assertEqual(claude_spend({"spend": dollars, "extra_usage": {"spend_limit_reached": True}})["percent"], 100)
        self.assertIsNone(claude_spend({"spend": {**dollars, "enabled": False}}))
        self.assertIsNone(claude_spend({"spend": {**dollars, "used": {"amount_minor": "x"}}}))
        unlimited = claude_spend({"spend": {**dollars, "limit": None}})
        self.assertEqual((unlimited["limit"], unlimited["percent"]), (None, None))

    def test_plan_names(self):
        self.assertEqual([plan_name(p) for p in ("pro", "plus", "edu", "Personal (Plus)", "", None)],
                         ["Pro", "Plus", "Edu", "Personal (Plus)", None, None])
