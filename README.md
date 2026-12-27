# RingABell

[![Build](https://github.com/egdels/ringabell/actions/workflows/build.yml/badge.svg)](https://github.com/egdels/ringabell/actions/workflows/build.yml)

Say what you must not forget, and RingABell rings until you say that it is done. For Android, macOS
and Linux. Everything happens on your device: no account, no cloud, no network access. It speaks and
understands English and German. GPL-3.0-or-later.

> *"Dentist tomorrow at 3 pm" · "pizza in 20 minutes" · "jeden Montag um 7 Uhr früh Tabletten"*

- **It never guesses.** If the day or the time is missing or unclear, for instance whether "at 7" is
  in the morning or in the evening, it asks.
- **It does not give up.** It rings for a minute, and again every five minutes, until you choose
  "Done", "10 minutes" or "1 hour".
- **It loses nothing.** The recording is kept, also if nothing was understood, and you always see
  what was heard. Words that you correct are recognised better the next time.
- **Several devices** can share their reminders through a folder that another program keeps equal,
  for example [SambaLite](https://github.com/egdels/sambalite). All of them ring. What is done,
  corrected or deleted on one is so on the others, as soon as the folder has been synchronised. The
  files in that folder are not encrypted.

The speech recognition is [tinyasr](https://github.com/dkaraush/tinyasr) with its models for English and
German. English has only been tried with computer voices so far.

**Please note:** This is an early version; the downloads under "Releases" are pre-releases for trying
it out. It was written with the
help of an AI (Claude), and nobody but the author and the AI has reviewed the code. It has been
tried on two Android phones, on Android 10 and 17 in the emulator, and on one Mac with Apple
silicon; on Linux only on ARM, in a container without sound. A computer rings only while it is
switched on and the program is running. Do not rely on RingABell alone for anything that matters,
such as medicine.

## Checking a download

The packages for macOS and Linux are not signed, so check them before installing. Every release has
`SHA256SUMS` and a proof that GitHub built the files from this repository:

    gh attestation verify <file> --repo egdels/ringabell \
        --signer-workflow egdels/ringabell/.github/workflows/release.yml --source-ref refs/tags/v<version>
    sha256sum --check --ignore-missing SHA256SUMS

Android checks by itself that an update comes from the same author as the version before. For the first
installation compare the certificate with `app/certificate.sha256`:

    apksigner verify --print-certs RingABell-<version>.apk

## Building

Get the source with tinyasr, which is a submodule and large because of its models (about 1.3 GB):

    git clone --recurse-submodules --shallow-submodules https://github.com/egdels/ringabell.git

You need Rust and a JDK 25 (which Gradle uses for the desktop program), and for Android the SDK, the
NDK 28.0.13004108 and [cargo-ndk](https://github.com/bbqsrc/cargo-ndk).

- **Android** (10 and newer): `./gradlew :app:assembleDebug`
- **Desktop**, on the system it is for: `./gradlew :desktop:stage`, then
  `scripts/package-desktop.sh desktop/build/stage OUT`. Without the Android SDK, add
  `--configure-on-demand`.
- **Tests:** `./gradlew :core:test :desktop:test`

## Parts

- `core`: understands English and German days and times, decides when it rings, and merges the reminders of
  several devices. Plain Kotlin, used by both programs.
- `app`: the Android app, with Jetpack Compose.
- `desktop`: the program for macOS and Linux, with Swing and FlatLaf.

What is stored where is in the [privacy policy](PRIVACY.en.md), how to use it in the help for
[Android](help/HELP.en.md) and for [the desktop](help/HELP-desktop.en.md), and what
others have contributed in the [open-source licenses](OPEN-SOURCE-LICENSES.md).
