from http.server import BaseHTTPRequestHandler
import os
from pathlib import Path
import shutil
import signal
import socketserver
import stat
import subprocess
import sys
import tarfile
from tempfile import TemporaryDirectory
from threading import Thread
import unittest


FEED = Path(__file__).resolve().parents[1]
INSTALL = FEED.parent / "install.sh"
UNIT = "xer-chatfeed.service"


class InstallerTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.sandbox = Path(directory.name)
        self.home = self.sandbox / "home"
        self.home.mkdir()
        self.bin = self.sandbox / "bin with spaces"
        self.bin.mkdir()
        self.shells = {"sh": shutil.which("sh"), "bash": shutil.which("bash")}
        if dash := shutil.which("dash"):
            self.shells["dash"] = dash
        for command, path in self.shells.items():
            (self.bin / command).symlink_to(path)
        for command in ("rm", "cp", "tar", "gzip"):
            (self.bin / command).symlink_to(shutil.which(command))
        (self.bin / "python3").symlink_to(sys.executable)
        self.stub("uname", 'echo "${INSTALL_OS:-Linux}"')
        self.stub("id", 'echo "${INSTALL_UID:-1000}"')
        self.stub("rex", '[ "${INSTALL_REX_DOWN:-0}" = 0 ]')
        # Rex looks for the socket under the account's home. Never let that be a real one here.
        self.account = self.sandbox / "account"
        self.stub("getent", f'echo "user:x:1000:1000::{self.account}:/bin/sh"')
        self.stub("loginctl", 'echo "${INSTALL_LINGER:-yes}"')
        self.stub("curl", '''
            [ "$1" = -fsSL ] && [ "$3" = -o ] || exit 2
            if [ "${INSTALL_DOWNLOAD_FAIL:-0}" = 1 ]; then
                printf partial > "$4"
                exit 22
            fi
            printf '%s\\n' "$2" >> "$HOME/downloads"
            cp "$INSTALL_ARCHIVE" "$4"
        ''')
        self.stub("systemctl", '''
            [ "$1" = --user ] || exit 99
            shift
            printf '%s\\n' "$*" >> "$HOME/systemctl.log"
            case $1 in
                show-environment) [ "${INSTALL_NO_SESSION:-0}" = 0 ] ;;
                enable) : > "$HOME/enabled" ;;
                disable) rm -f "$HOME/enabled"; if [ "$2" = --now ]; then rm -f "$HOME/active"; fi ;;
                restart)
                    if [ "${INSTALL_BAD_RESTART:-0}" = 1 ] && [ ! -f "$HOME/restart-failed" ]; then
                        : > "$HOME/restart-failed"
                        exit 1
                    fi
                    : > "$HOME/active" ;;
                stop) rm -f "$HOME/active" ;;
                is-active) [ -f "$HOME/active" ] ;;
                is-enabled) [ -f "$HOME/enabled" ] ;;
                daemon-reload) ;;
                *) exit 99 ;;
            esac
        ''')
        self.log = self.home / "systemctl.log"
        self.lib = self.home / ".local/lib/xer-chatfeed"
        self.link = self.home / ".local/bin/xer-chatfeed"
        self.unit = self.home / ".config/systemd/user" / UNIT
        self.archive = self.sandbox / "checkout.tgz"
        self.env = dict(os.environ, HOME=str(self.home), PATH=str(self.bin), INSTALL_ARCHIVE=str(self.archive))
        for name in ("XDG_CONFIG_HOME", "XDG_RUNTIME_DIR", "SUDO_UID"):
            self.env.pop(name, None)

    def stub(self, name, body):
        path = self.bin / name
        path.unlink(missing_ok=True)
        path.write_text("#!/bin/sh\n" + body + "\n")
        path.chmod(0o755)

    def write_archive(self, broken=False):
        def archive_modes(info):
            if "__pycache__" in info.name:
                return None
            info.mode = 0o770 if info.isdir() else 0o777
            return info

        with tarfile.open(self.archive, "w:gz") as tar:
            for name in ("chatfeed", "xer-chatfeed", UNIT):
                source = FEED / name
                if name == "xer-chatfeed" and broken:
                    source = self.sandbox / "broken"
                    source.write_text("raise RuntimeError('broken artifact')\n")
                tar.add(source, f"xer-main/desktop/chatfeed/{name}", filter=archive_modes)

    def serve_health(self):
        path = self.home / ".local/state/xer/chatfeed.sock"
        path.parent.mkdir(parents=True)
        seen = []

        class HealthHandler(BaseHTTPRequestHandler):
            def do_GET(self):
                seen.append(self.path)
                self.send_response(200 if self.path == "/v1/health" else 404)
                self.end_headers()
                self.wfile.write(b'{"ok":true,"protocol":1}')

            def log_message(self, *_):
                pass

        server = socketserver.UnixStreamServer(str(path), HealthHandler)
        thread = Thread(target=server.serve_forever, kwargs={"poll_interval": 0.02}, daemon=True)
        thread.start()

        def cleanup():
            server.shutdown()
            thread.join()
            server.server_close()

        self.addCleanup(cleanup)
        return seen

    def run_installer(self, *args, piped=False, truncated=False, shell=None, umask=0o022, **env):
        command = list(shell) if shell else (["sh", "-s", "--"] if piped else ["sh", str(INSTALL)])
        contents = None
        if piped:
            contents = INSTALL.read_text()
            if truncated:
                contents = contents.rsplit('\nmain "', 1)[0] + "\n"
        return subprocess.run(command + list(args), cwd=self.sandbox, env=dict(self.env, **env),
                              capture_output=True, text=True, input=contents, umask=umask, timeout=8)

    def assert_success(self, result):
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stderr, "")
        self.assertTrue(result.stdout.splitlines()[-1].startswith("xer chat feed is running."), result.stdout)

    def old_install(self, content=None):
        self.unit.parent.mkdir(parents=True)
        self.unit.write_text(content if content is not None else (FEED / UNIT).read_text())
        self.lib.mkdir(parents=True)
        old_program = self.lib / "xer-chatfeed"
        old_program.write_text("previous launcher")
        self.link.parent.mkdir(parents=True)
        self.link.symlink_to(old_program)
        for name in ("active", "enabled"):
            (self.home / name).touch()

    def test_fresh_piped_repeat_checkout_and_uninstall(self):
        health = self.serve_health()
        self.write_archive()
        fresh = self.run_installer(piped=True, INSTALL_LINGER="no")
        self.assert_success(fresh)
        self.assertEqual(fresh.stdout.splitlines()[0],
                         "The feed stops at logout. To keep it running, run: loginctl enable-linger")
        installed = self.unit.read_text()
        self.assertIn(f' --rex "{self.bin / "rex"}"', installed)
        self.assertNotIn("--listen", installed)
        self.assertEqual(self.link.resolve(), self.lib / "xer-chatfeed")
        self.assertTrue(os.access(self.link, os.X_OK))
        self.assertTrue((self.lib / "chatfeed/server.py").is_file())
        (self.lib / "chatfeed/obsolete.py").touch()
        self.assert_success(self.run_installer())
        self.assertEqual(self.unit.read_text(), installed)
        self.assertFalse((self.lib / "chatfeed/obsolete.py").exists())
        self.assertEqual(health, ["/v1/health", "/v1/health"])
        calls = self.log.read_text().splitlines()
        self.assertEqual(calls.count(f"enable {UNIT}"), 2)
        self.assertEqual(calls.count(f"restart {UNIT}"), 2)
        for _ in range(2):
            result = self.run_installer("--uninstall", piped=True)
            self.assertEqual((result.returncode, result.stdout, result.stderr), (0, "xer chat feed uninstalled.\n", ""))
        self.assertFalse(self.unit.exists())
        self.assertFalse(self.lib.exists())
        self.assertFalse(self.link.is_symlink())
        self.assertEqual(self.log.read_text().splitlines().count(f"disable --now {UNIT}"), 1)

    def test_piped_shells_download_even_beside_checkout_like_files(self):
        self.serve_health()
        self.write_archive()
        for name in ("sh", "bash", "dash"):
            (self.sandbox / name).touch()
        planted = self.sandbox / "chatfeed"
        shutil.copytree(FEED, planted, ignore=shutil.ignore_patterns("tests", "__pycache__"))
        (planted / "chatfeed/not_from_archive.py").touch()

        shells = [("sh", "-s", "--")]
        shells.extend((shell,) for item in self.shells.items() for shell in item)
        for shell in shells:
            with self.subTest(shell=shell):
                self.assert_success(self.run_installer(piped=True, shell=shell))
                self.assertFalse((self.lib / "chatfeed/not_from_archive.py").exists())
        self.assertEqual(len((self.home / "downloads").read_text().splitlines()), len(shells))

    def test_piped_install_ignores_cwd_modules_and_relative_tool_paths(self):
        self.serve_health()
        self.write_archive()
        for name in ("json", "shlex", "tempfile"):
            (self.sandbox / (name + ".py")).write_text("invalid Python fixture\n")
        relative_bin = self.sandbox / "tools"
        relative_bin.mkdir()
        for directory in (self.sandbox, relative_bin):
            for name in ("python3", "curl", "tar", "rex", "systemctl"):
                path = directory / name
                path.write_text("#!/bin/sh\nexit 97\n")
                path.chmod(0o755)

        result = self.run_installer(piped=True, PYTHONPATH=f"{self.sandbox}:.",
                                    PATH=f":tools:.:{self.bin}:")
        self.assert_success(result)
        self.assertIn(f' --rex "{self.bin / "rex"}"', self.unit.read_text())
        self.assertTrue((self.home / "downloads").is_file())

    def test_checkout_install_accepts_relative_script_path(self):
        self.serve_health()
        script = os.path.relpath(INSTALL, self.sandbox)
        self.assert_success(self.run_installer(shell=("sh", script)))
        self.assertFalse((self.home / "downloads").exists())
        self.assertEqual((self.lib / "xer-chatfeed").read_bytes(), (FEED / "xer-chatfeed").read_bytes())

    def test_fresh_and_repeat_install_normalize_package_modes(self):
        self.serve_health()
        self.write_archive()

        def mode(path):
            return stat.S_IMODE(path.stat().st_mode)

        package = self.lib / "chatfeed"
        module = package / "server.py"
        entry = self.lib / "xer-chatfeed"
        for mask in (0o002, 0o000):
            with self.subTest(umask=oct(mask)):
                self.assert_success(self.run_installer(piped=True, umask=mask))
                self.assertEqual(mode(self.lib.parent), 0o755)
                self.assertEqual([mode(p) for p in (self.lib, package, module, entry)],
                                 [0o755, 0o755, 0o644, 0o755])
                self.lib.parent.chmod(0o750)
                for path in (self.lib, package, module, entry):
                    path.chmod(0o777)
                self.assert_success(self.run_installer(piped=True, umask=mask))
                self.assertEqual(mode(self.lib.parent), 0o750)
                self.assertEqual([mode(p) for p in (self.lib, package, module, entry)],
                                 [0o755, 0o755, 0o644, 0o755])
                self.assertEqual(self.run_installer("--uninstall").returncode, 0)
                self.lib.parent.rmdir()

    def test_upgrade_plain_unit_restores_implicit_tcp_once(self):
        self.old_install()
        self.serve_health()
        self.assert_success(self.run_installer())
        migrated = self.unit.read_text()
        self.assertIn("ExecStart=%h/.local/bin/xer-chatfeed --listen 127.0.0.1:8790", migrated)
        self.assertIn((FEED / UNIT).read_text().split("Environment=", 1)[1].splitlines()[0], migrated)
        self.assert_success(self.run_installer())
        self.assertEqual(self.unit.read_text(), migrated)

    def test_upgrade_preserves_edited_unit_and_migrates_execstart_drop_in(self):
        edited = ('[Service]\nExecStart=%h/.local/bin/xer-chatfeed --listen=127.0.0.1:9876 '
                  '--allow-login first@example.test \\\n    --allow-login "second@example.test" --rex=/opt/rex\n'
                  'Environment="CODEX_HOME=/var/lib/codex profile"\n')
        self.old_install(edited)
        drop_in = self.unit.with_name(UNIT + ".d") / "override.conf"
        drop_in.parent.mkdir()
        override = ('[Service]\nExecStart=\nExecStart=%h/.local/bin/xer-chatfeed \\\n'
                    '# custom test settings\n  --insecure-no-auth --rex "/opt/Rex CLI/rex"\n'
                    'Environment="OTHER=two words"\n')
        drop_in.write_text(override)
        self.serve_health()
        self.assert_success(self.run_installer())
        self.assertTrue(self.unit.read_text().endswith(edited))
        self.assertEqual(drop_in.read_text(), override.replace('CLI/rex"\n', 'CLI/rex" --listen 127.0.0.1:8790\n'))
        self.assert_success(self.run_installer())
        self.assertEqual(drop_in.read_text().count("--listen"), 1)

    def test_failed_download_and_startup_check_leave_existing_install_alone(self):
        self.old_install()
        unit = self.unit.read_bytes()
        self.write_archive(broken=True)
        for failure, message in [({"INSTALL_DOWNLOAD_FAIL": "1"}, "Could not download xer"),
                                 ({}, "Python startup check")]:
            with self.subTest(failure=failure):
                result = self.run_installer(piped=True, **failure)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(message, result.stderr)
                self.assertEqual(self.link.read_text(), "previous launcher")
                self.assertEqual(self.unit.read_bytes(), unit)
        self.assertEqual(self.log.read_text().splitlines(), ["show-environment", "show-environment"])

    def test_failed_restart_rolls_back_files_and_restarts_previous_service(self):
        self.old_install()
        unit = self.unit.read_bytes()
        result = self.run_installer(INSTALL_BAD_RESTART="1")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("journalctl", result.stderr)
        self.assertEqual(self.link.read_text(), "previous launcher")
        self.assertEqual(self.unit.read_bytes(), unit)
        self.assertEqual(self.log.read_text().splitlines()[-2:], ["daemon-reload", f"restart {UNIT}"])

    def feed_pid(self):
        """The feed this test started, found by its own socket path."""
        path = os.fsencode(self.account / ".local/state/xer/chatfeed.sock")
        found = []
        for proc in Path("/proc").glob("[0-9]*"):
            try:
                command = (proc / "cmdline").read_bytes().split(b"\0")
            except OSError:
                continue
            if path in command and any(arg.endswith(b"/xer-chatfeed") for arg in command):
                found.append(int(proc.name))
        self.assertLessEqual(len(found), 1)
        return found[0] if found else None

    def stop_feed(self):
        if pid := self.feed_pid():
            os.kill(pid, signal.SIGKILL)

    def test_without_a_user_session_the_feed_runs_in_the_background(self):
        self.addCleanup(self.stop_feed)
        env = {"INSTALL_NO_SESSION": "1", "INSTALL_UID": "0", "REX_BLOCK": "block:install", "REX_SERVER": "unix:///rex.sock"}
        fresh = self.run_installer(**env)
        self.assert_success(fresh)
        self.assertIn("stops when this computer restarts", fresh.stdout)
        first = self.feed_pid()
        self.assertIsNotNone(first)
        settings = Path(f"/proc/{first}/environ").read_bytes().split(b"\0")
        self.assertIn(b"REX_SERVER=unix:///rex.sock", settings)
        self.assertNotIn(b"REX_BLOCK=block:install", settings)
        self.assertEqual(os.getsid(first), first)
        self.assertEqual(stat.S_IMODE((self.account / ".local/state/xer").stat().st_mode), 0o700)
        self.assertFalse(self.unit.exists())

        # Running it again updates the feed, and starts one that stopped.
        self.assert_success(self.run_installer(**env))
        second = self.feed_pid()
        self.assertNotIn(second, (None, first))
        os.kill(second, signal.SIGKILL)
        self.assert_success(self.run_installer(**env))
        self.assertNotIn(self.feed_pid(), (None, second))

        for _ in range(2):
            result = self.run_installer("--uninstall", **env)
            self.assertEqual((result.returncode, result.stdout, result.stderr), (0, "xer chat feed uninstalled.\n", ""))
            self.assertIsNone(self.feed_pid())
            self.assertFalse(self.lib.exists())
            self.assertFalse(self.link.is_symlink())
        self.assertEqual(set(self.log.read_text().splitlines()), {"show-environment"})

    def test_background_feed_that_cannot_start_brings_the_previous_one_back(self):
        self.addCleanup(self.stop_feed)
        env = {"INSTALL_NO_SESSION": "1"}
        self.assert_success(self.run_installer(**env))
        first = self.feed_pid()
        # Passes the --help startup check, then exits instead of listening.
        broken = self.sandbox / "desktop"
        shutil.copytree(FEED, broken / "chatfeed", ignore=shutil.ignore_patterns("tests", "__pycache__"))
        shutil.copyfile(INSTALL, broken / "install.sh")
        (broken / "chatfeed/xer-chatfeed").write_text(
            "#!/usr/bin/env python3\nimport sys\nsys.exit(0 if '--help' in sys.argv else 'broken')\n")
        result = self.run_installer(shell=("sh", str(broken / "install.sh")), **env)
        self.assertEqual(result.returncode, 1)
        self.assertIn("chatfeed.log", result.stderr)
        self.assertEqual((self.lib / "xer-chatfeed").read_bytes(), (FEED / "xer-chatfeed").read_bytes())
        self.assertNotIn(self.feed_pid(), (None, first))

    def test_an_installed_unit_waits_for_its_user_session(self):
        self.old_install()
        result = self.run_installer(INSTALL_NO_SESSION="1")
        self.assertEqual(result.returncode, 1)
        self.assertIn("systemd user session", result.stderr)
        self.assertEqual(self.link.read_text(), "previous launcher")

    def test_truncated_script_runs_nothing(self):
        result = self.run_installer(piped=True, truncated=True)
        self.assertEqual((result.returncode, result.stdout, result.stderr), (0, "", ""))
        self.assertFalse(self.log.exists())
        self.assertFalse(self.lib.exists())

    def test_refusals(self):
        for env, message in [({"INSTALL_OS": "Darwin"}, "Linux computer"),
                             ({"INSTALL_UID": "0", "SUDO_UID": "1000"}, "without sudo"),
                             ({"INSTALL_UID": "0", "INSTALL_REX_DOWN": "1"}, "Rex is not running as root")]:
            with self.subTest(env=env):
                result = self.run_installer(**env)
                self.assertEqual(result.returncode, 1)
                self.assertIn(message, result.stderr)
        self.stub("python3", "exit 1")
        self.assertIn("Python 3.9 or newer", self.run_installer().stderr)
        (self.bin / "rex").unlink()
        result = self.run_installer()
        self.assertEqual(result.returncode, 1)
        self.assertIn("Install Rex", result.stderr)
        self.assertNotIn(f"enable {UNIT}", self.log.read_text())
        self.assertFalse(self.lib.exists())
