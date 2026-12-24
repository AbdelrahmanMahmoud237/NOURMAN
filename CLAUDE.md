# NOURMAN: working notes

## Name and branding
- Project and app name: **NOURMAN**. Full branding: **NOURMAN-MOON**.
- Wordmark: `NOUR` in gray (`#8A8D91`), everything after it in white, on near-black. Source: `docs/branding/wordmark.svg`.
- Application ID: `io.github.abdelrahmanmahmoud237.nourman` (cannot change after release).

## Decisions
- Android only, GPL-3.0-or-later, minSdk 26, targetSdk 37. No INTERNET or ACCESS_NETWORK_STATE in the merged manifest; CI enforces it.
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

## Workflow
- One branch and pull request per phase, small commits, docs updated with the code. Each phase compiles, runs and passes tests before the next.
- After each phase report what works, what was tested, what was not, and measured performance.
- Commit with the GitHub no-reply address, never a personal email.
- Local caches live in `.cache/` on D: (`GRADLE_USER_HOME`, `ANDROID_AVD_HOME`), because C: is short on space.
