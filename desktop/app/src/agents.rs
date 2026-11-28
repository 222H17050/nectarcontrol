// SPDX-License-Identifier: GPL-3.0-or-later
//! Nectar TV: agent access (MCP, CLI and the local HTTP API) is out of scope.
//! This module is kept as a no-op stub so the rest of the desktop host keeps
//! compiling without the removed `nectarlink-actions` crate.

use crate::settings::Settings;
use nectarlink_core::NodeEvent;

pub fn on_event(_event: &NodeEvent) {}

pub fn init(_settings: &Settings) {}

pub fn sync_from_settings() {}

pub fn stop() {}
