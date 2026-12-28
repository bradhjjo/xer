# xer's privacy policy

Last updated: 25 December 2026

xer is an Android client for Rex servers you run yourself. It has no servers, accounts, analytics,
ads or crash reporting of its own. Its developer receives nothing from the app.

## What xer talks to

- **The Rex servers you add.** What you see and type in a terminal, what you send from Chat view,
  and your agents' status go between your phone and your Rex server. Read aloud, if you choose it,
  uses the answer as described below.
- **Your optional chat feed.** When the feed is installed, xer requests transcripts and Usage
  through the paired Rex connection. Rex reaches the feed over a Unix socket restricted to its
  operating system account. The service reads local Claude Code, Codex, or Pi session logs and
  sends conversation text, notices, and tool details to the phone. Inline images recorded in those
  logs are fetched separately by image ID. The service does not open attachment paths, follow image
  URLs, or accept messages or uploads. An older setup can keep its chat feed address in Edit host.
  In those setups Tailscale Serve may supply the caller's login to the feed. An allowed login can
  read chats from any pane the feed can resolve and query the host's usage.
- **GitHub, when chat is set up on your Rex host.** If you open Chat view and the host has no
  running chat feed, xer runs the installation command on that host without asking first. It
  downloads the chat feed and its installer from GitHub. GitHub receives the host's request.
- **Google's site icons for chat search sources.** When chat shows web search sources, xer
  requests their public host names from Google's favicon service. The request includes the
  host name and icon size. It carries no source path, source query, cookies or chat feed credentials.
  IP addresses, localhost, single-label names, and private suffixes such as `.local`,
  `.internal` and `.ts.net` are excluded. Icons are cached in memory.
- **Google's code scanner, if you scan a pairing code.** The scanner is part of Google Play services.
  It reads the code on the phone, and Google keeps neither the image nor what it read. Like every ML
  Kit feature, it sends Google diagnostics: the phone's model and Android version, the app's name and
  version, how long a scan took, and an identifier for the installation that isn't meant to identify
  you or the phone. Google describes this in [ML Kit's data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).
  You can type an address instead and never open the scanner.
- **GitHub, in the version from GitHub only.** That version checks xer's releases on GitHub every
  few hours, also while the app is closed, and downloads its updates from there. GitHub sees the request as it sees any
  visit, under [GitHub's privacy statement](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement).
  The version from Google Play makes no such checks: Play updates it.

- **Hugging Face and its download CDN, only if you choose to download the Supertonic 3 model.**
  Those services see your IP address and ordinary HTTPS request information, including the model file
  and byte range requested. No chat text, audio, credentials, or Rex host information is sent with
  those requests.
- **Cloudflare or Google DNS, only when the phone's own DNS can't find GitHub or Hugging Face.** For
  the update check and the model download above, if the phone's resolver fails (as can happen over a
  VPN on mobile data), xer asks Cloudflare's DNS over HTTPS, then Google's, for that public server
  name. They see your IP address and the name looked up. Your Rex hosts' names are never sent there.
- **Your Android speech recognizer, when you tap the microphone in Chat view.** Android opens the
  speech recognition app to take dictation. That app may process audio online according to its
  settings and privacy policy. xer receives the recognized text and adds it to your editable draft.
  The text goes to the Rex host only when you send it.
- **Your Android text-to-speech engine, if Read aloud uses the system voice.** xer hands the cleaned
  answer text to the installed engine and selects only a voice the engine marks as offline. The
  engine is separate software; its own privacy policy applies. Supertonic synthesis, by contrast,
  runs in xer entirely offline after installation. xer does not save, export, or share the audio.

Notifications are made on the phone, from what your servers report. No push service is involved.

## Photos and files sent from Chat view

xer reads the photos or documents you select through Android's pickers. For a new photo, xer opens
the Android camera app and grants it access to write to a temporary file in xer's private cache.
When you send a message with attachments, xer uploads their bytes and sanitized filenames to the
Rex host for that pane, under `~/.cache/xer-uploads/`, then pastes the resulting paths into the
pane along with your message. xer does not delete these host copies, even if sending the message
fails after upload. The agent in the pane can read the files and may send their contents to its own
provider; that agent's and provider's policies apply.

## Subscription usage

The phone requests usage from configured chat feeds, including while an active terminal keeps its
usage display current. The feed on your desktop reads local sign-in data for Claude Code, Codex,
Pi, and OMP. It uses the corresponding access token to request limits from Anthropic or OpenAI;
the OpenAI request also includes the ChatGPT account ID. For Antigravity it runs `agy usage`, which
asks Google for the limits with its own sign-in. These requests don't include chat text or
attachments. The service does not refresh access tokens or return them to the phone.

The feed can also read recorded Codex limits from session logs, OMP usage history from its local
database, and Antigravity account emails and quota status from local logs. The usage
response can contain account email addresses, plan and profile labels, usage limits and reset times, credit usage, and which local
agents are linked to each account. The service keeps usage results and the last successful account
results in memory, without access tokens.

## What xer keeps on your phone

The hosts you added, your settings, which finished results you've already seen, a log of how the app
reconnected after it was away, and the last crash report, which Settings shows you and nothing sends.
They stay in the app's private storage, aren't included in Android's backups, and go when you
uninstall xer. The optional model and any partially downloaded files stay in private, non-backed-up
storage. You can remove them in Settings → Read aloud. The accepted model license revision is saved
locally in Settings.

xer keeps the IDs of its detached Rex tunnels in private preferences to clean them up after a
reconnect or app restart. If a host is removed or its address changes while unreachable, xer may
contact the old address solely to close its tunnel. It makes at most two attempts per app start
and six total per tunnel, then deletes the record.

For Home shortcuts, xer saves the host, session, tab and pane IDs of your favorites in private
preferences. Titles and working directories come from the
connected server. Unpinning removes a favorite. Removing a host clears its Home shortcuts.

Chat history from the feed, unsent chat drafts, downloaded chat images (including cached
thumbnails), and the last successful usage response from each host are held in memory, not saved to
disk by xer. The chat feed also keeps a bounded replay buffer in memory on the desktop; the original
session logs remain where the agents wrote them.

The app keeps references to selected photos and documents in the draft rather than copying them to
disk. Photos taken with the camera are temporary files in xer's private cache. xer attempts to
delete them when removed from the draft or once a send succeeds. When the chat composer opens,
xer also attempts to remove camera files older than 24 hours that no draft still holds.

## Permissions

| Permission | Why |
|---|---|
| Internet, network state | To reach your Rex servers and optional chat feeds, reconnect when the phone changes network, and download an optional voice model when you ask, on Wi-Fi or mobile data |
| Notifications | To say when an agent needs you, finishes or fails |
| Foreground service | To keep connected to your servers while the app is away, if you turn on Notify when away |
| Run in the background (battery) | Asked for when you turn on Notify when away, so Android doesn't close that connection |
| Vibrate | For alerts while the app is open |
| Install apps, update without asking (GitHub version only) | To install xer's own updates, from Android 12 without asking each time. The Google Play version has neither |

xer does not request camera permission. Google's scanner uses the camera while scanning a pairing
code, and the Android camera app uses it when you choose Camera in the chat composer.

## Children

xer is a tool for software developers and isn't directed at children.

## Changes

Changes to this policy are made in this file, with the date above.
[Its history](https://github.com/bradhjjo/xer/commits/main/PRIVACY.md) shows every earlier version.

## Contact

The maintainers of xer, through [its issues on GitHub](https://github.com/bradhjjo/xer/issues).
