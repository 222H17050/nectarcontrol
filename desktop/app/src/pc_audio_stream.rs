// SPDX-License-Identifier: GPL-3.0-or-later
//! PC audio sent alongside a screen share: state only. Audio capture and
//! routing to a phone are out of scope, so enabling it is a no-op.

use std::sync::{
    Mutex,
    atomic::{AtomicBool, Ordering},
};

use nectarlink_core::DeviceId;

static ENABLED: AtomicBool = AtomicBool::new(false);
static TARGET: Mutex<Option<DeviceId>> = Mutex::new(None);

pub fn is_enabled() -> bool {
    ENABLED.load(Ordering::Relaxed)
}

pub fn set_enabled(on: bool) {
    ENABLED.store(on, Ordering::Relaxed);
}

pub fn target() -> Option<DeviceId> {
    *TARGET.lock().unwrap_or_else(|e| e.into_inner())
}

pub fn set_target(peer: Option<DeviceId>) {
    *TARGET.lock().unwrap_or_else(|e| e.into_inner()) = peer;
}
