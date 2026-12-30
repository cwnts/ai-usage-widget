import QtQuick
import org.kde.plasma.configuration

ConfigModel {
    ConfigCategory {
        name: i18n("General")
        icon: "preferences-desktop-theme"
        source: "configGeneral.qml"
    }
    ConfigCategory {
        name: i18n("Data Sources")
        icon: "network-connect"
        source: "configSources.qml"
    }
}
