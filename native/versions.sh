# SPDX-License-Identifier: GPL-3.0-or-later
# Pinned native sources: name | sha256 | url. build.sh refuses anything that does not match.
# shellcheck shell=bash disable=SC2034
NDK_REVISION=30.0.16248370
ANDROID_API=26
GH=https://github.com
SOURCES="
freetype|93cd47eb719c325107f2d3cf087d06299e944c3b48a40b55537302304dea1dd5|https://download.savannah.gnu.org/releases/freetype/freetype-2.15.0.tar.xz
fribidi|1de5e8073d035388b71d0b2d452b1da1f8caeea8a7702997b401fe1b6250727f|$GH/fribidi/fribidi/releases/download/v1.0.18/fribidi-1.0.18.tar.xz
harfbuzz|e2ec49090744383cdbe7df808c1cedaafba06a97be8dc4211fe546ba585f12cb|$GH/harfbuzz/harfbuzz/releases/download/15.2.0/harfbuzz-15.2.0.tar.xz
libass|2dca25c0e0c837ddf00b52011b3f82cac1e4ddd3ad018227806b0c2288864acc|$GH/libass/libass/releases/download/0.17.5/libass-0.17.5.tar.xz
libplacebo|f9e62d3774a9c4cfd198ec3abaa88294aaade2e31c04d5ab02bcf4abc98b1df5|$GH/haasn/libplacebo/archive/refs/tags/v7.387.0.tar.gz
libopenmpt|d7ce84fd05d686c4bcf66af40eae857afa371442db60eeda3f874bd6cf6fc318|https://lib.openmpt.org/files/libopenmpt/src/libopenmpt-0.8.9+release.autotools.tar.gz
ffmpeg|1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433|https://ffmpeg.org/releases/ffmpeg-9.1.tar.xz
mpv|bcfebbfa2b65a6d88dc97ea18117831072373e38b5785a2afb874ed4df5070dd|$GH/mpv-player/mpv/archive/refs/tags/v0.42.0.tar.gz
"
# Submodules libplacebo needs at build time, at the commits its v7.387.0 tag records.
PLACEBO_SUBMODULES="
fast_float|2b132274539286e41f37857cac22aa8441d21bd86d55de825a3342b149f66801|$GH/fastfloat/fast_float/archive/97b54ca9e75f5303507699d27c6b4f4efe4641a1.tar.gz
jinja|b88a20dcc2e34072fcf4159325bc6c34cd4b29a81a8b83d15d2f28ba561da296|$GH/pallets/jinja/archive/15206881c006c79667fe5154fe80c01c65410679.tar.gz
markupsafe|da7c010c9c81a66ac73036558c1fcb6212b50482f43211cd1254035b94f82414|$GH/pallets/markupsafe/archive/297fc8e356e6836a62087949245d09a28e9f1b13.tar.gz
glad|33dbeae44d8315ece57e14eba4b1b4a02ac5406d1c4f49cd20048c91522a6b9a|$GH/Dav1dde/glad/archive/73db193f853e2ee079bf3ca8a64aa2eaf6459043.tar.gz
Vulkan-Headers|75967a8288ff16044a86d1af462b96d2e75c435937efb75f2bb4102ab0382f29|$GH/KhronosGroup/Vulkan-Headers/archive/74d8a6cb930c68ef617b202c3ff3c59d919e086b.tar.gz
"
