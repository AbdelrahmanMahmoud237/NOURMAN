#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds the Monkey's Audio encoder (3-clause BSD), used only to create the APE test file.
set -euo pipefail
work=$(mktemp -d)
curl -fsSL --retry 5 -o "$work/mac.zip" https://monkeysaudio.com/files/MAC_1373_SDK.zip
echo "5d63001d69690e5f9459d319efe294ad53c8e3c51ab4352483d5e2cf3b500e65  $work/mac.zip" | sha256sum -c -
unzip -q "$work/mac.zip" -d "$work/src"
cmake -S "$work/src" -B "$work/build" -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED=OFF
cmake --build "$work/build" -j"$(nproc)"
install -m755 "$(find "$work/build" -type f -executable -name 'mac*' ! -name '*.so*' | head -1)" "${1:?target}/mac"
