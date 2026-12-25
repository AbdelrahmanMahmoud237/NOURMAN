# NOURMAN: working notes

## Name and branding
- Project and app name: **NOURMAN**. Full branding: **NOURMAN-MOON**.
- Wordmark: `NOUR` in gray (`#8A8D91`), everything after it in white, on near-black. Source: `docs/branding/wordmark.svg`.
- Application ID: `io.github.abdelrahmanmahmoud237.nourman` (cannot change after release).

## Decisions
- Android only, GPL-3.0-or-later, minSdk 26, targetSdk 37, compileSdk 37.2 (required by Compose). No INTERNET or ACCESS_NETWORK_STATE in the merged manifest; CI enforces it.
- Playback: libmpv behind a Media3 `SimpleBasePlayer` in a `MediaSessionService`. A second mpv instance runs only for crossfade.
- Room 3 with bundled SQLite and FTS5. Tracks have permanent IDs separate from file locations.
- TagLib for tags. Manual dependency wiring, no DI library.
- Native libraries are built from pinned, hash-checked source on Linux (GitHub Actions, F-Droid), never downloaded as binaries from third parties.
- MIDI is out of Phase 1; later via FluidSynth with a user-supplied soundfont. DRM files show a clear message.

## Modules
`:app` `:player` `:library` `:lyrics` `:analysis` `:theme` `:ui` `:benchmark`, plus `native/` for build scripts. A module is added when it has real code.

## Design rules
- Dark studio console: near-black layered surfaces, 1dp hairline borders, radius 0-4dp, dense grid, monospace numerals, one strong accent.
- Grain and fog are pre-rendered and tiled, never computed per frame.
- Forbidden: glassmorphism, backdrop blur, large rounded cards, pill buttons, floating bubbles, bouncy springs.
- Mockups of Now Playing, Library and Lyrics in three directions must be shown to the user before UI is built.

## Build
```
./gradlew assembleDebug                         # needs native/prebuilt, see native/README.md
./gradlew testDebugUnitTest lintDebug
./gradlew :player:connectedDebugAndroidTest :library:connectedDebugAndroidTest -Pnourman.abis=x86_64
native/build.sh arm64-v8a                       # Linux only
tools/fixtures/generate.py testdata/generated   # Linux only, needs ffmpeg, mpcenc, mac
```
- On Windows, get `native-<abi>` and `fixtures` from a CI run: `gh run download <run> -n native-x86_64 -D native/prebuilt/x86_64`.
- On this PC Java cannot open sockets under the shortened temp path (`ABDELR~1`). Run `. .cache/env.sh` first; it sets `-Djdk.net.unixdomain.tmpdir`.
- Test device: AVD `nourman26` (Android 8, 2 GB RAM). Emulator numbers catch regressions; they do not prove real phone speed.

## Playback engine
- `PlaybackEngine` owns one mpv handle. Commands run on `nourman-control`, events on `nourman-events`, listeners on main. Never call mpv from the main thread.
- mpv holds only the current and next track. After changing the queue, call `setNext` with the entry it follows; mpv can be a track ahead of the main thread, and the engine uses that entry to avoid queueing a track twice. The next track is added with `append+play`, because a bad file can end before its successor is queued.
- Files open lazily through the `nourman://<id>/<name>` stream protocol; the name matters because some formats are detected by extension.
- Every load bumps a generation, and events from older generations are dropped.
- Open: on automatic track changes mpv reports the new file about 0.5 s before the old one is audibly finished, and its two clocks overlap by about 0.35 s (measured on an emulator without audio hardware). Measure on a real phone before building synced lyrics.
- Other apps may control playback through the session but cannot add files.

## Library
- `Scanner` compares a `FileSource` with the database: unchanged size and date means the file is not opened. Lost files stay as rows with `missing`, so a returning or moved file (same size and content hash) gets its old ID back. Never merge when more than one file fits.
- Song IDs are permanent and are the Media3 media IDs. Attach playlists, lyrics, art and overrides to the song ID.
- TagLib reads tags first; `MediaProbe` (FFmpeg, in `:player`) helps when TagLib finds no length, codec or text. TagLib trusts file extensions, so its technical data is dropped when it fails.
- `Query` builds all browsing SQL. Every sort column comes from an enum; user text is always bound.
- WorkManager starts on demand through `NourmanApp`; its initializer and ACCESS_NETWORK_STATE are removed in the manifest.
- `tools/fixtures/library.py` makes a 10,000-song library for performance tests.
- Android 8's MediaStore marks Opus, APE and MOD files as non-audio (`media_type=0`, no MIME type). The scanner must also match by file extension and content, not only the MediaStore audio table.

## Workflow
- One branch and pull request per phase, small commits, docs updated with the code. Each phase compiles, runs and passes tests before the next.
- After each phase report what works, what was tested, what was not, and measured performance.
- Commit with the GitHub no-reply address, never a personal email.
- Local caches live in `.cache/` on D: (`GRADLE_USER_HOME`, `ANDROID_AVD_HOME`), because C: is short on space.
