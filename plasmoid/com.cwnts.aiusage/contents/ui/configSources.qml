import QtQuick
import QtQuick.Controls as QQC2
import org.kde.kirigami as Kirigami
import org.kde.kcmutils as KCM

KCM.SimpleKCM {
    id: srcPage

    property alias cfg_enableLocalT3: localT3Box.checked
    property alias cfg_enableLocalCodex: localCodexBox.checked
    property alias cfg_enableLocalClaude: localClaudeBox.checked
    property alias cfg_bridgeUrl: bridgeUrlField.text
    property alias cfg_bridgeToken: bridgeTokenField.text
    property alias cfg_openRouterKey: openRouterField.text
    property alias cfg_anthropicAdminKey: anthropicField.text
    property alias cfg_openAiAdminKey: openAiField.text
    property alias cfg_customJsonUrl: customUrlField.text
    property alias cfg_customJsonToken: customTokenField.text

    Kirigami.FormLayout {
        QQC2.CheckBox {
            id: localT3Box
            Kirigami.FormData.label: i18n("Local auto-detect:")
            text: i18n("T3 Code CLI (Codex, Claude Pro, Antigravity)")
        }

        QQC2.CheckBox {
            id: localCodexBox
            text: i18n("Codex CLI local sessions (~/.codex)")
        }

        QQC2.CheckBox {
            id: localClaudeBox
            text: i18n("Claude Code local sessions (~/.claude)")
        }

        Kirigami.Separator {
            Kirigami.FormData.isSection: true
            Kirigami.FormData.label: i18n("Optional Remote Bridge / Cloud APIs")
        }

        QQC2.TextField {
            id: bridgeUrlField
            Kirigami.FormData.label: i18n("Remote Bridge URL:")
            placeholderText: "http://192.168.1.10:8775"
        }

        QQC2.TextField {
            id: bridgeTokenField
            Kirigami.FormData.label: i18n("Bridge Bearer Token:")
            echoMode: TextInput.Password
        }

        QQC2.TextField {
            id: openRouterField
            Kirigami.FormData.label: i18n("OpenRouter API Key:")
            echoMode: TextInput.Password
            placeholderText: "sk-or-v1-..."
        }

        QQC2.TextField {
            id: anthropicField
            Kirigami.FormData.label: i18n("Anthropic Admin Key:")
            echoMode: TextInput.Password
            placeholderText: "sk-ant-admin-..."
        }

        QQC2.TextField {
            id: openAiField
            Kirigami.FormData.label: i18n("OpenAI Admin Key:")
            echoMode: TextInput.Password
            placeholderText: "sk-admin-..."
        }

        QQC2.TextField {
            id: customUrlField
            Kirigami.FormData.label: i18n("Custom JSON URL:")
            placeholderText: "https://example.com/usage.json"
        }

        QQC2.TextField {
            id: customTokenField
            Kirigami.FormData.label: i18n("Custom Bearer Token:")
            echoMode: TextInput.Password
        }
    }
}
