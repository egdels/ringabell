# RingABell

Say what you must not forget, and RingABell rings until you say that it is done. For Android, macOS
and Linux. Everything happens on your device: no account, no cloud, no network access. The app and
its texts are in German, and it understands German. GPL-3.0-or-later.

> *„Zahnarzt morgen um 15 Uhr“ · „in 20 Minuten Pizza“ · „jeden Montag um 7 Uhr früh Tabletten“*

- **It never guesses.** If the day or the time is missing or unclear, for instance whether "um 7" is
  in the morning or in the evening, it asks.
- **It does not give up.** It rings for a minute, and again every five minutes, until you choose
  "Erledigt", "10 Minuten" or "1 Stunde".
- **It loses nothing.** The recording is kept, also if nothing was understood, and you always see
  what was heard. Words that you correct are recognised better the next time.
- **Several devices** can share their reminders through a folder that another program keeps equal,
  for example [SambaLite](https://github.com/egdels/sambalite). All of them ring. What is done,
  corrected or deleted on one is so on the others, as soon as the folder has been synchronised. The
  files in that folder are not encrypted.

The speech recognition is [tinyasr](https://github.com/dkaraush/tinyasr) with its model for German.

**Please note:** This is an early version, and there are no downloads yet. It was written with the
help of an AI (Claude), and nobody but the author and the AI has reviewed the code. It has been
tried on two Android phones, on Android 10 and 17 in the emulator, and on one Mac with Apple
silicon; on Linux only on ARM, in a container without sound. A computer rings only while it is
switched on and the program is running. Do not rely on RingABell alone for anything that matters,
such as medicine.

## Building

Get the source with tinyasr, which is a submodule and large because of its models (about 1.3 GB):

    git clone --recurse-submodules --shallow-submodules https://github.com/egdels/ringabell.git

You need Rust and a JDK 25 (which Gradle uses for the desktop program), and for Android the SDK, the
NDK 28.0.13004108 and [cargo-ndk](https://github.com/bbqsrc/cargo-ndk).

- **Android** (10 and newer): `./gradlew :app:assembleDebug`
- **Desktop**, on the system it is for: `./gradlew :desktop:stage`, then
  `scripts/package-desktop.sh desktop/build/stage OUT`
- **Tests:** `./gradlew :core:test :desktop:test`

## Parts

- `core`: understands German days and times, decides when it rings, and merges the reminders of
  several devices. Plain Kotlin, used by both programs.
- `app`: the Android app, with Jetpack Compose.
- `desktop`: the program for macOS and Linux, with Swing and FlatLaf.

What is stored where is in the [privacy policy](PRIVACY.de.md) (German), how to use it in the help
for [Android](help/HELP.de.md) and for [the desktop](help/HELP-desktop.de.md) (German), and what
others have contributed in the [open-source licenses](OPEN-SOURCE-LICENSES.md).
