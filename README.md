![NOURMAN-MOON](docs/branding/wordmark.svg)

# NOURMAN

A fully offline music player for Android: local files only, no network permission, no analytics, no ads.

**Status: all eight phases are built, version 0.9.0. There is no signed release yet, and nobody has tested the app on a real phone so far, only on emulators.**

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1_player.jpg" width="19%" alt="Player with the eclipse over the cover">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2_lyrics.jpg" width="19%" alt="Lyrics that fill word by word">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3_albums.jpg" width="19%" alt="Album grid">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4_search.jpg" width="19%" alt="Search in titles and lyrics">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5_equalizer.jpg" width="19%" alt="Equalizer">
</p>

Made with generated test music and covers.

## Goals
- Wide format support through libmpv and FFmpeg
- Fast on low-end phones (target: 2 GB RAM, Android 8)
- Synced lyrics, on-device vibe sorting and deep theming
- Full right-to-left support

## Roadmap
| Phase | Scope | State |
|---|---|---|
| 1 | Skeleton, playback engine, format tests | Built |
| 2 | Scanner, database, library browsing | Built |
| 3 | Now Playing, queue, gestures, design system | Built |
| 4 | Lyrics and search | Built |
| 5 | Playlists, folders, mixing, EQ | Built |
| 6 | Customization engine | Built |
| 7 | Vibe analysis, smart mix by tempo and energy | Built |
| 8 | Performance, accessibility, edge cases, release build | Built |

## Format support
"Tested" means CI generates a file, decodes it on Android emulators through the app's own playback engine, and checks that the right tone comes out at the right length.

| Format | Status |
|---|---|
| MP3, MP2 | Tested |
| AAC (M4A, ADTS), ALAC (M4A, CAF) | Tested |
| FLAC 16 and 24-bit (FLAC, Ogg), WavPack, TTA, Monkey's Audio (APE) | Tested |
| WAV (16, 24-bit, float, ADPCM), W64, AIFF, AU | Tested |
| Ogg Vorbis, Opus, Musepack (SV8) | Tested |
| WMA 1 and 2 | Tested |
| AC3, E-AC3, DTS | Tested |
| AMR narrowband and wideband | Tested |
| Matroska audio (MKA) with FLAC or Opus | Tested |
| DSD (DSF, DFF) | Tested, converted to PCM |
| MOD, XM, S3M, IT | Tested |
| WMA Pro, WMA Lossless, WMA Voice, Musepack SV7, TAK, Shorten, TrueHD | Decoder included, not tested: no free encoder for a test file yet |
| CUE sheets next to the audio file | Tested. Each track is a song of its own |
| MIDI | Not supported yet. Planned separately, needs a soundfont you supply |
| DRM-protected M4A files | Not playable. The app says so instead of failing silently |

## Library
- Finds music in Android's media index and in folders you add. Android 8 hides Opus, APE and tracker files from its music list, so the scanner looks at all files.
- Notices new, changed, moved and deleted files while open, at start, and twice a day in the background. Only new and changed files are read.
- A moved or renamed file keeps its identity, so everything attached to it stays. If two identical files make the answer unclear, the app does not guess.
- Browse by song, album, artist, album artist, genre, folder, year, vibe, recently added and most played. Each list remembers up to three levels of sorting.
- Covers come from inside the files, or from `cover`, `folder`, `front` or `album` pictures (JPG, PNG, WebP) next to them. From Android 13 on, apps cannot see pictures next to music. There the app asks Android for the cover instead. In folders you add yourself it sees them on every version.
- Mark songs as favorites. The mark stays with the song when its file moves.
- Your music files are only read, never changed. Pictures you choose for songs, albums, artists and folders are kept in the app.

## Player
While a song plays, a shadow crosses its cover like an eclipse and shows how much has passed.

Every gesture follows the finger and can be caught while it moves. Each one can also be done with a button or with the actions of a screen reader.

| Gesture | What it does | Other way |
|---|---|---|
| Swipe the cover or the closed player sideways | Previous or next song | Buttons |
| Drag the closed player up, the open one down | Open and close the player | Tap it, or the arrow |
| Pull up the strip below the controls | Open the lyrics, or the queue when the song has none | Tap it, or the buttons at the top |
| Drag the lyrics down by their top bar | Close the lyrics | The arrow |
| Tap a line of lyrics | Play from there | Screen reader action |
| Double-tap the left or right half of the cover | 10 seconds back or forward | Time line, screen reader actions |
| Swipe a song in the library | Play next, or add to the queue | Hold it to select, then the buttons; screen reader actions |
| Hold a song | Select several | Screen reader action |
| Drag the handle of a queue entry | Move it | Tap the handle for Up, Down and Remove |
| Swipe a queue entry | Remove it, with undo | Tap the handle |
| Drag the handle of a song in a playlist | Move it | Tap the handle for Up, Down and Remove |
| Hold a playlist or folder | Its options | Open it, then the button beside Shuffle |
| Drag a band of the equalizer up or down | Change it | Buttons below the graph, screen reader actions |
| Pinch the album grid | 2 to 5 covers per row | Buttons under Sort |

What a swipe over a song, the cover or the closed player does, double taps, holding the cover and the pinch can be changed or switched off under Customize.

Shuffling rearranges the queue you see, so it always shows what comes next. Turning it off brings the old order back.

After a restart, the queue is there again and waits where it was. Files you opened directly are the exception: Android takes back the permission to read them.

Cars and watches that show the queue get it up to 200 songs. With longer queues they still show the current song and its buttons.

## Customization
Under More, Customize. Everything applies at once, with a preview and undo.

- **Look:** all colors, gradients with two to six colors, an angle and movable marks, background pictures, film grain, fog, font (also your own), row height, corners from 0 to 4 dp and four icon styles. Five presets come with the app, and you can save your own.
- **Contrast:** a warning appears when text gets hard to read on its background, measured as in WCAG, also on gradients and pictures. One tap repairs it. The editor itself always stays readable.
- **Single pages:** songs, albums, artists, folders and playlists can have their own background and accent. A song takes from its album, the album from its folder, the folder from the app. Playlists take from the playlist folders they are in.
- **Pictures:** choose and cut a picture for a song, album, artist or folder. It stays with the song when the file moves.
- **Layout:** order or hide the lists, what a song row shows, the parts of the player, its playback buttons and the buttons at the top.
- **Gestures:** choose what swipes, double taps and holding the cover do.
- **Backup:** one ZIP file with all of this, plus pictures, fonts, sound settings and orders of lists. A damaged file changes nothing. Vibes and your choices for songs are in it, too. Music, playlists, lyrics and estimates are not; export playlists and lyrics as M3U and LRC. Access to folders has to be given again on a new phone.

## Low-power mode
Under Customize, Look. It leaves out grain, fog and background pictures and all movement that is only for show. By default it switches on together with Android's battery saver; you can also turn it on or off for good.

## Accessibility
- Every button and gesture works with a screen reader, and tests check that each control has a name and is at least 44 dp large (most are 48). The bands of the equalizer are narrower, because ten of them share the screen; buttons below the graph do the same.
- Texts follow Android's font size up to 200 %. Names of tabs and the equalizer's frequencies grow less, because they have no more room.
- Contrast warnings for your own colors, low-power mode for less movement, and everything mirrored for languages from right to left.
- Not done yet: a test by people who use TalkBack every day.

## When something goes wrong
- **Memory card removed:** playback pauses and keeps its place. When the card is back, songs, playlists and the queue are as before.
- **Files that cannot be played** are skipped with a message. After 20 in a row the player stops and waits at the first one.
- **Phone full:** the app keeps running and says that a change was not saved. The lyrics editor keeps your text.
- **Android ends the app in the background:** the open list, the search, a playlist you are editing and lyrics you did not save come back.
- **Damaged library:** the app sets the file aside as `library.db.damaged`, starts a new one, scans again and tells you. Playlists, lyrics and plays in it are then gone, so export what matters.
- **Permission taken back:** the app asks again. Once you allow it, everything is back.

## Playlists
- Make playlists by hand and drag songs into order. A song can be in a playlist more than once.
- Folders hold playlists, songs and other folders, as deep as you like. They exist only in the app. Playing a folder plays everything inside of it.
- Smart playlists find their songs by rules, such as "genre contains jazz" and "not played in the last 30 days". They look at names, year, length, bit rate, plays, dates, favorites, lossless files and lyrics, and can stop after a number of songs.
- Import and export M3U and M3U8. Songs are found by path, also when the list comes from a computer, then by name and length. The app names every song it did not find.
- When a file goes missing, its place in the playlist is kept until it comes back.

## Sound
- Songs follow each other without a gap, or with a crossfade of 1 to 12 seconds. Songs of one album are not mixed unless you want that.
- Equalizer with ten bands, up to ten free bands (around, below or above any frequency), presets and your own presets. The curve on screen is calculated with the same formulas that change the sound, and tests compare the two.
- ReplayGain by song or by album, with a gain for files that have no such tag. The app does not measure loudness itself.
- Speed from 50 to 200 % without changing the pitch, and pitch by half tones without changing the speed.
- Shuffle can prefer favorites, or songs you have not heard for long. Every song still plays once.
- Smart mix is another way to shuffle: tempo and energy change little from one song to the next. It uses the estimates below. It changes the order only, and does not match beats.
- Sleep timer by minutes, with a fade at the end, or after the current song.
- Recordings of 15 minutes or more go on where you left them.

## Vibes
The app hears your songs on the device and estimates tempo, energy, loudness, brightness and the range from loud to quiet. Vibes are lists of songs that fit rules about these values.

- Chill, Hype, Dark, Focus and Melancholy are there from the start. Rename them, change their rules, delete them, or make your own.
- Say "always" or "never" for a song, or for many at once. That counts more than the rules.
- Songs are heard while the phone charges, or at once when you start it. You can stop at any time, and it goes on where it was.
- **These are estimates, and they can be wrong.** Of long songs, three parts of 30 seconds are heard. The tempo is sometimes twice or half of what you would tap. Tests check the measurements with sounds made for it, but nobody has compared them with a large collection of real music yet.
- Songs can also be sorted by tempo and energy, and smart playlists can use all of these values.

## Lyrics
- Shown from inside the song file (ID3, Vorbis comments, MP4, APE tags, with times where the file has them) or from an `.lrc` or `.txt` file of the same name next to it. From Android 13 on, apps only see such files in folders you add yourself.
- Plain, timed by line, or timed by word. Lines glide to their place, and words fill with color as they are sung, in the direction they are read.
- Import single files or whole folders. A file goes to a song by itself only when at least two things agree, such as title and artist. The others wait under More, Import lyrics, for your decision.
- The editor changes text, sets times by tapping along line by line or word by word, moves one or all times, and has undo and redo. Your version stays in the app. Export it as `.lrc` wherever you like.
- Choose font (also your own TTF or OTF), size, weight, spacing, alignment, colors, highlight, movement and background, for all songs or for one.
- For wireless headphones that play late, all lyrics can be shown later.

## Search
One field searches titles, artists, albums and every line of lyrics. A line you tap plays its song from there. Accents, Arabic vowel marks, different forms of the same Arabic letter and an attached article make no difference. Languages written without spaces, such as Chinese, Japanese and Thai, are searched by any part of the text.

## Build
You need JDK 17 or newer, the Android SDK, and the native libraries: build them on Linux with `native/build.sh <abi>`, or download the `native-<abi>` artifacts of a CI run into `native/prebuilt/<abi>/`. Then run `./gradlew assembleDebug`. See [native/README.md](native/README.md).

`./gradlew assembleRelease` makes the release app. It is unsigned until you add a key; [docs/RELEASE.md](docs/RELEASE.md) explains that, the reproducible builds, the draft for F-Droid and the benchmarks.

## Not built
- **Editing tags and covers inside music files.** The app only reads your files. Own pictures and lyrics stay in the app.
- MIDI playback.

## License
GPL-3.0-or-later. See [LICENSE](LICENSE), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [CONTRIBUTING.md](CONTRIBUTING.md).
