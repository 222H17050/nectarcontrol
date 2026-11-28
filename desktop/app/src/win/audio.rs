// SPDX-License-Identifier: GPL-3.0-or-later
//! PC speaker state, used by the screen-share stream. No audio endpoint is
//! opened in this build, so there is nothing to mute.

pub fn speaker_state() -> Option<(String, bool)> {
    None
}

pub fn set_speaker_mute(_mute: bool) -> Result<(), String> {
    Ok(())
}
