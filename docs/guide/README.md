# Nectar Control User Guide

Nectar Control pairs an Android phone with a Linux PC over the local network and
lets the phone control that PC. It is a trimmed fork of NectarLink; the other
upstream features are not present.

## Contents

- [Getting started](getting-started.md): install the Android APK and the Linux
  `.deb`, then pair by QR code, nearby code or USB.
- [Input and control](input-and-control.md): touchpad, air mouse, keyboard,
  voice dictation, presentation remote, gamepad and the PC's screen.
- [Privacy and security](privacy-and-security.md): device keys, encrypted
  sessions, per-device consent and local data.
- [Settings](settings.md): the settings that remain in both apps.
- [Troubleshooting](troubleshooting.md) and [known limitations](known-limitations.md).
- [FAQ](faq.md).

## Glossary

| Term | Definition |
| :--- | :--- |
| `pair` | The one-time cryptographic ceremony that links a phone and a PC using a QR code token or a 6-digit confirmation code. |
| `paired device` | A device that completed pairing and is stored in the local trust store. Only paired devices can open an encrypted session. |
| `Control PC` | The phone screen that sends remote input to the paired PC and shows the PC's screen. |
| `remote_input` | The per-device permission that must be enabled before the phone can move the pointer, type or use the gamepad. |
| `PC screen` | The PC's display streamed to the phone so it can be watched and controlled from there. |

For implementation details see the [technical documentation](../technical/README.md).
