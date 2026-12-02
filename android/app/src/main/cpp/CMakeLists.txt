# SPDX-License-Identifier: GPL-2.0-only
# Native libraries of PocketOberon's PS4 mode: the Bachata X server (bachata_xserver) and the
# Vortek Vulkan renderer server (vortekrenderer), both LGPL-2.1. The Kyty core libraries are
# built separately by the workflow and dropped into jniLibs.
cmake_minimum_required(VERSION 3.22.1)
project(pocketoberon_ps4 C CXX)

add_subdirectory(xserver)

# libadrenotools from the core tree, as a static library (its hook libraries are already
# shipped in jniLibs by the core build, so only the adrenotools target itself is used).
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../../core/3rdparty/libadrenotools
                 ${CMAKE_CURRENT_BINARY_DIR}/libadrenotools EXCLUDE_FROM_ALL)

add_subdirectory(vortek)
