# Third-party notices

Native components. Exact source hashes are pinned in [native/versions.sh](native/versions.sh).

| Component | Version | License |
|---|---|---|
| mpv | 0.42.0 | GPL-2.0-or-later |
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

AndroidX (including Room, Paging, DataStore and WorkManager), Kotlin, Media3 and Guava are Apache-2.0.

Monkey's Audio (3-clause BSD) and Musepack tools are used only to create test files and are not part of the app.
