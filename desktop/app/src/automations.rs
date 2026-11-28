// SPDX-License-Identifier: GPL-3.0-or-later
//! Nectar TV: automations are out of scope. The rule type is kept so persisted
//! settings still deserialize; rules are never evaluated or executed.

#![allow(dead_code)]

use nectarlink_core::NodeEvent;
use serde::{Deserialize, Serialize};

pub const TRIGGER_PHONE_CONNECTED: &str = "phone_connected";
pub const TRIGGER_PHONE_DISCONNECTED: &str = "phone_disconnected";
pub const TRIGGER_PHONE_WALKED_AWAY: &str = "phone_walked_away";
pub const TRIGGER_CALL_RINGING: &str = "call_ringing";
pub const TRIGGER_CALL_ENDED: &str = "call_ended";
pub const TRIGGER_BATTERY_LOW: &str = "battery_low";
pub const TRIGGER_CHARGING_STARTED: &str = "charging_started";

pub const ACTION_MUTE_PC: &str = "mute_pc";
pub const ACTION_UNMUTE_PC: &str = "unmute_pc";
pub const ACTION_PAUSE_PC_MEDIA: &str = "pause_pc_media";
pub const ACTION_LOCK_PC: &str = "lock_pc";
pub const ACTION_RUN_COMMAND: &str = "run_command";
pub const ACTION_DECK_TILE: &str = "deck_tile";

/// User-configured rule persisted in `settings.json` for backwards compatibility.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AutomationRule {
    pub id: String,
    pub name: String,
    pub enabled: bool,
    pub trigger: String,
    pub action_kind: String,
    #[serde(default)]
    pub action_arg: String,
}

pub fn matching_rules<'a>(rules: &'a [AutomationRule], trigger: &str) -> Vec<&'a AutomationRule> {
    rules.iter().filter(|r| r.enabled && r.trigger == trigger).collect()
}

pub fn fire_trigger(_trigger: &str) {}

pub fn on_event(_event: &NodeEvent) {}
