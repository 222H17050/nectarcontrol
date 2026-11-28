// SPDX-License-Identifier: GPL-3.0-or-later
//! Minimal data types kept only because they are persisted fields of
//! `Settings` / `AppState`. They carry no feature implementation: a removed
//! feature reads back its default and never runs.

use nectarlink_core::PcWakeInfo;
use serde::{Deserialize, Serialize};

/// Legacy folder-sync rule, read from old settings files and ignored.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FolderSyncRule {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub phone_id: String,
    #[serde(default)]
    pub phone_folder: String,
    #[serde(default)]
    pub pc_folder: String,
    #[serde(default)]
    pub mode: String,
    #[serde(default)]
    pub enabled: bool,
    #[serde(default)]
    pub remove_deleted: bool,
}

/// Legacy automation rule, read from old settings files and ignored.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AutomationRule {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub enabled: bool,
    #[serde(default)]
    pub trigger: String,
    #[serde(default)]
    pub action_kind: String,
    #[serde(default)]
    pub action_arg: String,
}

/// Legacy mirror sharpness setting: only the PC-to-phone stream uses it now.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Quality {
    Balanced,
    Sharper,
    Smoother,
    Adaptive(u8),
}

impl Quality {
    pub fn parse(name: &str) -> Quality {
        match name {
            "sharper" => Quality::Sharper,
            "smoother" => Quality::Smoother,
            "adaptive" => Quality::Adaptive(0),
            _ => Quality::Balanced,
        }
    }

    pub fn name(self) -> &'static str {
        match self {
            Quality::Balanced => "balanced",
            Quality::Sharper => "sharper",
            Quality::Smoother => "smoother",
            Quality::Adaptive(_) => "adaptive",
        }
    }
}

pub const DEFAULT_OBS_PORT: u16 = 4455;
pub const DEFAULT_PHONE_MIC_GAIN: u32 = 150;

/// Legacy Wake-on-LAN status kept so old UI state still deserializes.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct WakeStatus {
    pub info: PcWakeInfo,
    pub adapters: Vec<WakeAdapter>,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct WakeAdapter {
    pub name: String,
}

impl WakeStatus {
    pub fn primary(&self) -> Option<&WakeAdapter> {
        self.adapters.first()
    }

    pub fn state_str(&self) -> &'static str {
        "none"
    }
}
