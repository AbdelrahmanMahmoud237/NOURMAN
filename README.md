![NOURMAN-MOON](docs/branding/wordmark.svg)

# NOURMAN

A fully offline music player for Android: local files only, no network permission, no tracking, no ads.

**Status: all ten phases are built, version 0.11.0. There is no signed release yet. Version 0.9.0 was tried on one phone with Android 16; 0.10.0 was only installed and started there. What is new since then ran only on emulators so far. [Everything with Bluetooth](#together) was only tried with simulated phones: emulators have no radio.**

<p align="center">
  <img src="docs/media/motion.webp" width="270" alt="Moving picture: the moon is turned, pages pass over each other, an album opens, and the player follows the finger">
</p>

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1_home.jpg" width="24%" alt="Home page with tonight's moon and its mix">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2_player.jpg" width="24%" alt="Player with the eclipse over the cover">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3_albums.jpg" width="24%" alt="Album grid">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4_lyrics.jpg" width="24%" alt="Lyrics that fill word by word">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5_listening.jpg" width="24%" alt="A month of listening, one moon for each day">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6_review.jpg" width="24%" alt="The review of a year, one ray for each day">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7_widgets.jpg" width="24%" alt="Widgets on the home screen">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8_equalizer.jpg" width="24%" alt="Equalizer">
</p>

The songs, artists, covers and the listening history in these pictures are invented.

## Goals
- Wide format support through libmpv and FFmpeg
- Fast on low-end phones (target: 2 GB RAM, Android 8)
- Synced lyrics, on-device vibe sorting and deep theming
- Mixes, listening statistics and a yearly review without anybody else knowing what you hear
- Music together with whoever is next to you, without the internet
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
| 9 | New motion and design, home page with mixes, listening statistics, yearly review, widgets | Built |
| 10 | Several outputs at once, two phones that play in step, songs sent to a phone nearby | Built |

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

## Home
The app opens with the moon as it stands in the sky tonight, and with a mix as lively as the moon is bright: quiet songs around the new moon, lively ones around the full moon. Turn the moon with your finger to get another mix.

- Below it are the albums, artists and playlists you played last, your week, new albums, and more mixes: what you play on repeat, what you have not heard for long, what you played a year ago, genres you like, forgotten favorites, songs you never played, and songs like one you know well.
- A mix stays the same until tomorrow. It is a list like any other, and you can keep it as a playlist.
- How lively a song is comes from the estimates [below](#vibes). Until enough songs were analyzed, tonight's mix is drawn by lot, and the page says so.
- Every song can show similar songs. With "Keep the music going" (off at first), the queue gets more of them when its last song begins.

## Listening
What you hear adds up to statistics that never leave the phone, except in a backup you save. You can switch this off or delete all of it.

- How long you listened in a week, a month, a year or ever, compared with the same days before. A day is a moon: the longer you listened, the fuller it is. A year is a corona with one ray for each day. Touch a day or month to read it.
- Plays, songs, artists and new songs, the hours when you listen, top songs, artists, albums and genres, how lively your music was, and your days in a row.
- The history shows everything you heard, day by day.
- A song counts as played once half of it or four minutes were heard. Jumping ahead does not count.

**Your year.** In December and January the home page opens a review of the year in eleven parts: how much music it was, all songs as a sky of stars, the song and the artist of your year, a song for each month, your hours, and a moon that waxes when you try many songs and wanes when you return to your favorites. Under Listening it is there all year round, also for past years. Tap to go on, hold to stop. You can share or save three pictures of it, and make its songs a playlist. It shows only what the phone remembers, and never compares you with other people.

## Home screen widgets
Player (from a strip to a large card with the next songs), Eclipse (the cover as a moon on your wallpaper; a tap plays or pauses), Tonight's moon, Listening this week, and Jump back in. They use the colors of the app, and you choose how much of your wallpaper shines through. Add them on your home screen, or under More, Home screen widgets.

## Together
<p>
  <img src="docs/media/outputs.jpg" width="24%" alt="Outputs as moons that circle the cover, each on an orbit of its own">
  <img src="docs/media/finding.jpg" width="24%" alt="Phones nearby as moons around this phone, the closer the fuller">
  <img src="docs/media/together.jpg" width="24%" alt="Two phones in step: a total eclipse with its corona, 3 ms apart">
  <img src="docs/media/sending.jpg" width="24%" alt="Songs travel in an arc from one phone to the other">
</p>

The app's own pages, drawn on a computer with made-up phones and songs.

### Several outputs at once
Under More, Outputs, or with the button at the top of the player. What can play now circles the cover as moons: tap one to switch it on. The speaker, headphones with a cable, USB, HDMI and one Bluetooth device can play at the same time.

- The app measures how late each output is and moves them until they play in step. An output joins or leaves without a gap in the music.
- Each output has its own volume. If you still hear an echo, lead its moon along its orbit, or use the slider: up to half a second earlier or later.
- After half an hour without music, only the usual output is on again. Nobody should be surprised by a loudspeaker the next day.
- **Not every combination works on every phone.** Android decides that, and often the speaker and a cable share one path. If a phone sends an output somewhere else, the app notices it, switches it off and says so.
- **Two pairs of Bluetooth headphones on one phone** are beyond what an app may do: Android plays to one Bluetooth device at a time. Some phones can add a second one themselves (LE Audio sharing from Android 16 on with matching headphones, Dual Audio on Samsung phones). The page opens that list. On all others, two phones can play together, each with its own headphones.

### Two phones, one song
Two phones that have NOURMAN connect directly over Bluetooth. There is no account, and neither the internet nor your location is needed. Open More, Phones nearby on both, let one of them be found, and search on the other.

- One phone invites, the other one agrees, and from then on both play the same song at the same moment, each from its own file. In between, the clocks of both phones are compared all the time.
- Whoever invited chooses the music. The buttons of both phones work for both: play, pause, next, another place in the song.
- The same song is recognized by its content, or by its names and its length if the files differ. When one is missing, the other phone can send it.
- A call silences only the phone that gets it. When the connection breaks off, both look for each other for a minute and go on by themselves.
- Bluetooth headphones do not say how late they are. A slider moves the sound of each phone until the echo is gone.
- Limits: two phones, not more. Shuffle, repeat, speed and pitch are those of the phone that leads, and songs are not faded into each other meanwhile.

### Songs for the phone next to you
Select songs, an album, a playlist or the whole queue, and send all of it at once.

- The other phone is asked first, and sees what comes, how large it is, and how much room is left. Songs it already has are not sent.
- Every file is compared with the original after it arrived. It then lies in `Music/NOURMAN`, or in `Download/NOURMAN` if Android does not know its format as music, and is in the library at once.
- If the connection breaks off, the rest can be sent later.
- **Bluetooth is slow:** expect 20 to 50 seconds for an MP3. The page says how long it will take before you start. For hundreds of songs, the button "Send with another app" gives the same selection to Quick Share, for example, which uses Wi-Fi. NOURMAN itself cannot, because that needs the permission for networks.
- An album in one file with a CUE sheet arrives as one long song.

Nothing plays and nothing is sent before somebody agreed on the other phone. The two phones are not paired in the Android settings, so somebody with special equipment nearby could get in between and read along: names of songs, and the songs you send.

## Pass it on
Under More, Send NOURMAN. The app hands over the very file it was installed from, so every phone that has it can give it to the next one, for example with Quick Share. It needs no internet and no extra permission, and nothing else goes along: no music, no lists, no settings. Bluetooth works only with some phones, because plain Android refuses apps that come that way.

On the other phone, open the file in the file manager. Android lets only some apps install others, and with the rest, such as Link to Windows, nothing happens at all.

## Library
- Finds music in Android's media index and in folders you add. Android 8 hides Opus, APE and tracker files from its music list, so the scanner looks at all files.
- Notices new, changed, moved and deleted files while open, at start, and twice a day in the background. Only new and changed files are read.
- A moved or renamed file keeps its identity, so everything attached to it stays. If two identical files make the answer unclear, the app does not guess.
- Browse by song, album, artist, album artist, genre, folder, year, vibe, recently added, recently played and most played. Each list remembers up to three levels of sorting.
- Covers come from inside the files, or from `cover`, `folder`, `front` or `album` pictures (JPG, PNG, WebP) next to them. From Android 13 on, apps cannot see pictures next to music. There the app asks Android for the cover instead. In folders you add yourself it sees them on every version.
- Mark songs as favorites. The mark stays with the song when its file moves.
- Your music files are only read, never changed. Pictures you choose for songs, albums, artists and folders are kept in the app.

## Player
While a song plays, a shadow crosses its cover like an eclipse and shows how much has passed. Pages move by the same idea: the new one passes over the old one with a curved rim of light, and the cover you tapped flies to its place. Rows and tiles tilt under your finger, buttons answer with a ring of light, and lists tilt when you pull them past their end. Nothing bounces, and low-power mode leaves all of it out.

Every gesture follows the finger and can be caught while it moves. Each one can also be done with a button or with the actions of a screen reader.

| Gesture | What it does | Other way |
|---|---|---|
| Swipe the cover or the closed player sideways | Previous or next song | Buttons |
| Drag the closed player up, the open one down | Open and close the player | Tap it, or the arrow |
| Pull up the strip below the controls | Open the lyrics, or the queue when the song has none | Tap it, or the buttons at the top |
| Drag the lyrics down by their top bar | Close the lyrics | The arrow |
| Tap a line of lyrics | Play from there | Screen reader action |
| Double-tap the left or right half of the cover | 10 seconds back or forward | Time line, screen reader actions |
| Swipe a page sideways at its top, or drag along the bar at the bottom | Go to the next list | Tap its name in the bar |
| Turn the moon on the home page | A quieter or livelier mix | Buttons below the moon |
| Swipe a song in the library | Play next, or add to the queue | Hold it to select, then the buttons; screen reader actions |
| Hold a song | Select several | Screen reader action |
| Drag the handle of a queue entry | Move it | Tap the handle for Up, Down and Remove |
| Swipe a queue entry | Remove it, with undo | Tap the handle |
| Drag the handle of a song in a playlist | Move it | Tap the handle for Up, Down and Remove |
| Hold a playlist or folder | Its options | Open it, then the button beside Shuffle |
| Drag a band of the equalizer up or down | Change it | Buttons below the graph, screen reader actions |
| Tap a moon on the page of the outputs, or lead it along its orbit | Switch the output on or off, or change its timing | The list and the sliders below |
| Tap the moon of a phone nearby | Connect with it | The list below |
| Pinch the album grid | 2 to 5 covers per row | Buttons under Sort |

What a swipe over a song, a page, the cover or the closed player does, double taps, holding the cover and the pinch can be changed or switched off under Customize. Without a gesture on songs, pages can be swiped there, too.

Shuffling rearranges the queue you see, so it always shows what comes next. Turning it off brings the old order back.

After a restart, the queue is there again and waits where it was. Files you opened directly are the exception: Android takes back the permission to read them.

Cars and watches that show the queue get it up to 200 songs. With longer queues they still show the current song and its buttons.

## Customization
Under More, Customize. Everything applies at once, with a preview and undo.

- **Look:** all colors, gradients with two to six colors, an angle and movable marks, background pictures, film grain, fog, font (also your own), row height, corners from 0 to 4 dp and four icon styles. Albums, artists and the player glow in the color of their cover, or always the same. Five presets come with the app, and you can save your own.
- **Contrast:** a warning appears when text gets hard to read on its background, measured as in WCAG, also on gradients and pictures. One tap repairs it. The editor itself always stays readable.
- **Single pages:** songs, albums, artists, folders and playlists can have their own background and accent. A song takes from its album, the album from its folder, the folder from the app. Playlists take from the playlist folders they are in.
- **Pictures:** choose and cut a picture for a song, album, artist or folder. It stays with the song when the file moves.
- **Layout:** order or hide the lists, what a song row shows, the parts of the player, its playback buttons and the buttons at the top.
- **Gestures:** choose what swipes, double taps and holding the cover do.
- **Backup:** one ZIP file with all of this, plus pictures, fonts, sound settings and orders of lists. A damaged file changes nothing. Vibes, your choices for songs and your listening history are in it, too. Music, playlists, lyrics and estimates are not; export playlists and lyrics as M3U and LRC. Access to folders has to be given again on a new phone.

## Low-power mode
Under Customize, Look. It leaves out grain, fog and background pictures and all movement that is only for show. Widgets are drawn less often. By default it switches on together with Android's battery saver; you can also turn it on or off for good.

## Accessibility
- Every button and gesture works with a screen reader, and tests check that each control has a name and is at least 44 dp large (most are 48). The bands of the equalizer are narrower, because ten of them share the screen; buttons below the graph do the same.
- Tests open every page on a usual, a small and a turned phone, with text at 200 %, and mirrored.
- Texts follow Android's font size up to 200 %. Names of tabs and the equalizer's frequencies grow less, because they have no more room.
- Contrast warnings for your own colors, low-power mode for less movement, and everything mirrored for languages from right to left. Charts have a text for each day, month and hour.
- Not done yet: a test by people who use TalkBack every day.

## When something goes wrong
- **Memory card removed:** playback pauses and keeps its place. When the card is back, songs, playlists and the queue are as before.
- **Files that cannot be played** are skipped with a message. After 20 in a row the player stops and waits at the first one.
- **Phone full:** the app keeps running and says that a change was not saved. The lyrics editor keeps your text.
- **Android ends the app in the background:** the open list, the search, a playlist you are editing and lyrics you did not save come back.
- **Damaged library:** the app sets the file aside as `library.db.damaged`, starts a new one, scans again and tells you. Playlists, lyrics, plays and the listening history in it are then gone, so export what matters.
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

## Permissions
| Permission | For | When you say no |
|---|---|---|
| Music and audio, or storage before Android 13 | Finding and playing your music | Only folders you add and files you open can be played |
| Notifications | The player in the notification bar, progress while songs are analyzed or sent, questions of a phone nearby | Everything else works |
| Nearby devices, from Android 12 on | The page "Phones nearby" and nothing else. Asked for only there, and never used to find out where you are | Playing together and sending songs over Bluetooth do not work |
| Storage, only on Android 8 and 9 | Keeping songs from another phone. Asked for only then | Songs cannot be taken |

Android grants the rest without a question: Bluetooth on Android 11 and older, going on in the background, staying awake while music plays, and looking for new music after a restart.

The app has no permission for the internet, networks, Wi-Fi or the location. The build stops if one of them gets in. On Android 11 and older, looking for phones would need the location, so NOURMAN does not search there: let the phone be found, or pair the two in the settings.

## Not built
- **Editing tags and covers inside music files.** The app only reads your files. Own pictures and lyrics stay in the app.
- MIDI playback.

## License
GPL-3.0-or-later. See [LICENSE](LICENSE), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [CONTRIBUTING.md](CONTRIBUTING.md).
