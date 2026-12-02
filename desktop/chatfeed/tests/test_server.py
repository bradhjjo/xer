from contextlib import closing
import http.client
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
from threading import Thread
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from chatfeed.resolver import SessionFile, Unsupported
from chatfeed.server import MAX_EVENT_BYTES, MAX_HISTORY_BYTES, Pane, Server, authorized, listen_address, node_login, parse_since, sse


class FixedResolver:
    session = None
    calls = 0

    def resolve(self, pane):
        self.calls += 1
        if self.session is None:
            raise Unsupported("No supported agent")
        return self.session


def line(ident, message):
    return json.dumps({"type": "user", "uuid": ident, "message": {"content": message}}) + "\n"


class PaneTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "example.jsonl"
        self.path.write_text(line("u", "hello"))
        self.resolver = FixedResolver()
        self.resolver.session = SessionFile("claude", "s1", self.path)
        self.pane = Pane("block:test", self.resolver)

    def read(self, cursor=None, announced=False, reason=None):
        return self.pane.events(cursor, announced=announced, previous_reason=reason)

    def test_queued_claude_prompt_keeps_both_answers_in_live_and_replay(self):
        fixtures = Path(__file__).resolve().parents[3] / "app/src/test/resources"
        transcript = (fixtures / "queued-claude.jsonl").read_bytes().splitlines(keepends=True)
        expected = [json.loads(line) for line in (fixtures / "queued-claude-items.jsonl").read_text().splitlines()]
        self.path.write_bytes(b"".join(transcript[:4]))
        early, cursor, _, _ = self.read()
        with self.path.open("ab") as output:
            output.writelines(transcript[4:])
        late, latest, _, _ = self.read(cursor, announced=True)
        replay, _, _, _ = self.read()
        self.assertEqual(self.read(latest, announced=True)[0], [])

        def items(events):
            return [row for name, row in events if name == "item"]

        self.assertEqual(items(early + late), items(replay))
        projected = []
        for row in items(replay):
            item = {key: row[key] for key in ("id", "role", "text", "seq", "before", "durationMs") if key in row}
            if row["tool"]:
                item["tool"] = {key: row["tool"][key] for key in ("name", "status", "input")}
            projected.append(item)
        self.assertEqual(projected, expected)

    def test_initial_backlog_and_resume(self):
        rows, first, _, _ = self.read()
        self.assertEqual([name for name, _ in rows], ["hello", "reset", "item", "synced"])
        self.assertEqual(first[1], 1)
        self.assertEqual(rows[-1][1], {"generation": first[0], "seq": 1})
        with self.path.open("a") as output:
            output.write(line("next", "new"))
        rows, second, _, _ = self.read(first)
        self.assertEqual([name for name, _ in rows], ["hello", "item", "synced"])
        self.assertEqual(rows[1][1]["id"], "next")
        self.assertEqual(second, (first[0], 2))
        self.assertEqual(self.read(second, announced=True)[0], [])
        self.assertEqual([name for name, _ in self.read(second)[0]], ["hello", "synced"])
        with self.path.open("a") as output:
            output.write(line("next", "replacement"))
        rows, third, _, _ = self.read(second, announced=True)
        self.assertEqual([(name, row["id"], row["seq"]) for name, row in rows], [("item", "next", 3)])
        self.assertEqual(third, (first[0], 3))
        for cursor in [(-1, 1), (first[0], 99)]:
            self.assertEqual([name for name, _ in self.read(cursor)[0]],
                             ["hello", "reset", "item", "item", "item", "synced"])

    def test_large_results_bound_wire_replay_and_handle_stale_cursors(self):
        _, first, _, _ = self.read()
        # NUL becomes six ASCII bytes in JSON for every input byte.
        large = '\0' * (16 * 1024)
        with self.path.open('a') as log:
            for i in range(40):
                log.write(json.dumps(dict(type='assistant', message={'content': [
                    dict(type='tool_use', id=str(i), name='Bash', input={'command': large}),
                ]})) + '\n')
                log.write(line('result-' + str(i), [dict(type='tool_result', tool_use_id=str(i), content=large)]))
            log.write(line('oversized', '🚀' * MAX_EVENT_BYTES))
        replay, latest, _, _ = self.read(first, announced=True)
        self.assertEqual(latest, (first[0], 82))
        self.assertEqual([name for name, _ in replay[:2]], ['hello', 'reset'])
        self.assertEqual(replay[-1][0], 'synced')
        self.assertGreater(replay[2][1]['seq'], 2)
        self.assertTrue(replay[-2][1]['text'].endswith('…'))
        frames = [sse(name, row) for name, row in replay]
        self.assertLessEqual(max(map(len, frames)), MAX_EVENT_BYTES)
        self.assertLessEqual(sum(map(len, frames)), 4 * 1024 * 1024)
        self.assertLessEqual(self.pane.history_bytes, MAX_HISTORY_BYTES)
        self.assertEqual(self.pane.history_bytes, sum(map(len, frames[2:-1])))
        tail, _, _, _ = self.read((latest[0], latest[1] - 1), announced=True)
        self.assertEqual([(name, row['seq']) for name, row in tail], [('item', latest[1])])

    def test_session_change_and_unsupported_recovery(self):
        with patch("chatfeed.server.time.monotonic") as clock:
            clock.return_value = 0
            _, first, _, _ = self.read()
            self.resolver.session = None
            clock.return_value = 1.99
            self.assertEqual(self.read(first, announced=True)[0], [])
            self.assertEqual(self.resolver.calls, 1)
            clock.return_value = 2
            rows, cursor, announced, reason = self.read(first, announced=True)
            self.assertEqual(rows, [("unsupported", {"reason": "No supported agent"})])
            self.assertFalse(announced)
            self.assertEqual(self.read(cursor, announced, reason)[0], [])

            new_log = self.path.with_name("new.jsonl")
            new_log.write_text(line("fresh", "new session"))
            self.resolver.session = SessionFile("claude", "s2", new_log)
            clock.return_value = 4
            rows, cursor, _, _ = self.read(cursor, announced, reason)
            self.assertEqual([name for name, _ in rows], ["hello", "reset", "item", "synced"])
            self.assertEqual(rows[0][1]["session"], "s2")
            self.assertEqual(rows[2][1]["id"], "fresh")
            self.assertNotEqual(first[0], cursor[0])

    def test_clear_logged_on_both_sides_of_a_session_change_replays_once(self):
        with patch("chatfeed.server.time.monotonic") as clock:
            clock.return_value = 0
            _, first, _, _ = self.read()
            with self.path.open("a") as output:
                output.write(json.dumps(dict(type="system", subtype="local_command", uuid="clear-old",
                                             commandRun={"command": "clear"})) + "\n")
            new_log = self.path.with_name("new.jsonl")
            new_log.touch()
            self.resolver.session = SessionFile("claude", "s2", new_log)
            clock.return_value = 2
            rows, cursor, _, _ = self.read(first, announced=True)
            self.assertNotEqual(first[0], cursor[0])
            self.assertEqual([name for name, _ in rows], ["hello", "reset", "item", "synced"])
            self.assertEqual((rows[2][1]["noticeKind"], rows[2][1]["seq"]), ("context_cleared", 1))
            with new_log.open("a") as output:
                output.write(line("clear-new", "<command-name>/clear</command-name>"))
                output.write(line("fresh", "new session"))
            updates, resumed, _, _ = self.read(cursor, announced=True)
            self.assertEqual([(name, row["id"], row["seq"]) for name, row in updates], [("item", "fresh", 2)])
            replay, _, _, _ = self.read()
            self.assertEqual([row["text"] for name, row in replay if name == "item"],
                             ["Context cleared", "new session"])
            self.assertEqual(self.read(resumed, announced=True)[0], [])

    def test_rewrite_and_inode_replacement_rotate_generation(self):
        _, first, _, _ = self.read()
        self.path.write_text(line("v", "world"))
        rows, second, _, _ = self.read(first, announced=True)
        self.assertNotEqual(first[0], second[0])
        self.assertEqual(rows[2][1]["text"], "world")
        newer = self.path.with_name("new.jsonl")
        newer.write_text(line("w", "replacement"))
        newer.replace(self.path)
        rows, third, _, _ = self.read(second, announced=True)
        self.assertNotEqual(second[0], third[0])
        self.assertEqual(rows[2][1]["seq"], 1)

    def test_since_and_sse_encoding(self):
        self.assertEqual(parse_since("17:12"), (17, 12))
        for value in [None, "17", "17:-12", "17:7:8", ":1", "abc:1"]:
            self.assertIsNone(parse_since(value))
        frame = sse("item", {"text": "hi\n안녕"})
        event, data, blank, end = frame.split(b"\n")
        self.assertEqual((event, blank, end), (b"event: item", b"", b""))
        self.assertEqual(json.loads(data[6:]), {"text": "hi\n안녕"})


class AuthTest(unittest.TestCase):
    def test_loopback_and_allowed_login_both_required(self):
        allowed = {"owner@example.com"}
        self.assertTrue(authorized("127.0.0.1", ["owner@example.com"], allowed))
        self.assertTrue(authorized("::1", [], allowed, insecure=True))
        for logins in [[], ["other@example.com"], ["owner@example.com", "other@example.com"]]:
            self.assertFalse(authorized("127.0.0.1", logins, allowed))
        for address in ["192.0.2.1", "100.64.1.2", "invalid"]:
            self.assertFalse(authorized(address, ["owner@example.com"], allowed))
            self.assertFalse(authorized(address, [], allowed, insecure=True))

    def test_node_owner(self):
        def command(args):
            self.assertEqual(args, ["tailscale", "status", "--json"])
            return {"Self": {"UserID": 12}, "User": {"12": {"LoginName": "owner@example.com"}}}

        self.assertEqual(node_login(command), "owner@example.com")
        with self.assertRaisesRegex(ValueError, "--allow-login"):
            node_login(lambda args: {})

    def test_listen_address(self):
        self.assertEqual(listen_address("[::1]:8790"), ("::1", 8790))
        with self.assertRaisesRegex(ValueError, "loopback"):
            Server(("0.0.0.0", 0), FixedResolver(), {"owner"})


class HttpTest(unittest.TestCase):
    def test_health_stream_auth_and_ping(self):
        resolver = FixedResolver()
        with Server(("127.0.0.1", 0), resolver, {"owner"}) as server:
            worker = Thread(target=server.serve_forever, daemon=True)
            worker.start()
            try:
                for path, headers, expected in [
                    ("/v1/health", {}, 403),
                    ("/v1/health", {"Tailscale-User-Login": "owner"}, 200),
                    ("/v1/panes/block%3Ap/chat", {"Tailscale-User-Login": "other"}, 403),
                ]:
                    conn = http.client.HTTPConnection(*server.server_address, timeout=3)
                    with closing(conn):
                        conn.request("GET", path, headers=headers)
                        with conn.getresponse() as response:
                            self.assertEqual(response.status, expected)
                            if expected == 200:
                                self.assertEqual(json.load(response)["protocol"], 1)
                with patch("chatfeed.server.PING_INTERVAL", 0.01):
                    conn = http.client.HTTPConnection(*server.server_address, timeout=3)
                    with closing(conn):
                        conn.request("GET", "/v1/panes/block%3Ap/chat",
                                     headers={"Tailscale-User-Login": "owner"})
                        with conn.getresponse() as response:
                            self.assertEqual(response.status, 200)
                            self.assertEqual(response.headers["Content-Type"], "text/event-stream")
                            self.assertEqual(response.readline(), b"event: unsupported\n")
                            self.assertEqual(json.loads(response.readline()[6:]), {"reason": "No supported agent"})
                            self.assertEqual(response.readline(), b"\n")
                            self.assertEqual(response.readline(), b": ping\n")
                            self.assertEqual(response.readline(), b"\n")
            finally:
                server.shutdown()
                worker.join()


if __name__ == "__main__":
    unittest.main()
