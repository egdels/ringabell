# Copyright (C) 2026 Christian Kierdorf
# SPDX-License-Identifier: GPL-3.0-or-later

cmake_minimum_required(VERSION 3.22.1)
project(ringabell C)

add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION ${TINYASR_LIBS}/${ANDROID_ABI}/libtinyasr.a)

add_library(ringabell SHARED speech.c)
target_include_directories(ringabell PRIVATE ${TINYASR_INCLUDE})
target_compile_options(ringabell PRIVATE -Wall -Wextra -Werror -fvisibility=hidden)
target_link_options(ringabell PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
target_link_libraries(ringabell tinyasr android m dl)
