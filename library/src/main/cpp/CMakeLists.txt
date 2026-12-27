# SPDX-License-Identifier: GPL-3.0-or-later
cmake_minimum_required(VERSION 3.22.1)
project(nourman_tags C CXX)
set(CMAKE_CXX_STANDARD 20)

# Pinned source, checked by hash. utfcpp is the commit TagLib's submodule records.
include(FetchContent)
FetchContent_Declare(utfcpp
  URL https://github.com/nemtrif/utfcpp/archive/2d8e20b22dcb3e9b3c4f52103182ebda949c6089.tar.gz
  URL_HASH SHA256=406eaa9369a9050027763a7a0e0683d8e5fa28105738ae4622f2e7387c2a2684
  SOURCE_SUBDIR none)
FetchContent_Declare(taglib
  URL https://github.com/taglib/taglib/archive/refs/tags/v2.3.2.tar.gz
  URL_HASH SHA256=cda2d6dac7f12a84e46fbb0907bb1a1ec0679e4722b5237576be5563e295244e)
FetchContent_MakeAvailable(utfcpp)
set(utf8cpp_INCLUDE_DIR ${utfcpp_SOURCE_DIR}/source CACHE PATH "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_BINDINGS OFF CACHE BOOL "" FORCE)
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(VISIBILITY_HIDDEN ON CACHE BOOL "" FORCE)
# Reproducibility: no build paths in the binary.
add_compile_options(-ffile-prefix-map=${CMAKE_SOURCE_DIR}=/nourman -ffile-prefix-map=${FETCHCONTENT_BASE_DIR}=/deps)
# An ID is made from the debug information, which has paths.
add_link_options(-Wl,--build-id=none)
FetchContent_MakeAvailable(taglib)

add_library(nourman_tags SHARED tags.cpp)
target_compile_options(nourman_tags PRIVATE -Wall -Wextra -Werror -fvisibility=hidden)
# Quoted includes in TagLib's own headers expect every one of its folders on the path.
file(GLOB_RECURSE headers ${taglib_SOURCE_DIR}/taglib/*.h)
set(folders)
foreach(header ${headers})
  get_filename_component(folder ${header} DIRECTORY)
  list(APPEND folders ${folder})
endforeach()
list(REMOVE_DUPLICATES folders)
target_include_directories(nourman_tags SYSTEM PRIVATE ${folders} ${taglib_BINARY_DIR})
target_compile_definitions(nourman_tags PRIVATE TAGLIB_STATIC)
target_link_libraries(nourman_tags PRIVATE tag)
