#!/bin/sh
# Copyright (C) 2026 Christian Kierdorf
# SPDX-License-Identifier: GPL-3.0-or-later

# For the maintainer, once: makes the key that signs the Android app, in a folder outside the
# project, and gives it to the environment "release" on GitHub. Shows no password.
# Usage: new-signing-key.sh [DIR [--local]]   (needs keytool, openssl and gh; --local: not to GitHub)
set -eu
dir=${1:-$HOME/ringabell-signing}
root=$(cd "$(dirname "$0")/.." && pwd)
keytool=${JAVA_HOME:+$JAVA_HOME/bin/}keytool
certificate=$root/app/certificate.sha256
# Another key would lock out everybody who has the app.
if [ -e "$dir" ]; then echo "$dir is there already, nothing done" >&2; exit 1; fi
if [ -s "$certificate" ]; then echo "there is a key already, see $certificate" >&2; exit 1; fi
if [ "${2:-}" != --local ]; then
    cd "$root"
    gh api "repos/{owner}/{repo}/environments/release" --silent
fi
umask 077
mkdir -p "$dir"
openssl rand -hex 24 | tr -d '\n' > "$dir/password.txt"
"$keytool" -genkeypair -keystore "$dir/ringabell.p12" -storetype PKCS12 -alias ringabell \
    -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=RingABell" \
    -storepass:file "$dir/password.txt" 2>/dev/null
fingerprint=$("$keytool" -exportcert -keystore "$dir/ringabell.p12" -alias ringabell \
    -storepass:file "$dir/password.txt" 2>/dev/null | openssl dgst -sha256 -r | cut -d' ' -f1)
test ${#fingerprint} = 64
if [ "${2:-}" = --local ]; then
    echo "$fingerprint" > "$dir/certificate.sha256"
else
    openssl base64 -A -in "$dir/ringabell.p12" | gh secret set KEYSTORE_BASE64 --env release
    gh secret set SIGNING_STORE_PASSWORD --env release < "$dir/password.txt"
    gh secret set SIGNING_KEY_PASSWORD --env release < "$dir/password.txt"
    printf ringabell | gh secret set SIGNING_KEY_ALIAS --env release
    echo "$fingerprint" > "$certificate"
fi
echo "The key is in $dir. Keep a second copy of that folder offline, in another place."
echo "Certificate: $fingerprint"
