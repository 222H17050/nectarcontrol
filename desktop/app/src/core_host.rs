// SPDX-License-Identifier: GPL-3.0-or-later
//! Runs `nectarlink-core` beside Qt: a Tokio runtime owns the [`Node`], core
//! events are folded into the [`Hub`], and Qt objects issue commands through
//! [`spawn`]. Only pairing, device state, remote control and PC screen sharing
//! are wired into the desktop app.

use crate::i18n::tr;
use std::{
    future::Future,
    path::PathBuf,
    sync::{Arc, OnceLock},
    time::Duration,
};

use nectarlink_core::{DeviceInfo, DeviceKind, LinkState, Node, NodeConfig, Platform};
use tokio::{
    runtime::Runtime,
    sync::{Notify, broadcast::error::RecvError},
};

use crate::state::{Changes, CoreStatus, Hub};

const SHUTDOWN_TIMEOUT: Duration = Duration::from_secs(2);
const START_RETRIES: [Duration; 3] = [Duration::from_secs(1), Duration::from_secs(2), Duration::from_secs(4)];

#[derive(Debug)]
pub struct CoreHost {
    pub(crate) runtime: Runtime,
    node: OnceLock<Node>,
    /// Signaled once the node is up, or has failed to start.
    started: Notify,
    pub hub: Arc<Hub>,
    pub data_dir: PathBuf,
}

static HOST: OnceLock<CoreHost> = OnceLock::new();

pub fn host() -> &'static CoreHost {
    HOST.get().expect("core host not started")
}

pub fn try_host() -> Option<&'static CoreHost> {
    HOST.get()
}

pub fn try_data_dir() -> Option<&'static std::path::Path> {
    HOST.get().map(|h| h.data_dir.as_path())
}

/// Kept for the protocol: USB phone installation is out of scope.
pub fn adb_enabled() -> bool {
    false
}

pub fn node() -> Option<Node> {
    HOST.get().and_then(|h| h.node.get().cloned())
}

pub fn spawn(fut: impl Future<Output = ()> + Send + 'static) {
    if let Some(host) = HOST.get() {
        host.runtime.spawn(fut);
    }
}

/// Advertises only the capabilities this app actually implements: pairing,
/// Control PC (remote input) and sharing this PC's screen with a phone.
pub fn compute_capabilities(
    #[cfg_attr(not(any(windows, target_os = "linux")), allow(unused_variables))] node: Option<&Node>,
) -> Vec<String> {
    let mut caps = vec![nectarlink_core::TOGGLES_SHOW.into()];

    #[cfg(any(windows, target_os = "linux"))]
    {
        caps.push(nectarlink_core::MIRROR_CAPTURE.into());
        caps.push(nectarlink_core::MIRROR_POINTER.into());
        caps.push(nectarlink_core::MIRROR_INPUT.into());
        caps.push(nectarlink_core::INPUT_INJECT.into());
        caps.push(nectarlink_core::INPUT_GESTURES.into());
        if crate::gamepad::is_supported() {
            caps.push(nectarlink_core::INPUT_GAMEPAD.into());
        }
        #[cfg(windows)]
        caps.push(nectarlink_core::MIRROR_DISPLAYS.into());
        #[cfg(target_os = "linux")]
        if crate::pc_mirror::is_capture_available() {
            caps.push(nectarlink_core::MEDIA_STREAM.into());
        }
    }

    // A paired phone may turn PC mirroring / remote input on or off.
    #[cfg(any(windows, target_os = "linux"))]
    if let Some(node) = node
        && let Ok(devices) = node.paired_devices()
    {
        for d in devices {
            if let Ok(toggles) = node.device_toggles(d.id) {
                let mut mirror_on = false;
                let mut input_on = false;
                for (name, on) in toggles {
                    if on && name == nectarlink_core::PC_MIRROR_TOGGLE {
                        mirror_on = true;
                    }
                    if on && name == "remote_input" {
                        input_on = true;
                    }
                }
                if !mirror_on {
                    caps.retain(|c| c != nectarlink_core::MIRROR_CAPTURE);
                }
                if !input_on {
                    caps.retain(|c| {
                        c != nectarlink_core::MIRROR_INPUT
                            && c != nectarlink_core::INPUT_INJECT
                            && c != nectarlink_core::INPUT_GESTURES
                            && c != nectarlink_core::INPUT_GAMEPAD
                    });
                }
            }
        }
    }
    caps.sort();
    caps.dedup();
    caps
}

pub fn refresh_capabilities() {
    let Some(node) = node() else { return };
    spawn(async move {
        let caps = compute_capabilities(Some(&node));
        node.update_power(nectarlink_core::PowerLevel::Basic, caps).await;
    });
}

pub fn start(data_dir: PathBuf, platform: Arc<dyn Platform>) -> std::io::Result<&'static CoreHost> {
    if let Some(host) = HOST.get() {
        return Ok(host);
    }
    let runtime = tokio::runtime::Builder::new_multi_thread().enable_all().build()?;
    let host = CoreHost { runtime, node: OnceLock::new(), started: Notify::new(), hub: Hub::new(), data_dir };
    let _ = HOST.set(host);
    let host = host_or_existing();
    spawn(start_node(platform));
    Ok(host)
}

fn host_or_existing() -> &'static CoreHost {
    HOST.get().expect("host was just set")
}

async fn start_node(platform: Arc<dyn Platform>) {
    let host = host();
    let config = || {
        let _settings = crate::settings::Settings::load(&host.data_dir);
        let mut config = NodeConfig::new(&host.data_dir, this_device(), env!("CARGO_PKG_VERSION"));
        config.capabilities = compute_capabilities(None);
        config
    };

    let mut started = Node::start(config(), platform.clone()).await;
    for wait in START_RETRIES {
        match &started {
            Err(e @ nectarlink_core::Error::Network(_)) => {
                tracing::warn!(error = %e, retry_in_s = wait.as_secs(), "core couldn't start; trying again");
                tokio::time::sleep(wait).await;
                started = Node::start(config(), platform.clone()).await;
            }
            _ => break,
        }
    }
    let started_node = match started {
        Ok(node) => node,
        Err(e) => {
            tracing::error!(error = %e, "core failed to start");
            host.hub.update(|s| {
                s.status = Some(CoreStatus::Failed(e.to_string()));
                Changes::STATUS
            });
            host.started.notify_waiters();
            return;
        }
    };

    let caps = compute_capabilities(Some(&started_node));
    started_node.update_power(nectarlink_core::PowerLevel::Basic, caps).await;

    let mut events = started_node.events();
    let devices = started_node.paired_devices().unwrap_or_default();
    let matrices: Vec<_> = devices
        .iter()
        .filter(|d| !matches!(d.link, LinkState::Offline { last_seen: None }))
        .filter_map(|d| started_node.capabilities(d.id).ok())
        .collect();
    let toggles: Vec<_> =
        devices.iter().filter_map(|d| started_node.phone_toggles(d.id).map(|t| (d.id, t))).collect();
    let status = CoreStatus::Ready { device_id: started_node.device_id(), name: this_device().name };
    let _ = host.node.set(started_node);
    host.hub.update(|s| {
        let mut changes = s.set_devices(devices);
        for matrix in matrices {
            changes |= s.set_matrix(matrix);
        }
        for (id, t) in toggles {
            changes |= s.set_toggles(id, Some(t));
        }
        s.status = Some(status);
        changes | Changes::STATUS
    });
    host.started.notify_waiters();

    loop {
        match events.recv().await {
            Ok(event) => dispatch(host, &event),
            Err(RecvError::Lagged(missed)) => {
                tracing::warn!(missed, "UI fell behind core events; resyncing");
                if let Some(node) = node() {
                    let devices = node.paired_devices().unwrap_or_default();
                    let toggles: Vec<_> =
                        devices.iter().filter_map(|d| node.phone_toggles(d.id).map(|t| (d.id, t))).collect();
                    host.hub.update(|s| {
                        let mut changes = s.set_devices(devices);
                        for (id, t) in toggles {
                            changes |= s.set_toggles(id, Some(t));
                        }
                        changes
                    });
                }
            }
            Err(RecvError::Closed) => return,
        }
    }
}

fn dispatch(host: &CoreHost, event: &nectarlink_core::NodeEvent) {
    let _ = host;
    #[cfg(any(windows, target_os = "linux"))]
    crate::pc_mirror::on_event(event);
    crate::remote::on_event(event);
    #[cfg(windows)]
    crate::win::pointer_hooks::on_event(event);
    crate::bridge::app::on_home_event(event);
}

/// Where received files would go; no file transfer is implemented.
pub fn downloads_dir() -> PathBuf {
    dirs::download_dir().unwrap_or_else(|| host().data_dir.join("received")).join("Nectar Control")
}

pub fn host_name() -> String {
    hostname::get().ok().and_then(|h| h.into_string().ok()).unwrap_or_else(|| "PC".into())
}

pub fn own_name() -> String {
    let given = crate::settings::own_name();
    let given = given.trim();
    if given.is_empty() { host_name() } else { given.to_owned() }
}

pub fn rename_this_pc() {
    let name = this_device().name;
    host().hub.update(|s| match &mut s.status {
        Some(CoreStatus::Ready { name: shown, .. }) if *shown != name => {
            *shown = name.clone();
            Changes::STATUS
        }
        _ => Changes::NONE,
    });
    let Some(node) = node() else { return };
    spawn(async move { node.update_device_info(this_device()).await });
}

fn this_device() -> DeviceInfo {
    let name = own_name();
    DeviceInfo {
        name,
        kind: if crate::win::is_laptop() { DeviceKind::Laptop } else { DeviceKind::Desktop },
        os: std::env::consts::OS.into(),
        os_ver: crate::win::os_version(),
        model: None,
        accent: None,
        screen: None,
        install_id: crate::win::machine_guid().as_deref().and_then(nectarlink_core::install_id_from),
    }
}

/// Stops the node (telling connected devices) and the runtime.
pub fn shutdown() {
    let Some(host) = HOST.get() else { return };
    if let Some(node) = host.node.get().cloned() {
        let done =
            host.runtime.block_on(async { tokio::time::timeout(SHUTDOWN_TIMEOUT, node.shutdown()).await });
        if done.is_err() {
            tracing::warn!("core shutdown timed out");
        }
    }
}

/// Why the node can't start: shown in the pairing UI.
pub fn startup_error(status: &CoreStatus) -> Option<String> {
    match status {
        CoreStatus::Failed(message) => Some(message.clone()),
        _ => None,
    }
}

/// Kept for the tray: a short label for this PC's status.
pub fn status_label(status: &CoreStatus) -> String {
    match status {
        CoreStatus::Starting => tr!("CoreHost", "Starting"),
        CoreStatus::Ready { .. } => tr!("CoreHost", "Ready"),
        CoreStatus::Failed(_) => tr!("CoreHost", "Failed"),
    }
}
