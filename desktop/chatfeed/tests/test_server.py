from base64 import b64decode, b64encode
from contextlib import closing
import http.client
from importlib.util import find_spec
import json
from pathlib import Path
from struct import pack, unpack_from
import subprocess
import sys
from tempfile import TemporaryDirectory
from threading import Thread
import unittest
from unittest.mock import patch
from zlib import compress, crc32

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from chatfeed.resolver import SessionFile, Unsupported, WaitingForClaude, WaitingForCodex
from chatfeed.server import Feed, MAX_EVENT_BYTES, MAX_HISTORY_BYTES, Pane, Server, authorized, listen_address, node_login, parse_since, sse


class FixedResolver:
    session = None
    calls = 0

    def resolve(self, pane):
        self.calls += 1
        if self.session is None:
            raise Unsupported("No supported agent")
        return self.session


def png_data(width, height):
    def chunk(kind, data):
        return pack(">I", len(data)) + kind + data + pack(">I", crc32(kind + data))

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", compress((b"\0" + b"\xff\x80\0" * width) * height)) + chunk(b"IEND", b""))


# Real 9×8 images; fixtures don't need a third-party encoder at test time.
JPEG = b64decode(
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAMCAgICAgMCAgIDAwMDBAYEBAQEBAgGBgUGCQgKCgkICQkK"
    "DA8MCgsOCwkJDRENDg8QEBEQCgwSExIQEw8QEBD/wAALCAAIAAkBAREA/8QAFQABAQAAAAAAAAAAAAAA"
    "AAAAAAf/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/9oACAEBAAA/ALqP/9k="
)
GIF = b64decode("R0lGODlhCQAIAPAAAAD//wAAACH5BAAAAAAALAAAAAAJAAgAAAIHhI+py+2vCgA7")
WEBP = b64decode("UklGRjwAAABXRUJQVlA4IDAAAADQAQCdASoJAAgAAgA0JaACdLoB+AADsAD+8EXf/xu3GG/Bd/8jj+Rx/I4/+QyAAAA=")


def claude_image(data, media_type="image/png"):
    return dict(type="image", source=dict(type="base64", media_type=media_type, data=b64encode(data).decode()))


def jsonl(record):
    return (json.dumps(record) + "\n").encode()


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

    def test_claude_parallel_tool_images_are_served_for_their_own_result(self):
        one, two = png_data(2, 3), png_data(3, 4)
        calls = [dict(type="tool_use", id=ident, name="Read", input={}) for ident in ("one", "two")]
        results = [dict(type="tool_result", tool_use_id=ident, content=[claude_image(data)])
                   for ident, data in zip(("one", "two"), (one, two))]
        self.path.write_bytes(
            jsonl(dict(type="assistant", uuid="a", message={"content": calls})) +
            jsonl(dict(type="user", uuid="r", message={"content": results})))
        events, _, _, _ = self.read()
        finished = [row for name, row in events if name == "item" and row["tool"]["status"] == "completed"]
        for row, expected in zip(finished, (one, two)):
            self.assertEqual(row["imageCount"], 1)
            self.assertEqual(self.pane.image(row["images"][0]["id"], True), ("image/png", expected))
        self.assertEqual([row["id"] for row in finished], ["one", "two"])

    def test_claude_waiting_stream_syncs_its_first_message_without_reconnecting(self):
        with patch.object(self.resolver, "resolve", side_effect=WaitingForClaude("Send a message")):
            rows, cursor, announced, reason = self.read()
            self.assertEqual(rows, [("unsupported", {"reason": "Send a message", "waitingAgent": "claude"})])
            self.assertFalse(announced)
            self.assertEqual(self.read(cursor, reason=reason)[0], [])
        self.pane.checked = float("-inf")
        rows, _, announced, reason = self.read(cursor, reason=reason)
        self.assertEqual([name for name, _ in rows], ["hello", "reset", "item", "synced"])
        self.assertEqual(rows[0][1]["agent"], "claude")
        self.assertEqual(rows[2][1]["text"], "hello")
        self.assertTrue(announced)
        self.assertIsNone(reason)

    def test_codex_waiting_stream_becomes_live_without_reconnecting(self):
        with patch.object(self.resolver, "resolve", side_effect=WaitingForCodex("Send a message")):
            rows, cursor, announced, reason = self.read()
            self.assertEqual(rows, [("unsupported", {"reason": "Send a message", "waiting": True})])
            self.assertFalse(announced)
            self.assertEqual(self.read(cursor, reason=reason)[0], [])
        self.resolver.session = SessionFile("codex", "s1", self.path)
        self.pane.checked = float("-inf")
        rows, _, announced, reason = self.read(cursor, reason=reason)
        self.assertEqual([name for name, _ in rows], ["hello", "reset", "synced"])
        self.assertEqual(rows[0][1]["agent"], "codex")
        self.assertTrue(announced)
        self.assertIsNone(reason)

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

    def test_claude_replacements_keep_images_after_skipping_an_oversize_record(self):
        data = png_data(8, 6)
        with patch("chatfeed.parsers.MAX_LOG_LINE_BYTES", 512):
            self.path.write_bytes(b"x" * (300 * 1024) + b"\n" + line("u", [claude_image(data)]).encode())
            items, cursor, _, _ = self.read()
        item = items[2][1]
        self.assertEqual((item["text"], item["imageCount"]), ("", 1))
        self.assertNotIn(b64encode(data), sse("item", item))
        with self.path.open("ab") as log:
            log.write(jsonl(dict(type="system", subtype="turn_duration", durationMs=100)))
        updated = self.read(cursor, announced=True)[0][0][1]
        self.assertEqual(updated["images"], item["images"])
        self.assertEqual(updated["durationMs"], 100)
        self.assertEqual(self.pane.image(item["images"][0]["id"], True), ("image/png", data))

    @unittest.skipUnless(find_spec("PIL"), "Pillow is optional for thumbnails")
    def test_user_square_thumbnail_keeps_the_short_edge_sharp(self):
        original = png_data(700, 1200)
        self.path.write_text(line("u", [claude_image(original)]))
        ident = self.read()[0][2][1]["images"][0]["id"]
        self.assertEqual(unpack_from(">II", self.pane.image(ident, False)[1], 16), (299, 512))
        self.assertEqual(unpack_from(">II", self.pane.image(ident, False, square=True)[1], 16), (512, 512))
        self.assertEqual(self.pane.image(ident, True, square=True), ("image/png", original))

    def test_codex_only_reads_logged_inline_user_images(self):
        png = png_data(9, 8)
        uri = "data:image/png;base64," + b64encode(png).decode()
        self.path.write_bytes(b"".join(jsonl({"type": "event_msg", "payload": payload}) for payload in [
            {"type": "user_message", "message": "legacy", "images": ["/tmp/file", "https://other.test", uri],
             "local_images": ["/etc/passwd"]},
            {"type": "item_completed", "item": {"type": "UserMessage", "content": [
                {"type": "Image", "image_url": uri}, {"type": "Text", "text": "typed"}]}},
        ]))
        self.resolver.session = SessionFile("codex", "codex", self.path)
        rows = [row for event, row in self.read()[0] if event == "item"]
        self.assertEqual([(row["text"], row["imageCount"]) for row in rows], [("legacy", 1), ("typed", 1)])
        for row in rows:
            self.assertEqual(self.pane.image(row["images"][0]["id"], True), ("image/png", png))

    def test_pi_branch_replay_reissues_images_and_expires_old_ids(self):
        data = png_data(9, 8)
        block = dict(type="image", mimeType="image/png", data=b64encode(data).decode())

        def entry(ident, parent, content):
            return jsonl(dict(type="message", id=ident, parentId=parent, message=dict(role="user", content=content)))

        self.path.write_bytes(entry("a", None, [block]) + entry("b", "a", "first branch"))
        self.resolver.session = SessionFile("pi", "pi", self.path)
        events, cursor, _, _ = self.read()
        old = events[2][1]["images"][0]["id"]
        self.assertEqual(self.pane.image(old, True), ("image/png", data))
        with self.path.open("ab") as log:
            log.write(entry("c", "a", "second branch"))
        updated, _, _, _ = self.read(cursor, announced=True)
        self.assertEqual([row["id"] for event, row in updated if event == "item"], ["a", "c"])
        new = updated[2][1]["images"][0]["id"]
        self.assertNotEqual(old, new)
        self.assertIsNone(self.pane.image(old, True))
        self.assertEqual(self.pane.image(new, True), ("image/png", data))

    def test_image_caps_and_invalid_content(self):
        png = png_data(20, 20)
        invalid = claude_image(b"<html>not an image</html>")
        mismatched = claude_image(png, "image/jpeg")
        self.path.write_text(line("u", [invalid, mismatched]
                                  + [claude_image(png_data(width, 20)) for width in (20, 21, 22, 23)]))
        row = self.read()[0][2][1]
        self.assertEqual(row["imageCount"], 2)
        self.assertEqual([image["width"] for image in row["images"]], [20, 21])
        valid = row["images"][0]["id"]
        for original in (False, True):
            with patch("chatfeed.images.MAX_PIXELS", 399):
                self.assertIsNone(self.pane.image(valid, original))
            with patch("chatfeed.images.MAX_IMAGE_BYTES", len(png) - 1):
                self.assertIsNone(self.pane.image(valid, original))

    def test_dimensions_and_originals_for_supported_formats(self):
        pictures = {"image/jpeg": JPEG, "image/gif": GIF, "image/webp": WEBP, "image/png": png_data(9, 8)}
        self.path.write_text(line("u", [claude_image(data, mime) for mime, data in pictures.items()]))
        images = self.read()[0][2][1]["images"]
        self.assertEqual([(image["mediaType"], image["width"], image["height"]) for image in images],
                         [(mime, 9, 8) for mime in pictures])
        for image, (mime, data) in zip(images, pictures.items()):
            self.assertEqual(self.pane.image(image["id"], True), (mime, data))

    def test_jpeg_dimensions_after_large_metadata_are_checked_on_get(self):
        metadata = bytes(16 * 1024)
        jpeg = JPEG[:2] + b"\xff\xef" + pack(">H", len(metadata) + 2) + metadata + JPEG[2:]
        self.path.write_text(line("u", [claude_image(jpeg, "image/jpeg")]))
        image = self.read()[0][2][1]["images"][0]
        self.assertNotIn("width", image)
        self.assertNotIn("height", image)
        self.assertEqual(self.pane.image(image["id"], True), ("image/jpeg", jpeg))
        with patch("chatfeed.images.MAX_PIXELS", 71):
            self.assertIsNone(self.pane.image(image["id"], False))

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
            Server(("0.0.0.0", 0), Feed(FixedResolver()), {"owner"})


class HttpTest(unittest.TestCase):
    def test_server_imports_without_pillow(self):
        result = subprocess.run(
            [sys.executable, "-c", "import sys; sys.modules['PIL'] = None; import chatfeed.server"],
            cwd=Path(__file__).resolve().parents[1], capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_thumbnail_requests_serve_originals_when_pillow_is_unavailable(self):
        with TemporaryDirectory() as directory:
            path = Path(directory) / "test.jsonl"
            png = png_data(600, 400)
            path.write_text(line("user", [claude_image(JPEG, "image/jpeg"), claude_image(png)]))
            resolver = FixedResolver()
            resolver.session = SessionFile("claude", "same-log", path)
            with Server(("127.0.0.1", 0), Feed(resolver), {"owner"}) as server, \
                    patch("chatfeed.images.Image", None), patch("chatfeed.images.ImageOps", None):
                worker = Thread(target=server.serve_forever, daemon=True)
                worker.start()
                try:
                    chat = "/v1/panes/block%3Aone/chat"
                    with closing(http.client.HTTPConnection(*server.server_address, timeout=3)) as conn:
                        conn.request("GET", chat, headers={"Tailscale-User-Login": "owner"})
                        with conn.getresponse() as response:
                            for name in iter(response.readline, b""):
                                if name == b"event: item\n":
                                    images = json.loads(response.readline()[6:])["images"]
                                    break
                    for image, (mime, data) in zip(images, (("image/jpeg", JPEG), ("image/png", png))):
                        with closing(http.client.HTTPConnection(*server.server_address, timeout=3)) as conn:
                            conn.request("GET", chat + "/images/" + image["id"],
                                         headers={"Tailscale-User-Login": "owner"})
                            with conn.getresponse() as response:
                                self.assertEqual(
                                    (response.status, response.headers["Content-Type"], response.read()),
                                    (200, mime, data),
                                )
                finally:
                    server.shutdown()
                    worker.join()

    def test_images_are_pane_scoped_and_use_stream_auth(self):
        with TemporaryDirectory() as directory:
            path = Path(directory) / "test.jsonl"
            png = png_data(1024, 768)
            path.write_text(line("user", [dict(type="text", text="See this"),
                                         claude_image(JPEG, "image/jpeg"),
                                         claude_image(png)]))
            resolver = FixedResolver()
            resolver.session = SessionFile("claude", "same-log", path)
            with Server(("127.0.0.1", 0), Feed(resolver), {"owner"}) as server:
                worker = Thread(target=server.serve_forever, daemon=True)
                worker.start()

                def request(path, login="owner", stream=False):
                    with closing(http.client.HTTPConnection(*server.server_address, timeout=3)) as conn:
                        conn.request("GET", path, headers={"Tailscale-User-Login": login} if login else {})
                        with conn.getresponse() as response:
                            if stream:
                                for name in iter(response.readline, b""):
                                    if name == b"event: item\n":
                                        return response.readline()[6:]
                                self.fail("No item in chat stream")
                            return response.status, response.headers["Content-Type"], response.read()

                try:
                    chat = "/v1/panes/block%3Aone/chat"
                    other = "/v1/panes/block%3Atwo/chat"
                    frame = request(chat, stream=True)
                    self.assertNotIn(b64encode(JPEG), frame)
                    row = json.loads(frame)
                    self.assertEqual((row["text"], row["imageCount"]), ("See this", 2))
                    first, second = row["images"]
                    self.assertEqual((first["mediaType"], first["width"], first["height"]), ("image/jpeg", 9, 8))
                    self.assertNotEqual(first["id"], second["id"])
                    image = "/images/" + first["id"]
                    self.assertEqual(request(chat + image, login=None)[0], 403)
                    self.assertEqual(request(chat + image, login="other")[0], 403)
                    self.assertEqual(request(chat + "/images/%2e%2e%2Ftest.jsonl")[0], 404)
                    request(other, stream=True)  # Even two panes tailing the same log have distinct IDs.
                    self.assertEqual(request(other + image)[0], 404)
                    self.assertEqual(request(chat + image + "?original=1"), (200, "image/jpeg", JPEG))
                    png_url = chat + "/images/" + second["id"]
                    if find_spec("PIL") is None:
                        self.assertEqual(request(chat + image), (200, "image/jpeg", JPEG))
                        self.assertEqual(request(png_url), (200, "image/png", png))
                    else:
                        self.assertEqual(request(chat + image)[:2], (200, "image/png"))
                        status, media_type, body = request(png_url)
                        self.assertEqual((status, media_type), (200, "image/png"))
                        self.assertEqual(body[:8], b"\x89PNG\r\n\x1a\n")
                        self.assertEqual(unpack_from(">II", body, 16), (512, 384))
                    path.write_text(line("replacement", "no image"))
                    self.assertEqual(request(chat + image)[0], 404)
                finally:
                    server.shutdown()
                    worker.join()

    def test_usage_http_auth_and_cache(self):
        with patch("chatfeed.server.usage", return_value={"protocol": 1}) as collect, \
                Server(("127.0.0.1", 0), Feed(FixedResolver()), {"owner"}) as server:
            worker = Thread(target=server.serve_forever, daemon=True)
            worker.start()
            try:
                for path, headers, status in [
                    ("/v1/usage", {}, 403),
                    ("/v1/usage", {"Tailscale-User-Login": "owner"}, 200),
                    ("/v1/usage?refresh=1", {"Tailscale-User-Login": "owner"}, 200),
                ]:
                    with closing(http.client.HTTPConnection(*server.server_address, timeout=3)) as conn:
                        conn.request("GET", path, headers=headers)
                        with conn.getresponse() as response:
                            self.assertEqual(response.status, status)
                            if status == 200:
                                self.assertEqual(response.headers["Content-Type"], "application/json")
                                self.assertEqual(response.headers["Cache-Control"], "private, no-store")
                                self.assertEqual(json.load(response), {"protocol": 1})
                    if status == 403:
                        collect.assert_not_called()
                collect.assert_called_once_with()
            finally:
                server.shutdown()
                worker.join()

    def test_health_stream_auth_and_ping(self):
        resolver = FixedResolver()
        with Server(("127.0.0.1", 0), Feed(resolver), {"owner"}) as server:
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
