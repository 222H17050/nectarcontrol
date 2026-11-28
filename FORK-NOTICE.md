# Nectar Control fork notice

Nectar Control is a fork of [NectarLink](https://github.com/thtbee/nectarlink).

- Upstream: Copyright (C) 2026 The NectarLink contributors.
- Modifications: Copyright (C) 2026 The Nectar Control contributors.

The original license grant and notices are preserved unchanged in `LICENSE`,
`LICENSES/`, `TRADEMARKS.md`, `DCO.txt` and the SPDX headers of each source file.

This fork keeps only device pairing/connection and the full Control PC feature
(touchpad, air mouse, keyboard, voice dictation, presentation remote, gamepad
and viewing the PC screen) on Linux and Android. All other upstream features
were removed. The shared Rust core is kept unchanged as the connection and
protocol layer; it does not expose the removed features in either app.

This fork is not affiliated with or endorsed by the upstream project.
