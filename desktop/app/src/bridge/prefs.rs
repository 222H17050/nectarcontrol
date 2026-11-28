// SPDX-License-Identifier: GPL-3.0-or-later
//! `Preferences`: the small set of settings the remaining UI still exposes
//! (appearance, general behaviour, window placement). Every persisted field
//! of `Settings` is left intact on disk; removed features simply have no UI.

#![allow(clippy::too_many_arguments)]

use std::{
    path::PathBuf,
    pin::Pin,
    sync::{
        Mutex,
        atomic::{AtomicU64, Ordering},
    },
};

use cxx_qt::CxxQtType;
use cxx_qt_lib::QString;

use crate::{
    core_host,
    settings::{ColorMode, Settings, Theme},
};

#[cxx_qt::bridge]
pub mod qobject {
    unsafe extern "C++" {
        include!("cxx-qt-lib/qstring.h");
        type QString = cxx_qt_lib::QString;
        include!("cxx-qt-lib/qstringlist.h");
        type QStringList = cxx_qt_lib::QStringList;
    }

    #[auto_cxx_name]
    unsafe extern "RustQt" {
        #[qobject]
        #[qml_element]
        #[qml_singleton]
        /// "bloom", "hive", "glass", "graphite" or "fluent".
        #[qproperty(QString, theme)]
        /// Bloom colors: "wallpaper", or a preset: "honey", "sage", "lavender" or "ocean".
        #[qproperty(QString, seed)]
        /// "system", "light" or "dark".
        #[qproperty(QString, color_mode)]
        #[qproperty(bool, amoled)]
        #[qproperty(bool, backdrop)]
        #[qproperty(bool, comb_motion)]
        #[qproperty(bool, close_to_tray)]
        #[qproperty(bool, tray_one_colour, cxx_name = "trayOneColour")]
        #[qproperty(QString, own_name, cxx_name = "ownName")]
        #[qproperty(QString, language)]
        #[qproperty(bool, start_with_windows)]
        #[qproperty(i32, ui_scale)]
        #[qproperty(bool, walkthrough_completed)]
        #[qproperty(i32, walkthrough_step)]
        #[qproperty(QString, network_interface)]
        #[qproperty(bool, mute_while_watched, cxx_name = "muteWhileWatched")]
        #[qproperty(QString, mirror_quality)]
        #[qproperty(i32, mirror_fps, cxx_name = "mirrorFps")]
        #[qproperty(QString, window_screen)]
        #[qproperty(bool, has_window_position)]
        #[qproperty(i32, window_x)]
        #[qproperty(i32, window_y)]
        #[qproperty(i32, window_width)]
        #[qproperty(i32, window_height)]
        #[qproperty(bool, window_maximized)]
        #[qproperty(QString, new_settings, cxx_name = "newSettings")]
        type Preferences = super::PreferencesRust;

        #[qinvokable]
        fn restart_walkthrough(self: Pin<&mut Preferences>);
        #[qinvokable]
        fn languages(self: &Preferences) -> QString;
        #[qinvokable]
        fn host_name(self: &Preferences) -> QString;
        fn save_window_geometry(
            self: Pin<&mut Preferences>,
            screen: &QString,
            has_position: bool,
            x: i32,
            y: i32,
            width: i32,
            height: i32,
            maximized: bool,
        );
    }

    impl cxx_qt::Threading for Preferences {}
    impl cxx_qt::Initialize for Preferences {}
}

#[derive(Default)]
pub struct PreferencesRust {
    theme: QString,
    seed: QString,
    color_mode: QString,
    amoled: bool,
    backdrop: bool,
    comb_motion: bool,
    close_to_tray: bool,
    tray_one_colour: bool,
    own_name: QString,
    language: QString,
    start_with_windows: bool,
    ui_scale: i32,
    walkthrough_completed: bool,
    walkthrough_step: i32,
    network_interface: QString,
    mute_while_watched: bool,
    mirror_quality: QString,
    mirror_fps: i32,
    window_screen: QString,
    has_window_position: bool,
    window_x: i32,
    window_y: i32,
    window_width: i32,
    window_height: i32,
    window_maximized: bool,
    new_settings: QString,
    start_choice: Option<bool>,
}

impl cxx_qt::Initialize for qobject::Preferences {
    fn initialize(mut self: Pin<&mut Self>) {
        let settings = Settings::load(&core_host::host().data_dir);
        settings.apply_runtime();
        self.as_mut().set_theme(QString::from(settings.theme.name()));
        self.as_mut().set_seed(QString::from(&settings.seed));
        self.as_mut().set_color_mode(QString::from(match settings.color_mode {
            ColorMode::System => "system",
            ColorMode::Light => "light",
            ColorMode::Dark => "dark",
        }));
        self.as_mut().set_amoled(settings.amoled);
        self.as_mut().set_backdrop(settings.backdrop);
        self.as_mut().set_comb_motion(settings.comb_motion);
        self.as_mut().set_close_to_tray(settings.close_to_tray);
        self.as_mut().set_tray_one_colour(settings.tray_one_colour);
        self.as_mut().set_own_name(QString::from(&settings.own_name));
        self.as_mut().set_language(QString::from(&settings.language));
        self.as_mut().set_start_with_windows(settings.start_with_windows.unwrap_or(false));
        self.as_mut().rust_mut().start_choice = settings.start_with_windows;
        self.as_mut().set_ui_scale(i32::from(settings.ui_scale));
        self.as_mut().set_walkthrough_completed(settings.walkthrough_completed);
        self.as_mut().set_walkthrough_step(i32::from(settings.walkthrough_step.min(6)));
        self.as_mut().set_network_interface(QString::from(&settings.network_interface));
        self.as_mut().set_mute_while_watched(settings.mute_while_watched);
        crate::pc_mirror::set_mute_while_watched(settings.mute_while_watched);
        self.as_mut().set_mirror_quality(QString::from(crate::settings::mirror_quality().name()));
        self.as_mut().set_mirror_fps(crate::settings::sane_mirror_fps(settings.mirror_fps) as i32);
        self.as_mut().set_window_screen(QString::from(settings.window_screen.as_deref().unwrap_or("")));
        self.as_mut().set_has_window_position(settings.window_x.is_some() && settings.window_y.is_some());
        self.as_mut().set_window_x(settings.window_x.unwrap_or(0));
        self.as_mut().set_window_y(settings.window_y.unwrap_or(0));
        self.as_mut().set_window_width(settings.window_width as i32);
        self.as_mut().set_window_height(settings.window_height as i32);
        self.as_mut().set_window_maximized(settings.window_maximized);

        // Persist a change as soon as QML writes it. Loading has finished, so
        // these handlers can't rewrite a file that's still being read.
        let save = |p: Pin<&mut qobject::Preferences>| p.save();
        self.as_mut().on_theme_changed(save).release();
        self.as_mut().on_seed_changed(save).release();
        self.as_mut().on_color_mode_changed(save).release();
        self.as_mut().on_amoled_changed(save).release();
        self.as_mut().on_backdrop_changed(save).release();
        self.as_mut().on_comb_motion_changed(save).release();
        self.as_mut().on_close_to_tray_changed(save).release();
        self.as_mut().on_tray_one_colour_changed(save).release();
        self.as_mut()
            .on_own_name_changed(|p| {
                crate::settings::set_own_name(String::from(p.own_name()).trim().to_owned());
                crate::core_host::rename_this_pc();
                p.save();
            })
            .release();
        self.as_mut()
            .on_language_changed(|p| {
                crate::i18n::install(&String::from(p.language()));
                p.save();
            })
            .release();
        self.as_mut()
            .on_start_with_windows_changed(|mut p| {
                let on = *p.start_with_windows();
                p.as_mut().rust_mut().start_choice = Some(on);
                p.save();
            })
            .release();
        self.as_mut().on_ui_scale_changed(save).release();
        self.as_mut().on_walkthrough_completed_changed(save).release();
        self.as_mut().on_walkthrough_step_changed(save).release();
        self.as_mut().on_network_interface_changed(save).release();
        self.as_mut()
            .on_mute_while_watched_changed(|p| {
                crate::pc_mirror::set_mute_while_watched(*p.mute_while_watched());
                p.save();
            })
            .release();
        self.as_mut().on_mirror_quality_changed(save).release();
        self.as_mut().on_mirror_fps_changed(save).release();
        self.as_mut().on_window_screen_changed(save).release();
    }
}

impl qobject::Preferences {
    pub fn restart_walkthrough(mut self: Pin<&mut Self>) {
        self.as_mut().set_walkthrough_step(0);
        self.as_mut().set_walkthrough_completed(false);
        self.save();
    }

    pub fn languages(&self) -> QString {
        QString::from(&crate::i18n::languages_json())
    }

    pub fn save_window_geometry(
        mut self: Pin<&mut Self>,
        screen: &QString,
        has_position: bool,
        x: i32,
        y: i32,
        width: i32,
        height: i32,
        maximized: bool,
    ) {
        let screen_str = String::from(screen).trim().to_owned();
        let opt_screen = (!screen_str.is_empty()).then_some(screen_str.clone());
        let (opt_x, opt_y) = if has_position { (Some(x), Some(y)) } else { (None, None) };
        crate::settings::set_window_geometry(
            opt_screen,
            opt_x,
            opt_y,
            width.clamp(0, crate::settings::MAX_WINDOW_WIDTH as i32) as u32,
            height.clamp(0, crate::settings::MAX_WINDOW_HEIGHT as i32) as u32,
            maximized,
        );
        let qscreen = QString::from(&screen_str);
        if *self.window_screen() != qscreen {
            self.as_mut().set_window_screen(qscreen);
        }
        if *self.has_window_position() != has_position {
            self.as_mut().set_has_window_position(has_position);
        }
        if has_position {
            if *self.window_x() != x {
                self.as_mut().set_window_x(x);
            }
            if *self.window_y() != y {
                self.as_mut().set_window_y(y);
            }
        }
        if *self.window_width() != width {
            self.as_mut().set_window_width(width);
        }
        if *self.window_height() != height {
            self.as_mut().set_window_height(height);
        }
        if *self.window_maximized() != maximized {
            self.as_mut().set_window_maximized(maximized);
        }
    }

    pub fn host_name(&self) -> QString {
        QString::from(&crate::core_host::host_name())
    }

    fn current_settings(&self) -> Settings {
        let mut settings = Settings::load(&core_host::host().data_dir);
        settings.theme = Theme::parse(&String::from(self.theme()));
        settings.seed = String::from(self.seed());
        settings.color_mode = match String::from(self.color_mode()).as_str() {
            "light" => ColorMode::Light,
            "dark" => ColorMode::Dark,
            _ => ColorMode::System,
        };
        settings.amoled = *self.amoled();
        settings.backdrop = *self.backdrop();
        settings.comb_motion = *self.comb_motion();
        settings.close_to_tray = *self.close_to_tray();
        settings.tray_one_colour = *self.tray_one_colour();
        settings.tray_icon_default_applied = true;
        settings.own_name = String::from(self.own_name()).trim().to_owned();
        settings.language = String::from(self.language());
        settings.start_with_windows = self.rust().start_choice;
        settings.ui_scale = u16::try_from(*self.ui_scale()).unwrap_or(100);
        settings.walkthrough_completed = *self.walkthrough_completed();
        settings.walkthrough_step = (*self.walkthrough_step()).clamp(0, 6) as u8;
        settings.network_interface = String::from(self.network_interface());
        settings.mute_while_watched = *self.mute_while_watched();
        settings.mirror_quality = String::from(self.mirror_quality());
        settings.mirror_fps =
            crate::settings::sane_mirror_fps(u32::try_from(*self.mirror_fps()).unwrap_or(60));
        let screen = String::from(self.window_screen());
        settings.window_screen = (!screen.is_empty()).then_some(screen);
        settings.window_x = Some(*self.window_x());
        settings.window_y = Some(*self.window_y());
        settings.window_width = (*self.window_width()).max(0) as u32;
        settings.window_height = (*self.window_height()).max(0) as u32;
        settings.window_maximized = *self.window_maximized();
        settings
    }

    fn save(self: Pin<&mut Self>) {
        save_in_background(self.current_settings());
    }
}

/// Saves off the UI thread (flushing can take a moment), newest settings last.
fn save_in_background(settings: Settings) {
    static NEXT: AtomicU64 = AtomicU64::new(0);
    static WRITTEN: Mutex<u64> = Mutex::new(0);
    let seq = NEXT.fetch_add(1, Ordering::SeqCst) + 1;
    let save = move |settings: Settings| {
        let mut written = WRITTEN.lock().unwrap_or_else(|e| e.into_inner());
        if *written > seq {
            return;
        }
        if let Err(e) = settings.save(&core_host::host().data_dir) {
            tracing::warn!(error = %e, "can't save preferences");
        }
        *written = seq;
    };
    let fallback = settings.clone();
    if let Err(e) = std::thread::Builder::new().name("save-preferences".into()).spawn(move || save(settings))
    {
        tracing::warn!(error = %e, "can't save preferences in the background");
        save(fallback);
    }
}

/// Used by scripts and tests that change the data folder.
#[allow(dead_code)]
pub fn data_dir_in(dir: &std::path::Path) -> PathBuf {
    dir.join("nectar-control")
}
