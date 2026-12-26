# Third-party notices

Native components. Exact source hashes are pinned in [native/versions.sh](native/versions.sh).

| Component | Version | License |
|---|---|---|
| mpv | 0.42.0, with [our changes](native/patches) | GPL-2.0-or-later |
| FFmpeg | 9.1 | LGPL-2.1-or-later |
| libopenmpt | 0.8.9 | BSD-3-Clause |
| libplacebo | 7.387.0 | LGPL-2.1-or-later |
| libass | 0.17.5 | ISC |
| FreeType | 2.15.0 | FTL or GPL-2.0 |
| HarfBuzz | 15.2.0 | MIT |
| FriBidi | 1.0.18 | LGPL-2.1-or-later |
| TagLib | 2.3.2 | LGPL-2.1 or MPL-1.1 |
| utfcpp (used by TagLib) | pinned commit | BSL-1.0 |
| SQLite (from AndroidX) | in sqlite-bundled 2.7.1 | Public domain |

TagLib and utfcpp are pinned in [library/src/main/cpp/CMakeLists.txt](library/src/main/cpp/CMakeLists.txt).

## Fonts

Unchanged files from google/fonts at commit `ba5b6e57f9ba58c967fbe54dafb5eaa12fcc77c9`. The license texts ship inside the app, in [theme/src/main/assets/licenses](theme/src/main/assets/licenses).

| Font | License | SHA-256 |
|---|---|---|
| Hanken Grotesk | OFL-1.1 | `813b3f8fa0965405669a89b38e51bbefd95eef6b8e20d1cb2d8c10cce062662f` |
| DM Mono | OFL-1.1 | `55b4c98f123daebb3ed27947ba47b2af00554fc6284d639a540bcef5e6258ad2` |

## Libraries

AndroidX (including Room, Paging, DataStore and WorkManager), Kotlin, Media3 and Guava are Apache-2.0.

Monkey's Audio (3-clause BSD) and Musepack tools are used only to create test files and are not part of the app.
