// SPDX-License-Identifier: GPL-3.0-or-later
//! Window-handle and rectangle types matching `desktop/app/src/win/browser.rs`.
//! Play-on-phone is out of scope here; a watched player is never looked up,
//! so no browser automation is performed.

/// Cross-platform window handle (X11 XIDs are pointer-sized integers).
#[allow(clippy::upper_case_acronyms)]
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct HWND(pub *mut core::ffi::c_void);

// SAFETY: foreign window ids are integer handles, safe to pass between threads.
unsafe impl Send for HWND {}
unsafe impl Sync for HWND {}

#[allow(clippy::upper_case_acronyms)]
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct RECT {
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

/// No window is followed in this build.
pub fn frame_of(_hwnd: HWND) -> Option<RECT> {
    None
}

/// Linux capture already uses physical pixels.
pub fn use_physical_pixels() {}
