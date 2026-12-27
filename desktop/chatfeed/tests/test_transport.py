from contextlib import ExitStack, closing, contextmanager
import errno
import http.client
import json
import os
from pathlib import Path
import signal
import socket
import stat
import subprocess
import sys
from tempfile import TemporaryDirectory
from threading import Thread
import time
import unittest
from unittest.mock import patch

from chatfeed.resolver import SessionFile
from chatfeed.server import Feed, Handler, Server, UnixServer, unix_listener
from tests.test_server import FixedResolver, line


ENTRY = Path(__file__).resolve().parents[1] / "xer-chatfeed"
OWNER = {"Tailscale-User-Login": "owner"}


class UnixConnection(http.client.HTTPConnection):
    def __init__(self, path):
        super().__init__("localhost", timeout=1)
        self.path = path

    def connect(self):
        self.sock = socket.socket(socket.AF_UNIX)
        self.sock.settimeout(self.timeout)
        self.sock.connect(str(self.path))


def request(target, path="/v1/health", headers=None):
    if isinstance(target, Path):
        conn = UnixConnection(target)
    else:
        conn = http.client.HTTPConnection(*target, timeout=1)
    with closing(conn):
        conn.request("GET", path, headers=headers or {})
        with conn.getresponse() as response:
            return response.status, json.load(response) if response.status == 200 else None


@contextmanager
def serving(server):
    thread = Thread(target=server.serve_forever, kwargs={"poll_interval": 0.02}, daemon=True)
    thread.start()
    try:
        yield
    finally:
        server.shutdown()
        thread.join()


class TransportTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.home = Path(directory.name)
        self.path = self.home / "feed.sock"
        self.default = self.home / ".local/state/xer/chatfeed.sock"
        self.tailscale_calls = self.home / "tailscale-called"
        stub = self.home / "tailscale"
        stub.write_text('#!/bin/sh\nprintf "%s\\n" "$*" >> "$HOME/tailscale-called"\n'
                        "printf '%s\\n' '{\"Self\":{\"UserID\":1},\"User\":{\"1\":{\"LoginName\":\"owner\"}}}'\n")
        stub.chmod(0o755)
        self.env = dict(os.environ, HOME=str(self.home), PATH=f"{self.home}:{os.environ['PATH']}")

    def command(self, *args):
        return [sys.executable, "-B", str(ENTRY), *map(str, args)]

    @contextmanager
    def process(self, *args):
        with subprocess.Popen(self.command(*args), env=self.env, umask=0, stderr=subprocess.PIPE) as proc:
            try:
                yield proc
            finally:
                if proc.poll() is None:
                    proc.terminate()
                    try:
                        proc.wait(timeout=3)
                    except subprocess.TimeoutExpired:
                        proc.kill()

    def wait_health(self, proc, target, headers=None):
        until = time.monotonic() + 3
        while time.monotonic() < until:
            if proc.poll() is not None:
                self.fail(proc.stderr.read().decode())
            try:
                result = request(target, headers=headers)
                if result[0] == 200:
                    return result[1]
            except (OSError, http.client.HTTPException):
                pass
            time.sleep(0.02)
        self.fail(f"No health response from {target}")

    def test_default_modes_without_tailscale_and_sigterm(self):
        self.default.parent.mkdir(parents=True, mode=0o755)
        with self.process() as proc:
            health = self.wait_health(proc, self.default)
            self.assertEqual((health["ok"], health["protocol"]), (True, 1))
            self.assertEqual(stat.S_IMODE(self.default.parent.stat().st_mode), 0o700)
            self.assertEqual(stat.S_IMODE(self.default.stat().st_mode), 0o600)
            self.assertFalse(self.tailscale_calls.exists())
            proc.send_signal(signal.SIGTERM)
            self.assertEqual(proc.wait(timeout=3), 0)
        self.assertFalse(self.default.exists())

    def test_socket_mode_is_private_at_bind(self):
        bind = UnixServer.server_bind

        def check_at_bind(server):
            bind(server)
            self.assertEqual(stat.S_IMODE(self.path.stat().st_mode), 0o600)

        with patch.object(UnixServer, "server_bind", check_at_bind), unix_listener(self.path, Feed(FixedResolver())):
            pass

    def test_stale_socket_replaced_and_sigint_removes_it(self):
        with socket.socket(socket.AF_UNIX) as stale:
            stale.bind(str(self.path))
        with self.process("--socket", self.path) as proc:
            self.wait_health(proc, self.path)
            proc.send_signal(signal.SIGINT)
            self.assertEqual(proc.wait(timeout=3), 0)
        self.assertFalse(self.path.exists())

    def test_live_socket_left_alone(self):
        with self.process("--socket", self.path) as proc:
            self.wait_health(proc, self.path)
            result = subprocess.run(self.command("--socket", self.path), env=self.env, capture_output=True, timeout=3)
            self.assertEqual(result.returncode, 1)
            self.assertIn(b"already has a listener", result.stderr)
            self.assertEqual(request(self.path)[0], 200)

    def test_non_socket_and_symlink_left_alone(self):
        for symlink in (False, True):
            with self.subTest(symlink=symlink):
                if symlink:
                    self.path.symlink_to("missing")
                else:
                    self.path.write_text("keep me")
                result = subprocess.run(self.command("--socket", self.path), env=self.env, capture_output=True, timeout=3)
                self.assertEqual(result.returncode, 1)
                self.assertIn(b"is not a socket", result.stderr)
                if symlink:
                    self.assertEqual(self.path.readlink(), Path("missing"))
                else:
                    self.assertEqual(self.path.read_text(), "keep me")
                self.path.unlink()

    def test_shutdown_does_not_remove_successor(self):
        with self.process("--socket", self.path) as first:
            self.wait_health(first, self.path)
            self.path.unlink()
            with self.process("--socket", self.path) as successor:
                self.wait_health(successor, self.path)
                first.terminate()
                self.assertEqual(first.wait(timeout=3), 0)
                self.assertEqual(request(self.path)[0], 200)

    def test_unix_checks_kernel_uid_and_ignores_login_header(self):
        with unix_listener(self.path, Feed(FixedResolver())) as server, serving(server):
            self.assertEqual(request(self.path)[0], 200)
            self.assertEqual(request(self.path, headers={"Tailscale-User-Login": "other"})[0], 200)
            # Leave the client and kernel credentials intact; make the service expect a different uid.
            with patch("chatfeed.server.os.geteuid", return_value=os.geteuid() + 1):
                self.assertEqual(request(self.path, headers=OWNER)[0], 403)

    def test_cli_serves_both_and_tcp_requires_tailscale_login(self):
        with socket.socket() as reservation:
            reservation.bind(("127.0.0.1", 0))
            target = reservation.getsockname()
        with self.process("--socket", self.path, "--listen", f"127.0.0.1:{target[1]}") as proc:
            self.assertEqual(self.wait_health(proc, self.path), self.wait_health(proc, target, OWNER))
            self.assertEqual(self.tailscale_calls.read_text(), "status --json\n")
            self.assertEqual(request(target)[0], 403)
            self.assertEqual(request(target, headers={"Tailscale-User-Login": "other"})[0], 403)
            with closing(http.client.HTTPConnection(*target, timeout=1)) as conn:
                conn.putrequest("GET", "/v1/health")
                conn.putheader("Tailscale-User-Login", "owner")
                conn.putheader("Tailscale-User-Login", "owner")
                conn.endheaders()
                with conn.getresponse() as response:
                    self.assertEqual(response.status, 403)

    def test_idle_tcp_request_line_and_headers_expire_without_interrupting_sse(self):
        feed = Feed(FixedResolver())
        with ExitStack() as stack:
            stack.enter_context(patch.object(Handler, "timeout", Handler.timeout / 100))
            stack.enter_context(patch("chatfeed.server.PING_INTERVAL", 0.01))
            unix = stack.enter_context(unix_listener(self.path, feed))
            tcp = stack.enter_context(Server(("127.0.0.1", 0), feed, {"owner"}))
            stack.enter_context(serving(unix))
            stack.enter_context(serving(tcp))
            target = tcp.server_address
            idle = stack.enter_context(socket.create_connection(target, timeout=1))
            partial = stack.enter_context(socket.create_connection(target, timeout=1))
            partial.sendall(b"GET /v1/health HTTP/1.1\r\nHost: localhost\r\n")
            conn = stack.enter_context(closing(http.client.HTTPConnection(*target, timeout=1)))
            conn.request("GET", "/v1/panes/block%3Aone/chat", headers=OWNER)
            response = stack.enter_context(conn.getresponse())
            self.assertEqual(response.status, 200)
            self.assertEqual(response.readline(), b"event: unsupported\n")
            self.assertTrue(response.readline().startswith(b"data:"))
            self.assertEqual(response.readline(), b"\n")
            self.assertEqual(idle.recv(1), b"")
            self.assertEqual(partial.recv(1), b"")
            self.assertEqual(request(self.path)[0], 200)
            for _ in range(3):
                self.assertEqual(response.readline(), b": ping\n")
                self.assertEqual(response.readline(), b"\n")

    def test_unwatched_pane_is_forgotten_after_a_while(self):
        feed = Feed(FixedResolver())
        with patch("chatfeed.server.time.monotonic", lambda: clock), patch("chatfeed.server.PANE_IDLE", 100):
            clock = 1000
            with feed.streaming("block:one") as pane, feed.streaming("block:one") as again:
                self.assertIs(pane, again)
                clock += 1000
                feed.expire()
                self.assertIs(feed.panes["block:one"], pane)
            clock += 99
            feed.expire()
            with feed.streaming("block:one") as resumed:
                self.assertIs(resumed, pane)
            clock += 99
            feed.expire()
            self.assertIn("block:one", feed.panes)
            clock += 1
            feed.expire()
            self.assertEqual(feed.panes, {})

    def test_closed_stream_leaves_its_pane_idle(self):
        feed = Feed(FixedResolver())
        with patch("chatfeed.server.PING_INTERVAL", 0.01), unix_listener(self.path, feed) as server, serving(server):
            with closing(UnixConnection(self.path)) as conn:
                conn.request("GET", "/v1/panes/block%3Aone/chat")
                with conn.getresponse() as response:
                    self.assertEqual(response.readline(), b"event: unsupported\n")
                    self.assertEqual(feed.panes["block:one"].streams, 1)
            deadline = time.monotonic() + 5
            while feed.panes["block:one"].streams and time.monotonic() < deadline:
                time.sleep(0.02)
            self.assertEqual(feed.panes["block:one"].streams, 0)

    def test_accept_backs_off_on_descriptor_exhaustion_then_recovers(self):
        accept = socket.socket.accept
        attempts = []
        errors = iter((errno.EMFILE, errno.ENFILE))

        with Server(("127.0.0.1", 0), Feed(FixedResolver()), {"owner"}) as tcp:
            def pressured(sock):
                if sock is tcp.socket:
                    attempts.append(time.monotonic())
                    error = next(errors, None)
                    if error is not None:
                        raise OSError(error, os.strerror(error))
                return accept(sock)

            with patch.object(socket.socket, "accept", pressured), serving(tcp):
                self.assertEqual(request(tcp.server_address, headers=OWNER)[0], 200)
            self.assertEqual(len(attempts), 3)
            for first, second in zip(attempts, attempts[1:]):
                self.assertGreaterEqual(second - first, 0.08)

    def test_tcp_can_resume_unix_pane_and_reuses_usage_cache(self):
        log = self.home / "chat.jsonl"
        log.write_text(line("hello", "from both listeners"))
        resolver = FixedResolver()
        resolver.session = SessionFile("claude", "session", log)
        with ExitStack() as stack:
            usage = stack.enter_context(patch("chatfeed.server.usage", return_value={"protocol": 1}))
            feed = Feed(resolver)
            unix = stack.enter_context(unix_listener(self.path, feed))
            tcp = stack.enter_context(Server(("127.0.0.1", 0), feed, {"owner"}))
            stack.enter_context(serving(unix))
            stack.enter_context(serving(tcp))
            self.assertEqual(request(self.path, "/v1/usage"), (200, {"protocol": 1}))
            self.assertEqual(request(tcp.server_address, "/v1/usage", OWNER), (200, {"protocol": 1}))
            usage.assert_called_once_with()

            chat = "/v1/panes/block%3Aone/chat"
            with closing(UnixConnection(self.path)) as conn:
                conn.request("GET", chat)
                with conn.getresponse() as response:
                    self.assertEqual(response.status, 200)
                    for event in iter(response.readline, b""):
                        if event == b"event: synced\n":
                            cursor = json.loads(response.readline()[6:])
                            break
                    else:
                        self.fail("Unix stream did not sync")
            with closing(http.client.HTTPConnection(*tcp.server_address, timeout=1)) as conn:
                conn.request("GET", f"{chat}?since={cursor['generation']}:{cursor['seq']}", headers=OWNER)
                with conn.getresponse() as response:
                    self.assertEqual(response.status, 200)
                    self.assertEqual(response.readline(), b"event: hello\n")
                    self.assertEqual(json.loads(response.readline()[6:])["generation"], cursor["generation"])
                    self.assertEqual(response.readline(), b"\n")
                    self.assertEqual(response.readline(), b"event: synced\n")
                    self.assertEqual(json.loads(response.readline()[6:]), cursor)
