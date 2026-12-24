#!/bin/sh
# Copyright (C) 2026 Christian Kierdorf
# SPDX-License-Identifier: GPL-3.0-or-later

# Builds tinyasr from source as a static library, one per ABI, side by side.
# Usage: build-tinyasr.sh OUT_DIR ABI...   (needs ANDROID_NDK_HOME, cargo, cargo-ndk)
set -eu
export PATH="$HOME/.cargo/bin:/opt/homebrew/opt/rustup/bin:$PATH"
# tinyasr's 32-bit ARM code is NEON assembly; Rust leaves NEON off for that target.
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_RUSTFLAGS="-C target-feature=+neon"
out=$1
shift
mkdir -p "$out"
cd "$(dirname "$0")/../external/tinyasr"
pids=
for abi in "$@"; do
    (
        CARGO_TARGET_DIR="$out/$abi/target" cargo ndk -t "$abi" -P 29 build --release --features c-api
        cp "$out/$abi"/target/*-linux-android*/release/libtinyasr.a "$out/$abi/libtinyasr.a"
    ) >"$out/$abi.log" 2>&1 &
    pids="$pids $!"
done
failed=0
for pid in $pids; do wait "$pid" || failed=1; done
if [ $failed = 1 ]; then
    tail -n 20 "$out"/*.log >&2
    exit 1
fi
