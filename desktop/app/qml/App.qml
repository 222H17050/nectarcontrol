// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick
import QtQml
import app.nectarcontrol

// Application root. The main window exists only while it's open: closing it
// destroys it (freeing its GPU resources) and Nectar Control keeps running in
// the background. A tray click or a second launch reopens it.
QtObject {
    id: app

    readonly property var mainWindow: mainLoader.item
    readonly property Loader mainLoader: Loader {
        active: false
        source: "qrc:/qt/qml/app/nectarcontrol/qml/MainWindow.qml"
        onLoaded: {
            item.closeRequested.connect(app.onMainClosed)
            item.restoreAndBringToFront()
        }
    }
    readonly property Loader laserLoader: Loader {
        active: AppController.laserActive
        source: active ? "qrc:/qt/qml/app/nectarcontrol/qml/LaserOverlay.qml" : ""
    }
    readonly property bool startMinimized: Qt.application.arguments.indexOf("--minimized") >= 0

    readonly property Timer trayTrimTimer: Timer {
        interval: 350
        onTriggered: {
            if (!app.mainWindow)
                AppController.trimWorkingSet()
        }
    }

    function showMain() {
        AppController.setDockVisible(true)
        trayTrimTimer.stop()
        if (!mainLoader.active || !mainLoader.item) {
            mainLoader.active = false
            mainLoader.active = true
        } else {
            mainLoader.item.bringToFront()
        }
    }

    function onMainClosed() {
        if (mainLoader.active && mainLoader.item)
            mainLoader.item.saveWindowState()
        if (!Preferences.closeToTray) {
            Qt.quit()
            return
        }
        // On macOS the Dock icon goes too: the menu bar icon is all that's left.
        AppController.setDockVisible(false)
        // Unload after the close event has finished.
        Qt.callLater(() => {
            if (mainLoader.item)
                mainLoader.item.releaseAndTeardown()
            mainLoader.active = false
            trayTrimTimer.restart()
        })
    }

    Component.onCompleted: {
        if (!startMinimized) {
            showMain()
        } else {
            AppController.setDockVisible(false)
            trayTrimTimer.restart()
        }
    }

    readonly property Binding colorScheme: Binding {
        target: Qt.styleHints
        property: "colorScheme"
        value: Theme.dark ? Qt.ColorScheme.Dark : Qt.ColorScheme.Light
    }

    readonly property Connections controller: Connections {
        target: AppController
        function onActivateRequested() { app.showMain() }
        function onQuitRequested() {
            if (mainLoader.active && mainLoader.item)
                mainLoader.item.saveWindowState()
            Qt.quit()
        }
        function onRemotePromptDeviceIdChanged() {
            if (AppController.remotePromptDeviceId.length > 0) {
                app.showMain()
                if (app.mainWindow)
                    app.mainWindow.flash()
            }
        }
    }
}
