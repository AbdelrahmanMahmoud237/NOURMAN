![NOURMAN-MOON](docs/branding/wordmark.svg)

# NOURMAN

A fully offline music player for Android: local files only, no network permission, no analytics, no ads.

**Status: Phase 1 in development. There is no usable release yet.**

## Goals
- Wide format support through libmpv and FFmpeg
- Fast on low-end phones (target: 2 GB RAM, Android 8)
- Synced lyrics, on-device vibe sorting and deep theming
- Full right-to-left support

## Roadmap
| Phase | Scope | State |
|---|---|---|
| 1 | Skeleton, playback engine, format tests | In progress |
| 2 | Scanner, database, library browsing | Not started |
| 3 | Now Playing, queue, gestures, design system | Not started |
| 4 | Lyrics and search | Not started |
| 5 | Playlists, folders, mixing, EQ | Not started |
| 6 | Customization engine | Not started |
| 7 | Vibe analysis | Not started |
| 8 | Performance, accessibility, edge cases, release build | Not started |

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
| CUE sheets | Phase 2 |
| MIDI | Planned separately, needs a soundfont you supply |
| DRM-protected files | Not supported. A clear message is planned for Phase 2 |

## Build
You need JDK 17 or newer, the Android SDK, and the native libraries: build them on Linux with `native/build.sh <abi>`, or download the `native-<abi>` artifacts of a CI run into `native/prebuilt/<abi>/`. Then run `./gradlew assembleDebug`. See [native/README.md](native/README.md).

## License
GPL-3.0-or-later. See [LICENSE](LICENSE), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [CONTRIBUTING.md](CONTRIBUTING.md).
