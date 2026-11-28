// SPDX-License-Identifier: GPL-3.0-or-later
//! Nectar Control for the desktop.
//!
//! One process: Rust runs `nectarlink-core` (pairing, connection, remote
//! control and screen sharing) and OS integration, Qt Quick draws the UI.
//! Only pairing/devices, Control PC and PC screen sharing are implemented;
//! every other `Platform` callback keeps its signature and returns a default.

#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]
#![allow(unsafe_code)]
#![allow(dead_code)]

mod bridge;
mod compat;
mod core_host;
mod gamepad;
mod i18n;
mod icons;
mod input_share;
mod local_api;
mod logging;
mod mark;
mod pc_audio_stream;
mod pc_mirror;
mod play_on_phone;
mod pointer_flow;
mod pointer_in;
mod qr;
mod remote;
mod settings;
mod state;
mod version;

#[cfg(windows)]
mod win;
#[cfg(target_os = "linux")]
#[path = "linux/mod.rs"]
mod win;
#[cfg(target_os = "macos")]
#[path = "mac/mod.rs"]
mod win;

use std::{
    path::{Path, PathBuf},
    process::ExitCode,
    sync::Arc,
    time::Duration,
};

use cxx_qt_lib::{QQmlApplicationEngine, QString, QUrl};
use nectarlink_core::{DeviceId, MirrorInput, MirrorStart, PadState, Platform, PointerEdge, PointerMove};

use crate::win::single_instance::{self, Instance};

const BUNDLED_FONTS: i32 = 4;
const APP_ICON_SIZES: [i32; 8] = [16, 20, 24, 32, 40, 48, 64, 256];
const UI_CHECK_SECONDS: u64 = 8;

fn app_icons() -> Vec<(i32, Vec<u8>)> {
    APP_ICON_SIZES.iter().map(|&size| (size, mark::render(size as usize))).collect()
}

/// The desktop side of the protocol. Only the methods below do work.
#[derive(Debug)]
struct DesktopPlatform;

impl Platform for DesktopPlatform {
    fn mirror_requested(&self, peer: &DeviceId, options: &MirrorStart) -> Result<(), String> {
        if options.session != nectarlink_core::MIRROR_SCREEN {
            return Err("unsupported mirror session on PC".into());
        }
        pc_mirror::start(*peer, options.clone());
        Ok(())
    }

    #[cfg(windows)]
    fn mirror_displays(&self) -> Vec<nectarlink_core::MirrorDisplay> {
        win::displays::list()
            .into_iter()
            .map(|d| nectarlink_core::MirrorDisplay {
                id: d.id,
                width: d.width(),
                height: d.height(),
                primary: d.primary,
            })
            .collect()
    }

    fn mirror_stop_requested(&self, peer: &DeviceId, session: u32) {
        if session == nectarlink_core::MIRROR_SCREEN {
            pc_mirror::stop_for(peer);
        }
    }

    fn mirror_keyframe_requested(&self, peer: &DeviceId, session: u32) {
        if session == nectarlink_core::MIRROR_SCREEN {
            pc_mirror::request_keyframe(peer);
        }
    }

    fn mirror_input(&self, peer: &DeviceId, session: u32, input: MirrorInput) {
        pc_mirror::handle_input(peer, session, input);
    }

    fn remote_input(&self, peer: &DeviceId, input: nectarlink_core::RemoteInput) -> Result<(), String> {
        remote::handle_input(peer, input);
        Ok(())
    }

    fn remote_pad(&self, peer: &DeviceId, pad: Option<PadState>, wait: bool) -> Result<(), String> {
        match pad {
            Some(pad) => gamepad::set(*peer, pad, wait),
            None => {
                gamepad::off(*peer);
                Ok(())
            }
        }
    }

    fn pointer_enter(
        &self,
        peer: &DeviceId,
        edge: PointerEdge,
        y: f32,
    ) -> Result<nectarlink_core::PointerScreen, String> {
        pointer_in::enter(peer, edge, y)
    }

    fn pointer_move(&self, peer: &DeviceId, moved: PointerMove) {
        pointer_in::moved(peer, moved);
    }

    fn pointer_where(&self, peer: &DeviceId) -> Option<nectarlink_core::PointerAt> {
        pointer_in::at(peer)
    }

    fn pointer_leave(&self, peer: &DeviceId) {
        pointer_in::leave(peer);
    }
}

#[derive(Debug, Default)]
struct Options {
    data_dir: Option<PathBuf>,
    minimized: bool,
    quit: bool,
    ui_check: bool,
    version: bool,
}

fn parse_options() -> Options {
    let mut options = Options::default();
    let mut args = std::env::args_os().skip(1);
    while let Some(arg) = args.next() {
        match arg.to_str() {
            Some("--data-dir") => options.data_dir = args.next().map(PathBuf::from),
            Some("--minimized") => options.minimized = true,
            Some("--quit") => options.quit = true,
            Some("--ui-check") => options.ui_check = true,
            Some("--version") | Some("-V") => options.version = true,
            _ => {}
        }
    }
    options
}

fn default_data_dir() -> PathBuf {
    dirs::data_local_dir().or_else(dirs::home_dir).unwrap_or_else(|| PathBuf::from(".")).join("nectarcontrol")
}

fn main() -> ExitCode {
    #[cfg(linux_gst_nvenc)]
    if let Some(code) = win::gst_nvenc::worker_main() {
        return code;
    }

    let options = parse_options();
    if options.version {
        println!("nectar-control {}", env!("CARGO_PKG_VERSION"));
        return ExitCode::SUCCESS;
    }
    if options.ui_check && options.data_dir.is_none() {
        eprintln!("nectar-control: --ui-check needs --data-dir");
        return ExitCode::FAILURE;
    }
    let data_dir = options.data_dir.clone().unwrap_or_else(default_data_dir);
    if let Err(e) = std::fs::create_dir_all(&data_dir) {
        eprintln!("nectar-control: can't create {}: {e}", data_dir.display());
        return ExitCode::FAILURE;
    }

    logging::init(&data_dir);
    nectarlink_core::diag::crash::install_panic_hook();
    tracing::info!(version = env!("CARGO_PKG_VERSION"), minimized = options.minimized, "starting");

    let instance = match single_instance::acquire(&data_dir) {
        Ok(Instance::Primary(_)) if options.quit => return ExitCode::SUCCESS,
        Ok(Instance::Primary(primary)) => Some(&*Box::leak(Box::new(primary))),
        Ok(Instance::Secondary) => {
            if options.quit {
                return ExitCode::SUCCESS;
            }
            single_instance::wake(&data_dir);
            tracing::info!("already running; showing the existing window");
            return ExitCode::SUCCESS;
        }
        Err(e) => {
            tracing::warn!(error = %e, "single-instance check failed; continuing");
            None
        }
    };

    let settings = settings::Settings::load(&data_dir);
    settings.apply_runtime();

    if options.ui_check {
        bridge::native::ffi::prepare_qt_for_ui_check();
    } else {
        bridge::native::ffi::prepare_qt(&logging::logs_dir(&data_dir).to_string_lossy());
    }
    bridge::native::ffi::set_ui_scale(i32::from(settings.ui_scale));

    #[cfg(any(target_os = "linux", target_os = "macos"))]
    let mut app = bridge::native::ffi::create_qt_app();
    #[cfg(not(any(target_os = "linux", target_os = "macos")))]
    let mut app = cxx_qt_lib::QGuiApplication::new();
    if let Some(mut app) = app.as_mut() {
        app.as_mut().set_application_name(&QString::from("Nectar Control"));
        app.as_mut().set_application_version(&QString::from(env!("CARGO_PKG_VERSION")));
    }

    i18n::install(&settings.language);
    bridge::native::ffi::keep_running_without_windows();
    let fonts = bridge::native::ffi::load_bundled_fonts();
    if fonts < BUNDLED_FONTS {
        tracing::warn!(loaded = fonts, expected = BUNDLED_FONTS, "some bundled fonts didn't load");
    }
    for (size, rgba) in app_icons() {
        bridge::native::ffi::add_app_icon_image(size, &rgba);
    }
    bridge::native::ffi::apply_app_icon();
    bridge::native::ffi::stay_out_of_session_restore();

    let mut engine = QQmlApplicationEngine::new();
    if let Some(mut engine) = engine.as_mut() {
        bridge::native::ffi::register_qml_app_engine(engine.as_mut());
        engine.load(&QUrl::from("qrc:/qt/qml/app/nectarcontrol/qml/App.qml"));
    }

    core_host::start(data_dir.clone(), Arc::new(DesktopPlatform)).expect("core host");

    if options.ui_check {
        std::thread::spawn(|| {
            std::thread::sleep(Duration::from_secs(UI_CHECK_SECONDS));
            bridge::app::request_quit();
        });
    }
    if let Some(instance) = instance {
        instance.watch(bridge::app::request_activation);
    }

    let code = if bridge::app::is_quit_requested() { 0 } else { app.as_mut().map_or(1, |app| app.exec()) };

    tracing::info!(code, "shutting down");
    drop(engine);
    pc_mirror::stop_all();
    gamepad::stop_all();
    win::net::stop();
    core_host::shutdown();
    drop(app);
    nectarlink_core::diag::health::flush();
    nectarlink_core::diag::crash::end_run();

    if options.ui_check {
        let problems = bridge::native::ffi::qml_problem_count();
        if problems > 0 {
            eprintln!("nectar-control: --ui-check: {problems} QML warning(s) or error(s), see above");
            return ExitCode::FAILURE;
        }
        eprintln!("nectar-control: --ui-check: no QML warnings");
    }
    ExitCode::from(u8::try_from(code).unwrap_or(1))
}

/// Data folder used in tests and by scripts.
pub fn data_dir_in(dir: &Path) -> PathBuf {
    dir.join("nectarcontrol")
}
