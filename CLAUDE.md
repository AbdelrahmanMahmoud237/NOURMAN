# NOURMAN: working notes

## Name and branding
- Project and app name: **NOURMAN**. Full branding: **NOURMAN-MOON**.
- Wordmark: `NOUR` in gray (`#8A8D91`), everything after it in white, on near-black. Source: `docs/branding/wordmark.svg`.
- Application ID: `io.github.abdelrahmanmahmoud237.nourman` (cannot change after release).
- The launcher icon is a moon in eclipse (`ic_launcher_foreground.xml`, one color in `ic_launcher_monochrome.xml`). `tools/branding/icon.py` draws the icon for stores with the same numbers, and `Moonrise.Drawn` (`:ui`) at the start of the app: change all of them together.
- Pictures for README and stores show an invented collection: `tools/branding/demo.py music <folder>` makes songs and covers, `demo.py history <library.db>` a year of listening in a copy of the database. Never show anybody's real music.

## Decisions
- Android only, GPL-3.0-or-later, minSdk 26, targetSdk 37, compileSdk 37.2 (required by Compose). No permission for the internet, networks, Wi-Fi or the location in the merged manifest; `CheckPermissions` in `app/build.gradle.kts` stops every build that has one.
- Playback: libmpv behind a Media3 `SimpleBasePlayer` in a `MediaSessionService`. A second mpv instance runs only for crossfade.
- Room 3 with bundled SQLite and FTS5. Tracks have permanent IDs separate from file locations.
- TagLib for tags. Manual dependency wiring, no DI library.
- Native libraries are built from pinned, hash-checked source on Linux (GitHub Actions, F-Droid), never downloaded as binaries from third parties.
- MIDI is out of Phase 1; later via FluidSynth with a user-supplied soundfont. DRM files show a clear message.

## Modules
`:app` (activity, wiring) `:player` `:library` `:lyrics` (LRC, drafts and undo, styles, matching; no Android UI, no database) `:theme` (tokens, fonts, icons, basic parts) `:near` (two phones next to each other: radio, messages, files, playing together; no screens, only a notification) `:ui` (screens, view models, gestures) `:benchmark` (journeys, profile, measurements; not part of the app). The analysis of sound has no module of its own: the native part needs the FFmpeg libraries in `:player`, the rest is in `:library`. The home screen widgets have none either: they use the words, covers, looks, mixes and drawing code of `:ui`. Plus `native/` for build scripts. A module is added when it has real code.

## Design rules
- Dark studio console: near-black layered surfaces, 1dp hairline borders, radius 0-4dp, dense grid, monospace numerals, one strong accent.
- Grain and fog are pre-rendered and tiled, never computed per frame.
- Forbidden: glassmorphism, backdrop blur, large rounded cards, pill buttons, floating bubbles, bouncy springs.
- The user chose mockup B, **Eclipse** (Phase 3). Values live in `Palette` and `Typography` in `:theme`; screens never hard-code colors or fonts. Accent is coral `#FF6B57`, only for what plays or changes.
- `Palette` is made from a `Look`; use `Nour.colors`, `Nour.shape` (corners) and `Nour.row` (row height), never fixed values. The dark side of moons and rings is `Palette.disc`, which also works in light looks.
- The eclipse: a shadow with a curved coral rim crosses the current cover with playback progress. It moves with its cover when swiped, and follows the finger on the time line. Time runs left to right in every language; everything else mirrors.
- Fonts: Hanken Grotesk and DM Mono, bundled. Compose's path parser needs spaces around arc flags (`0 1 0`, not `010`).
- Compose Foundation only, no Material. Nothing bounces: motion settles with `Nour.settle()`, or with `Nour.glide()` (a critically damped spring) where a finger lets go with speed.
- Never invent content: no cover means an empty moon, no lyrics means no lyrics strip (the queue strip is there instead).
- A row does not repeat what its page says: in an album the rows have track numbers instead of the cover, and an artist only where it is another one. The song that plays, and one without a number, has its cover there as a small moon.

## Motion
- One idea for all pages (Phase 9): the new page passes over the old one like the moon over the sun, with a curved coral rim, while the old one lags behind (30 %) and goes dark. `Deck` does it for the tabs, `Stage` for opened pages, whose cover flies along (`Flights`), `Drawer` and the sheets from below. All follow the finger and can be caught.
- A page has one entrance: `rememberEntrance`, then `Modifier.arrives(entrance, place, how)` for its parts or `arriving(entrance) { }` for list items. `Arrivals` has the ways in. It plays once, also after turning the phone. An item inside `arriving` may emit several parts, so it is wrapped in a `Column`.
- From Android 12 on the start is one movement (`Moonrise`): the app takes the start picture over from Android, the moon of the icon stands over the page until that is there, and then becomes its moon and rises to its place. If the first page has no moon, it fades. It must never stay on the screen (`EveryPageTest.startPictureGoes`), so every activity takes it, also one that comes back. Only what lies on the way of the moon waits for it (`rememberEntrance(ready) { isBlocked }`). The page is drawn behind the picture before anybody sees it, so entrances that ran there are played again when the picture goes (`LocalVeil`, `playSeen`).
- Touch is an indication (`Touch.kt`): rows, tiles and text buttons tilt, icons send out a ring of light. Lists tilt as a whole when pulled past their end (`Table.kt`). Only drawing changes, never the layout.
- Signs that change are `PlayPause`, `LiveIcon`, `SignButton`: the new one is drawn stroke by stroke.
- What belongs together must change in the same frame. An effect comes one frame later, and the eye sees that: `rememberProgress` therefore gives each song a position of its own while composing, and `Passing.below` lets a covered page go before the deck knows that it arrived. The open player shows its cover only once it has landed (`CoverFlight.hasLanded`), and what lies on that cover flies with it (`CoverFlight.riding`). The clock of Compose tests leaves such frames out, a film shows them: `adb shell screenrecord`, then `tools/motion/flashes.py`. With `animator_duration_scale 5` the emulator is quick enough for every frame (the review of the year has a clock of its own, which this does not slow).
- What moves by itself starts after `firstFrame()`: the first frame of a page takes longest, and a movement that has begun before it jumps. A new movement must end the one that still waits (`moving?.cancel()`).
- Heavy work waits until the finger rests (`Quiet`), and after the start until the first page has come in (`rememberLull`). The shadow on the small cover glides in after the first page (`Progress.shadow`, `rememberDawn`): its curved edge in the very first picture made the start 0.2 s slower.
- What moves uses gradients of at most four steps, kept instead of made anew for every frame.
- What has to end at the edge of a moving shape is drawn over it with `BlendMode.SrcAtop`, in a layer of its own (`CompositingStrategy.Offscreen`), as `Moonrise.eclipse` does. That is simpler than cutting a path for every frame.
- The older software graphics of the emulator (`-gpu swiftshader_indirect`) crash now and then on Android 16 (exit code 139, no word in the log) when only the edge of a large circle with a gradient is in view: while pages pass over each other, or when the waves of `NearSky` are scrolled out at the top. Tried in Phase 10 with variants of one page, each on an emulator of its own. That is the emulator, not the app: with `swangle_indirect` and `lavapipe` it did not happen, nor with `-gpu host`, where movements look nearly as on a phone. CI uses `swangle_indirect` for the device tests on Android 16.
- Layers exist only while something moves. Android 8 cuts off clipped content outside of its layer, so a passing page has a layer of three widths.
- The light behind a page has the color of its cover (`Look.under(tone)`), unless the user chose a color for the fog.

## Text and screens
- Text runs in the direction of its content and is aligned by the layout: `Typography.on(direction)` sets both, so an English name in an Arabic layout keeps its full stops and brackets. What runs left to right in every language (time, charts) goes into `Directed(LayoutDirection.Ltr) { }`; never provide `LocalLayoutDirection` directly, because the alignment has to change, too. Lyrics stay aligned by their own language.
- A translation into a right-to-left language that begins with a Latin word needs U+200F in front.
- Android before 9 counts negative letter spacing also for letters hidden behind "…", so `display` has none from right to left.
- `isWide()` is a turned phone. There the closed player stands beside the bar, pictures beside the text, and the name of a list beside its tools. A keyboard leaves about 120 dp, so a panel may use the whole height, and "Save" stands beside the name.
- Beside a page of a turned phone lies the strip of the camera (`sidesPadding`). Light and bars must go on there (`barGround`, `TopBar`), or the page seems to be cut off.
- `Modifier.dissolves(top, bottom)` lets content fade at an edge without a layer for all of it.

## Gestures
- Everything follows the finger 1:1, can be caught mid-way, and has a button and a screen reader action (`RowAction`, `rowActions`). A new gesture needs all three.
- Only a finger lets go. Screen readers, the wheel of a mouse and the keys scroll lists as well, and Compose calls all of it `UserInput`. What moves along with a list inside must therefore use `followsLists`, never `nestedScroll`, or it stays halfway.
- `SheetState` drives the player, queue, lyrics and sound sheets. `rememberQueuePager` ties a pager to the queue: only a finger may turn a page into a skip.
- Behind an open panel the page can be seen, but neither the keys of a keyboard nor screen readers get there (`shownWhile(reach)`, `NourmanUi`). Whatever opens over the page needs `holdsKeys`, or a keyboard finds nothing in it.
- Hide covered layers with `shownWhile`, never by leaving them unplaced: pagers and lists only let go of old pages when they are placed, and each player page holds a full-size cover (`PagerTest`).
- A dragged queue entry moves on screen only. The player hears about it once, on release, because each change resends the whole queue. Playlists use the same `Reorder`: the drop waits until the list from the database shows the new order.
- Pages can be swiped on their head, on the bar, and wherever nothing else is swiped. On song rows the row wins, as long as it has a gesture.
- Back leads from another tab to the first one, and from there out of the app. From Android 13 on the first tab looks in while the finger pulls (`DeckState.pull`).
- `adb shell input swipe` waits for each event, so a slow first frame swallows a quick swipe. That is the tool, not the app.

## Customization
- `Look` (`:theme`) is everything about the appearance. It is saved as a map of only the values that differ from what lies below it, so later changes below still come through. Pages (songs, albums, ...) may only change `Look.OF_PAGES`.
- `Custom` (`:ui`) is the general look, presets, layout and gestures of the app. `Appearance`, one per process, keeps it in DataStore and combines it with the pages. `rememberTheme(appearance, pages)` gives the theme for a list of pages, the most general first.
- `LocalCustom` has the layout and gestures. For a new list column, player part, button or gesture: add it to the enum in `Custom.kt` and a label in `Labels.kt`. Saved orders get new entries by themselves; renaming an enum entry loses the user's setting.
- A layout is only saved where it differs from the default (`Ordered.encode`), so a new default reaches everybody who did not change it. `FIRST_COLUMNS` is what version 0.9.0 saved without being asked, and counts as the default.
- Database version 5 added `pages`: look and picture by kind and key. The scanner moves the rows of albums and folders whose files moved. Rows from a backup wait (`waiting/`) until a scan finds their song.
- Custom pictures lie in `files/pictures`, named by the hash of their content (32 hex digits). `Song.art` is the song's picture, else the album's, else the cover of the file. `PlayerConnection.setCovers` changes songs that are queued already.
- The editor draws its controls with `Contrast.fix(look)`, so a bad look can always be undone. Only the preview shows the raw look.
- `Backup` is a ZIP that begins with `nourman.json`. Nothing may change before all of it was read. Raise `FORMAT` only when older versions could not read it.
- `NourmanUi` draws nothing until the look was read, so the first frame can be empty. The app's own look must never wait for the database. The mix of the home page is read at the same time (`Home.begin`), so that it is there when the page is made. The library scan starts a second after the first page.
- Measure the start by "Fully drawn" in the log, not by "Displayed". It is said when the drawing of the complete page begins; that page stands on the screen when this frame is done (`dumpsys gfxinfo <app> framestats`, last times of the row).

## Build
```
./gradlew assembleDebug                         # needs native/prebuilt, see native/README.md
./gradlew testDebugUnitTest lintDebug
./gradlew :near:connectedDebugAndroidTest :player:connectedDebugAndroidTest :library:connectedDebugAndroidTest :ui:connectedDebugAndroidTest -Pnourman.abis=x86_64
native/build.sh arm64-v8a                       # Linux only
tools/fixtures/generate.py testdata/generated   # Linux only, needs ffmpeg, mpcenc, mac
```
- `:benchmark` needs a release build: `./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest -Pnourman.abis=x86_64`. It uses the music on the device and only adds files if there is none.
- On the owner's PC this task stops before it begins, because Gradle looks for desktop variants of Compose there; in CI it works. Instead build `:app:assembleBenchmarkRelease` and `:benchmark:assembleBenchmarkRelease`, install both APKs, and start class `<app id>.benchmark.Benchmarks` with `adb shell am instrument`.
- On Windows, get `native-<abi>` and `fixtures` from a CI run: `gh run download <run> -n native-x86_64 -D native/prebuilt/x86_64`.
- On this PC Java cannot open sockets under the shortened temp path (`ABDELR~1`). Run `. .cache/env.sh` first; it sets `-Djdk.net.unixdomain.tmpdir`.
- Test devices: AVD `nourman26` (Android 8, 2 GB RAM) and AVD `nourman36` (Android 16, image with Play Store, so without root). Emulator numbers catch regressions; they do not prove real phone speed.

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

## Several outputs at once
- mpv makes its audio track itself. With our patch (`native/patches/mpv-audiotrack.patch`) it makes a `SplitTrack`, which is an `AudioTrack` that can pass the sound on. The bridge hands the class over by its name and mpv looks for its constructor, so both must stay (`consumer-rules.pro`).
- With one output everything goes straight through. With more of them, the sound lies in a ring of 2.5 seconds (`Split`), and each output has a thread that reads it at a place of its own, because each needs a different time until something is heard. The first output is never moved: it is the clock for the others and for mpv.
- An output that comes in is silent until it is in step, and until nothing from before lies in its buffer (`Feed.steadyFrom`). Then up to 20 ms are made good by playing 0.4 % faster or slower, which nobody hears. More than that sounds like an echo and is cut out at once. What the user set (`trimMs`) and how long the output takes to start are remembered for each device.
- How long an output takes to start is measured when it starts. The first one played already when the others joined, so it is only a guess until the next start. Outputs begin together only if all of them were measured, or one hears an echo.
- mpv holds a lock of its own while it writes. `SplitTrack.write` must therefore never wait after `stop()`, or the next song never begins (`PlaybackEngineTest.closesSafelyAtAnyMoment`).
- mpv begins the next write a few microseconds after the last one. Another thread needs longer to wake up, so whoever wants to do something between two writes has to ask for it (`SplitTrack.asked`), or it can wait forever. Start, pause and the change to a `Split` are one step each under the same lock, and a write that ends is counted in the step that ends it. Such races showed themselves once in dozens of test runs; `OutputsTest.aBusyWriterLetsASecondOutputIn` provokes them.
- Another output is an `AudioTrack` of its own with `setPreferredDevice`. Android does not promise that this works: devices that share a path get the sound of the first one. So `Sink.arrived` looks where it really plays, and an output that is somewhere else ten times in a row is given up and marked as refused. `setPreferredDevice` on a track that plays makes a gap, so it is left out where Android chose the same device by itself.
- Two Bluetooth devices at once are only for the system (`setPreferredDevicesForStrategy`), and Android lists only the one that is active. `Context.openOutputSwitcher` opens the list of the phone, where some can add a second one.
- `Outputs` (one per process, in `PlayerSettings`) says who plays. The choice is not saved, and is forgotten after half an hour without music.
- Test devices have one output. `Outputs.pretend(2)` counts it as two, and `SplitTest` makes up outputs with clocks and delays of their own. What a real phone does with a cable, USB and Bluetooth together was never tried.

## Playing together
- The phone that leads only plays, and tells the next ten songs and its beats: "this place in the song is heard at this time" (`Beat`). The phone that follows does the rest. `Follower` is pure logic: it goes to where the other one will be, waits there paused, starts at the right moment, measures itself and catches up by at most 0.9 % of the speed. More than 50 ms off, it goes there again. `FollowerTest` plays it through with clocks that drift, slow phones and late messages.
- All times that two phones tell each other are `SystemClock.elapsedRealtimeNanos()`: that clock goes on while a phone sleeps. `PeerClock` finds out how far the other one is ahead, from the quickest of the last answers, because an answer is wrong by at most half of the time it took.
- `Ensemble` is where this meets the player. While a phone follows, `PlayerEnsemble` puts a `FollowPlayer` with an engine of its own into the media session, and the own player waits, paused and unchanged. Its buttons are wishes that go to the other phone. Other music from the library ends it and plays that.
- While `PlayerState.follows`, the queue, shuffle and repeat belong to the other phone. New buttons in the player have to ask for it.
- What mpv says about the time (`audio-pts`) is null until something was written, and goes on for up to 0.3 s after a pause. Opening or jumping while paused does not start the output. So beats of a paused player are not `exact`, and tests wait 0.6 s before they look whether it stands still.

## Phones nearby
- `Near` (one per process) is everything between two phones: one connection, questions, playing together, sending. It runs on the main thread. Nothing happens on a phone before somebody there said yes. `NearService` keeps the app alive as long as there is a connection; Android 17 also wants it for sound in the background.
- Classic Bluetooth, because it is the only way to another phone without the permission for networks. The connection is not paired. The app listens only while its page is open, or while it looks for a phone it has just lost.
- `Link` sends files in small pieces, and only 64 KB of them (24 KB while playing together) may be on the way. The radio takes hundreds of kilobytes at once, and an urgent message would wait behind them: 1 s without this limit, 0.28 s with the large and 0.06 s with the small one (`LinkTest`).
- What comes in is not trusted. `Wire` has a limit for every text, list and number, `briefName` cuts names of phones, `Shelf.fileName` those of files, and a file counts only when its hash fits. A new message gets a new number, older versions skip it. Raise `Wire.VERSION` only when two phones would misunderstand each other.
- A song is the same if hash and size are, else by names and length (`Library.findTwins`).
- Received files go through MediaStore. From Android 11 on, its music folder refuses types that Android does not know, such as APE, with an `IllegalArgumentException`. Those go to the downloads. After NOURMAN was installed anew, Android hides them from it until the user adds the folder.
- `PlayerParts` arranges the player. The cover never gets smaller than the buttons on it. Where the strip about the other phone does not fit, it takes the place of the strips for lyrics and the queue, so it must not be higher than those.
- Emulators have no radio. `near/src/shared` has a street with phones that are made up (`Street`, `Handset`) and an air between them that is as slow as the real one (`Air`). The tests of `:near` use it, and `TwoPhonesTest` in `:ui`: the whole app with its real player, beside a phone that is made up.
- `Orrery` (outputs) and `NearSky` (phones) are pictures that answer a finger. Below them, rows do the same for everybody else, so screen readers do not hear of the pictures. Pages take a state and one function for all actions (`NearPage`, `OutputsPage`), so tests can show every state without a second phone (`NearPagesTest`, `OutputsPageTest`).

## Library
- `Scanner` compares a `FileSource` with the database: unchanged size and date means the file is not opened. Lost files stay as rows with `missing`, so a returning or moved file (same size and content hash) gets its old ID back. Never merge when more than one file fits.
- Android reports hundreds of changes when an album is copied, so there are 3 seconds between two scans (`Requests`). Only the user does not wait for them (`Library.requestScan`).
- Song IDs are permanent and are the Media3 media IDs. Attach playlists, lyrics, art and overrides to the song ID.
- TagLib reads tags first; `MediaProbe` (FFmpeg, in `:player`) helps when TagLib finds no length, codec or text. TagLib trusts file extensions, so its technical data is dropped when it fails.
- `Song.art` names a cover (`<song id>-<dates>`), so a changed picture gets a new name and old copies are never shown. `Covers` in `:ui` loads and shrinks them, and keeps small ones in the cache folder.
- Covers are the largest use of memory (4 MB each at full size); mpv with both decks takes about 10 MB. A closed player loads one full cover, an open album another one, and the cover of the playing song is never pushed out. Rows take `TINY` (180 px), grids `SMALL` (360 px); both share a fixed limit, because `memoryClass` can be 512 MB on a 2 GB phone.
- Measure memory while many different songs of real length play. The songs of `library.py` hold a quarter of a second of sound: they race by, their covers pile up, and the numbers are 60 MB too high. Phase 9, release build, Android 8: 123 MB in the lists, 135 MB in the player, 143 MB with 10,041 songs in the queue.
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

## Listening history, statistics, review
- Database version 7 added `listens` (one row for every time a song was heard: start, minutes ahead of UTC, how long, whether it counts as a play), `listens_waiting` (rows of a backup whose song is not there yet) and `recents` (lists that were played from). Nothing of it leaves the phone, except in a backup the user writes.
- `PlayCounter` (`:player`) measures what is really heard; jumping does not count. It is the only source, plays of songs are counted by it, too.
- A day is the day on the clock where it was heard (`zone`), so travelling does not move evenings.
- `Statistics` reads for the screen and keeps what was read last, so pages come back at once. Queries were measured with 100,000 listens (`ListeningTest`): run them again after a change.
- Charts (`Charts.kt`): a day is a moon, lit by its share of the longest one; a year is a corona with one ray for each day. One color, the accent only for what the user points at, no second axis, time from left to right. Every mark has a text for screen readers.
- The review of a year (`Orbit` counts it, `Story` moves it on, `Chapters` draws it, `Cards` makes pictures to share) shows only what the history says and never compares with other people. A year needs enough music for one (`Orbit.enough`). Reviews do not go on by themselves in low-power mode or with a screen reader.
- Shared pictures go through a `FileProvider` that can only give the one file.
- The picture of the moon is drawn by `tools/branding/moon.py`, not a photograph.

## Home and mixes
- `Moon` calculates the real phase for 22:00. `Mixes` takes the songs whose energy lies as high among the others as the moon is lit; with too few analyzed songs they are drawn by lot, and the page says so.
- The moon needs no music. It is the first thing that anybody sees after installing, with the request for access below it. The mix and the shelves come in once the first songs are found.
- Chance is made from the number of the day, so a mix stays the same until tomorrow. A mix needs at least `Mixes.FEW` songs. Songs last between 45 seconds and 15 minutes; only where there are hardly any does the mix of the night take everything else, too.
- A mix is a list like others (`Scope.Mix`). Similar songs come from tempo, energy, brightness, genre, artist and year, two by the same people apart if possible.
- `KeepGoing` (`:player`) adds similar songs when the last one of the queue begins, if the user switched it on. It never starts music, and leaves repeat, a paused queue and "sleep after this song" alone.
- Whatever is added to `MpvPlayer` directly must go through `MediaItem.addressed()`; only the session does it by itself.

## Home screen widgets
- Plain `RemoteViews`: only classes with `@RemoteView`, only system fonts, no Glance. `Widgets` (one per process) looks at what a placed widget shows, `WidgetFaces` builds it, `WidgetArt` draws pictures with the code of the app.
- The classes `PlayerWidget`, `EclipseWidget`, `TonightWidget`, `WeekWidget` and `RecentsWidget` must keep their names after the release: placed widgets are bound to them. The same goes for the extras in `Entry`, which the shortcuts of the launcher use.
- A widget costs nothing while it is not placed. The eclipse moves every 10 seconds (60 in low-power mode), only while a song plays and the screen is on; the launcher counts the seconds itself.
- Buttons are broadcasts with `FLAG_INCLUDE_STOPPED_PACKAGES`, so they work after the app was stopped. `Widgets.recall` finds the last queue.
- Text grows with the font size as far as it fits (`fit`).
- Previews for the picker: run `WidgetTest`, then `tools/branding/widgets.py <folder with its pictures>`.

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
- Android gives the files of a memory card new MediaStore IDs when the card returns, and when it makes its list anew (or on a new phone), an old ID can belong to another file. So the player asks for the address each time it opens a song (`MpvPlayer.relocate`, `PlaybackHost.findItems`), and `Artwork` compares the place of the file before it takes a picture, because a wrong one would be kept.
- `Covers` remembers only that a file has no picture. What could not be read is tried again after each scan (`Covers.retry`).
- Files on a removed card must be closed within seconds (`onEject`), or Android kills the process.
- What the user typed survives process death: `LibraryUi.toBundle` for lists and drafts, `UnsavedLyrics` for lyrics, because a bundle is too small for them.

## Low-power mode and accessibility
- `Nour.calm` is true in low-power mode. New motion must ask it (`Nour.settle()` does) and new textures belong into `Look.calm()`.
- `Audit.kt` in the tests of `:ui` checks names and real sizes of all controls. Call it for every new screen. It must use `node.size`: `touchBoundsInRoot` is enlarged by Compose, also over neighbors.
- Scans run on threads of their own with a lower priority, so that they never slow the screen. The first search of a process happens when the panel opens, before anybody types.
- `EveryPageTest` opens all pages in five forms (`Forms.kt`: usual, small, 200 % text, turned, mirrored), those with a text field also with a keyboard, checks their controls and keeps pictures. The bars and the keyboard are made up in the right size, because those of the small test device would cover half of such a page. Before Android 11 an app takes everything that covers more than the real key bar for a keyboard, and hears of new bars only with the next drawing, so ask `densityOf(form)` first: it waits for that. Add new pages to it, and look at the pictures: a test does not see what is ugly. They lie in `ui/build/outputs/connected_android_test_additional_output`.
- Tests with the whole app begin from `WholeApp`. `TestApp` is the app of the test process and serves the player as NOURMAN does (`PlaybackHost`).

## Release
- See `docs/RELEASE.md`. Signing reads `keystore.properties`, which only the owner has. Never ask for the key or its passwords.
- The Baseline Profile in `app/src/main/generated/baselineProfiles` is source. CI makes a new one per pull request (artifact `baseline-profile`), because it needs Android 13. Look at it before committing it.
- "Send NOURMAN" (`SendPage.kt`) hands over `sourceDir` through a provider of its own, `AppFile`, without a copy. What gets passed on is what was installed, so a build that leaves this PC needs all processors phones have (`-Pnourman.abis=arm64-v8a,armeabi-v7a`) and a `versionCode` of its own. `LICENSE` and `THIRD_PARTY_NOTICES.md` travel in it (`assets/licenses`).
- Android's installer closes without a word if the app a file is opened from does not declare `REQUEST_INSTALL_PACKAGES` (Link to Windows, for example). The file is fine then: it has to be opened in the file manager.
- Plain Android takes no apps over Bluetooth: `ACCEPTABLE_SHARE_INBOUND_TYPES` of its Bluetooth app has ZIP, but not APK. Some makers, such as Xiaomi, added it. So the page names Quick Share, and an APK for Bluetooth goes into a ZIP.
- After installing, Android compiles by the profile only later (at night, on the charger). To measure what it does: start once, wait, stop, then `cmd package compile -m speed-profile -f <app>`.
- When comparing two builds, install them in turns and look at medians: other programs on the PC change the numbers more than most code does.
- CI builds the release twice in different folders and compares the APKs. No dates, random values or paths may get in; own native libraries have no build ID for that reason.

## Workflow
- One branch and pull request per phase, small commits, docs updated with the code. Each phase compiles, runs and passes tests before the next.
- After each phase report what works, what was tested, what was not, and measured performance.
- Commit with the GitHub no-reply address, never a personal email.
- Local caches live in `.cache/` on D: (`GRADLE_USER_HOME`, `ANDROID_AVD_HOME`), because C: is short on space.
