// SPDX-License-Identifier: GPL-3.0-or-later
//! `AppController`: app-wide state and commands for QML (core status, this
//! PC, devices, Control PC prompts and screen sharing). Only the remaining
//! features are wired; other protocol capabilities keep their defaults.

use std::{
    pin::Pin,
    sync::{Mutex, OnceLock},
};

use cxx_qt::{CxxQtType, Threading};
use cxx_qt_lib::{QList, QMap, QMapPair_QString_QVariant, QString, QVariant};
use nectarlink_core::{DeviceId, FeatureState};

use crate::{
    core_host,
    state::{Changes, CoreStatus},
};

#[cxx_qt::bridge]
pub mod qobject {
    unsafe extern "C++" {
        include!("cxx-qt-lib/qstring.h");
        type QString = cxx_qt_lib::QString;
        include!("cxx-qt-lib/qlist.h");
        type QList_QVariant = cxx_qt_lib::QList<cxx_qt_lib::QVariant>;
        include!("cxx-qt-lib/qmap.h");
        type QMap_QString_QVariant = cxx_qt_lib::QMap<cxx_qt_lib::QMapPair_QString_QVariant>;
    }

    #[auto_cxx_name]
    unsafe extern "RustQt" {
        #[qobject]
        #[qml_element]
        #[qml_singleton]
        /// "starting", "ready" or "failed".
        #[qproperty(QString, status)]
        #[qproperty(QString, error)]
        /// This PC's name and device ID, as phones see them.
        #[qproperty(QString, device_name)]
        #[qproperty(QString, device_id)]
        #[qproperty(bool, has_devices)]
        #[qproperty(i32, caps_revision)]
        #[qproperty(i32, toggles_revision)]
        #[qproperty(QString, version)]
        /// Device ID and name of a phone asking to control this PC for the
        /// first time while `remote_input` is off ("" when none).
        #[qproperty(QString, remote_prompt_device_id)]
        #[qproperty(QString, remote_prompt_device_name)]
        /// Device ID and name of a phone asking to view this PC's screen
        /// while `pc_mirror` is off ("" when none), plus active sharing.
        #[qproperty(QString, pc_mirror_prompt_device_id)]
        #[qproperty(QString, pc_mirror_prompt_device_name)]
        #[qproperty(bool, pc_mirror_active)]
        #[qproperty(QString, pc_mirror_device_name)]
        /// Presentation laser pointer overlay: on, and normalized position.
        #[qproperty(bool, laser_active)]
        #[qproperty(f32, laser_x)]
        #[qproperty(f32, laser_y)]
        /// Selected navigation page and device index, kept in Rust across
        /// window unloads.
        #[qproperty(QString, current_page)]
        #[qproperty(i32, current_device)]
        // Appearance/walkthrough values kept so the remaining QML keeps working.
        // The features behind them are gone, so they always hold defaults.
        #[qproperty(QString, ringing_from)]
        #[qproperty(bool, system_dark)]
        #[qproperty(bool, reduce_motion)]
        #[qproperty(bool, power_saver)]
        #[qproperty(QString, wallpaper_colors)]
        #[qproperty(QString, system_accent)]
        #[qproperty(QString, phone_colors)]
        #[qproperty(bool, toasts_enabled)]
        #[qproperty(QString, doctor_checks)]
        #[qproperty(bool, doctor_busy)]
        #[qproperty(QString, highlight_target)]
        type AppController = super::AppControllerRust;

        /// Allows a paired phone to control this PC's mouse and keyboard.
        #[qinvokable]
        fn allow_remote_input(self: Pin<&mut AppController>, device: &QString);
        /// Dismisses the one-time remote input prompt without enabling it.
        #[qinvokable]
        fn dismiss_remote_prompt(self: Pin<&mut AppController>);
        /// Allows a paired phone to view this PC's screen for this session only.
        #[qinvokable]
        fn allow_pc_mirror_once(self: Pin<&mut AppController>, device: &QString);
        /// Allows a paired phone to view this PC's screen and enables `pc_mirror`.
        #[qinvokable]
        fn allow_pc_mirror_device(self: Pin<&mut AppController>, device: &QString);
        /// Dismisses the screen-sharing consent prompt.
        #[qinvokable]
        fn dismiss_pc_mirror_prompt(self: Pin<&mut AppController>);
        /// Immediately stops sharing this PC's screen.
        #[qinvokable]
        fn stop_pc_mirror(self: Pin<&mut AppController>);
        /// Reconnects to phones that aren't connected.
        #[qinvokable]
        fn sync_now(self: Pin<&mut AppController>);
        #[qinvokable]
        fn unpair(self: Pin<&mut AppController>, device: &QString);
        /// `{ state, limit, action, target, minutes, reason }` for a feature.
        #[qinvokable]
        fn feature_state(self: &AppController, device: &QString, feature: &QString) -> QMap_QString_QVariant;
        /// `[{ name, on }]`: what this PC allows the device to do.
        #[qinvokable]
        fn device_toggles(self: &AppController, device: &QString) -> QList_QVariant;
        /// Turns one of the device's controls on or off.
        #[qinvokable]
        fn set_device_toggle(self: Pin<&mut AppController>, device: &QString, name: &QString, on: bool);
        /// This build's version, for the About section.
        #[qinvokable]
        fn logs_url(self: &AppController) -> QString;
        /// Frees unused memory after the main window closes.
        #[qinvokable]
        fn trim_working_set(self: &AppController);
        /// Selection tracking for the device menu.
        #[qinvokable]
        fn watch_badges(self: &AppController, device: &QString);

        #[qsignal]
        fn activate_requested(self: Pin<&mut AppController>);
        #[qsignal]
        fn quit_requested(self: Pin<&mut AppController>);
        fn stop_ringing(self: Pin<&mut AppController>);
        fn refresh_toasts_enabled(self: Pin<&mut AppController>);
        fn run_doctor(self: Pin<&mut AppController>);
        fn copy_text(self: &AppController, text: &QString);
        fn set_dock_visible(self: &AppController, visible: bool);
        fn trigger_highlight(self: Pin<&mut AppController>, target: &QString);
        fn clear_highlight(self: Pin<&mut AppController>);
    }

    impl cxx_qt::Threading for AppController {}
    impl cxx_qt::Initialize for AppController {}
}

#[derive(Default)]
pub struct AppControllerRust {
    status: QString,
    error: QString,
    device_name: QString,
    device_id: QString,
    has_devices: bool,
    caps_revision: i32,
    toggles_revision: i32,
    version: QString,
    remote_prompt_device_id: QString,
    remote_prompt_device_name: QString,
    pc_mirror_prompt_device_id: QString,
    pc_mirror_prompt_device_name: QString,
    pc_mirror_active: bool,
    pc_mirror_device_name: QString,
    laser_active: bool,
    laser_x: f32,
    laser_y: f32,
    current_page: QString,
    current_device: i32,
    ringing_from: QString,
    system_dark: bool,
    reduce_motion: bool,
    power_saver: bool,
    wallpaper_colors: QString,
    system_accent: QString,
    phone_colors: QString,
    toasts_enabled: bool,
    doctor_checks: QString,
    doctor_busy: bool,
    highlight_target: QString,
    selected: Option<(DeviceId, i32)>,
}

static CONTROLLER: OnceLock<Mutex<Option<cxx_qt::CxxQtThread<qobject::AppController>>>> = OnceLock::new();
static QUIT_REQUESTED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
static ACTIVATE_REQUESTED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

pub fn request_quit() {
    QUIT_REQUESTED.store(true, std::sync::atomic::Ordering::Release);
    if let Some(qt) = controller() {
        let _ = qt.queue(|object| object.quit_requested());
    }
}

pub fn is_quit_requested() -> bool {
    QUIT_REQUESTED.load(std::sync::atomic::Ordering::Acquire)
}

pub fn request_activation() {
    ACTIVATE_REQUESTED.store(true, std::sync::atomic::Ordering::Release);
    if let Some(qt) = controller() {
        let _ = qt.queue(|object| object.activate_requested());
    }
}

fn controller() -> Option<cxx_qt::CxxQtThread<qobject::AppController>> {
    CONTROLLER.get().and_then(|cell| cell.lock().ok().and_then(|guard| guard.clone()))
}

impl cxx_qt::Initialize for qobject::AppController {
    fn initialize(mut self: Pin<&mut Self>) {
        self.as_mut().set_version(QString::from(env!("CARGO_PKG_VERSION")));
        self.as_mut().set_current_page(QString::from("home"));
        self.as_mut()
            .connect_current_device_changed(
                |c| c.remember_selected(),
                cxx_qt::ConnectionType::QueuedConnection,
            )
            .release();
        let qt = self.qt_thread();
        *CONTROLLER.get_or_init(Mutex::default).lock().unwrap_or_else(|e| e.into_inner()) = Some(qt.clone());
        if QUIT_REQUESTED.load(std::sync::atomic::Ordering::Acquire) {
            let _ = qt.queue(|object| object.quit_requested());
        }
        if ACTIVATE_REQUESTED.swap(false, std::sync::atomic::Ordering::AcqRel) {
            let _ = qt.queue(|object| object.activate_requested());
        }
        super::subscribe(
            qt,
            Changes::STATUS
                | Changes::DEVICES
                | Changes::DEVICE_METRICS
                | Changes::CAPABILITIES
                | Changes::REMOTE
                | Changes::TOGGLES
                | Changes::PALETTE,
            Self::refresh,
        );
    }
}

impl Drop for AppControllerRust {
    fn drop(&mut self) {
        if let Some(cell) = CONTROLLER.get() {
            *cell.lock().unwrap_or_else(|e| e.into_inner()) = None;
        }
    }
}

impl qobject::AppController {
    fn remember_selected(mut self: Pin<&mut Self>) {
        let idx = *self.current_device();
        let id = selected_device(idx).filter(|_| idx >= 0);
        self.as_mut().rust_mut().selected = id.map(|id| (id, idx));
    }

    pub fn refresh(mut self: Pin<&mut Self>) {
        core_host::host().hub.read(|s| {
            let status = match &s.status {
                None => "starting",
                Some(CoreStatus::Starting) => "starting",
                Some(CoreStatus::Ready { .. }) => "ready",
                Some(CoreStatus::Failed(_)) => "failed",
            };
            let q = QString::from(status);
            if *self.status() != q {
                self.as_mut().set_status(q);
            }
            let error = match &s.status {
                Some(CoreStatus::Failed(message)) => message.clone(),
                _ => String::new(),
            };
            let q = QString::from(&error);
            if *self.error() != q {
                self.as_mut().set_error(q);
            }
            let name = s
                .status
                .as_ref()
                .and_then(|st| match st {
                    CoreStatus::Ready { name, .. } => Some(name.clone()),
                    _ => None,
                })
                .unwrap_or_else(core_host::host_name);
            let q = QString::from(&name);
            if *self.device_name() != q {
                self.as_mut().set_device_name(q);
            }
            let q = QString::from(&core_host::node().map(|n| n.device_id().to_string()).unwrap_or_default());
            if *self.device_id() != q {
                self.as_mut().set_device_id(q);
            }
            self.as_mut().set_has_devices(!s.devices.is_empty());
            let prompt = s.remote_prompt;
            let qid = QString::from(&prompt.map(|id| id.to_string()).unwrap_or_default());
            if *self.remote_prompt_device_id() != qid {
                self.as_mut().set_remote_prompt_device_id(qid);
            }
            let qname = QString::from(&prompt.and_then(|id| s.name_of(&id)).unwrap_or_default());
            if *self.remote_prompt_device_name() != qname {
                self.as_mut().set_remote_prompt_device_name(qname);
            }
            let mirror_prompt = s.pc_mirror_prompt.as_ref().map(|(id, _)| id);
            let qid = QString::from(&mirror_prompt.map(|id| id.to_string()).unwrap_or_default());
            if *self.pc_mirror_prompt_device_id() != qid {
                self.as_mut().set_pc_mirror_prompt_device_id(qid);
            }
            let qname = QString::from(&mirror_prompt.and_then(|id| s.name_of(id)).unwrap_or_default());
            if *self.pc_mirror_prompt_device_name() != qname {
                self.as_mut().set_pc_mirror_prompt_device_name(qname);
            }
        });

        use std::hash::{Hash, Hasher};
        let caps = core_host::compute_capabilities(core_host::node().as_ref());
        let mut h = std::collections::hash_map::DefaultHasher::new();
        for cap in &caps {
            cap.hash(&mut h);
        }
        let rev = h.finish() as i32;
        if *self.caps_revision() != rev {
            self.as_mut().set_caps_revision(rev);
        }
        let toggles_rev = core_host::node()
            .map(|n| {
                n.paired_devices()
                    .unwrap_or_default()
                    .iter()
                    .filter_map(|d| n.device_toggles(d.id).ok())
                    .map(|t| t.len())
                    .sum::<usize>()
            })
            .unwrap_or(0) as i32;
        if *self.toggles_revision() != toggles_rev {
            self.as_mut().set_toggles_revision(toggles_rev);
        }
        let active = crate::pc_mirror::active_peer();
        self.as_mut().set_pc_mirror_active(active.is_some());
        let name = active.and_then(|id| core_host::host().hub.read(|s| s.name_of(&id))).unwrap_or_default();
        let q = QString::from(&name);
        if *self.pc_mirror_device_name() != q {
            self.as_mut().set_pc_mirror_device_name(q);
        }
        let laser = core_host::host().hub.read(|s| s.laser);
        self.as_mut().set_laser_active(laser.is_some());
        if let Some((_, x, y)) = laser {
            self.as_mut().set_laser_x(x);
            self.as_mut().set_laser_y(y);
        }
    }

    pub fn allow_remote_input(mut self: Pin<&mut Self>, device: &QString) {
        let Some(id) = super::parse_device(device) else { return };
        allow_device_toggle(id, "remote_input", true);
        self.as_mut().refresh();
    }

    pub fn dismiss_remote_prompt(self: Pin<&mut Self>) {
        core_host::host()
            .hub
            .update(|s| if s.remote_prompt.take().is_some() { Changes::REMOTE } else { Changes::NONE });
    }

    pub fn allow_pc_mirror_once(self: Pin<&mut Self>, device: &QString) {
        let Some(_id) = super::parse_device(device) else { return };
        core_host::host()
            .hub
            .update(|s| if s.pc_mirror_prompt.take().is_some() { Changes::REMOTE } else { Changes::NONE });
    }

    pub fn allow_pc_mirror_device(mut self: Pin<&mut Self>, device: &QString) {
        let Some(id) = super::parse_device(device) else { return };
        allow_device_toggle(id, nectarlink_core::PC_MIRROR_TOGGLE, true);
        core_host::host()
            .hub
            .update(|s| if s.pc_mirror_prompt.take().is_some() { Changes::REMOTE } else { Changes::NONE });
        self.as_mut().refresh();
    }

    pub fn dismiss_pc_mirror_prompt(self: Pin<&mut Self>) {
        core_host::host()
            .hub
            .update(|s| if s.pc_mirror_prompt.take().is_some() { Changes::REMOTE } else { Changes::NONE });
    }

    pub fn stop_pc_mirror(self: Pin<&mut Self>) {
        crate::pc_mirror::stop_all();
        self.refresh();
    }

    pub fn sync_now(self: Pin<&mut Self>) {
        if let Some(node) = core_host::node()
            && let Ok(devices) = node.paired_devices()
        {
            for device in devices {
                let _ = node.set_reconnect(device.id, true);
            }
        }
    }

    pub fn unpair(mut self: Pin<&mut Self>, device: &QString) {
        let Some(id) = super::parse_device(device) else { return };
        core_host::spawn(async move {
            if let Some(node) = core_host::node() {
                let _ = node.unpair(id).await;
            }
        });
        self.as_mut().refresh();
    }

    pub fn stop_ringing(self: Pin<&mut Self>) {}

    pub fn refresh_toasts_enabled(mut self: Pin<&mut Self>) {
        self.as_mut().set_toasts_enabled(false);
    }

    pub fn run_doctor(self: Pin<&mut Self>) {}

    pub fn copy_text(&self, _text: &QString) {}

    pub fn set_dock_visible(&self, _visible: bool) {}

    pub fn trigger_highlight(mut self: Pin<&mut Self>, target: &QString) {
        self.as_mut().set_highlight_target(target.clone());
    }

    pub fn clear_highlight(mut self: Pin<&mut Self>) {
        self.as_mut().set_highlight_target(QString::default());
    }

    pub fn feature_state(&self, device: &QString, feature: &QString) -> QMap<QMapPair_QString_QVariant> {
        let mut map = QMap::<QMapPair_QString_QVariant>::default();
        let id = super::parse_device(device);
        let name = String::from(feature);
        let state = id
            .and_then(|id| core_host::node().and_then(|n| n.capabilities(id).ok()))
            .and_then(|m| m.state(&name));
        let text = |s: &str| QVariant::from(&QString::from(s));
        match state {
            None => map.insert(QString::from("state"), text("unknown")),
            Some(FeatureState::Available) => map.insert(QString::from("state"), text("available")),
            Some(FeatureState::Partial { limit, .. }) => {
                map.insert(QString::from("state"), text("partial"));
                map.insert(QString::from("limit"), text(limit));
            }
            Some(FeatureState::Locked { .. }) => map.insert(QString::from("state"), text("locked")),
            Some(FeatureState::Unsupported { reason }) => {
                map.insert(QString::from("state"), text("unsupported"));
                map.insert(QString::from("reason"), text(&reason.describe()));
            }
        }
        map
    }

    pub fn device_toggles(&self, device: &QString) -> QList<QVariant> {
        let mut list = QList::<QVariant>::default();
        if let (Some(id), Some(node)) = (super::parse_device(device), core_host::node())
            && let Ok(toggles) = node.device_toggles(id)
        {
            for (name, on) in toggles {
                let mut item = QMap::<QMapPair_QString_QVariant>::default();
                item.insert(QString::from("name"), QVariant::from(&QString::from(name)));
                item.insert(QString::from("on"), QVariant::from(&on));
                list.append(QVariant::from(&item));
            }
        }
        list
    }

    pub fn set_device_toggle(mut self: Pin<&mut Self>, device: &QString, name: &QString, on: bool) {
        if let (Some(id), Some(node)) = (super::parse_device(device), core_host::node()) {
            let name = String::from(name);
            core_host::spawn(async move {
                let _ = node.set_device_toggle(id, &name, on);
                core_host::refresh_capabilities();
            });
        }
        self.as_mut().refresh();
    }

    pub fn logs_url(&self) -> QString {
        QString::from(&crate::logging::logs_dir(&core_host::host().data_dir).to_string_lossy().into_owned())
    }

    pub fn trim_working_set(&self) {}

    pub fn watch_badges(&self, device: &QString) {
        let _ = super::parse_device(device);
    }
}

fn allow_device_toggle(id: DeviceId, name: &str, on: bool) {
    if let Some(node) = core_host::node() {
        let name = name.to_owned();
        let _ = node.set_device_toggle(id, &name, on);
        core_host::refresh_capabilities();
    }
}

fn selected_device(current_device_idx: i32) -> Option<DeviceId> {
    let idx = current_device_idx.max(0) as usize;
    core_host::host().hub.read(|s| s.devices.get(idx).map(|d| d.id))
}

/// A device event that the QML consent sheets need to know about.
pub fn on_home_event(_event: &nectarlink_core::NodeEvent) {}

/// Non-blocking notice from background tasks (nothing keeps it in the UI).
pub(crate) fn show_message(message: impl std::fmt::Display) {
    tracing::info!(%message, "notice");
}
