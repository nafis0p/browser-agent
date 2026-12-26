package app.browseragent.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import app.browseragent.agent.AgentViewModel

/** Master switches for the AI and for what it may learn about what the user does. */
@Composable
fun AiPrivacyScreen(vm: AgentViewModel) {
    val p = vm.prefs
    SettingsPage {
        SettingsSection(
            "AI assistant",
            "Pause a running agent with the Pause button in the AI panel, and switch activity sharing from its \u22ee menu.",
            "sparkles",
            "\u2726",
        ) {
            SettingsSwitchRow(
                title = "AI assistant",
                subtitle = "Off: the AI chat stops working and nothing is sent to any AI provider. The browser works as usual.",
                checked = p.agentEnabled,
                onChange = { p.chooseAgentEnabled(it) },
                icon = "sparkles",
                fallback = "\u2726",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "AI in private tabs",
                subtitle = "On: the AI chat and Ask AI on videos work in private tabs, but their chats are not saved to the AI chat history. " +
                    "Off: private tabs have no AI button or Ask AI button on videos.",
                checked = p.aiInPrivate,
                onChange = { p.chooseAiInPrivate(it) },
                icon = "incognito",
                fallback = "\ud83d\udd76",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "Remember Ask AI button position",
                subtitle = "Drag the Ask AI button on a video to a corner you like. When this is on, the browser puts it " +
                    "in the same place on other videos. Turn it off to start every video with the default position.",
                checked = p.askAiRememberPosition,
                onChange = { p.chooseAskAiRememberPosition(it) },
                icon = "pin",
                fallback = "\ud83d\udccc",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "Share my activity with the AI",
                subtitle = "On: the AI is told what you do by hand (taps, edited fields, pages you open) so it never repeats " +
                    "your steps. Off: it only sees the page it works on, not a log of your actions. Typed values in " +
                    "fields for personal data are never shared in either case.",
                checked = p.shareActivity,
                onChange = { p.chooseShareActivity(it) },
                icon = "share",
                fallback = "\u21d7",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "DeepThink",
                subtitle = "On: models that support thinking are asked to reason more deeply, and their reasoning is shown " +
                    "in a separate collapsible section. Models and providers that do not support it ignore this safely. " +
                    "Earlier reasoning is never sent back in later messages.",
                checked = p.deepThink,
                onChange = { p.chooseDeepThink(it) },
                icon = "deepthink",
                fallback = "\u25c7",
            )
        }

        SettingsSection(
            "Where the AI chat opens",
            "Choose whether the AI chat panel appears at the bottom or the top of the page.",
            "sparkles",
            "\u2726",
        ) {
            Column {
                SettingsHint(
                    "Bottom is the default. The chat floats over the page and can be resized by dragging " +
                        "its handle. You can change this at any time.",
                )
                SettingsDivider()
                SettingsChoiceRow(
                    title = "Bottom",
                    subtitle = "The chat sits along the bottom of the page, like a bottom sheet.",
                    selected = p.aiPanelAtBottom,
                    onClick = { p.chooseAiPanelAtBottom(true) },
                    icon = "chevron-down",
                    fallback = "\u2304",
                )
                SettingsDivider()
                SettingsChoiceRow(
                    title = "Top",
                    subtitle = "The chat sits just below the toolbar at the top of the page.",
                    selected = !p.aiPanelAtBottom,
                    onClick = { p.chooseAiPanelAtBottom(false) },
                    icon = "chevron-up",
                    fallback = "\u2303",
                )
            }
        }
    }
}
