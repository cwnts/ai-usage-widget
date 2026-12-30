import QtQuick
import QtQuick.Layouts
import QtQuick.Controls as QQC2
import org.kde.plasma.core as PlasmaCore
import org.kde.plasma.plasmoid
import org.kde.plasma.plasma5support as Plasma5Support
import org.kde.kirigami as Kirigami
import "Theme.js" as Theme

PlasmoidItem {
    id: root

    readonly property string themeName: Plasmoid.configuration.theme || "crimson"
    readonly property var pal: Theme.palette(themeName, Kirigami.Theme)
    readonly property real cardOpacity: Math.max(0.55, Math.min(1.0, (Plasmoid.configuration.opacity || 96) / 100.0))
    readonly property bool showRemaining: Plasmoid.configuration.showRemaining
    readonly property bool showSpend: Plasmoid.configuration.showSpend
    readonly property bool showChart: Plasmoid.configuration.showChart
    readonly property int refreshSeconds: Math.max(15, Plasmoid.configuration.refreshSeconds || 60)
    readonly property string collectScript: String(Qt.resolvedUrl("../code/collect.py")).replace(/^file:\/\//, "")

    property var snapshot: null
    property bool refreshing: false
    property real nowTickMs: Date.now()
    property string activeCmd: ""
    property string themeToast: ""

    Plasmoid.backgroundHints: themeName === "plasma"
        ? (PlasmaCore.Types.DefaultBackground | PlasmaCore.Types.ConfigurableBackground)
        : PlasmaCore.Types.NoBackground

    preferredRepresentation: (Plasmoid.formFactor === PlasmaCore.Types.Planar)
        ? fullRepresentation
        : compactRepresentation

    function buildCommand() {
        var cfg = {
            enableLocalT3: Plasmoid.configuration.enableLocalT3,
            enableLocalCodex: Plasmoid.configuration.enableLocalCodex,
            enableLocalClaude: Plasmoid.configuration.enableLocalClaude,
            bridgeUrl: Plasmoid.configuration.bridgeUrl || "",
            bridgeToken: Plasmoid.configuration.bridgeToken || "",
            openRouterKey: Plasmoid.configuration.openRouterKey || "",
            anthropicAdminKey: Plasmoid.configuration.anthropicAdminKey || "",
            openAiAdminKey: Plasmoid.configuration.openAiAdminKey || "",
            customJsonUrl: Plasmoid.configuration.customJsonUrl || "",
            customJsonToken: Plasmoid.configuration.customJsonToken || ""
        };
        var hex = Theme.strToHex(JSON.stringify(cfg));
        return "python3 " + JSON.stringify(collectScript) + " --config-hex=" + hex;
    }

    function refreshNow() {
        if (refreshing) return;
        refreshing = true;
        activeCmd = buildCommand();
        execSource.connectSource(activeCmd);
    }

    function cycleTheme() {
        var list = Theme.THEMES;
        var idx = 0;
        for (var i = 0; i < list.length; i++) {
            if (list[i][0] === themeName) {
                idx = i;
                break;
            }
        }
        var next = list[(idx + 1) % list.length];
        Plasmoid.configuration.theme = next[0];
        themeToast = next[1];
        toastClearTimer.restart();
    }

    function openConfigure() {
        var act = Plasmoid.internalAction("configure");
        if (act) act.trigger();
    }

    Plasma5Support.DataSource {
        id: execSource
        engine: "executable"
        onNewData: function(sourceName, data) {
            execSource.disconnectSource(sourceName);
            root.refreshing = false;
            root.nowTickMs = Date.now();
            if (data["exit code"] === 0 && data.stdout) {
                try {
                    root.snapshot = JSON.parse(data.stdout);
                } catch (e) {
                    // keep previous snapshot on parse error
                }
            }
        }
    }

    Timer {
        interval: root.refreshSeconds * 1000
        running: true
        repeat: true
        onTriggered: root.refreshNow()
    }

    Timer {
        interval: 30000
        running: true
        repeat: true
        onTriggered: root.nowTickMs = Date.now()
    }

    Timer {
        id: toastClearTimer
        interval: 2200
        onTriggered: root.themeToast = ""
    }

    Component.onCompleted: refreshNow()

    // Watch source configuration changes to refresh automatically
    Connections {
        target: Plasmoid.configuration
        function onBridgeUrlChanged() { root.refreshNow(); }
        function onBridgeTokenChanged() { root.refreshNow(); }
        function onOpenRouterKeyChanged() { root.refreshNow(); }
        function onAnthropicAdminKeyChanged() { root.refreshNow(); }
        function onOpenAiAdminKeyChanged() { root.refreshNow(); }
        function onCustomJsonUrlChanged() { root.refreshNow(); }
        function onEnableLocalT3Changed() { root.refreshNow(); }
        function onEnableLocalCodexChanged() { root.refreshNow(); }
        function onEnableLocalClaudeChanged() { root.refreshNow(); }
    }

    compactRepresentation: MouseArea {
        id: compactArea
        implicitWidth: compactRow.implicitWidth + 16
        implicitHeight: 30
        onClicked: root.expanded = !root.expanded

        Rectangle {
            anchors.fill: parent
            radius: 10
            color: root.themeName === "plasma" ? "transparent" : root.pal.bg
            opacity: root.cardOpacity
            border.width: root.themeName === "plasma" ? 0 : 1
            border.color: root.pal.border
        }

        RowLayout {
            id: compactRow
            anchors.centerIn: parent
            spacing: 6

            Rectangle {
                width: 8
                height: 8
                radius: 4
                color: {
                    if (!root.snapshot) return root.pal.accent;
                    if (root.snapshot.sourceStatus === "offline") return "#EF4444";
                    if (root.snapshot.stale) return "#F59E0B";
                    return root.pal.accent;
                }
            }

            QQC2.Label {
                text: {
                    if (!root.snapshot || !root.snapshot.providers || root.snapshot.providers.length === 0) {
                        return "AI";
                    }
                    var parts = [];
                    var max = Math.min(2, root.snapshot.providers.length);
                    for (var i = 0; i < max; i++) {
                        var p = root.snapshot.providers[i];
                        if (p.windows && p.windows.length > 0) {
                            var used = Theme.effectiveUsed(p.windows[0], root.nowTickMs);
                            var v = root.showRemaining ? Math.max(0, 100 - used) : used;
                            parts.push(p.name.charAt(0) + ":" + Math.round(v) + "%");
                        }
                    }
                    if (root.showSpend && root.snapshot.summary) {
                        parts.push(Theme.fmtUsd(root.snapshot.summary.todayCostUsd));
                    }
                    return parts.join(" · ");
                }
                color: root.pal.text
                font.pixelSize: 12
                font.bold: true
            }
        }
    }

    fullRepresentation: Item {
        id: fullRoot
        implicitWidth: 400
        implicitHeight: root.showChart ? 410 : 250
        Layout.minimumWidth: 270
        Layout.minimumHeight: 190
        Layout.preferredWidth: 400
        Layout.preferredHeight: root.showChart ? 410 : 250

        Rectangle {
            id: cardBg
            anchors.fill: parent
            radius: 16
            color: root.pal.bg
            opacity: root.themeName === "plasma" ? 1.0 : root.cardOpacity
            border.width: root.themeName === "plasma" ? 0 : 1
            border.color: root.pal.border
        }

        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 12
            spacing: 8

            // Header bar
            RowLayout {
                Layout.fillWidth: true
                spacing: 6

                Rectangle {
                    width: 8
                    height: 8
                    radius: 4
                    color: {
                        if (root.refreshing) return root.pal.accent;
                        if (!root.snapshot || root.snapshot.sourceStatus === "unconfigured") return "#F59E0B";
                        if (root.snapshot.sourceStatus === "offline") return "#EF4444";
                        if (root.snapshot.stale) return "#F59E0B";
                        return "#10B981";
                    }
                }

                QQC2.Label {
                    text: "AI Usage"
                    color: root.pal.text
                    font.pixelSize: 13
                    font.bold: true
                }

                QQC2.Label {
                    Layout.fillWidth: true
                    elide: Text.ElideRight
                    text: {
                        if (root.themeToast.length > 0) return root.themeToast;
                        if (root.refreshing) return "Refreshing...";
                        if (!root.snapshot) return "Loading...";
                        if (root.snapshot.sourceStatus === "unconfigured") return "Configure sources";
                        var age = Theme.fmtAge(root.snapshot.generatedAt, root.nowTickMs);
                        var src = root.snapshot.sourcesLabel || "";
                        if (root.snapshot.stale) return "Cached" + (age ? " · " + age : "");
                        return src + (age && age !== "now" ? " · " + age : "");
                    }
                    color: root.pal.muted
                    font.pixelSize: 11
                }

                Rectangle {
                    visible: root.showSpend && root.snapshot && root.snapshot.providers && root.snapshot.providers.length > 0
                    radius: 999
                    color: root.pal.card
                    border.width: 1
                    border.color: root.pal.cardBorder
                    implicitWidth: spendLbl.implicitWidth + 14
                    implicitHeight: 22

                    QQC2.Label {
                        id: spendLbl
                        anchors.centerIn: parent
                        text: root.snapshot && root.snapshot.summary
                            ? (Theme.fmtUsd(root.snapshot.summary.todayCostUsd) + " · " + Theme.fmtUsd(root.snapshot.summary.weekCostUsd) + " 7d")
                            : ""
                        color: root.pal.accent
                        font.pixelSize: 11
                        font.bold: true
                    }
                }

                QQC2.ToolButton {
                    implicitWidth: 24
                    implicitHeight: 24
                    icon.name: "preferences-desktop-color"
                    icon.color: root.pal.muted
                    onClicked: root.cycleTheme()
                    QQC2.ToolTip.visible: hovered
                    QQC2.ToolTip.text: "Switch theme (" + root.themeName + ")"
                }

                QQC2.ToolButton {
                    implicitWidth: 24
                    implicitHeight: 24
                    icon.name: "office-chart-bar"
                    icon.color: root.showChart ? root.pal.accent : root.pal.muted
                    onClicked: Plasmoid.configuration.showChart = !Plasmoid.configuration.showChart
                    QQC2.ToolTip.visible: hovered
                    QQC2.ToolTip.text: "Toggle 7-day chart"
                }

                QQC2.ToolButton {
                    implicitWidth: 24
                    implicitHeight: 24
                    icon.name: "view-refresh"
                    icon.color: root.pal.muted
                    onClicked: root.refreshNow()
                    QQC2.ToolTip.visible: hovered
                    QQC2.ToolTip.text: "Refresh now"
                }

                QQC2.ToolButton {
                    implicitWidth: 24
                    implicitHeight: 24
                    icon.name: "configure"
                    icon.color: root.pal.muted
                    onClicked: root.openConfigure()
                    QQC2.ToolTip.visible: hovered
                    QQC2.ToolTip.text: "Configure AI Usage"
                }
            }

            // Empty / Unconfigured notice
            Rectangle {
                visible: !root.snapshot || !root.snapshot.providers || root.snapshot.providers.length === 0
                Layout.fillWidth: true
                Layout.fillHeight: true
                radius: 12
                color: root.pal.card
                border.width: 1
                border.color: root.pal.cardBorder

                ColumnLayout {
                    anchors.centerIn: parent
                    width: parent.width - 28
                    spacing: 8

                    QQC2.Label {
                        text: root.refreshing ? "Scanning AI usage..." : "No AI usage sources found"
                        color: root.pal.text
                        font.bold: true
                        font.pixelSize: 13
                    }

                    QQC2.Label {
                        Layout.fillWidth: true
                        wrapMode: Text.WordWrap
                        text: "Auto-detects T3 Code, Codex CLI, and Claude Code. Right-click -> Configure AI Usage to add OpenRouter, Anthropic, OpenAI, or a remote bridge."
                        color: root.pal.muted
                        font.pixelSize: 11
                    }

                    QQC2.Button {
                        text: "Configure Sources"
                        onClicked: root.openConfigure()
                    }
                }
            }

            // Provider Cards Grid
            GridLayout {
                id: provGrid
                visible: root.snapshot && root.snapshot.providers && root.snapshot.providers.length > 0
                Layout.fillWidth: true
                Layout.fillHeight: !root.showChart
                columnSpacing: 7
                rowSpacing: 7
                columns: {
                    var cnt = root.snapshot && root.snapshot.providers ? root.snapshot.providers.length : 1;
                    if (fullRoot.width >= 330) return Math.min(3, Math.max(1, cnt));
                    if (fullRoot.width >= 210) return Math.min(2, Math.max(1, cnt));
                    return 1;
                }

                Repeater {
                    model: root.snapshot ? root.snapshot.providers : []

                    delegate: Rectangle {
                        required property var modelData
                        Layout.fillWidth: true
                        Layout.fillHeight: !root.showChart
                        implicitHeight: provCol.implicitHeight + 16
                        radius: 12
                        color: root.pal.card
                        border.width: 1
                        border.color: root.pal.cardBorder

                        readonly property color pCol: Theme.providerColor(root.pal, modelData.id)

                        ColumnLayout {
                            id: provCol
                            anchors.fill: parent
                            anchors.margins: 9
                            spacing: 5

                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 5

                                Rectangle {
                                    width: 7
                                    height: 7
                                    radius: 3.5
                                    color: pCol
                                }

                                QQC2.Label {
                                    Layout.fillWidth: true
                                    elide: Text.ElideRight
                                    text: modelData.name
                                    color: root.pal.text
                                    font.pixelSize: 12
                                    font.bold: true
                                }
                            }

                            Repeater {
                                model: {
                                    var wins = modelData.windows || [];
                                    if (wins.length <= 2) return wins;
                                    // Pick primary + highest active secondary window
                                    var best = wins[1];
                                    for (var i = 1; i < wins.length; i++) {
                                        if (Theme.effectiveUsed(wins[i], root.nowTickMs) > Theme.effectiveUsed(best, root.nowTickMs)) {
                                            best = wins[i];
                                        }
                                    }
                                    return [wins[0], best];
                                }

                                delegate: ColumnLayout {
                                    required property var modelData
                                    Layout.fillWidth: true
                                    spacing: 2

                                    readonly property real usedPct: Theme.effectiveUsed(modelData, root.nowTickMs)
                                    readonly property real dispPct: root.showRemaining ? Math.max(0, 100 - usedPct) : usedPct

                                    RowLayout {
                                        Layout.fillWidth: true
                                        spacing: 4

                                        QQC2.Label {
                                            Layout.fillWidth: true
                                            elide: Text.ElideRight
                                            text: Theme.shortWinLabel(modelData) + " " + Math.round(dispPct) + "%"
                                            color: usedPct >= 95 ? "#FF1E38" : (usedPct >= 75 ? "#F59E0B" : root.pal.text)
                                            font.pixelSize: 11
                                            font.bold: true
                                        }

                                        QQC2.Label {
                                            text: Theme.fmtCountdown(modelData.resetsAt, root.nowTickMs)
                                            color: root.pal.muted
                                            font.pixelSize: 10
                                        }
                                    }

                                    Rectangle {
                                        Layout.fillWidth: true
                                        height: 5
                                        radius: 2.5
                                        color: root.pal.track

                                        Rectangle {
                                            width: parent.width * Math.max(0, Math.min(1, dispPct / 100.0))
                                            height: parent.height
                                            radius: 2.5
                                            color: Theme.barColor(root.pal, usedPct, pCol)

                                            Behavior on width {
                                                NumberAnimation { duration: 200 }
                                            }
                                        }
                                    }
                                }
                            }

                            QQC2.Label {
                                Layout.fillWidth: true
                                elide: Text.ElideRight
                                text: {
                                    if (modelData.extraFoot && modelData.extraFoot.length > 0) return modelData.extraFoot;
                                    if (modelData.todayCostUsd > 0.005) {
                                        return Theme.fmtUsd(modelData.todayCostUsd) + " today" + (modelData.todayTokens > 0 ? " · " + Theme.fmtTokens(modelData.todayTokens) : "");
                                    }
                                    if (modelData.weekCostUsd > 0.005) return Theme.fmtUsd(modelData.weekCostUsd) + " 7d";
                                    return "No usage today";
                                }
                                color: root.pal.muted
                                font.pixelSize: 10
                            }
                        }
                    }
                }
            }

            // 7-Day Activity Chart + Top Models
            Rectangle {
                id: chartCard
                visible: root.showChart && root.snapshot && root.snapshot.daily && root.snapshot.daily.length > 0
                Layout.fillWidth: true
                Layout.fillHeight: true
                implicitHeight: 140
                radius: 12
                color: root.pal.card
                border.width: 1
                border.color: root.pal.cardBorder

                readonly property real maxDayUsd: {
                    var m = 1.0;
                    var arr = (root.snapshot && root.snapshot.daily) ? root.snapshot.daily : [];
                    for (var i = 0; i < arr.length; i++) {
                        if (arr[i].costUsd > m) m = arr[i].costUsd;
                    }
                    return m;
                }

                ColumnLayout {
                    anchors.fill: parent
                    anchors.margins: 9
                    spacing: 6

                    RowLayout {
                        Layout.fillWidth: true
                        QQC2.Label {
                            Layout.fillWidth: true
                            text: "7-Day Activity"
                            color: root.pal.text
                            font.pixelSize: 12
                            font.bold: true
                        }
                        QQC2.Label {
                            text: {
                                if (!root.snapshot || !root.snapshot.summary) return "";
                                var s = root.snapshot.summary;
                                return Theme.fmtUsd(s.weekCostUsd) + " · " + Theme.fmtTokens(s.weekTotalTokens) + " tok"
                                    + (s.weekCacheSavingsUsd > 1 ? " · " + Theme.fmtUsd(s.weekCacheSavingsUsd) + " saved" : "");
                            }
                            color: root.pal.muted
                            font.pixelSize: 10
                        }
                    }

                    RowLayout {
                        id: chartRow
                        Layout.fillWidth: true
                        Layout.fillHeight: true
                        spacing: 6

                        Repeater {
                            model: root.snapshot ? root.snapshot.daily : []

                            delegate: ColumnLayout {
                                required property var modelData
                                Layout.fillWidth: true
                                Layout.fillHeight: true
                                spacing: 3

                                Item {
                                    Layout.fillWidth: true
                                    Layout.fillHeight: true

                                    Rectangle {
                                        id: dayTrack
                                        anchors.horizontalCenter: parent.horizontalCenter
                                        anchors.top: parent.top
                                        anchors.bottom: parent.bottom
                                        width: Math.min(24, parent.width * 0.72)
                                        radius: 5
                                        color: root.pal.track
                                        clip: true

                                        Column {
                                            anchors.left: parent.left
                                            anchors.right: parent.right
                                            anchors.bottom: parent.bottom
                                            anchors.margins: 1
                                            spacing: 1

                                            Repeater {
                                                model: {
                                                    var bp = modelData.byProvider || {};
                                                    var list = [];
                                                    for (var k in bp) {
                                                        if (bp[k] > 0) list.push({ prov: k, val: bp[k] });
                                                    }
                                                    return list;
                                                }

                                                delegate: Rectangle {
                                                    required property var modelData
                                                    width: dayTrack.width - 2
                                                    height: Math.max(2, (modelData.val / chartCard.maxDayUsd) * (dayTrack.height - 2))
                                                    radius: 3
                                                    color: Theme.providerColor(root.pal, modelData.prov)
                                                }
                                            }
                                        }
                                    }

                                    MouseArea {
                                        anchors.fill: parent
                                        hoverEnabled: true
                                        QQC2.ToolTip.visible: containsMouse
                                        QQC2.ToolTip.text: modelData.day + ": " + Theme.fmtUsd(modelData.costUsd) + " (" + Theme.fmtTokens(modelData.totalTokens) + " tok)"
                                    }
                                }

                                QQC2.Label {
                                    Layout.alignment: Qt.AlignHCenter
                                    text: {
                                        try {
                                            var d = new Date(modelData.day + "T12:00:00Z");
                                            return ["S", "M", "T", "W", "T", "F", "S"][d.getUTCDay()];
                                        } catch (e) {
                                            return "";
                                        }
                                    }
                                    color: root.pal.muted
                                    font.pixelSize: 10
                                }
                            }
                        }
                    }

                    QQC2.Label {
                        Layout.fillWidth: true
                        elide: Text.ElideRight
                        visible: text.length > 0
                        text: {
                            if (!root.snapshot) return "";
                            var ms = (root.snapshot.modelsToday && root.snapshot.modelsToday.length > 0)
                                ? root.snapshot.modelsToday
                                : (root.snapshot.modelsWeek || []);
                            if (ms.length === 0) return "";
                            var pfx = (root.snapshot.modelsToday && root.snapshot.modelsToday.length > 0) ? "Today: " : "Top 7d: ";
                            var items = [];
                            for (var i = 0; i < Math.min(3, ms.length); i++) {
                                items.push(ms[i].model + " (" + Theme.fmtUsd(ms[i].costUsd) + ")");
                            }
                            return pfx + items.join(" · ");
                        }
                        color: root.pal.muted
                        font.pixelSize: 10
                    }
                }
            }
        }
    }
}
