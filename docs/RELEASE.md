# Making a release

## The key
Every release must be signed with the same key. If it is lost, nobody can update the app. Make it once, keep copies in two safe places, and never commit it:

```
keytool -genkeypair -v -keystore nourman.jks -alias nourman -keyalg RSA -keysize 4096 -validity 10000
```

Write `keystore.properties` in the root of the project. Git ignores it and all `.jks` files.

```
storeFile=/path/to/nourman.jks
storePassword=...
keyAlias=nourman
keyPassword=...
```

Without this file, release builds come out unsigned. That is what CI and F-Droid need.

## Steps
1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Write `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, at most 500 characters.
3. When the start or the lists have changed a lot, make the Baseline Profile anew (see below).
4. Merge into `main`. CI must pass.
5. Put the native libraries of that CI run into `native/prebuilt`, then run `./gradlew assembleRelease`.
6. Install `app/build/outputs/apk/release/app-release.apk` on a phone and try it.
7. Tag the commit `v<versionName>` and attach the APK to the release.

## Reproducible builds
The same source must give the same APK, whoever builds it and in whichever folder. CI builds the release twice in different folders and compares the files byte by byte. It also compares `libmpv` and FFmpeg for one ABI. Everything that goes into the APK must therefore be free of dates, random values and paths.

The tools must be the same: JDK 21, the NDK in `native/versions.sh`, and Linux.

## F-Droid
[fdroid/io.github.abdelrahmanmahmoud237.nourman.yml](fdroid/io.github.abdelrahmanmahmoud237.nourman.yml) is a draft of the build recipe. It goes into a merge request at [fdroiddata](https://gitlab.com/fdroid/fdroiddata) after the first tag exists. It was not yet run on F-Droid's build server.

## Baseline Profile
`app/src/main/generated/baselineProfiles` lists the code that the first seconds need. Android compiles it at installation, so the app starts faster. It is a source file: builds do not need a phone.

The CI job `profile` makes a new one on every pull request and offers it as the artifact `baseline-profile`. With a phone on Android 13 or later, `./gradlew :app:generateBaselineProfile` does the same.

`./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest` measures start and scrolling.
