# xer's privacy policy

Last updated: 2 December 2026

xer is an Android client for Rex servers you run yourself. It has no servers, accounts, analytics,
ads or crash reporting of its own. Its developer receives nothing from the app.

## What xer talks to

- **The Rex servers you add.** xer connects only to the addresses you type in or scan from a
  pairing code. What you see and type in a terminal, and your agents' status, go between your phone
  and your server. Read aloud, if you choose it, uses the answer as described below.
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
- **Your Android text-to-speech engine, if Read aloud uses the system voice.** xer hands the cleaned
  answer text to the installed engine and selects only a voice the engine marks as offline. The
  engine is separate software; its own privacy policy applies. Supertonic synthesis, by contrast,
  runs in xer entirely offline after installation. xer does not save, export, or share the audio.

Notifications are made on the phone, from what your servers report. No push service is involved.

## What xer keeps on your phone

The hosts you added, your settings, which finished results you've already seen, a log of how the app
reconnected after it was away, and the last crash report, which Settings shows you and nothing sends.
They stay in the app's private storage, aren't included in Android's backups, and go when you
uninstall xer. The optional model and any partially downloaded files stay in private, non-backed-up
storage. You can remove them in Settings → Read aloud. The accepted model license revision is saved
locally in Settings.

## Permissions

| Permission | Why |
|---|---|
| Internet, network state | To reach your servers, reconnect when the phone changes network, and download an optional voice model when you ask, on Wi-Fi or mobile data |
| Notifications | To say when an agent needs you, finishes or fails |
| Foreground service | To keep connected to your servers while the app is away, if you turn on Notify when away |
| Run in the background (battery) | Asked for when you turn on Notify when away, so Android doesn't close that connection |
| Vibrate | For alerts while the app is open |
| Install apps, update without asking (GitHub version only) | To install xer's own updates, from Android 12 without asking each time. The Google Play version has neither |

xer doesn't use the camera itself: Google's scanner does, for the moment it is open.

## Children

xer is a tool for software developers and isn't directed at children.

## Changes

Changes to this policy are made in this file, with the date above.
[Its history](https://github.com/bradhjjo/xer/commits/main/PRIVACY.md) shows every earlier version.

## Contact

The maintainers of xer, through [its issues on GitHub](https://github.com/bradhjjo/xer/issues).
