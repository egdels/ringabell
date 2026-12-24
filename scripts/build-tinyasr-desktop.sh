#!/bin/sh
# Copyright (C) 2026 Christian Kierdorf
# SPDX-License-Identifier: GPL-3.0-or-later

# Builds tinyasr from source as a shared library for the computer this runs on.
# Usage: build-tinyasr-desktop.sh OUT_DIR   (needs cargo)
set -eu
export PATH="$HOME/.cargo/bin:/opt/homebrew/opt/rustup/bin:$PATH"
mkdir -p "$1"
out=$(cd "$1" && pwd)
cd "$(dirname "$0")/../external/tinyasr"
CARGO_TARGET_DIR="$out/target" cargo rustc --lib --release --features c-api --crate-type cdylib
for name in libtinyasr.dylib libtinyasr.so; do
    if [ -f "$out/target/release/$name" ]; then cp "$out/target/release/$name" "$out/$name"; fi
done
