# xer chat feed protocol (v1)

The chat feed is a small desktop service. It reads the session log of the coding agent running in a
Rex pane and streams that conversation to xer, so xer can show the pane as a chat. It never writes to
the agent: xer sends messages the way it sends any input, through Rex into the pane.

## Transport

- HTTP/1.x and SSE run over `~/.local/state/xer/chatfeed.sock` (directory mode `0700`, socket
  mode `0600`). Rex dials the socket on behalf of a paired xer client.
- For Unix requests, the kernel peer UID (`SO_PEERCRED`) must match the feed's UID. A mismatch gets
  `403`. No login header is needed; any `Tailscale-User-Login` header is ignored on this socket.
- `--listen IP:PORT` optionally adds a legacy TCP listener on loopback, for an existing
  Tailscale Serve route. TCP requests must come from loopback **and** carry exactly one
  `Tailscale-User-Login` header with an allowed login. The allowlist comes from repeatable
  `--allow-login` arguments or defaults to this machine's Tailscale node owner
  (`tailscale status --json`). Other requests get `403`. `--insecure-no-auth` exists for TCP tests.
  No TCP listener or Tailscale lookup happens without `--listen`.

## Endpoints

### `GET /v1/health`
`200 {"ok": true, "version": "<service version>", "protocol": 1}`

### `GET /v1/usage?refresh=1`

Uses the same authentication as health. Returns HTTP 200 with
`Content-Type: application/json` and `Cache-Control: private, no-store`, including
when a source fails. The server caches the response for 60 seconds. With
`refresh=1`, the cache lifetime for that request is 10 seconds.

The response object has `protocol` (1), `generatedAt`, `providers`, and `agents`.
All timestamps are epoch milliseconds. The providers are always listed as
`claude` (Claude Code), `codex` (Codex), and `antigravity` (Antigravity (agy)),
in that order. Each has `id`, `title`, `source` (`api`, `files`, `cli`, `logs`, or
`none`), `updatedAt` (newest observation or null), `error` (short text or
null), and `accounts`.

| Account field | Value |
| --- | --- |
| `key` | First 16 lowercase hex characters of SHA-256 of `<provider>:<stable id>` |
| `label` | Account email or `System default` when unknown |
| `plan` | Short plan name or null |
| `active` | Whether a local agent uses this account |
| `profile` | `main`, `sub1`, `sub2`, or `sub3` for agy, null for other providers |
| `seenAt` | Snapshot time or null |
| `status` | `ok`, `out`, `error`, or `unknown` |
| `error` | Short text or null |
| `windows` | Array of objects with `id` (`5h` or `7d`), integer `usedPercent` (0–100), and `resetsAt` (timestamp or null). Empty when unknown. agy windows also have `group`, the models they cover (such as `Gemini`), and repeat an `id` across groups. |
| `outUntil` | When an agy profile that is out has quota again, or null |
| `spend` | Claude Code monthly usage credits when they are on, else null: `used` and `limit` (numbers, `limit` null when unlimited), `unit` (`credits` or a currency code such as `USD`), and integer `percent` (0–100) or null |

An account is `out` when a window reaches 100%, or its credits are all spent and it
has no windows. An agy profile is `out` when every group has a window at 100%, or,
without windows, when its logged quota reset is in the future. Every agent entry has `program`, `name`, and `accountKey`. The
entries are `claude` (Claude Code), `codex` (Codex), `pi` (Pi), `omp` (OMP),
and `antigravity` (agy), in that order. An unresolved binding has a null
`accountKey`. Any other key refers to an account in this response. The app
hides the Usage entry if the host has no reachable feed or the feed returns 404.

### `GET /v1/panes/{blockId}/chat?since=<generation>:<seq>`
`{blockId}` is the Rex block id, such as `block:01a2…` (URL-encoded). `since` is optional.
Response: `text/event-stream` (Server-Sent Events, UTF-8). Each event has an `event:` name and one
`data:` line of JSON.

| event | data | meaning |
|---|---|---|
| `hello` | `{"pane","agent","session","generation"}` | The pane runs a supported agent (`claude`, `codex`, `pi`, `omp`, `antigravity`) and this is its current session. Sent first, and again when the session changes. |
| `reset` | `{"generation"}` | Drop every item you have: a new session (such as `/clear`) or a resume that can't continue from `since`. Items of the new generation follow. |
| `item` | a chat item (below) | Add it, or replace the item with the same `id`. |
| `synced` | `{"generation","seq"}` | The backlog has been sent; later items are live. |
| `unsupported` | `{"reason", "waiting"?, "waitingAgent"?}` | No matching transcript. `waiting: true` (Codex) or `waitingAgent: "claude"` (local Claude) means the composer can still start the conversation. The service keeps checking about every 2 s and sends `hello` when the active transcript becomes available. |

A comment line `: ping` is sent every 15 s so dead connections are noticed.

Resume: if `since` names the current generation, only items with a larger `seq` are sent (after
`hello`) as long as the next item is still in the replay window. Otherwise the service sends
`hello`, `reset`, the retained suffix of the conversation, and `synced`. `seq` grows by one for
each new `item` event in a generation, including replacements. The first replayed `seq` need
not be 1. A slow consumer whose cursor falls out of the window gets the same reset and replay.

The total replay is at most **4 MiB** on the wire (3.25 MiB of `item` frames, with room for
`hello`, `reset` and `synced`). The oldest frames are evicted first. Each SSE event is at most
**256 KiB** including JSON escaping and SSE framing. Oversized ordinary message text is shortened
with an ellipsis; exceptionally long metadata is shortened as well. xer skips out-of-limit
frames from older feeds without buffering the rest of the frame.

### `GET /v1/panes/{blockId}/chat/images/{imageId}?original=1`

Uses the same authorization and URL-encoded Rex block id as the stream. `{imageId}` is an
opaque identifier from that pane's item frames, not a file path. With Pillow, the default
response is a PNG thumbnail (at most **512 × 512** pixels and **2 MiB**). Without Pillow, or
when `original=1`, the response is the unmodified image, limited to **8 MiB** and **16 Mi pixels**.
With Pillow, `square=1` requests a center-cropped square thumbnail for user-message images,
with the same limits. `original=1` takes precedence.
Its `Content-Type` is checked against the image signature, not just the log's MIME type.
The thumbnail and viewer show the first frame of animated images. Responses are private and
not cacheable by HTTP caches. `404` means the image is invalid, unavailable or out of scope;
IDs expire when the generation changes, the pane's 4,096 most recent image references fill, or
nobody has streamed the pane for an hour.
`503` means all four image request slots are busy.

### Chat item
```json
{"id": "…", "turn": "… or null", "role": "user|assistant|tool|notice", "text": "markdown or plain",
 "tool": null | {"name": "…", "input": "short summary", "output": "short summary or null",
                 "status": "running|completed|error|denied"},
 "ts": "ISO-8601 or null", "partial": false, "seq": 12}
```

User and tool items can carry `imageCount` and `images`, an ordered list of up to four descriptors:
`{"id":"<opaque>","mediaType":"image/png","width":1200,"height":800}`. Pixel dimensions
describe the original and are omitted if unavailable. The feed only exposes inline JPEG,
PNG, WebP and GIF bytes embedded in known user-message or tool-result records.
It never opens paths or follows URLs in a log. It skips incomplete records and records above
**48 MiB**. The SSE frame never contains attachment bytes. Image-only items have empty `text`;
older clients ignore the new fields, and newer clients show text only when the fields are absent.

User items may also carry `durationMs` (elapsed turn time) and `thinkingDurationMs` (total reported
thinking time), non-negative integers in milliseconds. The item is replaced by the same `id` as the
agent records the timings. For Claude Code these come from `system/turn_duration.durationMs` and
assistant records' `thinkingDurationMs`. For Codex the feed uses task duration and timed reasoning
items; other agents supply explicit timings when present. Both fields are optional: old clients
ignore them, and new clients can use item timestamps for elapsed time when a feed omits it.

Assistant and tool items may carry `model` (the raw API model id, such as `claude-opus-5-5`) and
`effort` (such as `medium`) when recorded. For Antigravity, a known model suffix supplies effort
without changing the model id. Both fields are optional.

Session notices are ordinary `role: "notice"` items with plain `text` and an optional `noticeKind`:
`context_cleared`, `context_compacted`, or `turn_interrupted`. Older clients can display their text
without knowing the kind. New clients accept notices without a kind and treat unknown kinds as
plain notices. `/clear` still resets the generation if the log changes; a detected clear notice
can lead the new generation's backlog. Compaction and interruption do not reset the generation.

Only what the agent's own TUI shows as conversation is sent: no system prompts, injected context,
hooks, thinking content, or structured file attachments. Claude Code logs the progress updates it
shows between tool calls as `thinking` blocks with `thinkingDisplay: "updates"`; those are sent as
assistant items. Thinking in any other display mode, including `summarized`, is never sent. `input` and `output` are the legacy
summaries (Claude: at most 160 and 200 characters respectively; all other agents: 240 each).
Tools may carry `kind`: `read`, `search`, `edit`, `command`, `web_search`, `fetch`, `agent`,
`question`, or `other`. A tool may carry `description` (one line, at most 160 characters) from
the call description, omp intent or Antigravity tool summary. `input` and `inputDetail` still
describe the command itself. Finished edits may carry integer `addedLines` and `removedLines`
when the log establishes both counts. Answered question tools may carry
`questions: [{"question":"…","answers":["…"]}]`; at most eight questions and eight answers per
question, with question text limited to 256 characters and each answer to 160. Unanswered or
unparseable answers are omitted. Claude Code, Codex and oh-my-pi web searches can carry an ordered
`sources: [{"title":"…","url":"…"}]` array from structured tool results. The feed skips
invalid entries and keeps up to 24 sources per search, with titles up to 320 characters,
HTTP(S) URLs up to 2,048 UTF-8 bytes, and a 16 KiB source budget per tool. Sources share the
existing tool detail retention limits. All these fields are optional in protocol 1.

A Claude Code shell that runs in the background carries `background`: `running` from the result
that detached it, then `ended` when Claude logs that the task finished, failed or was stopped. Its
`status` stays `completed` because the call itself returned. A session that exits first may never
log the end, so clients should show these rows only while the agent reports running shells.

A tool may also have `inputDetail` and/or `outputDetail`: text from the same display sources as the
summaries, with whitespace and literal text preserved (including JSON and tags inside tool text).
Agent-provided non-text content blocks and Claude's separate/appended reminder envelopes are
omitted; base64 data URIs in display text are replaced with a placeholder.
Claude user records with `origin.kind` equal to `task-notification` are also omitted. A literal
`<task-notification>…</task-notification>` prompt remains visible, including in older transcripts
without origin metadata.
Each string is limited to **16 KiB (16,384 UTF-8 bytes)**
before JSON escaping and ends at a complete character. The corresponding optional boolean
`inputTruncated` or `outputTruncated` is `true` if the string was clipped; no ellipsis is added to
the detail itself. Older clients ignore these fields; newer clients use the short summaries when
a detail is absent, including after older details are evicted locally. xer keeps details for its
64 most recently updated tools (up to 2 MiB of UTF-8 detail) without evicting their summaries.
Session logs record a message when it is complete, so `partial` is false in v1; xer shows that the
agent is still answering from Rex's program status, not from the feed.

## Finding a pane's session

1. `rex block call -b <blockId> process` gives the foreground process (pid, cwd) and its ancestry.
2. The agent is detected from the command lines of the foreground process and its descendants.
3. The session file is found per agent (open file descriptors, session-id naming, cwd and start
   time), and checked again every 2 s so `/clear`, `/new` or `/resume` switch to the new file.
   When it is ambiguous (two candidates), the service picks none and sends `unsupported` with the
   reason rather than showing another conversation. Claude requires process-owned session metadata
   or a trusted Rex resume record for that process, never a recently written file in the same
   project. `claude attach` remains unsupported: its startup argument doesn't track the view
   currently attached to the pane. omp prefers an open log, then an explicit
   resume or a matching session header, working directory and creation time. Antigravity
   uses the pane process's open transcript or owned presence lock, never the newest conversation
   in the profile. If Codex holds multiple thread writer locks, lock ownership alone cannot
   identify the current thread; an open rollout or a matching Rex resume record can disambiguate.
   An unresolvable or over-limit session is unsupported.
