#!/bin/sh

main() {
    umask 022
    case $#:${1-} in
        0:|1:--uninstall) ;;
        *) printf '%s\n' 'Usage: sh install.sh [--uninstall]' >&2; return 1 ;;
    esac
    source_dir=
    # A shell reading from stdin is not an explicit checkout install.
    case $0 in
        install.sh) source_dir=./chatfeed ;;
        */install.sh) source_dir=${0%/*}/chatfeed ;;
    esac
    if [ -n "$source_dir" ] && [ -f "$0" ] && [ -f "$source_dir/xer-chatfeed" ]; then
        case $source_dir in
            /*) ;;
            *)
                cwd=$(pwd -P) || { printf '%s\n' 'Run the installer from an accessible directory.' >&2; return 1; }
                source_dir=$cwd/$source_dir
                ;;
        esac
    else
        source_dir=
    fi

    # Do not resolve tools or imports relative to where the installer was launched.
    search=${PATH-}
    safe_path=
    while [ -n "$search" ]; do
        dir=${search%%:*}
        case $dir in
            /*) safe_path=${safe_path:+$safe_path:}$dir ;;
        esac
        case $search in
            *:*) search=${search#*:} ;;
            *) break ;;
        esac
    done
    PATH=${safe_path:-/usr/bin:/bin}
    export PATH
    unset PYTHONPATH PYTHONHOME
    cd / || return 1

    if [ "$(uname -s)" != Linux ] || [ ! -d /proc/self ]; then
        printf '%s\n' 'Run this on the Linux computer running Rex; the feed needs /proc.' >&2
        return 1
    fi
    uid=$(id -u)
    if [ "$uid" = 0 ] && [ "${SUDO_UID:-0}" != 0 ]; then
        printf '%s\n' 'Run this as the user who runs Rex, without sudo.' >&2
        return 1
    fi
    if [ -z "${XDG_RUNTIME_DIR-}" ] && [ -d "/run/user/$uid" ]; then
        export XDG_RUNTIME_DIR="/run/user/$uid"
    fi
    unit_dir=${XDG_CONFIG_HOME:-"$HOME/.config"}/systemd/user
    unit=$unit_dir/xer-chatfeed.service
    socket_home=$HOME
    if ! systemctl --user show-environment >/dev/null 2>&1; then
        if [ -f "$unit" ]; then
            printf '%s\n' 'Sign in to a Linux desktop with a systemd user session, then run this again.' >&2
            return 1
        fi
        # Without a user session, run the feed as a plain background process. Rex looks for the
        # socket under the account's home directory, which HOME can differ from.
        unit_dir=
        account=$(getent passwd "$uid" 2>/dev/null) || account=
        account=${account%:*}
        socket_home=${account##*:}
        socket_home=${socket_home:-$HOME}
    fi
    if [ "${1-}" = --uninstall ] && [ -n "$unit_dir" ]; then
        if {
            { [ ! -f "$unit" ] || systemctl --user disable --now xer-chatfeed.service; } &&
                rm -f "$unit" "$HOME/.local/bin/xer-chatfeed" &&
                rm -rf "$HOME/.local/lib/xer-chatfeed" &&
                systemctl --user daemon-reload
        } >/dev/null 2>&1; then
            printf '%s\n' 'xer chat feed uninstalled.'
            return 0
        fi
        printf '%s\n' 'Before retrying uninstall, run: systemctl --user status xer-chatfeed.service' >&2
        return 1
    fi
    if [ "${1-}" = --uninstall ]; then
        rex=
    elif ! rex=$(command -v rex) || [ ! -x "$rex" ]; then
        printf '%s\n' 'Install Rex and make sure rex is on your PATH, then run this again.' >&2
        return 1
    fi
    if [ "$uid" = 0 ] && [ -n "$rex" ] && ! "$rex" --autostart=false server status >/dev/null 2>&1; then
        printf '%s\n' 'Rex is not running as root. Run this as the user who runs Rex.' >&2
        return 1
    fi
    if ! python3 -I -c 'import sys; sys.exit(sys.version_info < (3, 9))' >/dev/null 2>&1; then
        printf '%s\n' 'Install Python 3.9 or newer, then run this again.' >&2
        return 1
    fi
    python3 -I - "$source_dir" "$rex" "$unit_dir" "$socket_home" <<'PY'
from contextlib import ExitStack
import http.client
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import signal
import socket
import struct
import subprocess
import sys
import tempfile
import time

NAME = "xer-chatfeed"
UNIT = NAME + ".service"
MARK = "# Supports the Rex Unix socket"
ARCHIVE = "https://codeload.github.com/bradhjjo/xer/tar.gz/refs/heads/main"
SYSTEMCTL = ["systemctl", "--user"]
CHECK_LOG = "Check `journalctl --user -u xer-chatfeed.service -n 30` before retrying."


def quiet(*args):
    return subprocess.run(args, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0


def systemctl(*args):
    return quiet(*SYSTEMCTL, *args)


def systemd_quote(value):
    value = (value.replace('\\', '\\\\').replace('"', '\\"').replace('%', '%%').replace('$', '$$')
             .replace('\n', '\\n').replace('\r', '\\r').replace('\t', '\\t'))
    return '"' + value + '"'


def migrate(text, rex, legacy):
    def exec_start(match):
        command = match[2]
        logical = re.sub(r"\\\n(?:[ \t]*[#;][^\n]*\n)*", " ", command)
        args = shlex.split(logical)[1:]
        if not logical.strip():  # A drop-in can reset ExecStart before setting it again.
            return match[0]
        options = {arg.split("=", 1)[0] for arg in args}
        extra = ""
        if legacy and "--listen" not in options:
            extra += " --listen 127.0.0.1:8790"
        if "--rex" not in options:
            extra += " --rex " + systemd_quote(rex)
        return match[0] + extra

    return re.sub(r"^([ \t]*ExecStart[ \t]*=[ \t]*)((?:[^\n]*\\\n(?:[ \t]*[#;][^\n]*\n)*)*[^\n]*)",
                  exec_start, text, flags=re.M)


def healthy(path):
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        try:
            with socket.socket(socket.AF_UNIX) as conn:
                conn.settimeout(0.5)
                conn.connect(str(path))
                conn.sendall(b"GET /v1/health HTTP/1.0\r\n\r\n")
                with http.client.HTTPResponse(conn) as response:
                    response.begin()
                    if response.status == 200:
                        data = json.loads(response.read(4096))
                        if isinstance(data, dict) and data.get("ok") is True and data.get("protocol") == 1:
                            return True
        except (OSError, http.client.HTTPException, ValueError):
            pass
        time.sleep(0.1)
    return False


def feed_process(path):
    """The PID and command of the feed listening on the socket, or None."""
    try:
        with socket.socket(socket.AF_UNIX) as conn:
            conn.settimeout(1)
            conn.connect(str(path))
            pid, _, _ = struct.unpack("iII", conn.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))
        command = [os.fsdecode(arg) for arg in Path(f"/proc/{pid}/cmdline").read_bytes().split(b"\0")[:-1]]
    except OSError:
        return None
    return (pid, command) if any(os.path.basename(arg) == NAME for arg in command[:3]) else None


def stop_feed(path):
    running = feed_process(path)
    if running is None:
        return None
    pid, command = running
    os.kill(pid, signal.SIGTERM)
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        current = feed_process(path)
        if current is None or current[0] != pid:
            return command
        time.sleep(0.05)
    raise RuntimeError("The running chat feed did not stop; retry the install command.")


def start_feed(command, path):
    path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    path.parent.chmod(0o700)
    # The feed outlives the pane it was installed from.
    env = {key: value for key, value in os.environ.items() if key not in ("REX_BLOCK", "REX_CLIENT", "REX_SESSION")}
    with open(path.with_name("chatfeed.log"), "wb") as log:
        return subprocess.Popen(command, stdin=subprocess.DEVNULL, stdout=log, stderr=log, cwd="/", env=env,
                                start_new_session=True)


def remove(path):
    if path.is_dir() and not path.is_symlink():
        shutil.rmtree(path)
    else:
        path.unlink(missing_ok=True)


def install(source, rex, unit_dir, socket_path):
    os.umask(0o022)
    home = Path.home()
    lib = home / ".local/lib" / NAME
    link = home / ".local/bin" / NAME
    unit = unit_dir / UNIT if unit_dir else None

    with ExitStack() as stack:
        def staging(parent):
            parent.mkdir(parents=True, exist_ok=True)
            return Path(stack.enter_context(tempfile.TemporaryDirectory(prefix=".xer-chatfeed-", dir=parent)))

        workspace = staging(lib.parent)
        if source is None:
            archive = workspace / "source.tgz"
            if not quiet("curl", "-fsSL", ARCHIVE, "-o", str(archive)):
                raise RuntimeError("Could not download xer; check curl and your network, then retry.")
            source = workspace / "xer-main/desktop/chatfeed"
            if not quiet("tar", "-xzf", str(archive), "-C", str(workspace),
                         "xer-main/desktop/chatfeed/chatfeed", "xer-main/desktop/chatfeed/xer-chatfeed",
                         "xer-main/desktop/chatfeed/" + UNIT):
                raise RuntimeError("The xer download is incomplete; retry the install command.")

        new_lib = workspace / "new"
        package = new_lib / "chatfeed"
        shutil.copytree(source / "chatfeed", package, copy_function=shutil.copyfile,
                        ignore=shutil.ignore_patterns("__pycache__"))
        new_lib.chmod(0o755)
        package.chmod(0o755)
        for root, dirs, files in os.walk(package):
            directory = Path(root)
            for name in dirs:
                (directory / name).chmod(0o755)
            for name in files:
                (directory / name).chmod(0o644)
        entry = new_lib / NAME
        shutil.copyfile(source / NAME, entry).chmod(0o755)
        # Isolated Python omits the script directory; add only the staged package.
        launch = ("import os, runpy, sys; entry = sys.argv.pop(1); "
                  "sys.path.append(os.path.dirname(entry)); runpy.run_path(entry, run_name='__main__')")
        if not quiet(sys.executable, "-I", "-B", "-c", launch, str(entry), "--help"):
            raise RuntimeError("The downloaded chat feed did not pass its Python startup check; retry from a clean copy.")

        updates = []
        if unit:
            old_unit = unit.exists()
            text = (unit if old_unit else source / UNIT).read_text()
            legacy = old_unit and MARK not in text.splitlines()
            new_unit = migrate(text, rex, legacy)
            if MARK not in new_unit.splitlines():
                new_unit = MARK + "\n" + new_unit
            updates.append((unit, new_unit))
            for drop_in in sorted((unit_dir / (UNIT + ".d")).glob("*.conf")):
                before = drop_in.read_text()
                after = migrate(before, rex, legacy)
                if after != before:
                    updates.append((drop_in, after))

        link_stage = staging(link.parent)
        (link_stage / "new").symlink_to(lib / NAME)
        moves = [(lib, new_lib), (link, link_stage / "new")]
        for target, text in updates:
            new = staging(target.parent) / "new"
            new.write_text(text)
            new.chmod((target.stat().st_mode & 0o777) if target.exists() else 0o644)
            moves.append((target, new))

        active = unit and systemctl("is-active", "--quiet", UNIT)
        enabled = unit and systemctl("is-enabled", "--quiet", UNIT)
        previous = started = None
        backups = []
        service_touched = False
        try:
            for target, new in moves:
                backup = None
                if target.exists() or target.is_symlink():
                    backup = new.with_name("old")
                    if new.is_dir():
                        target.replace(backup)
                    else:
                        shutil.copy2(target, backup, follow_symlinks=False)
                backups.append((target, backup))
                new.replace(target)
            if not active:
                previous = stop_feed(socket_path)
            if not unit:
                started = start_feed([str(link), "--socket", str(socket_path), "--rex", rex], socket_path)
                if not healthy(socket_path) or (feed_process(socket_path) or [None])[0] != started.pid:
                    raise RuntimeError(f"The chat feed did not start. Check {socket_path.with_name('chatfeed.log')} before retrying.")
                return
            service_touched = True
            if not (systemctl("daemon-reload") and systemctl("enable", UNIT)
                    and systemctl("restart", UNIT) and healthy(socket_path)):
                raise RuntimeError(CHECK_LOG)
        except (OSError, RuntimeError, KeyboardInterrupt):
            if started and started.poll() is None:
                started.terminate()
                started.wait(5)
            if service_touched and not enabled:
                systemctl("disable", UNIT)
            if service_touched and not active:
                systemctl("stop", UNIT)
            for target, backup in reversed(backups):
                remove(target)
                if backup is not None:
                    backup.replace(target)
            if service_touched and not (systemctl("daemon-reload") and (not active or systemctl("restart", UNIT))):
                raise RuntimeError("Files restored, but the previous service could not be reloaded. " + CHECK_LOG) from None
            if previous:
                start_feed(previous, socket_path)
            raise


try:
    source_dir, rex, unit_dir, socket_home = sys.argv[1:]
    socket_path = Path(socket_home) / ".local/state/xer/chatfeed.sock"
    if not rex:
        stop_feed(socket_path)
        remove(Path.home() / ".local/bin" / NAME)
        if (Path.home() / ".local/lib" / NAME).exists():
            remove(Path.home() / ".local/lib" / NAME)
        print("xer chat feed uninstalled.")
        sys.exit(0)
    install(Path(source_dir) if source_dir else None, os.path.abspath(rex), Path(unit_dir) if unit_dir else None, socket_path)
except (OSError, ValueError) as exc:
    sys.exit(f"Could not install xer chat feed: {exc}. Check the paths above and retry.")
except RuntimeError as exc:
    sys.exit(str(exc))
except KeyboardInterrupt:
    sys.exit("Install interrupted; run the install command again when ready.")

if not unit_dir:
    print("The feed stops when this computer restarts. Open Chat in xer to start it again.")
elif shutil.which("loginctl"):
    linger = subprocess.run(["loginctl", "show-user", str(os.getuid()), "--property=Linger", "--value"],
                            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
    if linger.returncode == 0 and linger.stdout.strip() == "no":
        print("The feed stops at logout. To keep it running, run: loginctl enable-linger")
print("xer chat feed is running. Open Chat or Usage in xer on your paired Rex host.")
PY
}

main "$@"
