# Notice

xer is a fork of [Chompy](https://github.com/jeffarese/chompy), an unofficial Android client for
Rex by jeffarese, released under the Apache License 2.0 (see [LICENSE](LICENSE)). Its history up
to the fork is Chompy's.

Changes from Chompy, as required by section 4(b) of the license:

- Named xer, with its own application ID (`io.github.bradhjjo.xer`), its own mark
  (`art/logo/make_logo.py`) in place of Chompy's mascot, and updates from
  [bradhjjo/xer](https://github.com/bradhjjo/xer)'s releases, signed with its own key.
- Store screenshots, recordings and graphics that showed Chompy are removed.
- Fixes made after the fork are in this repository's history.

The Kotlin packages keep Chompy's names (`com.jeffarese.rexmobile`), so changes from upstream can
still be merged. The terminal module's own notice is in [terminal/NOTICE.md](terminal/NOTICE.md).

## Read aloud

The Kotlin Supertonic port adapts the [Supertonic reference helpers](https://github.com/supertone-inc/supertonic),
Copyright (c) 2025 Supertone Inc., under the [MIT license](app/src/main/assets/licenses/SUPERTONIC-MIT.txt).
ONNX Runtime 1.24.3, built from source for the CPU with only the operators the voice model uses
(`scripts/build-onnxruntime.sh`), is Copyright (c) Microsoft Corporation, under the
[MIT license](app/src/main/assets/licenses/ONNXRUNTIME-MIT.txt) with its
[third-party notices](app/src/main/assets/licenses/ONNXRUNTIME-THIRD-PARTY.txt).

The optional original Supertonic 3 FP32 model and M1 style are downloaded directly from
[the pinned Hugging Face revision](https://huggingface.co/supertone-oss-archive/supertonic-3/tree/aafc6e32416a594460b32413efc49d7fe4ce6d46);
they are not included in the APK and are not under the reference code's MIT license.
The [full OpenRAIL-M terms and use restrictions](app/src/main/assets/tts-supertonic3-license.txt)
are in Settings → Read aloud and require acceptance before download and use. The voice is synthetic.

### Optional Android smoke fixture

Place the pinned model's `onnx/` directory and `voice_styles/M1.json` under the target app's
`noBackupFilesDir/tts-smoke/supertonic3/` (normally
`/data/user/0/io.github.bradhjjo.xer/no_backup/tts-smoke/supertonic3/`). The existing Android test target
is `benchmark`, which is not debuggable, so `run-as` can't reach that directory. The test also reads the
app's external files directory, which `adb push` can fill:
`/sdcard/Android/data/io.github.bradhjjo.xer/files/tts-smoke/supertonic3/` (make the pushed directories
group-writable, e.g. `adb shell chmod -R 777 …/tts-smoke`, so the app can see them).
`SupertonicSmokeTest` skips if the directory is absent,
verifies the pinned file hashes when present, and runs real Korean and English synthesis on CPU.
The fixture is separate from the model used in chat and is never downloaded by the test.
