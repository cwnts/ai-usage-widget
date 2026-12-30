import QtQuick
import QtQuick.Controls as QQC2
import org.kde.kirigami as Kirigami
import org.kde.kcmutils as KCM
import "Theme.js" as Theme

KCM.SimpleKCM {
    id: cfgPage

    property string cfg_theme: "crimson"
    property int cfg_opacity: 96
    property alias cfg_showRemaining: showRemBox.checked
    property alias cfg_showSpend: showSpendBox.checked
    property alias cfg_showChart: showChartBox.checked
    property alias cfg_refreshSeconds: refreshSpin.value

    Kirigami.FormLayout {
        QQC2.ComboBox {
            id: themeCombo
            Kirigami.FormData.label: i18n("Theme:")
            textRole: "label"
            valueRole: "key"
            model: Theme.THEMES.map(function(t) { return { key: t[0], label: t[1] }; })
            Component.onCompleted: currentIndex = indexOfValue(cfgPage.cfg_theme)
            onActivated: cfgPage.cfg_theme = currentValue
        }

        QQC2.Slider {
            id: opacitySlider
            Kirigami.FormData.label: i18n("Background opacity (%1%):", Math.round(value))
            from: 55
            to: 100
            stepSize: 1
            value: cfgPage.cfg_opacity
            onMoved: cfgPage.cfg_opacity = Math.round(value)
        }

        QQC2.SpinBox {
            id: refreshSpin
            Kirigami.FormData.label: i18n("Refresh interval (seconds):")
            from: 15
            to: 900
            stepSize: 15
        }

        QQC2.CheckBox {
            id: showRemBox
            Kirigami.FormData.label: i18n("Quotas:")
            text: i18n("Show % remaining instead of % used")
        }

        QQC2.CheckBox {
            id: showSpendBox
            text: i18n("Show $ spend summary")
        }

        QQC2.CheckBox {
            id: showChartBox
            text: i18n("Show 7-day stacked activity chart")
        }
    }
}
