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
`:app` (activity, wiring) `:player` `:library` `:lyrics` (LRC, drafts and undo, styles, matching; no Android UI, no database) `:theme` (tokens, fonts, icons, basic parts) `:ui` (screens, view models, gestures) `:benchmark` (journeys, profile, measurements; not part of the app). The analysis of sound has no module of its own: the native part needs the FFmpeg libraries in `:player`, the rest is in `:library`. Plus `native/` for build scripts. A module is added when it has real code.

## Design rules
- Dark studio console: near-black layered surfaces, 1dp hairline borders, radius 0-4dp, dense grid, monospace numerals, one strong accent.
- Grain and fog are pre-rendered and tiled, never computed per frame.
- Forbidden: glassmorphism, backdrop blur, large rounded cards, pill buttons, floating bubbles, bouncy springs.
- The user chose mockup B, **Eclipse** (Phase 3). Values live in `Palette` and `Typography` in `:theme`; screens never hard-code colors or fonts. Accent is coral `#FF6B57`, only for what plays or changes.
- `Palette` is made from a `Look`; use `Nour.colors`, `Nour.shape` (corners) and `Nour.row` (row height), never fixed values.
- The eclipse: a shadow with a curved coral rim crosses the current cover with playback progress. It moves with its cover when swiped, and follows the finger on the time line. Time runs left to right in every language; everything else mirrors.
- `Nour.type.mono` takes its text direction from its content, so "1 kHz" keeps its order. Do not give such a text a fixed width of its own in a row; put it in a `Box`.
- Fonts: Hanken Grotesk and DM Mono, bundled. Compose's path parser needs spaces around arc flags (`0 1 0`, not `010`).
- Compose Foundation only, no Material. Motion settles with `Nour.settle()`, never a spring.
- Never invent content: no cover means an empty moon, no lyrics means no lyrics strip (the queue strip is there instead).

## Gestures
- Everything follows the finger 1:1, can be caught mid-way, and has a button and a screen reader action (`RowAction`, `rowActions`). A new gesture needs all three.
- `SheetState` drives the player, queue, lyrics and sound sheets. `rememberQueuePager` ties a pager to the queue: only a finger may turn a page into a skip.
- Hide covered layers with `shownWhile`, never by leaving them unplaced: pagers and lists only let go of old pages when they are placed, and each player page holds a full-size cover (`PagerTest`).
- A dragged queue entry moves on screen only. The player hears about it once, on release, because each change resends the whole queue. Playlists use the same `Reorder`: the drop waits until the list from the database shows the new order.
- `adb shell input swipe` waits for each event, so a slow first frame swallows a quick swipe. That is the tool, not the app.

## Customization
- `Look` (`:theme`) is everything about the appearance. It is saved as a map of only the values that differ from what lies below it, so later changes below still come through. Pages (songs, albums, ...) may only change `Look.OF_PAGES`.
- `Custom` (`:ui`) is the general look, presets, layout and gestures of the app. `Appearance`, one per process, keeps it in DataStore and combines it with the pages. `rememberTheme(appearance, pages)` gives the theme for a list of pages, the most general first.
- `LocalCustom` has the layout and gestures. For a new list column, player part, button or gesture: add it to the enum in `Custom.kt` and a label in `Labels.kt`. Saved orders get new entries by themselves; renaming an enum entry loses the user's setting.
- Database version 5 added `pages`: look and picture by kind and key. The scanner moves the rows of albums and folders whose files moved. Rows from a backup wait (`waiting/`) until a scan finds their song.
- Custom pictures lie in `files/pictures`, named by the hash of their content (32 hex digits). `Song.art` is the song's picture, else the album's, else the cover of the file. `PlayerConnection.setCovers` changes songs that are queued already.
- The editor draws its controls with `Contrast.fix(look)`, so a bad look can always be undone. Only the preview shows the raw look.
- `Backup` is a ZIP that begins with `nourman.json`. Nothing may change before all of it was read. Raise `FORMAT` only when older versions could not read it.
- `NourmanUi` draws nothing until the look was read, so the first frame is empty. Measure the start by "Fully drawn" in the log, not by "Displayed". The app's own look must never wait for the database, and the library scan starts only when the first list is there.

## Build
```
./gradlew assembleDebug                         # needs native/prebuilt, see native/README.md
./gradlew testDebugUnitTest lintDebug
./gradlew :player:connectedDebugAndroidTest :library:connectedDebugAndroidTest :ui:connectedDebugAndroidTest -Pnourman.abis=x86_64
native/build.sh arm64-v8a                       # Linux only
tools/fixtures/generate.py testdata/generated   # Linux only, needs ffmpeg, mpcenc, mac
```
- `:benchmark` needs a release build: `./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest -Pnourman.abis=x86_64`. It uses the music on the device and only adds files if there is none.
- On Windows, get `native-<abi>` and `fixtures` from a CI run: `gh run download <run> -n native-x86_64 -D native/prebuilt/x86_64`.
- On this PC Java cannot open sockets under the shortened temp path (`ABDELR~1`). Run `. .cache/env.sh` first; it sets `-Djdk.net.unixdomain.tmpdir`.
- Test device: AVD `nourman26` (Android 8, 2 GB RAM). Emulator numbers catch regressions; they do not prove real phone speed.

## Playback engine
- `PlaybackEngine` owns one mpv handle. Commands run on `nourman-control`, events on `nourman-events`, listeners on main. Never call mpv from the main thread.
- mpv holds only the current and next track. After changing the queue, call `setNext` with the entry it follows; mpv can be a track ahead of the main thread, and the engine uses that entry to avoid queueing a track twice. The next track is added with `append+play`, because a bad file can end before its successor is queued.
- Files open lazily through the `nourman://<id>/<name>` stream protocol; the name matters because some formats are detected by extension.
- Every load bumps a generation, and events from older generations are dropped.
- Open: on automatic track changes mpv reports the new file about 0.5 s before the old one is audibly finished, and its two clocks overlap by about 0.35 s (measured on an emulator without audio hardware). Measure on a real phone before building synced lyrics.
- `PlayQueue.items` is always in play order. Shuffle rearranges it and remembers the old order, so screens never need a second order. Next and previous are resolved in `PlayerConnection`, because a Media3 controller would guess with its own shuffle order.
- Every queue entry carries a unique key in its request extras, because a song can be queued twice.
- Queues above `MAX_SHARED_QUEUE` (200) are not published to the system (cars, watches), because Media3 copies all of it on the main thread at every change. `PlaybackService` does this by taking `COMMAND_GET_TIMELINE` from the notification controller.
- Other apps may control playback through the session but cannot add files.

## Mixing and sound
- `MpvPlayer` has two decks (`PlaybackEngine`). For a crossfade the spare one loads the next song silently, and the decks swap roles when it is ready. The gapless successor stays queued until then, so a file that fails falls back to gapless. The spare deck is only created for the first crossfade.
- Crossfades are equal power and at most a third of the shorter song. No crossfade: same album (unless allowed), parts of one file, repeat one.
- mpv's `volume` is the cube root of the factor (a test measures it).
- The equalizer is one `af` graph with named filters. `af-command` changes running filters, so sliders do not interrupt the sound. FFmpeg refuses bands above half the sample rate, so formats below 44.1 kHz are resampled.
- `Band.response` must stay the same as FFmpeg's formulas. `SoundDeviceTest` compares both.
- With gapless playback and levelling by song, the last fraction of a second of a song may already have the gain of the next one.
- `PlayerSettings` (one per process) holds sound, presets and sleep timer. Screens change it, `PlaybackService` passes it to the player.
- `QueueStore` saves the queue half a second after a change and the position every 10 seconds, at pauses and jumps. It restores song IDs through `PlaybackHost.findItems`.
- Facts for shuffling and where a long recording was left travel in the request extras of each entry (`EXTRA_FACTS`, `EXTRA_LEFT_AT`).

## Library
- `Scanner` compares a `FileSource` with the database: unchanged size and date means the file is not opened. Lost files stay as rows with `missing`, so a returning or moved file (same size and content hash) gets its old ID back. Never merge when more than one file fits.
- Song IDs are permanent and are the Media3 media IDs. Attach playlists, lyrics, art and overrides to the song ID.
- TagLib reads tags first; `MediaProbe` (FFmpeg, in `:player`) helps when TagLib finds no length, codec or text. TagLib trusts file extensions, so its technical data is dropped when it fails.
- `Song.art` names a cover (`<song id>-<dates>`), so a changed picture gets a new name and old copies are never shown. `Covers` in `:ui` loads and shrinks them, and keeps small ones in the cache folder.
- Covers are the largest use of memory (4 MB each at full size); mpv with both decks takes about 10 MB. A closed player loads one full cover, and the small ones have a fixed limit, because `memoryClass` can be 512 MB on a 2 GB phone. Measure memory while many different songs play, not one.
- `files.art` is 0 (none), 1 (perhaps: Android 13+ only tells when asked) or 2 (certain). Albums prefer a certain cover.
- Device tests run on a 320x640 px screen in CI: use parts of the width, not pixels.
- Database version 2 added covers and favorites. Each schema change needs a migration and a test that starts from the exported old schema (`ArtworkTest`).
- Database version 4 added playlists, their entries and where long recordings were left. Entries are 1024 apart, so moving one writes one row. `Song.entry` is the entry in a playlist; `Song.key` tells rows of a list apart.
- `Rules` are saved as text (one rule per line, names of enums). Renaming a `Field`, `Test` or `SongSort` loses saved rules and orders.
- Tests that fill the database from outside must use `BundledSQLiteDriver`. Android's own SQLite on the same file causes I/O errors.
- `Query` builds all browsing SQL. Every sort column comes from an enum; user text is always bound.
- WorkManager starts on demand through `NourmanApp`; its initializer and ACCESS_NETWORK_STATE are removed in the manifest.
- `tools/fixtures/library.py` makes a 10,000-song library for performance tests, with `--covers` also pictures.
- Android 8's MediaStore marks Opus, APE and MOD files as non-audio (`media_type=0`, no MIME type). The scanner must also match by file extension and content, not only the MediaStore audio table.

## Vibes and smart mix
- `SoundAnalysis` (`analyze.cpp`, `:player`) measures; `Estimates` (`:library`) turns it into tempo, energy, loudness, brightness and dynamics. Raise `Estimates.VERSION` when a change makes old results wrong: then every song is heard again.
- Songs over 100 seconds are judged by three parts of 30 seconds. Energy is 50 % loudness, 30 % onsets per second, 20 % brightness. These weights and the rules of the standard vibes were chosen by reasoning, not by listening to a collection.
- The tempo can be off by an octave (174 as 87). A tempo of null with an energy means "no steady beat"; no energy means "not heard".
- Database version 6 added `analysis`, `vibes`, `vibe_songs` (which song is in which vibe, kept up to date by `VibeStore`) and `vibe_choices` (the user's always and never, which beat the rules). Never write to `vibe_songs` anywhere else.
- Rules of vibes may only use `Vibe.FIELDS`, values that do not change by listening or by time.
- `AnalysisWorker` runs on the charger, 9 minutes at a time, or at once for the user as a foreground service of type `dataSync`. `Attempts` notes which file is being heard, so a file that crashes the app does so only twice.
- To simulate the charger, set both `dumpsys battery set ac 0|1` and `set status 3|2`. Changing only one leaves Android undecided.
- `SmartMix` orders a shuffled queue: each time one of the closest songs, by tempo (half and double fit) and energy. It runs on the main thread, so it looks at a sample in large queues; a unit test prints the time.
- The user's choices travel in the backup with the pages of the songs (`vibe.<name>`), so vibes are imported before pages.

## Lyrics and search
- Every song can have lyrics from three sources (`LyricsSource`: USER, FILE, TAGS). The first one there wins. An empty USER row hides lyrics; deleting it brings the others back. The app never writes lyrics into music files or next to them.
- Database version 3 added lyrics, looks and waiting imports. `song_search` and `lyrics_search` are FTS5 tables; `SearchText.index` prepares the text and `SearchText` the query. Change both together, and rebuild the index in a migration.
- Position on screen = audio position - `lyricsDelayMs`. Taps in the editor subtract it, jumps to a line add it.
- Between position updates `MediaController.currentPosition` moves on by itself, so it may be read per frame. Only lines that fill words do that; the others wait for the next line.
- Lyrics draw in the draw phase with two prepared layouts per line. Never recompose per frame.
- `Matcher` is only sure when two things agree (`SURE`). A guess must never overwrite lyrics; it waits for the user.
- Write lyrics in batches: each transaction makes the lists on screen look again.
- `Editor.songId` is fixed when the editor opens, because another song can begin meanwhile.
- To close the keyboard, move the focus somewhere else. Android 8 gives a cleared focus straight back to the first text field.
- Measured in Phase 8 on the Android 8 emulator, 10,000 songs that all have lyrics, release build, with other programs running: search 60 ms (median, 3 of 43 above 150), the first searches after a cold start 116 ms (54 to 229).
- `SearchText.find(text)` leaves out lines before their times are read. A test with random texts compares it with the search in all lines.
- To test right-to-left on the emulator, set both `persist.sys.locale` and the system setting `system_locales` to `ar-EG`, wait 5 seconds, then `stop; start`.

## When things fail
- Every write goes through `Storage` (`:player`): `Storage.handler` for coroutines, `Storage.attempt` for single calls. A full or broken disk is counted and shown; other errors still crash, so bugs stay visible.
- `Damage` (`:library`) looks at the database header before opening. A crash from a damaged page is noted by `NourmanApp`, and the next start sets the file aside, together with the saved queue, because song IDs begin again.
- A MediaStore query that fails or gives null fails the scan. It must never look like an empty library.
- Android gives the files of a memory card new MediaStore IDs when the card returns. `MpvPlayer.relocate` asks `PlaybackHost.findItems` for the address just before a file is opened. Files on a removed card must be closed within seconds (`onEject`), or Android kills the process.
- What the user typed survives process death: `LibraryUi.toBundle` for lists and drafts, `UnsavedLyrics` for lyrics, because a bundle is too small for them.

## Low-power mode and accessibility
- `Nour.calm` is true in low-power mode. New motion must ask it (`Nour.settle()` does) and new textures belong into `Look.calm()`.
- `Audit.kt` in the tests of `:ui` checks names and real sizes of all controls. Call it for every new screen. It must use `node.size`: `touchBoundsInRoot` is enlarged by Compose, also over neighbors.
- Scans run on threads of their own with a lower priority, so that they never slow the screen. The first search of a process happens when the panel opens, before anybody types.
- Look at new screens with `wm size 640x1136`, `wm density 320` and `font_scale 2.0`.

## Release
- See `docs/RELEASE.md`. Signing reads `keystore.properties`, which only the owner has. Never ask for the key or its passwords.
- The Baseline Profile in `app/src/main/generated/baselineProfiles` is source. CI makes a new one per pull request (artifact `baseline-profile`), because it needs Android 13. Look at it before committing it.
- After installing, Android compiles by the profile only later (at night, on the charger). To measure what it does: start once, wait, stop, then `cmd package compile -m speed-profile -f <app>`.
- When comparing two builds, install them in turns and look at medians: other programs on the PC change the numbers more than most code does.
- CI builds the release twice in different folders and compares the APKs. No dates, random values or paths may get in; own native libraries have no build ID for that reason.

## Workflow
- One branch and pull request per phase, small commits, docs updated with the code. Each phase compiles, runs and passes tests before the next.
- After each phase report what works, what was tested, what was not, and measured performance.
- Commit with the GitHub no-reply address, never a personal email.
- Local caches live in `.cache/` on D: (`GRADLE_USER_HOME`, `ANDROID_AVD_HOME`), because C: is short on space.
