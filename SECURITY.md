# Security

## Reporting a hole

Please do not open a public issue. Use "Report a vulnerability" on this repository's
[Security page](https://github.com/egdels/ringabell/security); only the maintainer sees it. Say which
version, which system and how to repeat it, with invented reminders. **Never send your own reminders or
recordings.**

This is a project of one person in their free time. You get an answer as soon as possible, as a rule
within two weeks. Only the newest version gets fixes. The app never uses the network and cannot
announce them: choose Watch, Custom, Releases on GitHub.

## Signing (for the maintainer)

Only the Android app is signed, with the same key as the maintainer's other apps; its certificate is in
`app/certificate.sha256`. On GitHub the key is only in the environment `release`, which asks before every
use and accepts only `main` and tags `v*`. A second copy is kept offline, in another place.

**A release.** Set `appVersion` in `gradle.properties` to the new version, such as `1.2.3`, or `1.2.3-rc1`
for a pre-release, push to `main`, wait for the build, then push the tag of exactly that name with a `v`
before it, and approve the job "sign". Every version, also every pre-release, has its own `appVersion`: the
files are named after it, and Android's version code is computed from it and grows from one candidate to the
next and to the release. Never put another file under the same version. (`v0.0.1-rc1` and `v0.0.1-rc2`
were made before this rule: both hold a `RingABell-0.0.1.apk` with version code 1, and they are not the
same file.)

**The key is lost.** There can be no more updates: a new key needs a new installation, which deletes the
reminders on the phone unless they are in a shared folder. Say so in the release and here.

**The key is stolen.** This concerns all the apps signed with it. Delete the secrets on GitHub, change the password and tokens, look through the last
runs, tags and releases, and publish an advisory that names the last trustworthy version and its checksum.
Sign with a rotation from the old to a new key (`apksigner rotate`) and change `app/certificate.sha256`.
