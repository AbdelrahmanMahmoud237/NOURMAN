# Native libraries

`build.sh <abi>` builds libmpv, FFmpeg and their dependencies from the hash-pinned sources in `versions.sh`. Output goes to `native/prebuilt/<abi>/` and is never committed.

It needs Linux and the exact NDK revision in `versions.sh`. On Windows or macOS, download the `native-<abi>` artifacts from the latest CI run and unpack each into `native/prebuilt/<abi>/`.

FFmpeg is built without network protocols, encoders, muxers or video decoders.
