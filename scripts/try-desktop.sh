#!/bin/sh
# Copyright (C) 2026 Christian Kierdorf
# SPDX-License-Identifier: GPL-3.0-or-later

# Starts a packaged program with an empty notebook of its own, and sees whether it goes on running.
# Usage: try-desktop.sh DIR   (where package-desktop.sh has put an app-image; on Linux it needs xvfb)
set -eu
home=$(mktemp -d)
log=$home/ringabell.log
if [ "$(uname)" = Darwin ]; then
    RINGABELL_HOME=$home "$1/RingABell.app/Contents/MacOS/RingABell" &
else
    RINGABELL_HOME=$home xvfb-run -a "$1/RingABell/bin/RingABell" &
fi
pid=$!
sleep 10
if ! kill -0 "$pid" 2>/dev/null; then
    echo "it has ended" >&2
    cat "$log" >&2
    exit 1
fi
kill "$pid"
# "window" is there once the windows are; without a tray or a sound card it may say so.
test -e "$home/window" || { echo "no window" >&2; cat "$log" >&2; exit 1; }
cat "$log"
if grep -qE 'Exception in|UnsatisfiedLink|NoClassDef' "$log"; then exit 1; fi
echo "it runs"
rm -rf "$home"
