#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds libmpv and FFmpeg for one Android ABI from pinned source.
# Usage: ANDROID_NDK_HOME=... native/build.sh arm64-v8a|armeabi-v7a|x86_64
# Needs Linux with: meson ninja nasm pkg-config python3 make gcc curl xz patch
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=versions.sh
. "$here/versions.sh"

abi=${1:?ABI required}
case $abi in
  arm64-v8a)   triple=aarch64-linux-android;    host=aarch64-linux-android; family=aarch64; cpu=armv8-a; ffarch=aarch64 ;;
  armeabi-v7a) triple=armv7a-linux-androideabi; host=arm-linux-androideabi; family=arm;     cpu=armv7-a; ffarch=arm ;;
  x86_64)      triple=x86_64-linux-android;     host=x86_64-linux-android;  family=x86_64;  cpu=x86-64;  ffarch=x86_64 ;;
  *) echo "Unknown ABI: $abi" >&2; exit 2 ;;
esac

ndk=${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME}
grep -q "Pkg.Revision = $NDK_REVISION" "$ndk/source.properties" || {
  echo "NDK $NDK_REVISION is required, found:" >&2; cat "$ndk/source.properties" >&2; exit 1; }

downloads=$here/work/downloads
work=$here/work/$abi
src=$work/src
prefix=$work/prefix
out=$here/prebuilt/$abi
jobs=$(nproc)
bin=$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin
rm -rf "$work" "$out"
mkdir -p "$downloads" "$src" "$prefix/lib/pkgconfig" "$work/bin" "$out/lib"

# Reproducibility: fixed locale, time and paths.
export LC_ALL=C TZ=UTC SOURCE_DATE_EPOCH=1767225600 PYTHONHASHSEED=0
export CC=$bin/$triple$ANDROID_API-clang CXX=$bin/$triple$ANDROID_API-clang++
export AR=$bin/llvm-ar RANLIB=$bin/llvm-ranlib STRIP=$bin/llvm-strip NM=$bin/llvm-nm
flags="-O2 -fPIC -ffile-prefix-map=$work=/nourman -ffile-prefix-map=$ndk=/ndk"

fetch() { # name sha url destination
  local file=$downloads/$1-${2:0:12}
  if [ ! -f "$file" ]; then
    curl -fsSL --retry 5 --retry-all-errors -o "$file.part" "$3"
    mv "$file.part" "$file"
  fi
  echo "$2  $file" | sha256sum -c --quiet - || { echo "Hash mismatch: $1 ($3)" >&2; rm -f "$file"; exit 1; }
  mkdir -p "$4"
  tar -xf "$file" -C "$4" --strip-components=1
}
while IFS='|' read -r name sha url; do
  [ -z "$name" ] || fetch "$name" "$sha" "$url" "$src/$name"
done <<<"$SOURCES"
while IFS='|' read -r name sha url; do
  [ -z "$name" ] || fetch "$name" "$sha" "$url" "$src/libplacebo/3rdparty/$name"
done <<<"$PLACEBO_SUBMODULES"
# Our own small changes. Each patch says what it is for.
for change in "$here"/patches/mpv-*.patch; do
  patch -d "$src/mpv" -p1 --fuzz=0 <"$change"
done

# Static dependencies need their private libraries, and host .pc files must never leak in.
cat >"$work/bin/pkg-config" <<EOF
#!/bin/sh
export PKG_CONFIG_LIBDIR="$prefix/lib/pkgconfig" PKG_CONFIG_PATH=
exec $(command -v pkg-config) --static "\$@"
EOF
chmod +x "$work/bin/pkg-config"
# The NDK ships zlib without a .pc file.
cat >"$prefix/lib/pkgconfig/zlib.pc" <<EOF
Name: zlib
Description: NDK zlib
Version: 1.2.11
Libs: -lz
EOF

cat >"$work/cross.txt" <<EOF
[binaries]
c = '$CC'
cpp = '$CXX'
ar = '$AR'
nm = '$NM'
strip = '$STRIP'
pkg-config = '$work/bin/pkg-config'
[built-in options]
c_args = [$(printf "'%s'," $flags)]
cpp_args = [$(printf "'%s'," $flags)]
[host_machine]
system = 'android'
cpu_family = '$family'
cpu = '$cpu'
endian = 'little'
EOF

log() { printf '\n=== [%s] %s\n' "$abi" "$*"; }
# FFmpeg and mpv write the options they were built with into the libraries. The folders in them differ on every machine.
hide_paths() { sed -i -e "s#$work#/nourman#g" -e "s#$ndk#/ndk#g" "$@"; }
# Meson must not see the cross compiler as the build machine's compiler.
meson_lib() { # name, extra options...
  local name=$1; shift
  log "$name"
  env -u CC -u CXX -u AR -u RANLIB -u STRIP -u NM \
    meson setup "$work/build-$name" "$src/$name" --cross-file "$work/cross.txt" \
      --prefix "$prefix" --libdir lib --buildtype release --wrap-mode nofallback \
      --auto-features disabled "$@"
  # Only a text about the build. mpv is the one that also keeps it.
  [ "$name" != mpv ] || hide_paths "$work/build-mpv/config.h"
  env -u CC -u CXX -u AR -u RANLIB -u STRIP -u NM ninja -C "$work/build-$name" -j"$jobs" install
}

meson_lib freetype   -Ddefault_library=static
meson_lib fribidi    -Ddefault_library=static -Ddocs=false -Dbin=false -Dtests=false
meson_lib harfbuzz   -Ddefault_library=static
meson_lib libass     -Ddefault_library=static -Drequire-system-font-provider=false
meson_lib libplacebo -Ddefault_library=static -Ddemos=false

log libopenmpt
mkdir "$work/build-libopenmpt"
(cd "$work/build-libopenmpt"
  CFLAGS=$flags CXXFLAGS=$flags PKG_CONFIG=$work/bin/pkg-config \
  "$src/libopenmpt/configure" --host="$host" --prefix="$prefix" --enable-static --disable-shared \
    --disable-openmpt123 --disable-examples --disable-tests --disable-doxygen-doc \
    --without-zlib --without-mpg123 --without-ogg --without-vorbis --without-vorbisfile \
    --without-portaudio --without-portaudiocpp --without-sndfile --without-flac
  make -j"$jobs" install)

log ffmpeg
# Android's C++ runtime is libc++, while configure assumes GNU libstdc++.
sed -i '/^enabled libopenmpt /s/-lstdc++/-lc++_shared -lm/g' "$src/ffmpeg/configure"
decoders=aac,aac_latm,aac_fixed,ac3,eac3,alac,amrnb,amrwb,ape,atrac1,atrac3,atrac3al,atrac3p,atrac3pal,cook,dca,dsd_lsbf,dsd_msbf,dsd_lsbf_planar,dsd_msbf_planar,dst,flac,gsm,gsm_ms,mlp,truehd,mp1,mp1float,mp2,mp2float,mp3,mp3float,mp3adu,mp3on4,mpc7,mpc8,nellymoser,opus,qcelp,qdm2,ra_144,ra_288,shorten,sipr,speex,tak,tta,vorbis,wavpack,wmalossless,wmapro,wmav1,wmav2,wmavoice,'pcm_*','adpcm_*'
demuxers=aa,aac,ac3,aiff,amr,amrnb,amrwb,ape,asf,au,avi,caf,dsf,dts,dtshd,eac3,flac,gsm,iff,libopenmpt,matroska,mlp,mov,mp3,mpc,mpc8,mpegts,ogg,oma,rm,shorten,sox,tak,truehd,tta,voc,w64,wav,wsd,wv,xwma,'pcm_*'
parsers=aac,aac_latm,ac3,adx,amr,cook,dca,flac,gsm,mlp,mpegaudio,opus,sipr,tak,vorbis
filters=abuffer,abuffersink,acompressor,acrossfade,acrossover,aecho,aeval,afade,aformat,afftfilt,alimiter,allpass,amix,anequalizer,anull,aresample,asetnsamples,asetrate,asplit,astats,atempo,atrim,bandpass,bandreject,bass,biquad,channelmap,crossfeed,dynaudnorm,ebur128,equalizer,extrastereo,firequalizer,highpass,highshelf,loudnorm,lowpass,lowshelf,pan,replaygain,silencedetect,silenceremove,stereotools,superequalizer,treble,volume
mkdir "$work/build-ffmpeg"
(cd "$work/build-ffmpeg"
  "$src/ffmpeg/configure" --prefix="$prefix" \
    --target-os=android --enable-cross-compile --arch="$ffarch" --cpu="$cpu" \
    --cc="$CC" --cxx="$CXX" --ld="$CC" --ar="$AR" --ranlib="$RANLIB" --strip="$STRIP" --nm="$NM" \
    --pkg-config="$work/bin/pkg-config" --extra-cflags="$flags" --extra-libs="-lc++_shared -lm" \
    --enable-shared --disable-static --enable-pic --disable-symver --disable-debug \
    --disable-programs --disable-doc --disable-autodetect --disable-network \
    --enable-jni --enable-zlib --enable-libopenmpt \
    --disable-avdevice --disable-encoders --disable-muxers --disable-hwaccels --disable-devices \
    --disable-protocols --enable-protocol=data,fd,file,pipe \
    --disable-decoders --enable-decoder="$decoders" \
    --disable-demuxers --enable-demuxer="$demuxers" \
    --disable-parsers --enable-parser="$parsers" \
    --disable-filters --enable-filter="$filters" \
    || { tail -60 ffbuild/config.log; exit 1; }
  hide_paths config.h
  make -j"$jobs" install)

meson_lib mpv -Ddefault_library=shared -Dcplayer=false -Dlibmpv=true -Dbuild-date=false \
  -Dgl=disabled -Dzlib=enabled -Daudiotrack=enabled -Daaudio=enabled -Dopensles=enabled \
  -Dc_link_args=-lc++_shared

log "collect"
for lib in avutil swresample swscale avcodec avformat avfilter mpv; do
  "$STRIP" --strip-unneeded -o "$out/lib/lib$lib.so" "$prefix/lib/lib$lib.so"
done
if grep -l -e "$here" -e "$ndk" "$out"/lib/*.so; then
  echo "These libraries contain folders of this machine, so nobody else could build the same ones." >&2
  for lib in "$out"/lib/*.so; do strings "$lib" | grep -e "$here" -e "$ndk" | sort -u | head -5; done >&2
  exit 1
fi
cp -r "$prefix/include" "$out/include"
rm -rf "$out"/include/{ass,freetype2,fribidi,harfbuzz,libopenmpt,libplacebo}

log "verify"
# Every dependency must be bundled or part of Android, and 64-bit code must support 16 KB pages.
allowed=' libavutil.so libswresample.so libswscale.so libavcodec.so libavformat.so libavfilter.so libmpv.so libc++_shared.so libc.so libm.so libdl.so liblog.so libz.so libandroid.so libOpenSLES.so libaaudio.so '
for so in "$out"/lib/*.so; do
  for need in $("$bin/llvm-readelf" -d "$so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'); do
    [[ $allowed == *" $need "* ]] || { echo "$(basename "$so") needs unexpected $need" >&2; exit 1; }
  done
  if [ "$abi" != armeabi-v7a ] && "$bin/llvm-readelf" -lW "$so" | awk '$1=="LOAD" && $NF!="0x4000"{bad=1} END{exit !bad}'; then
    echo "$(basename "$so") is not 16 KB page aligned" >&2; exit 1
  fi
done
(cd "$out/lib" && sha256sum ./*.so && du -ch ./*.so | tail -1)
