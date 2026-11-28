# Getting started

## 1. Install

- **PC:** install `nectar-control_*.deb` from the latest
  [release](https://github.com/222H17050/nectarcontrol/releases/latest), or build it
  with `bash desktop/packaging/linux/build-deb.sh`.
- **Phone:** sideload the release APK (or build `android/app` with
  `./gradlew assembleDebug`). Because the app id is `app.nectarcontrol`, it installs
  alongside upstream NectarLink rather than replacing it.

## 2. Pair

1. Open Nectar Control on the PC and click **Pair a device**.
2. Scan the QR code from the phone's pairing screen, or enter the 6-digit
   nearby code. USB pairing is also available when a cable is connected.
3. Confirm the code on both devices. The pairing stores each device's public
   key locally; no account or server is involved.

## 3. Control the PC

On the phone's Home screen, open the paired PC card and tap **Control PC**.
Approve the one-time prompt on the PC, then choose a mode: Touchpad, Air
mouse, Keyboard, Voice, Presentation, Gamepad or Screen.

If the PC does not appear, check both devices are on the same network and see
[Troubleshooting](troubleshooting.md).
