# Architecture

## Overview

xer is an Android client for the Rex multiplexer.
The app is written in Kotlin and uses Compose for its screens.
It connects to Rex servers to show agents across hosts and open their terminal panes.
The Python sidecar in `desktop/chatfeed` provides chat transcripts and Usage.

## Data flow

The server provides control events and pane streams.
The app keeps host state, live terminal state, and the chat transcript on separate paths.

```text
Rex server
  -> rex/ control connection
  -> model/ HostConnection and AppModel
  -> ui/ Home and terminal navigation

Rex server
  -> rex/ pane data connection
  -> terminal/ RemoteTerminal, opened through AppModel and HostConnection
  -> terminal view and screen state
  -> ui/ Compose terminal screen

Agent session files
  -> desktop/chatfeed -> chat/ -> AppModel -> ui/ chat
Provider usage
  -> desktop/chatfeed -> chat/ -> AppModel -> ui/ Usage

Compose chat reply text -> tts/ -> audio output
```

### Host state

`rex/ControlConnection.kt` sends requests and receives replies and events over the control
WebSocket. `rex/Protocol.kt` holds the wire models.

`HostConnection` owns the control connection for one host.
It reads the initial session state, applies view and block updates, and refreshes block metadata
on reconnect. Its `HostState` carries connection status, sessions, views, and block metadata.

`AppModel` collects the state of all hosts in `hostStates`.
Home reads that state to build the board and the host, session, and tab lists.
The board uses Rex program-status records for agent activity.
A terminal screen read supplies the options for prompts that can be answered from the board.

`model/Reviewed.kt` tracks which results the user has seen.
`model/PanePrompts.kt` reads prompts for panes that can be answered without opening a terminal.
It rereads the prompt before sending the selected option.
`model/Notifier.kt` builds Android notifications and their pane actions.

### Terminal state and input

`AppModel` starts and caches `RemoteTerminal` instances for panes.
A terminal gets its data ticket through `HostConnection` and consumes the pane stream through
`rex/BlockStream.kt`. `rex/TerminalStream.kt` parses the stream.

`BlockStream` tracks the resume token and received byte count.
It tries to resume from the last byte it received and opens a fresh stream when necessary.
`RemoteTerminal` restores the snapshot, applies live output, and publishes screen information.
It uses a control-channel redraw when the snapshot cannot be restored.

The terminal module provides the emulator and Android view.
`TerminalSession` feeds the emulator and `TerminalView` draws its cells.
The emulator uses libghostty-vt through the JNI bridge in `terminal/src/main/cpp/rexterm.c`.

`ui/TerminalScreen.kt` embeds the view and collects terminal state for its controls and overlays.
Input goes back through `RemoteTerminal` to Rex.
`terminal/InputQueue.kt` coordinates input and checked answers.
`terminal/ChatSendSequence.kt` holds the sequence used to send chat text through the pane.

### Chat and Usage

The desktop sidecar resolves a Rex pane to an agent session file in
`desktop/chatfeed/chatfeed/resolver.py`.
`desktop/chatfeed/chatfeed/server.py` serves the transcript as server-sent events and
serves Usage as JSON. `desktop/chatfeed/chatfeed/usage.py` collects and caches Usage.

`AppModel` owns both client services.
`chat/ChatFeeds.kt` shares a feed by host and block and resumes it with a cursor when possible.
`chat/ChatSse.kt` parses the event stream.
`chat/ChatReducer.kt` applies events to the timeline before the UI displays it.

`ui/ChatView.kt` shows the transcript and the composer.
The feed supplies transcript items. The composer sends input to the Rex pane through the
terminal. The pane's draft and attachments live in its chat state.
Usage takes its own path through `chat/UsageFeed.kt`, which fetches and merges data from
configured sidecars. `ui/UsageScreen.kt` presents the result.

### Read aloud

`tts/ReadAloudText.kt` turns Markdown into speakable text and splits it into chunks.
`tts/ReadAloudController.kt` coordinates playback and audio focus.
`tts/AndroidSpeech.kt` connects playback to Android's system voice and the Supertonic voice.
`tts/SupertonicEngine.kt` runs the Supertonic model with ONNX Runtime.

### Android entry points

`RexMobileApp.kt` holds the shared `AppModel`.
`MainActivity.kt` sets up Compose navigation and handles intents that open a pane.
`WatchService.kt` runs the foreground service for background watching.
It uses host state to update the ongoing notification.
`AnswerReceiver.kt` handles notification replies through the model's prompt reader.
`PaneShortcuts.kt` maintains Android launcher shortcuts for recently opened panes.
`UpdateJob.kt` provides Android job entry points for the app updater.

## Packages

App package paths below are relative to `app/src/main/java/com/jeffarese/rexmobile`.
The terminal Gradle module is rooted at `terminal/` in the repository.

| Package or module | Responsibility and entry files |
|---|---|
| `model/` | Host and app state, settings, and alert routing live in `model/HostConnection.kt` and `model/AppModel.kt`. |
| `rex/` | The wire protocol and its control and data connections start in `rex/Protocol.kt`, `rex/ControlConnection.kt`, and `rex/BlockStream.kt`. |
| `terminal/` in the app | Remote pane streams, snapshots, input, and screen reading start in `terminal/RemoteTerminal.kt` and `terminal/ScreenReader.kt`. |
| `chat/` | The sidecar clients for transcript and Usage start in `chat/ChatFeeds.kt` and `chat/UsageFeed.kt`. |
| `tts/` | Read-aloud text and playback start in `tts/ReadAloudText.kt` and `tts/ReadAloudController.kt`. |
| `ui/` | Compose navigation destinations and pane controls include `ui/HomeScreen.kt`, `ui/TerminalScreen.kt`, and `ui/SettingsScreen.kt`. |
| `:terminal` Gradle module | The Android terminal view and emulator are exposed through `TerminalView` and `TerminalSession`. The native bridge is `terminal/src/main/cpp/rexterm.c`. |
| `desktop/chatfeed` | The Python sidecar serves agent transcripts and Usage. It starts at `desktop/chatfeed/xer-chatfeed` and `desktop/chatfeed/chatfeed/server.py`. |

## Dependency direction

The arrows in Data flow show where data goes. Imports let a caller reach the layer it uses.
`ui` may depend on all the app packages below it.
The app uses the terminal Gradle module for the view, emulator, and snapshot APIs.
`rex` imports no handwritten app code. `rex/ControlConnection.kt` uses the generated
`BuildConfig` for the client version.

### Known exceptions

- `model/AppModel.kt` imports `ui.Palette`, `ui.PaneChatStore`, `ui.Rex`, `ui.Target` and `ui.paletteOf`.
- `terminal/RemoteTerminal.kt` imports `model.HostConnection` and `model.ConnStatus`.
- `chat/ChatFeedAddress.kt` imports `ui.onboarding.isPrivateHost`.
- `tts/ReadAloudText.kt` imports `ui.MarkdownBlock` and `ui.markdownBlocks`.

The model owns the terminal cache. The terminal uses the host connection for data tickets,
control requests, and host status.

## Decided in one place

Each of these questions has one answer in the code. Ask it there; don't re-derive it at a call site.

| Question | Where |
|---|---|
| Which agent is this pane running (Claude, Codex, Pi, oh-my-pi, Antigravity)? | `model/AgentProgram.kt` (`agentProgramOf`, `runsClaude`) |
| What program name does a block report? | `model/ProgramName.kt` (`programOf`) |
| Where do the approval card and question prompts sit, over the terminal or the chat? | `ui/PanePromptPlacement.kt` (`promptPlacement`, `BottomOverlayMode`) |
| Which pane status is most urgent? | `statusRank` in `model/HostConnection.kt` (tab order and the representative block both use it) |
| Is a chat feed address valid, and what base does a stored one mean? | `chat/ChatFeedAddress.kt` (`validatedChatFeedBase`, `parseStoredChatFeedBase`) |
| Claude's mode, model and effort from its footer | `terminal/ClaudeFooter.kt` |
| A pane's chat state (draft, attachments, stop guard) | `ui/PaneChatStore.kt`, owned by `AppModel.paneChats` |
| Keeping the screen on while an agent works | `ui/TerminalKeepScreenOn.kt` |

## Screen reading

`ScreenReader` parses terminal rows, cursor position, and cell styles into `ScreenInfo`.
It reads prompts and Claude's input and FYI panels.
`ClaudeFooter` reads Claude's permission mode, model, and effort from the footer.
FYI parsing lives in `ScreenReader`, and `terminal/ScreenPrompt.kt` defines the resulting
models, including `ScreenInfo`, `ScreenPrompt`, and `FyiNote`.
`ScreenReaderTest` and `FyiReaderTest` exercise these readers and their results against
fixtures in `app/src/test/resources/screens`, including screen text and terminal output.

## Pitfalls

- `TerminalScreen`'s main composable is close to the size ART's verifier accepts. Adding locals to it can make the app fail verification on device even though it compiles and the tests pass. Move new state into a helper composable instead.
- `app/src/main/baseline-prof.txt` is generated. Don't edit it by hand; regenerate it with the baseline profile module when methods move.
- The chatfeed tests need pytest, which the system Python may not have: `cd desktop/chatfeed && uv run --with pytest python -m pytest -q`.
- Live tests that need a real Rex host are skipped in the unit test run.

The generated profile is currently at `app/src/main/generated/baselineProfiles/baseline-prof.txt`.
`scripts/generate-baseline-profile.sh` regenerates it through the baseline profile module.

## Large files

These are the five largest files by `wc -l` under `app/src/main`.
They are binary fonts, so the counts measure newline bytes in the font data.

| File | Lines | Contents |
|---|---:|---|
| `app/src/main/res/font/pretendard_variable.ttf` | 49,997 | Variable-weight Pretendard font used by the UI. |
| `app/src/main/res/font/jetendard_bold.ttf` | 39,763 | Bold face of the Jetendard terminal font. |
| `app/src/main/res/font/jetendard_regular.ttf` | 37,735 | Regular face of the Jetendard terminal font. |
| `app/src/main/res/font/jetbrains_mono_bold.ttf` | 31,449 | Bold JetBrains Mono face used in the UI and terminal. |
| `app/src/main/res/font/jetbrains_mono.ttf` | 31,351 | Regular JetBrains Mono face used in the UI and terminal. |

The five largest Kotlin files under the same path still combine these responsibilities.

- `ui/TerminalScreen.kt` (1,710 lines) combines terminal view wiring, pane navigation, chat mode,
  and prompt overlays.
- `terminal/RemoteTerminal.kt` (1,688 lines) combines streaming, snapshot recovery, input,
  resizing, and prompt actions.
- `ui/HomeScreen.kt` (1,537 lines) combines board cards, host and tab lists, search,
  and session management.
- `ui/ChatView.kt` (1,342 lines) combines feed observation, transcript rows, tool summaries,
  and the composer.
- `ui/SettingsScreen.kt` (1,191 lines) combines settings controls, layout editors, theme selection,
  read-aloud settings, and report pages.
