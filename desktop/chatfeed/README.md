# xer chat feed

## Pair, then open Chat

1. On the computer running Rex, run `rex server tailscale pair`. In xer, tap **Scan pairing code**
   and connect to the host. The terminal works as soon as you're paired.
2. Open a supported agent pane in xer and switch to **Chat view**. If the feed isn't running on
   that computer, xer installs or starts it in an **Install chat** tab, which closes when chat
   works. To install it yourself, run this as the user running Rex and your agents:

   ```sh
   curl -fsSL https://raw.githubusercontent.com/bradhjjo/xer/main/desktop/install.sh | sh
   ```

3. **Settings → Usage** uses the same feed. No second address or Tailscale Serve setup is needed.

The feed runs only on Linux. On a Mac, xer says so and does not try again at that address. The
feed needs Python 3.9+, `/proc`, and a Rex CLI that supports
`block call … process`. Pillow 10.1+ (`python-pillow` or `python3-pil` on some distros) is
optional for smaller thumbnails.

## Update or remove

Run the same command to update, or use `sh desktop/install.sh` from a checkout. The installer
puts the feed in `~/.local/lib/xer-chatfeed`, links it from `~/.local/bin/xer-chatfeed`, and
enables the user unit in `~/.config/systemd/user` (or `$XDG_CONFIG_HOME/systemd/user`).
If the installer says the feed stops at logout, run `loginctl enable-linger` to keep it running.
For startup errors, see `journalctl --user -u xer-chatfeed.service -n 30`.

On a computer without a systemd user session, such as a container where Rex runs as root, the
installer starts the feed as a background process instead. It stops when the computer restarts, and
opening Chat view in xer starts it again. Its log is `~/.local/state/xer/chatfeed.log`.

To remove the feed and its user unit, keeping any custom systemd drop-ins:

```sh
curl -fsSL https://raw.githubusercontent.com/bradhjjo/xer/main/desktop/install.sh | sh -s -- --uninstall
```

## Older setups

An existing Tailscale Serve route and saved **Chat feed address** keep working after the update.
To switch fully to the Rex connection, clear the saved feed address for that host in xer and
check that Chat works. Then remove `--listen` from the feed's `ExecStart` (in the unit or drop-in
where it's set), run `systemctl --user daemon-reload` and
`systemctl --user restart xer-chatfeed.service`, and turn off just the feed's Serve route with
`tailscale serve --https=8790 off` (use the HTTPS port you originally configured).

## Access and session matching

The Unix socket is private to your desktop user. Clients paired with Rex can use it through the
same connection they use for the terminal. The optional legacy TCP listener still checks
Tailscale Serve logins; see [PROTOCOL.md](PROTOCOL.md#transport).

The feed reads local session logs for Claude Code, Codex, Pi, oh-my-pi (`omp`) and Antigravity
CLI (`agy`). Panes with no matching file or multiple plausible files show an unsupported reason
until the mapping becomes unambiguous. Sessions on another host need the feed on that host.
Pi and omp tree changes are visible once the log contains a new entry on the selected branch.
For omp, an open session or explicit resume can identify an older log; working-directory
fallback checks omp's home-relative, temp-relative and absolute session directories and
only considers sessions created since the process started. Antigravity requires an
open transcript or a presence lock owned by the pane process, under its own `HOME` (including
isolated profiles). Parallel tool results without IDs are joined only for a complete, ordered batch.

For recent Codex versions that restrict process inspection, use a Rex version that supports
`block call … program_resume_records`. Builds with a per-thread writer lock can also be matched
through that lock's PID. A new pane can show an empty chat until the first message starts the
rollout; the composer still works. If the pane uses a custom `CODEX_HOME` that the
feed cannot read from the process, set the same absolute `CODEX_HOME` in the feed service's
environment. After updating an installed feed, restart `xer-chatfeed.service`.

After `/new`, Codex can keep writer locks for both the previous and current threads. Send the
first message in the Rex tab: supported setups publish a resume record that identifies the
current thread. Without that record or an unambiguous open rollout, the feed won't choose
between multiple locks. If chat stays unavailable, exit Codex and reopen only the intended
thread with `codex resume <thread-id>`.

See [PROTOCOL.md](PROTOCOL.md) for the HTTP contract.

## Subscription usage

`GET /v1/usage` asks Anthropic and OpenAI for each signed-in account's 5-hour
and weekly limits, using that login's own access token. Tokens are sent only
to their issuer and never appear in the response.

- Claude Code: `~/.claude` and every `~/.claude-*/` directory used as
  `CLAUDE_CONFIG_DIR`, from `.credentials.json` and the matching
  `.claude.json`. Directories that repeat an email show as one account.
- ChatGPT: the sign-ins of Codex (`$CODEX_HOME/auth.json`), Pi
  (`~/.pi/agent/auth.json`), and OMP (`auth_credentials` in
  `~/.omp/agent/agent.db`, opened read-only), one entry per ChatGPT account.

Expired tokens are not refreshed or sent; the account shows a sign-in error
until its agent renews the token. When a request fails, the account keeps its
last answer. If OpenAI can't be reached, Codex limits fall back to
`$CODEX_HOME/sessions/**/*.jsonl` and OMP limits to its `usage_history`.

Agent bindings use the account identifiers in `~/.claude.json`,
`$CODEX_HOME/auth.json`, `~/.pi/agent/auth.json`, and OMP's
`auth_credentials` table.

Antigravity limits come from `agy usage --json`, which starts no conversation.
The main profile uses `agy` on the service's `PATH`, at most every 2 minutes.
`~/.agy-profiles/sub1` through `sub3` use `~/.agy-profiles/bin/agy` with
`AGY_ISOLATED_PROFILE` set, at most every 15 minutes, because the query can keep
the profile locked for a few seconds. When agy doesn't answer, the profile
keeps its last answer. Account emails, and quota status without an answer, come
from the tails of `cli.log` and `log/*.log` in each profile's
`.gemini/antigravity-cli`. The agy agent is bound to the main profile.

The response and in-memory cache contain usage and account display fields, with
credential tokens excluded.
