// SPDX-License-Identifier: GPL-3.0-or-later
//! Nectar Control: the localhost HTTP/JSON automation API is out of scope.
//! Only the token-file helpers remain, because settings persistence tests use
//! them to verify private file permissions; no server is started.

#![allow(dead_code)]

use std::{
    fs,
    io::Write,
    path::{Path, PathBuf},
};

use crate::settings::Settings;

const TOKEN_FILE_NAME: &str = "api-token.json";

pub fn token_file_path_in(data_dir: &Path) -> PathBuf {
    data_dir.join(TOKEN_FILE_NAME)
}

pub fn token_file_path() -> PathBuf {
    token_file_path_in(&crate::core_host::host().data_dir)
}

/// Writes `<data_dir>/api-token.json` with private (0600) permissions.
pub fn write_token_file(data_dir: &Path, port: u16, token: &str) -> std::io::Result<PathBuf> {
    fs::create_dir_all(data_dir)?;
    let path = token_file_path_in(data_dir);
    let tmp = path.with_extension("json.tmp");
    let data = serde_json::json!({ "port": port, "token": token });
    {
        let mut file = crate::settings::create_private_file(&tmp)?;
        file.write_all(serde_json::to_string_pretty(&data)?.as_bytes())?;
        file.sync_all()?;
    }
    fs::rename(&tmp, &path)?;
    Ok(path)
}

pub fn sync_from_settings() {}

pub fn init(_settings: &Settings) {}

pub fn stop() {}
