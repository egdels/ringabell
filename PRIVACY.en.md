# Privacy policy

*RingABell for Android, macOS and Linux. Valid from 27 December 2026. The app
shows this text in the menu under Privacy policy.*

## Who is responsible

RingABell is free software, developed and published by Christian Kierdorf as a
private, non-commercial project. Questions about this policy are answered by
christian.kierdorf@schliweb.de.

## In short

RingABell does not transmit, sell or share personal data. There is no account,
no statistics, no crash reports, no advertising and no tracking. On the phone
the app has no internet permission and therefore cannot send anything itself;
on the computer it opens no connections to the network. Speech recognition,
too, runs entirely on your device.

## What the app stores on your device

- **Recordings**: what the microphone records after you have tapped **Speak**,
  in the app or on the home screen. The recording ends with **Done**, or by
  itself when you say nothing more. It is kept, so that nothing is lost even
  if the app does not understand you. At other times it does not listen.
- **Reminders**: the recognised text and its language, day and time, when you
  said it and whether it is done. This text is in a storage area of the app
  that can be read after a restart and before the first unlocking, so that the
  alarms work then.
- **Settings**: the folder for several devices, a random identifier of this
  device, and the language if you have chosen one. If you have set a password
  for the folder, not the password is kept there but the key worked out from
  it, locked with the system's key store.
- **A copy kept aside**: if the file with the reminders cannot be read one
  day, RingABell does not overwrite it but keeps it in the same place under
  another name. It disappears with the app; on the computer you delete it
  yourself.

Other apps have no access to it. The data is excluded from Android's backup
and device transfer.

## What others can see

- **Whoever is near**: only if you switch on **Say it when it rings**, the
  device plays your recording aloud when it rings.
- **On the lock screen**: when a reminder rings, its text also appears on a
  locked device.
- **In the folder for several devices**: only if you choose such a folder, the
  app puts a file with all reminders there, including those that are done, and
  reads the files of your other devices. Without a password it is not
  encrypted: whoever can read the folder can read the reminders. With a
  password that you enter there, its content is encrypted (AES-256-GCM); what
  stays visible is the name of the file with the identifier of the device,
  its size and when it was changed. Whoever has the file can try passwords:
  choose a long one. Recordings are not in it. The folder is
  not transferred by RingABell but by the app that you have set up for it; its
  own privacy policy applies.

## Permissions

- **Microphone**: to record your reminder.
- **Notifications**, **full screen** and **vibration**: to remind you, also
  above the lock screen.
- **Exact alarms**, **start after switching on**, **foreground service** and
  **staying awake**: so that it rings on time and long enough.

## Deleting

- **Delete** on a reminder removes its text and its recording. What remains is
  a random identifier and the times at which you spoke and deleted it, so that
  another device does not bring it back.
- Reminders that are done stay, with their recording, until you delete them.
- When you uninstall the app, everything it has stored on the device
  disappears. Files in the folder for several devices stay; delete them there
  yourself.

## On the computer

- RingABell stores the same as on the phone in your user folder: on macOS in
  `~/Library/Application Support/RingABell`, on Linux in
  `~/.local/share/ringabell`. Programs that you start, and your backup, can
  read these files, also the key for the folder if you have set a password.
- If you switch on **Start at login**, RingABell puts a small file for it in
  your user folder.
- When you delete the program, these files stay; delete the folder yourself.

## Changes

This policy only changes when the behaviour of the app changes. Then the date
above changes as well.
