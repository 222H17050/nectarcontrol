// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick
import app.nectarcontrol

// Settings for the features this build actually has: appearance, general
// behaviour and paired phones (Control PC / screen sharing permissions).
Item {
    id: page
    property bool active: false
    property string currentSection: "appearance"
    property int selectedDeviceIndex: 0
    signal pairRequested

    readonly property var categories: [
        { id: "appearance", title: qsTr("Appearance"), icon: Icons.palette, subtitle: qsTr("Theme, mode & colors") },
        { id: "general", title: qsTr("General"), icon: Icons.laptop, subtitle: qsTr("Startup & desktop") },
        { id: "devices", title: qsTr("Devices"), icon: Icons.phone, subtitle: qsTr("Paired phones & permissions") }
    ]

    function sectionTitle(id) {
        for (let i = 0; i < categories.length; i++)
            if (categories[i].id === id) return categories[i].title
        return ""
    }

    Row {
        anchors.fill: parent
        spacing: Theme.gutter

        // ---- Categories ----
        Column {
            width: page.width >= 720 ? 190 : 0
            visible: width > 0
            spacing: 4
            Repeater {
                model: page.categories
                delegate: Item {
                    width: 190
                    height: 44
                    Rectangle {
                        anchors.fill: parent
                        radius: Theme.radiusSm
                        color: page.currentSection === modelData.id ? Theme.secondaryContainer : "transparent"
                    }
                    Row {
                        anchors.fill: parent
                        anchors.margins: 12
                        spacing: 12
                        Icon { anchors.verticalCenter: parent.verticalCenter; path: modelData.icon; color: Theme.surfaceContentVariant }
                        Txt { anchors.verticalCenter: parent.verticalCenter; text: modelData.title; role: "label" }
                    }
                    MouseArea {
                        anchors.fill: parent
                        onClicked: page.currentSection = modelData.id
                    }
                }
            }
        }

        // ---- Content ----
        Flickable {
            id: flick
            width: page.width - (page.width >= 720 ? 190 + Theme.gutter : 0)
            height: page.height
            contentWidth: width
            contentHeight: content.implicitHeight
            clip: true
            boundsBehavior: Flickable.StopAtBounds

            Column {
                id: content
                width: flick.width
                spacing: 14

                Txt {
                    width: parent.width
                    role: "headline"
                    text: page.sectionTitle(page.currentSection)
                }

                // Appearance -------------------------------------------------
                Card {
                    visible: page.currentSection === "appearance"
                    width: parent.width
                    Column {
                        width: parent.width
                        spacing: 12
                        Txt { width: parent.width; role: "label"; text: qsTr("Theme") }
                        Segmented {
                            width: Math.min(parent.width, 460)
                            options: [
                                { value: "bloom", label: qsTr("Bloom") },
                                { value: "hive", label: qsTr("Hive") },
                                { value: "glass", label: qsTr("Glass") },
                                { value: "graphite", label: qsTr("Graphite") },
                                { value: "fluent", label: qsTr("Fluent") }
                            ]
                            value: Preferences.theme
                            onPicked: (value) => Preferences.theme = value
                        }
                        Divider { width: parent.width }
                        Txt { width: parent.width; role: "label"; text: qsTr("Colors") }
                        Segmented {
                            width: Math.min(parent.width, 460)
                            options: [
                                { value: "wallpaper", label: qsTr("Wallpaper") },
                                { value: "honey", label: qsTr("Honey") },
                                { value: "sage", label: qsTr("Sage") },
                                { value: "lavender", label: qsTr("Lavender") },
                                { value: "ocean", label: qsTr("Ocean") }
                            ]
                            value: Preferences.seed
                            onPicked: (value) => Preferences.seed = value
                        }
                        Segmented {
                            width: Math.min(parent.width, 460)
                            options: [
                                { value: "system", label: qsTr("System") },
                                { value: "light", label: qsTr("Light") },
                                { value: "dark", label: qsTr("Dark") }
                            ]
                            value: Preferences.colorMode
                            onPicked: (value) => Preferences.colorMode = value
                        }
                        ListRow {
                            width: parent.width
                            iconPath: Icons.desktop
                            title: qsTr("Black background in dark mode")
                            description: qsTr("Use true black where the theme allows it.")
                            Toggle {
                                label: qsTr("Black background in dark mode")
                                checked: Preferences.amoled
                                onToggled: (on) => Preferences.amoled = on
                            }
                        }
                        ListRow {
                            width: parent.width
                            iconPath: Icons.mirror
                            title: qsTr("Backdrop effect")
                            description: qsTr("Tint the window behind the desktop.")
                            Toggle {
                                label: qsTr("Backdrop effect")
                                checked: Preferences.backdrop
                                onToggled: (on) => Preferences.backdrop = on
                            }
                        }
                        ListRow {
                            width: parent.width
                            iconPath: Icons.palette
                            title: qsTr("Hive comb motion")
                            description: qsTr("Let the Hive theme's comb breathe.")
                            Toggle {
                                label: qsTr("Hive comb motion")
                                checked: Preferences.combMotion
                                onToggled: (on) => Preferences.combMotion = on
                            }
                        }
                        ListRow {
                            width: parent.width
                            iconPath: Icons.settings
                            title: qsTr("Interface size")
                            description: qsTr("Scale every control and font together.")
                            ValueSlider {
                                from: 90
                                to: 140
                                step: 5
                                value: Preferences.uiScale
                                valueText: value + "%"
                                label: qsTr("Interface size")
                                onMoved: (value) => Preferences.uiScale = value
                            }
                        }
                    }
                }

                // General ----------------------------------------------------
                Card {
                    visible: page.currentSection === "general"
                    width: parent.width
                    Column {
                        width: parent.width
                        spacing: 12
                        ListRow {
                            width: parent.width
                            iconPath: Icons.person
                            title: qsTr("This PC's name")
                            description: qsTr("How this computer appears to paired phones.")
                            stackBelow: true
                            Rectangle {
                                width: Math.min(parent.width, 320)
                                height: 38
                                radius: Theme.radiusSm
                                color: Theme.controlFill
                                border.width: 1
                                border.color: Theme.controlStroke
                                TextInput {
                                    anchors.fill: parent
                                    anchors.margins: 10
                                    color: Theme.surfaceContent
                                    font.family: Theme.fontUi
                                    font.pixelSize: 14
                                    text: Preferences.ownName
                                    onEditingFinished: Preferences.ownName = text
                                }
                            }
                        }
                        Divider { width: parent.width }
                        ListRow {
                            width: parent.width
                            iconPath: Icons.desktop
                            title: qsTr("Keep running when the window closes")
                            description: qsTr("Reopen from the system tray instead of quitting.")
                            Toggle {
                                label: qsTr("Keep running when the window closes")
                                checked: Preferences.closeToTray
                                onToggled: (on) => Preferences.closeToTray = on
                            }
                        }
                        ListRow {
                            width: parent.width
                            iconPath: Icons.laptop
                            title: qsTr("Start with the system")
                            Toggle {
                                label: qsTr("Start with the system")
                                checked: Preferences.startWithWindows
                                onToggled: (on) => Preferences.startWithWindows = on
                            }
                        }
                        ListRow {
                            width: parent.width
                            iconPath: Icons.mic
                            title: qsTr("Mute this PC while a phone watches")
                            description: qsTr("Silence the speakers during screen sharing.")
                            Toggle {
                                label: qsTr("Mute this PC while a phone watches")
                                checked: Preferences.muteWhileWatched
                                onToggled: (on) => Preferences.muteWhileWatched = on
                            }
                        }
                        Divider { width: parent.width }
                        Txt { width: parent.width; role: "label"; text: qsTr("Screen sharing quality") }
                        Segmented {
                            width: Math.min(parent.width, 360)
                            options: [
                                { value: "low", label: qsTr("Low") },
                                { value: "medium", label: qsTr("Medium") },
                                { value: "high", label: qsTr("High") }
                            ]
                            value: Preferences.mirrorQuality
                            onPicked: (value) => Preferences.mirrorQuality = value
                        }
                        ListRow {
                            width: parent.width
                            iconPath: Icons.mirror
                            title: qsTr("Screen sharing frame rate")
                            description: qsTr("Higher rates use more CPU and bandwidth.")
                            ValueSlider {
                                from: 5
                                to: 60
                                step: 5
                                value: Preferences.mirrorFps
                                valueText: value + " fps"
                                label: qsTr("Screen sharing frame rate")
                                onMoved: (value) => Preferences.mirrorFps = value
                            }
                        }
                        Button {
                            variant: "outline"
                            text: qsTr("Restart the welcome tour")
                            onClicked: Preferences.restartWalkthrough()
                        }
                        Txt {
                            width: parent.width
                            role: "caption"
                            muted: true
                            wrapMode: Text.WordWrap
                            text: qsTr("Logs: %1").arg(AppController.logsUrl)
                        }
                    }
                }

                // Devices ----------------------------------------------------
                Card {
                    visible: page.currentSection === "devices"
                    width: parent.width
                    Column {
                        width: parent.width
                        spacing: 10
                        Row {
                            width: parent.width
                            spacing: 10
                            Button {
                                variant: "tonal"
                                text: qsTr("Pair a phone")
                                onClicked: page.pairRequested()
                            }
                            Button {
                                variant: "outline"
                                text: qsTr("Reconnect")
                                onClicked: AppController.syncNow()
                            }
                        }
                        Repeater {
                            model: DeviceList
                            delegate: Column {
                                required property int index
                                required property string deviceId
                                required property string name
                                width: parent.width
                                spacing: 6
                                Divider { width: parent.width }
                                Row {
                                    width: parent.width
                                    spacing: 10
                                    Avatar {
                                        width: 34
                                        height: 34
                                        deviceId: parent.deviceId
                                        name: parent.name
                                    }
                                    Txt {
                                        anchors.verticalCenter: parent.verticalCenter
                                        role: "label"
                                        text: parent.name
                                    }
                                    Button {
                                        anchors.verticalCenter: parent.verticalCenter
                                        anchors.right: parent.right
                                        variant: "text"
                                        text: qsTr("Forget")
                                        onClicked: AppController.unpair(parent.deviceId)
                                    }
                                }
                                Repeater {
                                    model: AppController.deviceToggles(deviceId)
                                    delegate: ListRow {
                                        required property var modelData
                                        width: parent.width
                                        title: modelData.name === "remote_input"
                                            ? qsTr("Control this PC")
                                            : (modelData.name === "pc_mirror" ? qsTr("View this screen") : modelData.name)
                                        description: qsTr("Permission for this phone.")
                                        Toggle {
                                            label: parent.title
                                            checked: modelData.on
                                            onToggled: (on) => AppController.setDeviceToggle(deviceId, modelData.name, on)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            ScrollRail { flick: flick }
        }
    }
}
