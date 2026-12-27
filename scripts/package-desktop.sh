#!/bin/sh
# Copyright (C) 2026 Christian Kierdorf
# SPDX-License-Identifier: GPL-3.0-or-later

# Makes the program for the system this runs on, with the parts of Java it needs.
# Usage: package-desktop.sh STAGE_DIR OUT_DIR [TYPE]   (needs JAVA_HOME, 25 or later)
# TYPE: app-image (a folder or .app, the default), dmg, deb or rpm.
# STAGE_DIR comes from "./gradlew :desktop:stage".
set -eu
stage=$1
out=$2
type=${3:-app-image}
root=$(cd "$(dirname "$0")/.." && pwd)
# Without "-rc1": the systems want numbers only. The whole version is in the name of the file.
version=$(sed -n 's/^appVersion=//p' "$root/gradle.properties")
version=${version%%-*}
set -- --type "$type" --name RingABell --dest "$out" --input "$stage" \
    --main-jar ringabell.jar --main-class de.schliweb.ringabell.desktop.MainKt \
    --add-modules java.desktop,jdk.localedata \
    --jlink-options "--strip-debug --no-header-files --no-man-pages --compress zip-6 --include-locales de,en" \
    --java-options "--enable-native-access=ALL-UNNAMED" \
    --java-options '-Dringabell.files=$APPDIR' \
    --java-options "-Xmx160m" --java-options "-XX:TieredStopAtLevel=1" --java-options "-XX:+UseSerialGC" \
    --vendor "Christian Kierdorf" --copyright "Copyright (C) 2026 Christian Kierdorf" \
    --description "Spoken reminders, offline"
if [ "$(uname)" = Darwin ]; then
    icons=$(mktemp -d)
    trap 'rm -rf "$icons"' EXIT
    mkdir "$icons/ringabell.iconset"
    for size in 16 32 128 256 512; do
        sips -z $size $size "$root/desktop/icon/ringabell.png" --out "$icons/ringabell.iconset/icon_${size}x$size.png" >/dev/null
    done
    iconutil -c icns "$icons/ringabell.iconset" -o "$icons/ringabell.icns"
    # jpackage takes no version that begins with 0, macOS does: the program shows its real one.
    shown=$version
    case $version in 0.*) version=1.${version#0.} ;; esac
    mkdir "$icons/resources"
    sed -e "s/DEPLOY_BUNDLE_SHORT_VERSION/$shown/" -e "s/DEPLOY_BUNDLE_CFBUNDLE_VERSION/$shown/" \
        "$root/desktop/macos/Info.plist" > "$icons/resources/Info.plist"
    # Only in the menu bar, not in the Dock.
    set -- "$@" --icon "$icons/ringabell.icns" --mac-package-identifier de.schliweb.ringabell \
        --java-options "-Dapple.awt.UIElement=true" --resource-dir "$icons/resources"
else
    set -- "$@" --icon "$root/desktop/icon/ringabell.png"
    case $type in
        deb | rpm) set -- "$@" --linux-shortcut --linux-menu-group "Utility" --license-file "$root/LICENSE" ;;
    esac
fi
"${JAVA_HOME:+$JAVA_HOME/bin/}jpackage" "$@" --app-version "$version"
