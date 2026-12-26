#!/usr/bin/env python3
"""Exercise Kotlin HTTP and SSE over the live Rex Unix listener using disposable local sockets."""

import json
import os
from pathlib import Path
import socketserver
import subprocess
import tempfile
import threading
import time


class ThreadedUnix(socketserver.ThreadingUnixStreamServer):
    daemon_threads = True


class Feed(socketserver.StreamRequestHandler):
    def handle(self):
        request = self.rfile.readline().split()
        while self.rfile.readline().rstrip(b"\r\n"):
            pass
        if len(request) < 2:
            return
        if request[1] == b"/v1/health":
            body = b'{"ok":true,"version":"probe","protocol":1}'
            self.wfile.write(b"HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: "
                             + str(len(body)).encode() + b"\r\n\r\n" + body)
        elif request[1] == b"/v1/panes/probe/chat":
            self.wfile.write(b"HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n"
                             b"Connection: close\r\n\r\ndata: first\n\n")
            self.wfile.flush()
            time.sleep(0.9)
            self.wfile.write(b"data: second\n\n")


def main():
    info = json.loads(subprocess.check_output(["rex", "whoami", "--json"], text=True))
    session = info.get("session_id") or os.environ.get("XER_REX_PROBE_SESSION")
    if not info["endpoint"].startswith("unix://") or not session:
        raise SystemExit("Run from a Rex pane on the local Unix server, or supply XER_REX_PROBE_SESSION.")

    root = Path(__file__).resolve().parents[4]
    with tempfile.TemporaryDirectory(prefix="xer-tunnel-", dir="/tmp") as tmp:
        feed_path = os.path.join(tmp, "feed.sock")
        with ThreadedUnix(feed_path, Feed) as feed:
            threading.Thread(target=feed.serve_forever, daemon=True).start()
            try:
                env = dict(os.environ, XER_REX_PROBE_CONTROL_SOCKET=info["endpoint"].removeprefix("unix://"),
                           XER_REX_PROBE_SESSION=session, XER_REX_PROBE_SOCKET=feed_path)
                result = subprocess.run(
                    ["./gradlew", ":app:testDebugUnitTest", "--tests", "*LiveChatTunnelTest", "--info"],
                    cwd=root, env=env, check=False,
                )
                return result.returncode
            finally:
                feed.shutdown()
                # Recover the test block if the JVM stopped before completing its own cleanup.
                blocks = json.loads(subprocess.check_output(
                    ["rex", "api", "call", "session.list_blocks", json.dumps({"session_id": session})],
                    text=True,
                ))
                for block in blocks.get("blocks") or []:
                    if (block.get("flavor") != "com.superlogical.tunnel.dial" or block.get("placement") != "detached"
                            or not block.get("label", "").startswith("xer chat ")):
                        continue
                    args = {"session_id": session, "block_id": block["block_id"]}
                    data = json.loads(subprocess.check_output(
                        ["rex", "api", "call", "com.superlogical.tunnel.info", json.dumps(dict(args, args={}))],
                        text=True,
                    ))
                    if data.get("requested_path") == feed_path:
                        subprocess.run(["rex", "api", "call", "block.close", json.dumps(args)], check=True)


if __name__ == "__main__":
    raise SystemExit(main())
