# xer, a client for Rex

<p align="center"><img src="art/preview/logo.png" width="128" alt="xer: a white x and terminal cursor on a rounded tile blending orange, gold, magenta, violet and sky blue."></p>

An unofficial Android client for [Rex](https://www.superlogical.com), Superlogical's multiplexer.
It shows what your agents are doing on every machine at once, and opens a real terminal,
running the same engine as the Rex server, when one of them needs you.

xer is a fork of [Chompy](https://github.com/jeffarese/chompy) by jeffarese, maintained separately
under the Apache License 2.0. See [NOTICE.md](NOTICE.md) for what it changes.

## Get it

You need a [Rex](https://www.superlogical.com) server of your own that the phone can reach, for example
over Tailscale, and a phone with a 64-bit ARM processor on Android 8 or later.

### Install

1. On the phone, open the **[latest release](https://github.com/bradhjjo/xer/releases/latest)**
   and download `xer-<version>.apk` from its Assets.
2. Open the download. Android asks to let your browser (or Files) install apps the first time:
   allow it in the screen it opens, go back, and tap **Install**.
3. Open xer. From then on it finds new versions on GitHub itself and offers them on Home.

xer has its own application ID and signing key, so it installs beside Chompy rather than over it.
To check an APK is xer's, `apksigner verify --print-certs xer-<version>.apk` should print this
SHA-256 for the certificate:

```
31:21:A0:17:DD:EC:DF:6E:DF:FC:D7:89:25:49:62:FA:43:48:56:FE:70:32:1D:40:FA:01:DB:B5:19:F6:00:D7
```

### Connect to a Rex server

1. On your computer, run `rex server tailscale pair`. On the first screen in xer, tap
   **Scan pairing code**. You can also tap **Enter address** and use the address from Rex's
   Server settings. If you need help getting started, tap **Set up Rex on your computer**.
2. Check the address. For a tailnet address such as `mac-rex.tail1234.ts.net`, connect the phone to
   the same tailnet. For a local server using HTTP, include the scheme and port, for example
   `http://192.168.1.4:7297`. Give the server a name if you like.
3. Tap **Connect**. If the server can't be reached, correct the address and retry, or choose
   **Save offline** to keep it for later. On Home, **Edit host** on the connection card opens
   that server's settings. The host's **⋯** menu also has this action.

Add more servers under **Settings → Hosts → +**. Each host has its own optional chat feed.

### Enable Chat and Usage

Open a supported agent pane in xer and switch to **Chat view**. If the Linux computer running Rex
doesn't have the chat feed yet, xer installs it there, and starts it again if it has stopped. Each
time, xer shows the command it runs. You can also run it yourself on that computer:

```sh
curl -fsSL https://raw.githubusercontent.com/bradhjjo/xer/main/desktop/install.sh | sh
```

Chat view and **Settings → Usage** both use the Rex connection you already paired. There's no second address or port to set up.
See the [chat feed guide](desktop/chatfeed/README.md) for requirements, updates, and older setups.

## Chat and subscription usage

In a Claude Code, Codex, or Pi pane, switch to **Chat view** from the toolbar or command palette to
read the conversation, expand tool details, and view images recorded in the session. Send messages
through the pane, or switch back to **Terminal view** for the full terminal. The composer can attach
photos from the camera or photo picker and files from the Android document picker. Tap **+** to add
or review up to 10 attachments of up to 25 MB each. Sending attachments requires Rex API revision
23. xer uploads them to the Rex host and pastes their paths into the pane.

Tap the microphone to dictate into the draft using your Android speech recognizer. Review or edit
the text before tapping Send. Drafts stay with their pane while xer is running. If delivery is
uncertain, check the terminal before allowing another send.

In Claude Code, send `/btw` with a question to ask it in a side chat, even while Claude works. The
answer opens in a sheet over the chat and isn't added to the session.

With a chat feed configured, **Settings → Usage** shows account limits and which agents use each
account. It shows available 5-hour and weekly limits for Claude Code and ChatGPT, including ChatGPT
sign-ins from Codex, Pi, and OMP, plus Antigravity quota status from local logs.

## On a phone, the agents come first

A phone is a poor place to type into a terminal and a good place to keep an eye on work. Home
puts agents that need you first: permission requests, questions, passwords, and unhandled bells or
notifications. Pin a tab from its long-press menu and it appears in **Favorites**, below **Needs
you**. A favorite opens the specific pane on its own server and appears only when that pane is
available. Search and the agents-only filter apply to it too.

Each host lists its sessions, and each session is a heading over a card of its tabs. A tab shows its
program's icon, its title, and under that what its agent is doing, asks or failed at, with how long ago
that changed. A blue dot on the icon marks something you have not looked at yet, **Needs you** marks a
tab that waits for you, and moving dots one at work. A tab titled only "Claude Code", or another agent's
name, shows its session's name instead. Idle tabs come last in their session. Tap a session's name to
fold it and **+** to add a tab to it. Tap a host's name or its **⋯** to start a session, or to open, rename
or close the ones it has. A tab's menu does the same for its own session.

Tapping a card opens its exact pane. When Claude Code asks for permission or asks a
question, its card offers the answers its notification would, three at most, so one tap answers
it from Home.
The search button finds tabs by name, program or folder, and the eye beside it shows agent tabs only.

The board follows the [OSC 7501 program status protocol](https://www.superlogical.com/rex/docs/build/program-status)
rather than guessing from the screen:

- **A status comes from the program.** `state`, `kind`, `progress`, `title` and `msg` come from the
  program itself. Nothing reads spinners off the screen or diffs output to decide what an agent is
  doing.
- **Done means "waiting for review".** The app remembers, per pane, the last result you looked at.
  A result that arrived while the phone was asleep, offline or not yet started still shows as new
  on its tab, and one you've opened stays seen after a restart.
- **Subtasks belong to their agent.** Records such as `build` and `build/test` under a root record
  show as lines under it, nested by depth. Only the agent's own state raises a banner or a
  notification, so a finished build step doesn't.
- **Every card says where it runs.** The title and message come from the program. The session and
  folder under them come from the host, so one program can't pass for an agent in another terminal.
- **The latest requests come first.** Three cards show, and **Show all waiting** opens the rest.
  Progress elsewhere doesn't reshuffle them.
- **A host that drops out is shown as unreachable.** Its tabs fade with the reason, and its agents
  leave the board instead of claiming to still be working.
- **Answers come from the screen, and are checked again.** OSC 7501 says what an agent waits for,
  not what the choices are, so the answers come from Claude Code's prompt on its screen, read the
  way the terminal reads it. Before pressing one, the app reads the screen again, and presses
  nothing if the question, the command or the options have changed.


## The terminal is the server's terminal

The phone runs [libghostty-vt](https://github.com/ghostty-org/ghostty) at the same Ghostty commit as
the Rex server ([`GHOSTTY_COMMIT`](terminal/native/GHOSTTY_COMMIT)), through a small JNI bridge
([`rexterm.c`](terminal/src/main/cpp/rexterm.c)) under Termux's view. The phone and the server parse
the same bytes with the same code, and a fresh stream restores the server's own Ghostty snapshot
instead of redrawing it.

Keys go through libghostty-vt's key encoder too, set from the modes the program has turned on. A
program that uses the Kitty keyboard protocol, as Claude Code does, gets keys in that form, so
Shift+Enter (the key bar's shift, then ⏎) starts a new line instead of sending the message. A shell
gets the bytes it always has. The phone sends what Ghostty on the desktop would.

Measured on an emulator and against a live server ([full results](docs/perf/results.md)):

| | |
|---|---:|
| First screen of a pane with 14,000 lines of history, over a 48 KB/s link | 1.5 s |
| Rows that differ from the server's screen, on a corpus of hard cases | 0 of 26 |
| Modes that differ from the server's, Kitty keyboard flags included | 0 |
| Parsing Unicode-heavy output, on the emulator | 100 MB/s |
| Parsing plain ASCII, on the emulator | 124 MB/s |
| 14,000 rows of 150-column history | 6.7 MB, compressed, outside the Java heap |

Scrolling happens on the phone. History is local, so a drag needs no network and no repaint from
the host.

### Scrolling Claude Code: classic and fullscreen

Claude Code draws its screen in one of two ways, set by `tui` in its settings or with `/tui`. Both
work in xer: the board, answers from cards and notifications, notes and Claude's controls are the
same in either. They differ in where the conversation lives, and that decides how scrolling feels on
a phone.

| | Classic (`"tui": "default"`) | Fullscreen (`"tui": "fullscreen"`) |
|---|---|---|
| How it draws | Prints the conversation like any program, with the prompt under the latest reply | Takes over the whole screen, with the prompt pinned at the bottom |
| Where the conversation is | In the terminal's history, which the phone keeps | Inside Claude, on the Mac. The terminal holds only what's on screen |
| A drag on the phone | Scrolls the phone's copy, with no network | Goes to Claude as mouse-wheel events, and the phone waits for Claude to redraw |
| Measured live | Within 0.03 lines of the finger; a fling glides; your place holds while Claude prints | 0.5 to 3.5 lines behind the finger, in whole-line jumps; a fling keeps redrawing for about a second after you let go |


Fullscreen is fine for glancing at the last reply. For reading back through a long conversation on
the phone, classic is much better, and nothing on the phone can make fullscreen scroll the same way:
there's no history in the terminal to scroll, only what Claude redraws.

xer doesn't change Claude's mode for you. When scrolling a fullscreen Claude starts waiting on the
network (wheel events taking 150 ms or more to answer, as on mobile data), a note says why. On a
quick link, such as Wi-Fi at home, it stays quiet. Closed, it stays away for that terminal; "Don't
show again" turns it off everywhere, and Settings has it under Terminal.

Which mode to use is up to you. If you mostly follow Claude from the phone, classic is simplest: set
`"tui": "default"` in Claude's settings, or run `/tui` in a conversation. If you prefer fullscreen
at the desk, keep it; the phone still shows and answers everything, and only scrolling back is
slower. Sessions Claude runs in the background (`claude --bg`, agent view, `claude attach`) always
draw in fullscreen, whatever the setting says.

### Why part of Termux is still here

Everything that decides what the terminal holds or sends is Ghostty's: parsing, the screen and
its history, modes, and keys. What's left of [Termux](https://github.com/termux/termux-app)
(v0.118.1, Apache 2.0) is the Android side, about 3,200 lines: the view that draws the cells on a
`Canvas`, its touch gestures and scrolling, the soft keyboard connection, and text selection.

That part stays because libghostty-vt doesn't draw. It holds a terminal's state and hands it to a
renderer of the app's own. Ghostty's renderers are part of the Ghostty app: Metal on macOS, and
OpenGL 4.3 on Linux, which Android's OpenGL ES isn't. Without one, an Android app needs its own
view, and Termux's is well tried on phones and their keyboards. If libghostty offers a renderer an
Android app can use, the view can go too. [`terminal/NOTICE.md`](terminal/NOTICE.md) lists what
changed from Termux.

## Made for the networks phones are actually on

Most of the work went into links that are slow or flaky, or that change mid-stream:

- **Slow links don't drop streams.** On mobile data, a long conversation never loaded: while the
  server pushed a 2.35 MB snapshot, its answer to the phone's ping waited behind it and missed the
  deadline. The server then dropped the stream, and every retry started again from zero. Data
  connections no longer send pings; the server sends its own. `LiveSlowLinkTest` streams 3 MB at
  10 KB/s and stays live.
- **The screen comes before the history.** If a fresh stream's snapshot hasn't finished after a
  second, the app reads the current screen over the control connection, which is compressed, and
  shows it while the history catches up: 1.5 s instead of 28 s at 48 KB/s.
- **Input waits until the screen is current.** Keys and Send are held, dimmed, while a pane is
  loading or its host is away, so nothing is typed into a screen you can't see.
- **A network change is noticed at once.** Moving from Wi-Fi to cellular checks every host
  immediately instead of waiting for a ping to fail, and so does one while the app is away, with
  Notify when away on.
- **Away, an unreachable host is tried less often.** A laptop asleep overnight is tried at longer
  and longer intervals, up to five minutes apart, and not at all without a network, so it doesn't
  keep the phone's radio up. Coming back to the app, or a network coming back, tries at once.
- **Coming back is instant.** Live streams survive a switch away and back. After a longer absence,
  terminals keep their last screen while the stream resumes (the server holds it for 60 s).
- **Events missed while away are recovered.** After a reconnect, every pane's status, title,
  process and folder is read again, and a change that happened meanwhile alerts as if it had been
  seen live.
- **Settings › Connection keeps a log of each return**: how long the app was away, which hosts
  answered, and how each terminal came back.

## Native to Android

Built with Jetpack Compose and Material 3. Where Android has its own way of doing something, the
app uses it:

- Notifications for agents that need you, finish or fail, through a foreground service you opt into
  (the welcome offers it, and Settings › Alerts). Needs you pops up; finished and failed agents and
  programs' own notifications have channels of their own, so Android's settings can quiet one and
  not the others. A pane that alerts again within 30 s updates its notification without a sound,
  unless the news is more urgent: Claude needing you just after it finished still sounds.
  Each one opens its pane, Claude's prompts can be answered from it once the phone is unlocked, and
  the Settings page says when notification permission or battery limits would stop them.
- Hold a host or tab on Home to act on it there: open, split, rename, pin or close it, without the
  command palette. A split tab's menu opens its panes, and **⋯** beside each splits or closes it.
- In the tab overview, swipe sideways through the sessions, on from one host's last to the next
  host's first, and up or down between hosts, each at the session you last looked at. A page that
  scrolls goes to its end first.
- Back closes search before it leaves the app, and a quick double tap opens one screen, not two.
  On Android 14 and later, a back swipe shows the screen underneath before you let go.
- A long press on the app's icon offers the last four panes you opened.
- Pairing scans the code from `rex server tailscale pair`, in the welcome or when adding a host,
  and checks Tailscale is up before trying a tailnet address.
- While an agent works, the screen stays on until ten minutes after your last touch, then sleeps
  as the phone would (Settings › Terminal).
- TalkBack reads each card's and tab's state, such as "Needs you, waiting for permission, 4
  minutes ago". Dimmed text reads at 4.5:1 or more in every theme, and the key bar, tabs and
  Claude's strip take 48 dp touches without growing.
- Shell panes get a keyboard without autocapitalisation or autocorrect, and Settings lets you
  rearrange the key bar and Claude's strip. Hold Shift, Ctrl, or Alt to lock it, swipe up on an
  arrow for Page Up, Page Down, Home or End, or attach files in terminal mode to upload and insert
  their paths without pressing Enter.
- The system's own copy confirmation on Android 13 and later, and landscape layouts that keep clear
  of cutouts.
- Installed from GitHub, the app updates itself from its releases there. Every few hours, closed or
  not, it looks for a new version and downloads it on Wi-Fi; on Android 12 and later it installs it by
  itself once you have been away from the app a minute or more, or as long as it keeps your place if
  that is longer. A download installs only if its SHA-256 matches, it is xer, it is newer, and it
  is signed with the same key. Installed from Google Play, Play updates it, and the app has no updater
  of its own.

Each program in a tab shows its own logo on its brand's colour, from [Simple Icons](https://simpleicons.org)
(CC0), [Lobe Icons](https://github.com/lobehub/lobe-icons) (MIT) and [Iconify's logos](https://github.com/gilbarbara/logos)
(CC0) or the project's own repository, with [Lucide](https://lucide.dev) (ISC) glyphs for generic
programs and ones whose logo isn't free to use ([`art/glyphs`](art/glyphs) lists each one's source and [license](art/glyphs/GLYPH-LICENSES.txt)). Settings › Look has 15 themes of
xer's own, 9 dark and 6 light, each with terminal colors to match. [`art/themes/themes.py`](art/themes/themes.py)
makes them from a few colors each, and keeps every status, accent and terminal color at 4.5:1 or more.

## Measured, not assumed

The claims above come from tests that run against a real Rex server, not a mock:

- **Benchmarks.** [The results](docs/perf/results.md): load times over three link speeds and three
  history sizes, fidelity against the server's own screen and modes, and parsing, drawing and
  memory on a device.
- **Live tests.** Each one opens throwaway sessions on a real server and destroys them after:
  slow links, compressed streams, early screens, pausing on return, prompts, scrolling under Claude
  and the full UI. They are skipped unless `REX_LIVE_HOST` is set.
- **Unit tests.** About 480 tests in all, live ones included. Among them: the board's grouping and
  order, agents that finished while the app was away, and subtasks that must not alert. They run the
  terminal on a host build of libghostty-vt in `terminal/native/host`: `librexterm.dylib` for an Apple
  silicon Mac, `librexterm.so` for x86_64 Linux (`HOST_ONLY=1 scripts/build-libghostty.sh` rebuilds it).

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue # Android CI checks
REX_LIVE_HOST=<your-host>.ts.net ./gradlew :app:testDebugUnitTest --rerun     # plus the live ones
scripts/bench-engine.sh                                                     # engine benchmarks on the emulator
```

The desktop chat feed has its own Python tests. Install `Pillow>=10.1` in your Python environment
to exercise thumbnail generation as CI does; the tests can also run without Pillow.

```sh
(cd desktop/chatfeed && python3 -m unittest discover -v)
```

## What it doesn't do yet

- **arm64 only.** libghostty-vt is built for `arm64-v8a`, which nearly every current phone is.
- **Two style details differ from the server.** An underline's own colour and OSC 8 hyperlinks
  aren't drawn yet ([fidelity results](docs/perf/results.md#2-fidelity)).
- **Kitty images aren't drawn.** The engine keeps Kitty graphics images, but the view doesn't draw
  them yet.
- **Keys report presses only.** Soft keyboards don't tell an app when a key is let go, and the
  phone doesn't send a hardware keyboard's releases either, so a program that asks the Kitty
  protocol for release events doesn't get them.
- **Some answers need the terminal.** Home and notifications answer Claude Code's permission
  prompts and single questions, three answers at most. Several questions at once, multi-select
  questions, typed answers, answers past those three and other agents' prompts open the pane, and
  you answer there.

## Building

You need JDK 21 and the Android SDK (API 36, NDK 30). The native libraries are checked in, so Zig is
only needed to rebuild libghostty (`scripts/build-libghostty.sh`), and CMake and the NDK to rebuild ONNX
Runtime (`scripts/build-onnxruntime.sh`), which has only the operators the Read aloud model uses.
`scripts/build-fonts.py` makes the bundled fonts from the full ones.

```sh
./gradlew :app:assembleDebug
```

Optional settings live in `local.properties`, which is not committed:

| Key | What it does |
|---|---|
| `rex.defaultHosts` | Hosts offered on first launch of a debug build, as `Label=address,Label=address`. A build can also pass `-Prex.defaultHosts=...`. Release and Play builds offer none. |
| `rex.updateRepo` | Where release builds look for updates, `bradhjjo/xer` unless set |

`./gradlew :app:assembleRelease` makes the APK for GitHub, and `./gradlew :app:bundlePlay` the bundle
for Google Play, which leaves the updater out. Their signing keys come from `keystore.properties`.
Without it, both are signed with the debug key, so they still install.
[`docs/play`](docs/play/README.md) has the rest: the keys, Play's forms, and how a version is released.

## Where things are

| Path | What's there |
|---|---|
| `app/src/main/java/.../model` | Connections to hosts (`HostConnection`), the app's state, alerts, updates, and which results you've seen (`Reviewed`) |
| `app/src/main/java/.../rex` | The Rex protocol, as each server documents it at `/api/help` and `/llms.txt`: control and data connections, the stream parser |
| `app/src/main/java/.../terminal` | The remote terminal: streams, snapshots, input, reading prompts off the screen |
| `app/src/main/java/.../ui` | Compose screens: Home and the board, the terminal, Settings, onboarding |
| `terminal/` | The terminal view, from Termux, over libghostty-vt: the JNI bridge, the native library, and Android's keys as Ghostty's |
| [docs/architecture.md](docs/architecture.md) | How the code fits together and where each decision lives |
| `docs/perf`, `docs/demo` | The benchmark harness and [results](docs/perf/results.md); how the demo video, stills and Play's videos were made |
| `docs/play`, `fastlane/` | How xer goes to Google Play, and its store listing |
| `scripts/` | Building libghostty, ONNX Runtime and the fonts, benchmarks, publishing releases |

Copyright 2026 Jeff Arese. xer's own code is under the [Apache License 2.0](LICENSE);
[`terminal/NOTICE.md`](terminal/NOTICE.md) lists what it builds on and their licenses.
[PRIVACY.md](PRIVACY.md) explains where the app sends data, including optional features, and
[SECURITY.md](SECURITY.md) explains how to report a security problem.

xer is unofficial: it isn't affiliated with or endorsed by Superlogical, and uses Rex's public API.
Rex belongs to Superlogical, and each program's logo to its owner. Jujutsu's logo is copyright 2025
J. Jennings, SVG by Lucas Garron, under CC BY 4.0. Google Play is a trademark of Google LLC.
