> **Nectar Control** is a fork of [NectarLink](https://github.com/thtbee/nectarlink),
> reduced to one thing: **pair your phone with a Linux PC and use it as a
> remote for that PC**. See [FORK-NOTICE.md](FORK-NOTICE.md).

<div align="center">

<img src="assets/brand/icon.svg" alt="" width="96" height="96">

# Nectar Control

**Your Android phone and your PC, working as one.**

Pair by QR code or nearby code, then control the PC from the phone: touchpad,
air mouse, keyboard, voice dictation, presentation remote with laser pointer,
gamepad, and the PC's screen on the phone. Free and open source, local-first,
end-to-end encrypted, no account and no cloud.

[![Latest release](https://img.shields.io/github/v/release/222H17050/nectarcontrol?label=download)](https://github.com/222H17050/nectarcontrol/releases/latest)
[![CI](https://github.com/222H17050/nectarcontrol/actions/workflows/ci.yml/badge.svg)](https://github.com/222H17050/nectarcontrol/actions/workflows/ci.yml)
[![Apps: GPL-3.0-or-later](https://img.shields.io/badge/apps-GPL--3.0--or--later-blue)](LICENSE)
[![Core: MPL-2.0](https://img.shields.io/badge/core-MPL--2.0-blue)](LICENSE)

</div>

## What it does

- **Pairing and connection.** QR code, 6-digit nearby code or USB tunnel.
  Device keys are exchanged once and every session is authenticated.
- **Control PC.** From the phone: touchpad, gyroscope air mouse, keyboard,
  voice dictation (using the phone's own speech recognizer), presentation
  remote with laser pointer, gamepad, and Start/presentation slides.
- **PC screen on the phone.** Watch the PC's screen and interact with it from
  the same screen.
- **PC power actions.** Wake, sleep, restart, shut down and unlock from the
  paired PC card.

Everything else from upstream NectarLink — notifications, messages, calls,
contacts, clipboard, files, photos, webcam, microphone streaming, mirroring the
phone to the PC, Deck, Timeline, Shelf, Island, automations and agents — is not
part of this fork.

## Platforms

| Part | Platform | Requirements |
|---|---|---|
| PC app | Linux | Ubuntu 24.04+ (glibc 2.39), Qt 6.12, FFmpeg 6–9 for hardware video; software H.264 works without it |
| Phone app | Android 8+ (API 26+) | Android SDK platform 37, NDK 30.0.16248370, JDK 21, `cargo-ndk` |

Releases publish a `.deb` for Linux and an APK for Android (sideload; signed
with the debug key unless a release keystore is configured in CI).

## Private by design

- **Local-first.** Devices talk directly over the local network or a USB
  cable. No account, no cloud.
- **End-to-end encrypted.** QUIC with TLS 1.3, authenticated with the device
  keys exchanged during pairing.
- **You decide.** Remote input is off by default: the PC asks for consent the
  first time a paired phone requests it, and it can be revoked per device in
  Settings.
- Voice dictation uses the phone's own speech recognizer, which may use its
  provider's servers.

Details: [privacy and security](docs/guide/privacy-and-security.md).

## Building from source

```sh
cargo test -p nectarlink-protocol -p nectarlink-core -p nectarlink-ffi     # core
cargo run -p nectar-control                                           # PC app (Qt bin on PATH)
cd android && ./gradlew assembleDebug                                     # phone app
```

The `.deb` is built by `desktop/packaging/linux/build-deb.sh`; the release APK
by `./gradlew assembleRelease`. CI runs the same checks on every push:
`cargo clippy`, tests, license headers, dependency policy and generated files.

## Repository layout

```
core/                 Shared Rust protocol, pairing, sessions, FFI and USB
desktop/app/          PC app: Rust host, cxx-qt bridge, QML UI
desktop/packaging/    Linux packages and install script
android/              Phone app: Kotlin and Jetpack Compose
assets/               Fonts and app icon
tools/xtask/          Generated files and checks
third_party/          Patched dependencies under their own licenses
docs/                 Guide and technical reference
```

## Documentation

- [User guide](docs/guide/README.md): pairing and Control PC
- [Input and control](docs/guide/input-and-control.md): the modes of Control PC
- [Technical documentation](docs/technical/README.md)
- [Protocol v0](docs/protocol/v0.md) and the [capability registry](docs/protocol/capabilities.md)
- [Architecture decision records](docs/adr)

## Contributing and security

Contributions are accepted under the [Developer Certificate of Origin](DCO.txt);
see [CONTRIBUTING.md](CONTRIBUTING.md) and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
To translate the remaining UI, see [docs/translating.md](docs/translating.md).
Report security issues privately as described in [SECURITY.md](SECURITY.md).

## License

- Desktop and Android apps: [GPL-3.0-or-later](LICENSES/GPL-3.0-or-later.txt),
  with an [app-store exception](LICENSES/APP-STORE-EXCEPTION.md)
- Core libraries: [MPL-2.0](LICENSES/MPL-2.0.txt)
- Protocol specification and documentation: [CC BY 4.0](LICENSES/CC-BY-4.0.txt)

See [LICENSE](LICENSE) for which license applies where. The original NectarLink
name and logo are covered by the upstream [trademark policy](TRADEMARKS.md).
