// SPDX-License-Identifier: GPL-3.0-or-later
//! Play-on-phone is out of scope. `pc_mirror` still asks whether a watched
//! player exists; it never does, so a mirror request always shares the screen.

use crate::win::browser::{HWND, RECT};

#[derive(Debug)]
pub struct Watched;

impl Watched {
    pub fn follow(_device: &str) -> Self {
        Watched
    }

    pub fn place(&self) -> Option<Place> {
        None
    }
}

#[derive(Debug, Clone, Copy)]
pub struct Place {
    pub on_screen: RECT,
    pub window: HWND,
    pub in_window: RECT,
}

impl Place {
    pub fn window(&self) -> HWND {
        self.window
    }
}

/// The peer requesting the stream (unused without a watched player).
pub fn is_watching() -> bool {
    false
}

pub fn stop_watching() {}
