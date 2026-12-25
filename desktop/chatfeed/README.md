# xer chat feed

Run the feed on the Linux desktop that runs Rex and the agents. It needs Python 3.9+, access to
the agents' files and `/proc` entries, and a Rex CLI that supports `block call … process`. Run
it as the same desktop user as Rex and the agents.

Pillow 10.1+ is optional (`python-pillow` or `python3-pil` on some distros). With Pillow, the
feed generates smaller thumbnails. Without it, the app downloads and downsamples the original.

## Install

From the repository root:

```sh
install -d ~/.local/lib/xer-chatfeed ~/.local/bin ~/.config/systemd/user
cp -r desktop/chatfeed/chatfeed ~/.local/lib/xer-chatfeed/
install -m 755 desktop/chatfeed/xer-chatfeed ~/.local/lib/xer-chatfeed/xer-chatfeed
ln -sfn ~/.local/lib/xer-chatfeed/xer-chatfeed ~/.local/bin/xer-chatfeed
install -m 644 desktop/chatfeed/xer-chatfeed.service ~/.config/systemd/user/
systemctl --user daemon-reload
systemctl --user enable --now xer-chatfeed.service
```

The unit listens on `127.0.0.1:8790`. If systemd cannot find your Rex binary, use
`systemctl --user edit xer-chatfeed.service` and set the full path in an override:

```ini
[Service]
ExecStart=
ExecStart=%h/.local/bin/xer-chatfeed --rex /absolute/path/to/rex
```

After editing, run `systemctl --user restart xer-chatfeed.service`. Check startup with
`journalctl --user -u xer-chatfeed.service -n 30`.

## Connect xer

Publish the loopback port with Tailscale Serve on the desktop:

```sh
tailscale serve --bg --https=8790 http://127.0.0.1:8790
```

In xer, open **Hosts**, edit the matching Rex host, and enter the HTTPS base URL printed by Serve
(for example, `https://desktop.example.ts.net:8790`) as the **Chat feed address**.

## Access and session matching

Requests must arrive on loopback with a Tailscale Serve login header. By default the service
allows the owner of the desktop's Tailscale node. Repeat `--allow-login user@example.com` in the
unit's `ExecStart` to set an explicit allowlist. Each allowed login can read chats from every
resolvable pane. Keep the Serve endpoint private to your tailnet. Local processes can supply
their own headers, so run the service on a machine where you trust other local users and
processes. Use `--insecure-no-auth` only for local testing.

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
