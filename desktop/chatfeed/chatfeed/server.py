"""HTTP transport and shared per-pane SSE history."""

import argparse
from collections import OrderedDict, deque
from contextlib import ExitStack, contextmanager
import errno
import fcntl
from hashlib import blake2b, sha256
import ipaddress
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import re
import selectors
import signal
import socket
from socketserver import TCPServer
import stat
from struct import Struct
import subprocess
from threading import BoundedSemaphore, Lock
import time
from urllib.parse import parse_qs, unquote, urlsplit

from .detail import DETAIL_KEYS, utf8_prefix
from .images import open_log, read_image
from .parsers import Parser
from .pi import TreeLimit
from .resolver import Resolver, Unsupported, WaitingForClaude, WaitingForCodex, run_json
from .usage import UsageCache, usage


VERSION = "0.4.27"
RESOLVE_INTERVAL = 2
PING_INTERVAL = 15
# Keep an unwatched pane this long, so a phone that comes back resumes instead of replaying it all.
PANE_IDLE = 60 * 60
MAX_EVENT_BYTES = 256 * 1024
MAX_IMAGE_REFS = 4096
# A replay can also include hello, reset and synced. Reserve room for all three.
MAX_HISTORY_BYTES = 4 * 1024 * 1024 - 3 * MAX_EVENT_BYTES


def short_metadata(text):
    if not isinstance(text, str):
        return text
    prefix, clipped = utf8_prefix(text, 512)
    return prefix + '…' + sha256(text.encode('utf-8', errors='backslashreplace')).hexdigest() if clipped else text


def sse(event, data):
    wire = encode_sse(event, data)
    if len(wire) <= MAX_EVENT_BYTES:
        return wire
    # Control messages contain only scalar metadata. Items are fitted before
    # entering the replay window, including when ASCII JSON escaping expands text.
    return encode_sse(event, {key: short_metadata(value) for key, value in data.items()})


def encode_sse(event, data):
    # ASCII escaping keeps every payload on one line, even with unusual log characters.
    payload = json.dumps(data, separators=(",", ":"))
    return f"event: {event}\ndata: {payload}\n\n".encode("utf-8")


def fit_item(row):
    # Shorten pathological IDs consistently, so replacements and turns still join.
    row = {key: value if key in ('text', 'tool') else short_metadata(value)
           for key, value in row.items()}
    if row['tool'] is not None:
        name = row['tool']['name']
        row['tool'] = {**row['tool'], 'name': short_metadata(name) if isinstance(name, str) else 'tool'}
    size = len(encode_sse('item', row))
    if size > MAX_EVENT_BYTES:
        prefix, clipped = utf8_prefix(row['text'], 8 * 1024)
        row['text'] = prefix + ('…' if clipped else '')
        size = len(encode_sse('item', row))
    if size > MAX_EVENT_BYTES and row['tool'] is not None:
        for key in DETAIL_KEYS:
            row['tool'].pop(key, None)
        size = len(encode_sse('item', row))
    return row, size


def parse_since(value):
    if not value:
        return None
    generation, sep, seq = value.partition(":")
    if sep and re.fullmatch(r"[0-9]{1,18}", generation) and re.fullmatch(r"[0-9]{1,18}", seq):
        return int(generation), int(seq)
    return None


def authorized(address, logins, allowed, insecure=False):
    try:
        loopback = ipaddress.ip_address(address).is_loopback
    except ValueError:
        return False
    return loopback and (insecure or (len(logins) == 1 and logins[0] in allowed))


def node_login(command=run_json):
    try:
        status = command(["tailscale", "status", "--json"])
        owner = str(status["Self"]["UserID"])
        login = status["User"][owner]["LoginName"]
        if isinstance(login, str) and login:
            return login
    except (OSError, ValueError, KeyError, TypeError, subprocess.SubprocessError):
        pass
    raise ValueError("Cannot find the local Tailscale node owner. Use --allow-login.")


_generation_lock = Lock()
_last_generation = 0


def next_generation():
    global _last_generation
    with _generation_lock:
        _last_generation = max(_last_generation + 1, time.time_ns() // 1000)
        return _last_generation


class Pane:
    def __init__(self, pane, resolver):
        self.pane = pane
        self.resolver = resolver
        self.lock = Lock()
        self.checked = float("-inf")
        self.reason = None
        self.waiting_agent = None
        self.session = None
        self.generation = None
        self.identity = None
        self.offset = 0
        self.anchor = b""
        self.parser = None
        self.history = deque()
        self.history_bytes = 0
        self.seq = 0
        self.carried_clear = False
        self.limited = None
        self.images = OrderedDict()
        self.image_key = os.urandom(16)
        self.streams = 0  # With idle_since, guarded by the feed's lock.
        self.idle_since = 0

    def start_generation(self):
        # An integer (xer keeps it as a Long) that a restarted service never repeats.
        self.generation = next_generation()
        self.history.clear()
        self.history_bytes = 0
        self.seq = 0
        self.carried_clear = False
        self.images.clear()

    def append(self, row):
        self.seq += 1
        row = {**row, 'seq': self.seq}
        refs = row.pop('_images', ())
        if refs:
            images = []
            for ref in refs:
                key = f"{self.generation}:{ref.offset}:{ref.index}:{ref.group or ''}:".encode(
                    "utf-8", errors="backslashreplace") + ref.digest
                ident = blake2b(key, key=self.image_key, digest_size=16).hexdigest()
                self.images[ident] = ref
                self.images.move_to_end(ident)
                if len(self.images) > MAX_IMAGE_REFS:
                    self.images.popitem(last=False)
                metadata = {"id": ident, "mediaType": ref.mime}
                if ref.size:
                    metadata.update(width=ref.size[0], height=ref.size[1])
                images.append(metadata)
            row["imageCount"] = len(images)
            row["images"] = images
        row, size = fit_item(row)
        while self.history and self.history_bytes + size > MAX_HISTORY_BYTES:
            _, expired_size = self.history.popleft()
            self.history_bytes -= expired_size
        self.history.append((row, size))
        self.history_bytes += size

    def switch_session(self, session):
        previous = self.session
        carried = None
        if previous and previous.agent == session.agent == "claude" and previous.session != session.session:
            # /clear can be flushed to the old log just before Rex resolves the new one.
            try:
                self.read_log()
            except OSError:
                pass
            last = self.history[-1][0] if self.history else None
            if last and last.get("noticeKind") == "context_cleared" and last["id"] in self.parser.items:
                carried = last
        self.session = session
        self.identity = None
        return carried

    def refresh(self, now):
        carried = None
        if now - self.checked >= RESOLVE_INTERVAL:
            self.checked = now
            try:
                session = self.resolver.resolve(self.pane)
            except (Unsupported, WaitingForClaude, WaitingForCodex) as exc:
                self.reason = str(exc)
                self.waiting_agent = {WaitingForClaude: "claude", WaitingForCodex: "codex"}.get(type(exc))
                self.session = None
                self.parser = None
                self.history.clear()
                self.history_bytes = 0
                self.images.clear()
                return
            if session != self.session:
                carried = self.switch_session(session)
            self.reason = None
            self.waiting_agent = None
        if self.session is None:
            return

        try:
            self.read_log(carried)
        except TreeLimit:
            self.session = self.parser = None
            self.reason = "Session tree exceeds the chat feed limit"
            self.history.clear()
            self.history_bytes = 0
            self.images.clear()
        except OSError:
            self.session = None
            self.reason = "Session log is unavailable"
            self.checked = float("-inf")

    def read_log(self, carried=None):
        with open_log(self.session.path) as source:
            info = os.fstat(source.fileno())
            if not stat.S_ISREG(info.st_mode):
                raise OSError("Session log is not a regular file")
            identity = info.st_dev, info.st_ino
            if self.limited == (self.session, identity) and info.st_size >= self.offset:
                raise TreeLimit
            same_file = self.identity == identity and info.st_size >= self.offset
            if same_file and self.anchor:
                source.seek(self.offset - len(self.anchor))
                same_file = source.read(len(self.anchor)) == self.anchor
            if not same_file:
                self.identity = identity
                self.offset = 0
                self.anchor = b""
                self.parser = Parser(self.session.agent)
                self.start_generation()
                if carried:
                    self.append(carried)
                    self.carried_clear = True

            source.seek(self.offset)
            remaining = info.st_size - self.offset
            while remaining:
                data = source.read(min(remaining, 256 * 1024))
                if not data:
                    break
                self.offset += len(data)
                self.anchor = (self.anchor + data)[-64:]
                remaining -= len(data)
                try:
                    for row in self.parser.iter_updates(data):
                        if row is None:
                            self.start_generation()
                            continue
                        if self.carried_clear:
                            self.carried_clear = False
                            if row.get("noticeKind") == "context_cleared":
                                continue
                        self.append(row)
                except TreeLimit:
                    self.limited = self.session, identity
                    raise

    def image(self, ident, original, square=False):
        with self.lock:
            self.refresh(time.monotonic())
            ref, session, identity = self.images.get(ident), self.session, self.identity
            if ref is None or session is None:
                return None
        return read_image(session.path, identity, session.agent, ref, original, square)

    def events(self, cursor, *, announced, previous_reason):
        """Return a consistent set of events and the next streaming cursor."""
        with self.lock:
            self.refresh(time.monotonic())
            if self.session is None:
                notice = {"reason": self.reason}
                if self.waiting_agent == "codex":
                    notice["waiting"] = True
                elif self.waiting_agent == "claude":
                    notice["waitingAgent"] = "claude"
                events = [] if notice == previous_reason else [("unsupported", notice)]
                return events, cursor, False, notice

            events = []
            size = self.seq
            floor = self.history[0][0]['seq'] - 1 if self.history else size
            generation = self.generation
            valid = cursor is not None and cursor[0] == generation and floor <= cursor[1] <= size
            if not announced or not valid:
                events.append(("hello", {"pane": self.pane, "agent": self.session.agent,
                                         "session": self.session.session, "generation": generation}))
            if not valid:
                events.append(("reset", {"generation": generation}))
            start = cursor[1] if valid else floor
            if start < size:
                events.extend(("item", row) for row, _ in self.history if row['seq'] > start)
            if not announced or not valid:
                events.append(("synced", {"generation": generation, "seq": size}))
            return events, (generation, size), True, None


class Feed:
    def __init__(self, resolver):
        self.resolver = resolver
        self.panes = {}
        self.lock = Lock()
        self.image_slots = BoundedSemaphore(4)
        self.usage_cache = UsageCache(usage)

    @contextmanager
    def streaming(self, pane):
        with self.lock:
            if pane not in self.panes:
                self.panes[pane] = Pane(pane, self.resolver)
            target = self.panes[pane]
            target.streams += 1
        try:
            yield target
        finally:
            with self.lock:
                target.streams -= 1
                target.idle_since = time.monotonic()

    def expire(self):
        """Forget the history of panes that nobody has streamed for a while."""
        limit = time.monotonic() - PANE_IDLE
        with self.lock:
            for ident in [ident for ident, pane in self.panes.items()
                          if not pane.streams and pane.idle_since <= limit]:
                del self.panes[ident]


class Listener(ThreadingHTTPServer):
    def get_request(self):
        try:
            return super().get_request()
        except OSError as exc:
            if exc.errno in (errno.EMFILE, errno.ENFILE):
                # The pending connection keeps the listener readable until accept succeeds.
                time.sleep(0.1)
            raise


class Server(Listener):
    def __init__(self, address, feed, allowed, insecure=False):
        ip = ipaddress.ip_address(address[0])
        if not ip.is_loopback:
            raise ValueError("Chat feed must listen on a loopback address")
        if ip.version == 6:
            self.address_family = socket.AF_INET6
        self.feed = feed
        self.allowed = frozenset(allowed)
        self.insecure = insecure
        super().__init__(address, Handler)

    def authorized(self, handler):
        return authorized(handler.client_address[0], handler.headers.get_all("Tailscale-User-Login", []),
                          self.allowed, self.insecure)


class UnixServer(Listener):
    address_family = socket.AF_UNIX
    server_bind = TCPServer.server_bind  # HTTPServer expects a host and port here.
    peercred = Struct("iII")  # Linux struct ucred: pid, uid, gid.

    def authorized(self, handler):
        try:
            creds = handler.connection.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, self.peercred.size)
            return self.peercred.unpack(creds)[1] == os.geteuid()
        except OSError:
            return False


@contextmanager
def socket_directory(path):
    # Serialize stale removal, bind/listen, and cleanup with other feed instances.
    fd = os.open(path.parent, os.O_RDONLY | os.O_DIRECTORY)
    try:
        fcntl.flock(fd, fcntl.LOCK_EX)
        yield
    finally:
        os.close(fd)


@contextmanager
def unix_listener(path, feed):
    with UnixServer(str(path), Handler, bind_and_activate=False) as server:
        server.feed = feed
        identity = None
        try:
            with socket_directory(path):
                try:
                    existing = path.lstat()
                except FileNotFoundError:
                    pass
                else:
                    if not stat.S_ISSOCK(existing.st_mode):
                        raise ValueError(f"{path} is not a socket")
                    with socket.socket(socket.AF_UNIX) as probe:
                        probe.settimeout(1)
                        try:
                            probe.connect(str(path))
                        except ConnectionRefusedError:
                            path.unlink()
                        else:
                            raise ValueError(f"{path} already has a listener")
                mask = os.umask(0o177)
                try:
                    server.server_bind()
                finally:
                    os.umask(mask)
                identity = path.lstat()
                server.server_activate()
            yield server
        finally:
            if identity is not None:
                try:
                    with socket_directory(path):
                        if os.path.samestat(identity, path.lstat()):
                            path.unlink()
                except FileNotFoundError:
                    pass


class Handler(BaseHTTPRequestHandler):
    timeout = 10  # Bound idle reads of the request line and headers before authentication.

    def address_string(self):
        return "unix" if self.server.address_family == socket.AF_UNIX else super().address_string()

    def do_GET(self):
        if not self.server.authorized(self):
            self.send_error(403)
            return
        try:
            url = urlsplit(self.path)
        except ValueError:
            self.send_error(400)
            return
        if url.path in ("/v1/health", "/v1/usage"):
            is_usage = url.path == "/v1/usage"
            if is_usage:
                data = self.server.feed.usage_cache.get(refresh=parse_qs(url.query).get("refresh") == ["1"])
            else:
                data = {"ok": True, "version": VERSION, "protocol": 1}
            body = json.dumps(data).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            if is_usage:
                self.send_header("Cache-Control", "private, no-store")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        match = re.fullmatch(r"/v1/panes/([^/]+)/chat(?:/images/([a-f0-9]{32}))?", url.path)
        pane = unquote(match[1]) if match else ""
        if not re.fullmatch(r"block:[A-Za-z0-9_-]+", pane):
            self.send_error(404)
            return
        query = parse_qs(url.query)
        if match[2]:
            try:
                self.image(pane, match[2], query.get("original") == ["1"], query.get("square") == ["1"])
            except (ConnectionError, TimeoutError):
                pass
            return
        since = query.get("since", ())
        cursor = parse_since(since[0]) if len(since) == 1 else None
        try:
            with self.server.feed.streaming(pane) as target:
                self.stream(target, cursor)
        except (ConnectionError, TimeoutError):
            pass

    def image(self, pane, ident, original, square=False):
        # Image IDs can only have been issued by an existing chat stream in this pane.
        feed = self.server.feed
        with feed.lock:
            target = feed.panes.get(pane)
        if target is None:
            self.send_error(404)
            return
        if not feed.image_slots.acquire(blocking=False):
            self.send_error(503)
            return
        try:
            image = target.image(ident, original, square)
            if image is None:
                self.send_error(404)
                return
            content_type, body = image
            self.connection.settimeout(10)
            self.send_response(200)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "private, no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            self.wfile.write(body)
        finally:
            feed.image_slots.release()

    def stream(self, pane, cursor):
        self.connection.settimeout(10)
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("Connection", "close")
        self.end_headers()

        announced, previous_reason = False, None
        ping = time.monotonic() + PING_INTERVAL
        while True:
            events, cursor, announced, previous_reason = pane.events(
                cursor, announced=announced, previous_reason=previous_reason)
            for event, data in events:
                self.wfile.write(sse(event, data))
            now = time.monotonic()
            if now >= ping:
                self.wfile.write(b": ping\n\n")
                ping = now + PING_INTERVAL
            self.wfile.flush()
            time.sleep(0.25)


def listen_address(value):
    try:
        host, port = value.rsplit(":", 1)
        ip = ipaddress.ip_address(host.removeprefix("[").removesuffix("]"))
        port = int(port)
        if ip.is_loopback and 0 < port < 65536:
            return str(ip), port
    except ValueError:
        pass
    raise argparse.ArgumentTypeError("expected a loopback IP and port (e.g. 127.0.0.1:8790)")


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--socket", type=Path, help="Unix socket path (default: ~/.local/state/xer/chatfeed.sock)")
    cli.add_argument("--listen", type=listen_address, help="also listen on a loopback IP and port")
    cli.add_argument("--allow-login", action="append", help="allow this Tailscale login (repeatable)")
    cli.add_argument("--insecure-no-auth", action="store_true", help="skip login checks for local tests")
    cli.add_argument("--rex", default="rex", help="path to Rex (default: rex on PATH)")
    args = cli.parse_args()
    stopping = False

    def stop(*_):
        nonlocal stopping
        stopping = True

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    try:
        directory = Path.home() / ".local/state/xer"
        path = args.socket.expanduser() if args.socket else directory / "chatfeed.sock"
        if path.parent == directory:
            directory.mkdir(mode=0o700, parents=True, exist_ok=True)
            directory.chmod(0o700)
        feed = Feed(Resolver(args.rex))
        with ExitStack() as stack, selectors.DefaultSelector() as ready:
            unix = stack.enter_context(unix_listener(path, feed))
            ready.register(unix, selectors.EVENT_READ, unix)
            if args.listen and not stopping:
                allowed = args.allow_login or ([] if args.insecure_no_auth else [node_login()])
                tcp = stack.enter_context(Server(args.listen, feed, allowed, args.insecure_no_auth))
                ready.register(tcp, selectors.EVENT_READ, tcp)
            while not stopping:
                for key, _ in ready.select(0.25):
                    if not stopping:
                        key.data.handle_request()
                feed.expire()
    except (OSError, ValueError) as exc:
        cli.exit(1, f"{cli.prog}: {exc}\n")
