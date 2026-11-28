// SPDX-License-Identifier: GPL-3.0-or-later
//! PC speaker state. This build never opens an audio endpoint, so no mute
//! is performed; the mirror keeps the PC sound as it is.

pub fn speaker_state() -> Option<(String, bool)> {
    None
}

pub fn set_speaker_mute(_mute: bool) -> Result<(), String> {
    Ok(())
}
