"""Shared Wx308 baseline and Wx309 click-detail contracts against production source.

b9863a7 supplies exactly 13 message keys, 15 template tokens and 5 presets.
The one additional click key and its true default come from Hchat 6.2.2 APK
SHA-256 23945a1867efd473c58bd43961617d8767bc6bbecf4de563b08da83b8e05188e,
provided as opcode-confirmed evidence for this task; this suite does not inspect the APK.
These checks do not execute Android, Compose or message click/layout runtime.
"""
from collections import Counter
from pathlib import Path
import re
import subprocess
import unittest

from verify_yoo_ui_source import calls, function, mask, row_around_hint

ROOT = Path(__file__).resolve().parents[3]
JAVA = ROOT / "app/src/main/java/dev/yoo"
REFERENCE = None
IDS = ("game_emoji_result", "yoo_message_time", "status_text_limit")
# Keep the pinned b9863a7 inventory separate from the 6.2.2 APK addition.
MESSAGE_KEYS = {
    "KEY_MESSAGE_DETAILS", "KEY_MESSAGE_DETAILS_LIGHT_BG", "KEY_MESSAGE_DETAILS_LIGHT_TEXT",
    "KEY_MESSAGE_DETAILS_DARK_BG", "KEY_MESSAGE_DETAILS_DARK_TEXT", "KEY_MESSAGE_DETAILS_FORMAT",
    "KEY_MESSAGE_DETAILS_TIME_FORMAT", "KEY_MESSAGE_DETAILS_MARGIN_LEFT", "KEY_MESSAGE_DETAILS_MARGIN_TOP",
    "KEY_MESSAGE_DETAILS_MARGIN_RIGHT", "KEY_MESSAGE_DETAILS_MARGIN_BOTTOM", "KEY_MESSAGE_DETAILS_TEXT_SIZE",
    "KEY_MESSAGE_DETAILS_FORMAT_CONTENT",
}
APK_MESSAGE_KEYS = {"KEY_MESSAGE_DETAILS_CLICK"}
CURRENT_MESSAGE_KEYS = MESSAGE_KEYS | APK_MESSAGE_KEYS
STYLE_DRAFTS = {"marginLeft", "marginTop", "marginRight", "marginBottom", "lightBg", "lightText",
                "darkBg", "darkText", "format", "timeFormat", "textSize", "formatContent"}
VARIABLES = {"time", "relativeTime", "type", "appType", "baseType", "direction", "talker", "createTime",
             "rawAtUserList", "typeDec", "typeHex", "msgId", "msgSvrId", "atUserList", "mentionedUsers"}
TIME_FORMATS = {"HH:mm:ss", "MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy年M月d日 HH:mm:ss", "yyyy-MM-dd"}


def source(relative):
    return (JAVA / relative).read_text(encoding="utf-8")


def block_end(clean, opening):
    depth = 1
    for end in range(opening + 1, len(clean)):
        depth += (clean[end] == "{") - (clean[end] == "}")
        if depth == 0:
            return end + 1
    raise AssertionError("unbalanced Kotlin block")


def condition_spans(text, condition):
    clean = mask(text)
    starts = re.finditer(r"\bif\s*\(\s*" + condition + r"\s*\)\s*\{", clean)
    return [(match.start(), block_end(clean, match.end() - 1)) for match in starts]


def contains(spans, position):
    return any(start <= position < end for start, end in spans)


def message_keys(text, operation):
    return set(re.findall(r"\." + operation + r"(?:Boolean|Int|String)\(\s*(?:Yoo|Hchat)ExtraSettings\.(KEY_MESSAGE_DETAILS\b|KEY_MESSAGE_DETAILS_[A-Z_]+)", text))


def variables(text):
    return set(re.findall(r'TemplateVariable\("\\\$\{(\w+)\}', text))


def preference_puts(text):
    """Include every put call, even an unrelated or literal-key preference write."""
    operations = set(re.findall(r"\b(put[A-Z]\w*)\s*\(", mask(text)))
    return [(operation, re.sub(r"\s+", "", args.split(",", 1)[0]))
            for operation in sorted(operations) for args, _, _ in calls(text, operation)]


def remember_state(text, name):
    clean = mask(text)
    match = re.search(r"\bvar\s+" + re.escape(name) + r"\s+by\s+remember\s*\{", clean)
    if match is None:
        raise AssertionError("missing remembered state: " + name)
    return text[match.start():block_end(clean, match.end() - 1)]


def switch_nodes(text):
    positions = list(re.finditer(r"\bSwitchRow\s*\(", mask(text)))
    return [(position.start(), args) for position, (args, _, _) in zip(positions, calls(text, "SwitchRow"))]


def expand_catalog(text):
    catalog = source("product/FeatureCatalog.java")
    values = dict(re.findall(r'public static final String (\w+)\s*=\s*"([^"]+)"', catalog))
    return re.sub(r"FeatureCatalog\.(\w+)", lambda match: '"' + values.get(match[1], "UNREGISTERED") + '"', text)


class UiSourceContracts(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.root = source("ui/miuix/MiuixSettingsPage.kt")
        cls.sections = source("ui/miuix/MiuixSettingsPageSections.kt")
        cls.pages = source("ui/miuix/MiuixSettingsPagePages.kt")
        cls.dispatch = function(cls.root, "FeatureSettingsPage")
        cls.game = function(cls.sections, "GameEmojiMiuixPage")
        cls.message = function(cls.root, "MessageDetailsConfigPage")
        cls.chat = cls.message

    def test_real_detail_dispatch_and_return_fallback(self):
        for feature, page in (("GameEmojiFeature.ID", "GameEmojiMiuixPage"),
                              ("MessageDetailsSettingsProvider.FEATURE_ID", "MessageDetailsConfigPage"),
                              ("StatusTextLimitFeature.ID", "StatusTextLimitMiuixPage")):
            self.assertRegex(self.dispatch, re.escape(feature) + r"\s*->\s*" + page + r"\(")
        self.assertIn("dev.yoo.ui.LocalSettingsNavigateBack provides onBack", self.dispatch)
        self.assertIn("else -> dev.yoo.ui.FeatureScreen(context, provider, onBack)", self.dispatch)
        self.assertIn("YooStorage.preferences(context, YooExtraSettings.PREFS_NAME)", self.dispatch)
        self.assertIn("FeatureSettingsPage(", self.root[:self.root.index("internal fun FeatureSettingsPage(")])

    def test_home_and_inline_search_reach_the_same_detail_callback(self):
        home = source("ui/SettingsHome.kt")
        self.assertIn("HomeFeatureIndex.sections(providers, query, ::featureSubSearchTerms)", home)
        self.assertIn("FeatureControlRow(context, provider) { onOpenProvider(provider) }", home)
        self.assertIn("onOpenProvider = { openDetail(DetailPage.Feature(it)) }", self.root)
        terms = function(self.root, "featureSubSearchTerms")
        for marker in ("GameEmojiFeature.ID", "MessageDetailsSettingsProvider.FEATURE_ID",
                       "StatusTextLimitFeature.ID"):
            self.assertIn(marker + " ->", terms)
        self.assertIn("会话时间样式", terms)

    def test_message_reads_and_saves_thirteen_upstream_keys_plus_one_apk_key(self):
        self.assertEqual(CURRENT_MESSAGE_KEYS, message_keys(self.message, "get"))
        self.assertEqual(CURRENT_MESSAGE_KEYS, message_keys(function(self.message, "saveValues"), "put"))
        self.assertIn('primaryText = "保存设置"', self.message)
        self.assertIn("onPrimaryClick = { saveValues() }", self.message)
        reset = function(self.message, "resetValues")
        self.assertIn("setEnabled(YooExtraSettings.DEFAULT_MESSAGE_DETAILS)", reset)
        for variable in ("marginLeft", "marginTop", "marginRight", "marginBottom", "lightBg", "lightText",
                         "darkBg", "darkText", "format", "timeFormat", "textSize", "formatContent"):
            self.assertRegex(reset, r"\b" + variable + r"\s*=\s*YooExtraSettings\.DEFAULT_MESSAGE_DETAILS")

    def test_message_master_is_immediate_without_committing_style_drafts(self):
        master = function(self.message, "setEnabled")
        self.assertEqual({"KEY_MESSAGE_DETAILS"}, message_keys(master, "put"))
        self.assertIn("enabled = value", master)
        self.assertIn(".apply()", master)
        self.assertNotIn("saveValues(", master)
        self.assertIn("onCheckedChange = ::setEnabled", self.message)

    def test_message_controls_follow_branch_section_layout(self):
        spans = condition_spans(self.message, "enabled")
        nodes = list(re.finditer(r"\b(ColorPickerRow|VariableInputRow|NumberInputRow|InputRow|PopupChoiceRow)\s*\(",
                                 mask(self.message)))
        self.assertEqual(10, len(nodes))
        self.assertEqual(Counter({"VariableInputRow": 1,
                                  "NumberInputRow": 5, "InputRow": 2, "PopupChoiceRow": 2}),
                         Counter(node.group(1) for node in nodes))
        self.assertTrue(spans)
        self.assertIn('text = "会话时间"', self.message)
        self.assertIn('text = "颜色"', self.message)
        self.assertIn('text = "文本"', self.message)
        self.assertIn('text = "布局"', self.message)

    def test_message_preserves_templates_presets_custom_formats_and_ranges(self):
        self.assertEqual(VARIABLES, variables(function(self.root, "messageDetailsVariables")))
        presets = self.root.split("internal fun messageDetailsTimeFormatChoices(", 1)[1].split("internal fun messageDetailsVariables(", 1)[0]
        self.assertEqual(TIME_FORMATS, set(re.findall(r'value = "([^"]+)"', presets)))
        self.assertIn("value = current", presets)
        save = function(self.message, "saveValues")
        self.assertEqual(4, save.count("YooExtraSettings.MESSAGE_DETAILS_MARGIN_MIN"))
        self.assertEqual(4, save.count("YooExtraSettings.MESSAGE_DETAILS_MARGIN_MAX"))
        self.assertIn("YooExtraSettings.MESSAGE_DETAILS_TEXT_SIZE_MIN", save)
        self.assertIn("YooExtraSettings.MESSAGE_DETAILS_TEXT_SIZE_MAX", save)
        self.assertEqual(4, save.count("cleanMessageDetailsColor("))

    def test_message_four_solid_color_rows_preserve_drafts_resets_and_title_hints(self):
        rows = calls(self.message, "MessageDetailsStyleColorRow")
        self.assertEqual(4, len(rows))
        for state, title, default in (("lightBg", "浅色背景", "LIGHT_BG"),
                                      ("lightText", "浅色文字", "LIGHT_TEXT"),
                                      ("darkBg", "深色背景", "DARK_BG"),
                                      ("darkText", "深色文字", "DARK_TEXT")):
            bound = [(args, body) for args, body, _ in rows
                     if re.search(r"\bonReset\s*=\s*\{\s*" + state + r"\s*=", mask(args))]
            self.assertEqual(1, len(bound), state)
            args, body = bound[0]
            self.assertIn('"' + title + '"', args)
            self.assertRegex(mask(args), r"\b" + state + r"\s*,")
            self.assertIn(state + " = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_" + default, args)
            self.assertRegex(mask(body), r"\{\s*" + state + r"\s*=\s*it\.take\(9\)\s*\}")
            self.assertEqual([], preference_puts(args + body))
        self.assertEqual([], calls(self.message, "ColorPickerRow"))
        helper = function(source("ui/miuix/MessageDetailsStyleColorRow.kt"), "MessageDetailsStyleColorRow")
        hint_args, hint_body, _ = row_around_hint(helper)
        self.assertIn("SettingsRowTitle(title, modifier = Modifier.weight(1f, fill = false))", hint_body)
        self.assertLess(hint_body.index("SettingsRowTitle("), hint_body.index("InteractionHint()"))
        self.assertNotIn("Arrangement.spacedBy", hint_args)
        self.assertNotIn(".padding(", hint_args)
        self.assertIn('FeatureSummaryText("$summary，支持 #RRGGBB / #AARRGGBB")', helper)
        self.assertLess(helper.index("InteractionHint()"), helper.index("FeatureSummaryText("))
        self.assertIn("ColorPreviewDot(cleanUiColor(value))", helper)
        fields = calls(helper, "BasicTextField")
        self.assertEqual(1, len(fields))
        self.assertIn("onValueChange(it.take(9))", fields[0][0])
        self.assertIn(".background(MiuixTheme.colorScheme.secondaryVariant)", fields[0][0])
        self.assertIn(".clickable(onClick = onReset)", helper)
        self.assertIn("expanded = !expanded", helper)
        picker = calls(helper, "PsColorPicker")
        self.assertEqual(1, len(picker))
        self.assertIn("value = cleanUiColor(value)", picker[0][0])
        self.assertIn("onValueChange = onValueChange", picker[0][0])
        self.assertEqual([], preference_puts(helper))
        self.assertNotRegex(mask(helper), r"\b(?:saveValues|edit|apply|commit|clear|remove)\s*\(")

    def test_no_unrequested_aggregate_feature_or_preference_writes(self):
        for body in (self.dispatch, self.game, self.chat, self.message,
                     function(self.root, "StatusTextLimitMiuixPage")):
            for token in ("YooExtraFeature(", "KEY_GROUP_MEMBER_HISTORY", "KEY_RED_PACKET_DETAILS", "KEY_SKIP_WEB_RISK",
                          "GroupMemberHistoryConfigPage(", "RedPacketDetailsConfigPage("):
                self.assertNotIn(token, body)

    def test_game_keeps_mutual_exclusion_and_integer_result_preferences(self):
        self.assertIn("if (checked) pickBeforeSend = false", self.game)
        self.assertIn("if (checked) fixedResult = false", self.game)
        self.assertIn("GameEmojiSettings.KEY_FIXED_RESULT", self.game)
        self.assertIn("GameEmojiSettings.KEY_PICK_BEFORE_SEND", self.game)
        self.assertIn("putInt(GameEmojiSettings.KEY_DICE_RESULT, result)", self.game)
        self.assertIn("putInt(GameEmojiSettings.KEY_RPS_RESULT, result)", self.game)
        self.assertIn("(1..6).map", self.game)
        for value in ("RPS_SCISSORS", "RPS_ROCK", "RPS_PAPER"):
            self.assertIn("GameEmojiSettings." + value + ".toString()", self.game)
        for match in re.finditer(r"\bPopupChoiceRow\(", mask(self.game)):
            self.assertTrue(contains(condition_spans(self.game, "fixedResult"), match.start()))
        self.assertEqual(2, self.game.count("PopupChoiceRow("))
        self.assertNotIn("PopupOptionRow(", self.game)

    def test_chat_all_four_modes_and_custom_input_gates(self):
        choices = self.sections.split("internal fun chatTimeModeChoices()", 1)[1].split("internal fun chatTimeModeLabel(", 1)[0]
        self.assertEqual({"MODE_ORIGINAL", "MODE_CUSTOM", "MODE_EVERY", "MODE_HIDDEN"},
                         set(re.findall(r"ChatTimeStyleSettings\.(MODE_\w+)", choices)))
        self.assertIn("ChatTimeStyleSettings.normalizeMode(value)", function(self.chat, "setChatTimeMode"))
        save = function(self.chat, "saveValues")
        self.assertNotIn("ChatTimeStyleSettings.KEY_ENABLE", save)
        self.assertNotIn("ChatTimeStyleSettings.KEY_MODE", save)
        self.assertNotIn("ChatTimeStyleSettings.KEY_TIME_FORMAT", save)
        field = self.chat.index('title = "会话时间格式"')
        self.assertTrue(contains(condition_spans(self.chat, "chatTimeEnabled"), field))
        self.assertTrue(contains(condition_spans(self.chat,
            r"chatTimeMode\s*==\s*ChatTimeStyleSettings.MODE_CUSTOM\s*\|\|\s*chatTimeMode\s*==\s*ChatTimeStyleSettings.MODE_EVERY"), field))

    def test_status_is_the_original_single_setting(self):
        status = function(self.root, "StatusTextLimitMiuixPage")
        self.assertIn("StatusTextLimitSettings.PREFS_NAME", status)
        self.assertIn("StatusTextLimitSettings.KEY_ENABLE", status)
        self.assertIn("StatusTextLimitSettings.DEFAULT_ENABLE", status)
        self.assertEqual(1, status.count("SwitchRow("))
        self.assertNotIn("InputRow(", status)

    def test_current_components_typography_and_runtime_picker_are_reused(self):
        self.assertEqual(2, self.game.count("useSettingsRowTypography = true"))
        self.assertEqual(10, self.chat.count("useSettingsRowTypography = true"))
        self.assertEqual(10, self.message.count("useSettingsRowTypography = true"))
        for row, expected in (("VariableInputRow", 1), ("InputRow", 2), ("NumberInputRow", 5), ("PopupChoiceRow", 2)):
            nodes = calls(self.message, row)
            self.assertEqual(expected, len(nodes))
        for row in ("InputRow", "PopupChoiceRow"):
            self.assertEqual(2, sum("useSettingsRowTypography = true" in args for args, _, _ in calls(self.message, row)))
        self.assertEqual(1, len(calls(self.message, "SettingsActionRow")))
        self.assertIn("SettingsStyledSelectRow(title, summary, onClick)", function(self.pages, "SettingsActionRow"))
        for row in ("InputRow", "VariableInputRow"):
            shared = function(self.pages, row)
            self.assertIn("if (useSettingsRowTypography) SettingsRowTitle(title)", shared)
            self.assertIn("if (useSettingsRowTypography) FeatureSummaryText(summary)", shared)
        popup = function(self.pages, "PopupChoiceRow")
        self.assertIn("headline1 = textStyles.headline1.copy(fontSize = 15.sp)", popup)
        self.assertIn("body2 = textStyles.body2.copy(fontSize = 12.sp)", popup)
        runtime = source("hooks/items/gameemoji/GameEmojiFeature.kt")
        self.assertIn("VoiceForwardMiuixDialog.showChoices(", runtime)
        self.assertNotIn("AlertDialog", runtime)

    def test_all_four_existing_preference_files_are_in_config_backup(self):
        backup = self.root.split("internal object YooConfigBackup {", 1)[1].split("fun exportToUri(", 1)[0]
        for name in ("Yoo_game_emoji_config", "Yoo_extra_config", "Yoo_chat_time_style_config",
                     "Yoo_status_text_limit_config"):
            self.assertIn('"' + name + '"', backup)


class MessageDetails309Contracts(unittest.TestCase):
    """New APK-backed setting and draft semantics, independent of the b986 baseline."""

    @classmethod
    def setUpClass(cls):
        cls.message = function(source("ui/miuix/MiuixSettingsPage.kt"), "MessageDetailsConfigPage")
        cls.settings = source("hooks/items/yooextra/YooExtraSettings.kt")
        cls.provider = source("hooks/items/yooextra/MessageDetailsSettingsProvider.kt")
        cls.feature = source("hooks/items/yooextra/MessageDetailsFeature.kt")

    def test_apk_adds_exactly_one_key_with_true_default_to_the_pinned_baseline(self):
        self.assertEqual(13, len(MESSAGE_KEYS))
        self.assertEqual(15, len(VARIABLES))
        self.assertEqual(5, len(TIME_FORMATS))
        self.assertEqual({"KEY_MESSAGE_DETAILS_CLICK"}, CURRENT_MESSAGE_KEYS - MESSAGE_KEYS)
        constants = set(re.findall(r"\bconst\s+val\s+(KEY_MESSAGE_DETAILS\b|KEY_MESSAGE_DETAILS_[A-Z_]+)",
                                   mask(self.settings)))
        self.assertEqual(CURRENT_MESSAGE_KEYS, constants)
        self.assertEqual(14, len(constants))
        self.assertRegex(self.settings, r'(?m)^\s*const val KEY_MESSAGE_DETAILS_CLICK\s*=\s*"message_details_click_show"\s*$')
        self.assertRegex(self.settings, r"(?m)^\s*const val DEFAULT_MESSAGE_DETAILS_CLICK\s*=\s*true\s*$")

    def test_click_state_reads_the_apk_default_without_writing_preferences(self):
        state = remember_state(self.message, "clickShow")
        self.assertRegex(state, r"mutableStateOf\s*\(\s*sp\.getBoolean\s*\(\s*"
                               r"YooExtraSettings\.KEY_MESSAGE_DETAILS_CLICK\s*,\s*"
                               r"YooExtraSettings\.DEFAULT_MESSAGE_DETAILS_CLICK\s*\)\s*\)")
        self.assertEqual([], preference_puts(state))
        self.assertNotIn(".edit(", mask(state))

    def test_click_change_is_immediate_and_writes_only_the_click_key(self):
        setter = function(self.message, "setClickShow")
        self.assertEqual([("putBoolean", "YooExtraSettings.KEY_MESSAGE_DETAILS_CLICK")], preference_puts(setter))
        self.assertRegex(setter, r"\bclickShow\s*=\s*value\b")
        self.assertRegex(setter, r"\.putBoolean\(\s*YooExtraSettings\.KEY_MESSAGE_DETAILS_CLICK\s*,\s*value\s*\)")
        self.assertEqual(1, len(calls(setter, "edit")))
        self.assertEqual(1, len(calls(setter, "apply")))
        self.assertNotRegex(mask(setter), r"\b(?:saveValues|resetValues|setEnabled|clear|remove)\s*\(")
        assignments = set(re.findall(r"(?m)^\s*(\w+)\s*=(?!=)", mask(setter)))
        self.assertEqual({"clickShow"}, assignments)

    def test_click_switch_requires_enabled_and_formatting_requires_both_switches(self):
        nodes = switch_nodes(self.message)
        self.assertEqual(4, len(nodes))
        checked = {re.search(r"\bchecked\s*=\s*(\w+)", mask(args)).group(1): (position, args)
                   for position, args in nodes}
        self.assertEqual({"enabled", "clickShow", "formatContent", "chatTimeEnabled"}, set(checked))
        _, click_args = checked["clickShow"]
        _, format_args = checked["formatContent"]
        self.assertIn('title = "点击显详情"', click_args)
        self.assertIn("onCheckedChange = ::setClickShow", click_args)
        self.assertIn('title = "内容格式化"', format_args)
        self.assertRegex(format_args, r"onCheckedChange\s*=\s*\{\s*formatContent\s*=\s*it\s*\}")
        self.assertEqual([], preference_puts(format_args))

    def test_all_message_style_inputs_remain_visible_when_master_or_click_is_off(self):
        color_start = self.message.index('text = "颜色"')
        inputs = list(re.finditer(r"\b(?:ColorPickerRow|VariableInputRow|NumberInputRow|InputRow|PopupChoiceRow)\s*\(",
                                 mask(self.message[color_start:])))
        self.assertEqual(8, len(inputs))
        self.assertEqual(4, len(calls(self.message, "MessageDetailsStyleColorRow")))
        self.assertEqual([], calls(self.message, "ColorPickerRow"))

    def test_save_button_writes_each_of_fourteen_keys_once_with_existing_types(self):
        save = function(self.message, "saveValues")
        booleans = {"KEY_MESSAGE_DETAILS", "KEY_MESSAGE_DETAILS_CLICK", "KEY_MESSAGE_DETAILS_FORMAT_CONTENT"}
        integers = {"KEY_MESSAGE_DETAILS_MARGIN_LEFT", "KEY_MESSAGE_DETAILS_MARGIN_TOP",
                    "KEY_MESSAGE_DETAILS_MARGIN_RIGHT", "KEY_MESSAGE_DETAILS_MARGIN_BOTTOM", "KEY_MESSAGE_DETAILS_TEXT_SIZE"}
        expected = [(operation, "YooExtraSettings." + key)
                    for operation, keys in (("putBoolean", booleans), ("putInt", integers),
                                            ("putString", CURRENT_MESSAGE_KEYS - booleans - integers)) for key in keys]
        actual = preference_puts(save)
        self.assertEqual(14, len(actual))
        self.assertEqual(Counter(expected), Counter(actual))
        self.assertRegex(save, r"\.putBoolean\(\s*YooExtraSettings\.KEY_MESSAGE_DETAILS_CLICK\s*,\s*clickShow\s*\)")
        self.assertEqual(1, len(calls(save, "edit")))
        self.assertEqual(1, len(calls(save, "apply")))
        self.assertNotRegex(mask(save), r"\b(?:clear|remove)\s*\(")
        actions = calls(self.message, "BottomActionBar")
        self.assertEqual(1, len(actions))
        self.assertIn('primaryText = "保存设置"', actions[0][0])
        self.assertRegex(actions[0][0], r"onPrimaryClick\s*=\s*\{\s*saveValues\(\)\s*\}")

    def test_reset_restores_click_true_and_immediately_resets_merged_chat_time(self):
        reset = function(self.message, "resetValues")
        self.assertRegex(reset, r"\bsetEnabled\(\s*YooExtraSettings\.DEFAULT_MESSAGE_DETAILS\s*\)")
        self.assertRegex(reset, r"\bsetClickShow\(\s*YooExtraSettings\.DEFAULT_MESSAGE_DETAILS_CLICK\s*\)")
        self.assertIn("resetChatTimeValues()", reset)
        self.assertEqual([], preference_puts(reset))
        self.assertNotRegex(mask(reset), r"\b(?:saveValues|edit|apply|commit|clear|remove)\s*\(")
        assignments = set(re.findall(r"(?m)^\s*(\w+)\s*=(?!=)", mask(reset)))
        self.assertEqual(STYLE_DRAFTS, assignments)
        body = mask(reset).split("{", 1)[1]
        bare_calls = re.findall(r"(?<![\w.])([A-Za-z]\w*)\s*\(", body)
        self.assertEqual(Counter({"setEnabled": 1, "setClickShow": 1, "resetChatTimeValues": 1}), Counter(bare_calls))
        reset_chat = function(self.message, "resetChatTimeValues")
        self.assertEqual(Counter([
            ("putBoolean", "ChatTimeStyleSettings.KEY_ENABLE"),
            ("putString", "ChatTimeStyleSettings.KEY_MODE"),
            ("putString", "ChatTimeStyleSettings.KEY_TIME_FORMAT"),
        ]), Counter(preference_puts(reset_chat)))
        self.assertEqual(1, len(calls(reset_chat, "apply")))
        master = function(self.message, "setEnabled")
        self.assertEqual([("putBoolean", "YooExtraSettings.KEY_MESSAGE_DETAILS")], preference_puts(master))
        self.assertEqual(1, len(calls(master, "edit")))
        self.assertEqual(1, len(calls(master, "apply")))
        reset_actions = [content for args, content, _ in calls(self.message, "SettingsActionRow") if '"恢复默认"' in args]
        self.assertEqual(1, len(reset_actions))
        self.assertEqual(1, len(calls(reset_actions[0], "resetValues")))
        self.assertIn('"已关闭消息时间，请保存默认样式"', reset_actions[0])
        self.assertEqual([], preference_puts(reset_actions[0]))
        self.assertNotRegex(mask(reset_actions[0]), r"\b(?:saveValues|edit|apply|commit|clear|remove)\s*\(")
        self.assertEqual([], calls(self.message, "ActionRow"))
        pages = source("ui/miuix/MiuixSettingsPagePages.kt")
        self.assertIn("SettingsStyledSelectRow(title, summary, onClick)", function(pages, "SettingsActionRow"))
        styled = function(pages, "SettingsStyledSelectRow")
        hint_args, hint_body, _ = row_around_hint(styled)
        self.assertIn("SettingsRowTitle(title, modifier = Modifier.weight(1f, fill = false))", hint_body)
        self.assertIn("FeatureSummaryText(summary)", styled)
        self.assertLess(styled.index("InteractionHint()"), styled.index("FeatureSummaryText(summary)"))
        self.assertNotIn("Arrangement.spacedBy", hint_args)
        self.assertNotIn(".padding(", hint_args)

    def test_message_style_edits_remain_drafts_outside_immediate_settings(self):
        ui = self.message
        for name in ("setEnabled", "setClickShow", "setChatTimeEnabled", "setChatTimeMode",
                     "setChatTimeFormat", "resetChatTimeValues", "saveValues"):
            ui = ui.replace(function(ui, name), "", 1)
        self.assertEqual([], preference_puts(ui))
        self.assertNotRegex(mask(ui), r"\b(?:edit|apply|commit|clear|remove)\s*\(")

    def test_merged_chat_time_controls_keep_immediate_preference_semantics(self):
        cases = (
            ("setChatTimeEnabled", "putBoolean", "ChatTimeStyleSettings.KEY_ENABLE"),
            ("setChatTimeMode", "putString", "ChatTimeStyleSettings.KEY_MODE"),
            ("setChatTimeFormat", "putString", "ChatTimeStyleSettings.KEY_TIME_FORMAT"),
        )
        for name, operation, key in cases:
            with self.subTest(name=name):
                setter = function(self.message, name)
                self.assertEqual([(operation, key)], preference_puts(setter))
                self.assertEqual(1, len(calls(setter, "apply")))
                self.assertEqual(1, len(calls(setter, "edit")))
        self.assertIn("onCheckedChange = ::setChatTimeEnabled", self.message)
        self.assertIn("onValueChanged = ::setChatTimeMode", self.message)
        self.assertIn("onValueChange = ::setChatTimeFormat", self.message)

    def test_provider_and_page_copy_include_merged_chat_time_controls(self):
        self.assertIn("会话时间样式", self.provider)
        self.assertIn("点击", self.provider)
        master = [args for _, args in switch_nodes(self.message)
                  if re.search(r"\bchecked\s*=\s*enabled\b", mask(args))]
        self.assertEqual(1, len(master))
        self.assertRegex(master[0], r'summary\s*=\s*"[^"\n]*(?:整条|完整)消息内容下方')
        for text in (self.provider, self.message):
            literals = " ".join(re.findall(r'"(?:\\.|[^"\\])*"', text))
            self.assertNotIn("头像", literals, "message-time descriptions must follow the message-content anchor")

    def test_legacy_global_gate_is_migrated_through_the_tested_settings_helper(self):
        migrate = function(self.feature, "migrateLegacyChatTimeEnable")
        self.assertIn('ChatTimeStyleSettings.LEGACY_FEATURE_ID + "_enabled"', migrate)
        self.assertIn("ChatTimeStyleSettings.migrateLegacyGlobalEnable(prefs, legacyEnabled)", migrate)


class AntiRecallRowBadgeContracts(unittest.TestCase):
    """Source contracts for the opt-in row badge and preserved inserted notice."""

    @classmethod
    def setUpClass(cls):
        cls.settings = source("hooks/items/antirecall/AntiRecallSettings.kt")
        cls.markers = source("hooks/items/antirecall/AntiRecallRowMarkers.kt")
        cls.feature = source("feature/antirecall/AntiRecallFeature.kt")
        cls.hooker = source("hooks/items/yooextra/MessageDetailsHooker.kt")
        cls.badge = source("hooks/items/yooextra/RecalledRowBadge.kt")
        cls.placement = source("hooks/items/yooextra/RecalledBadgePlacement.kt")
        cls.controller = source("hooks/items/antirecall/AntiRecallRowBadgeController.kt")
        cls.page = function(source("ui/miuix/MiuixSettingsPageSections.kt"), "AntiRecallMiuixPage")

    def test_default_and_legacy_insert_notice_keys_remain_unchanged(self):
        self.assertIn('const val DEFAULT_NOTICE_STYLE = NOTICE_STYLE_INSERTED', self.settings)
        self.assertIn('const val NOTICE_STYLE_INSERTED = "inserted"', self.settings)
        self.assertIn('const val NOTICE_STYLE_ROW_BADGE = "row_badge"', self.settings)
        self.assertRegex(self.settings, r'const val KEY_SHOW_NOTICE\s*=\s*"anti_recall_show_notice"')
        self.assertRegex(self.settings, r'const val KEY_NOTICE_TEXT\s*=\s*"anti_recall_notice_text"')
        self.assertRegex(self.settings, r'const val KEY_NOTICE_TIME_FORMAT\s*=\s*"anti_recall_notice_time_format"')
        self.assertIn("else -> NOTICE_STYLE_INSERTED", self.settings)

    def test_style_switch_preserves_legacy_inputs_and_only_shows_them_for_inserted_mode(self):
        self.assertRegex(self.page, r'putString\(\s*AntiRecallSettings\.KEY_NOTICE_STYLE')
        self.assertRegex(self.page, r'putString\(\s*AntiRecallSettings\.KEY_NOTICE_TEXT')
        self.assertRegex(self.page, r'putString\(\s*AntiRecallSettings\.KEY_NOTICE_TIME_FORMAT')
        self.assertIn('PopupChoiceRow(', self.page)
        self.assertIn('if (noticeStyle == AntiRecallSettings.NOTICE_STYLE_INSERTED)', self.page)
        self.assertEqual(1, len(calls(self.page, "VariableInputRow")))
        self.assertEqual(1, len(calls(self.page, "InputRow")))
        self.assertIn('"插入提示消息"', source("ui/miuix/MiuixSettingsPage.kt"))
        self.assertIn('"原消息气泡标记"', source("ui/miuix/MiuixSettingsPage.kt"))

    def test_recall_delivery_keeps_inserted_path_and_records_only_selected_badges(self):
        handle = function(self.feature, "handleRecall")
        self.assertIn("AntiRecallSettings.NOTICE_STYLE_ROW_BADGE", handle)
        self.assertIn("recordOriginalRowBadge(context, talker, svrId, recalledInfo)", handle)
        self.assertIn("noticeDelivery.deliver", handle)
        self.assertIn("insertLocalNotice(context, talker, svrId", handle)
        record = function(self.feature, "recordOriginalRowBadge")
        self.assertIn("AntiRecallRowMarkers.record(context.hostContext(), talker, listOf(sourceId))", record)
        self.assertIn("Events.RecalledRowMarkersChanged(talker, marked)", record)
        self.assertNotRegex(record, r"sourceId\s*\?:\s*svrId")
        lookup = function(self.feature, "recallLookupIds")
        for expression in ("svrId", "payloadInfo?.originSvrId", "payloadInfo?.newMsgId",
                           "payloadInfo?.message?.msgSvrId"):
            self.assertIn(expression, lookup)
        self.assertIn("isRowBadgeSource(it, talker, svrId)", record)
        self.assertIn("WeChatApis.messageStore()?.getMessageBySvrId(talker, svrId)", record)
        self.assertIn("?: return false", record)
        self.assertIn("if (sourceId !in marked) return false", record)
        self.assertIn("放行微信原撤回", record)
        source = function(self.feature, "isRowBadgeSource")
        self.assertIn("message.msgSvrId != svrId", source)
        self.assertIn("message.flag and 4 != 0", source)
        self.assertIn("baseType !in 10000..10002", source)
        retention = function(self.feature, "shouldPreserveSelfRecall")
        self.assertIn("rowBadgeNoticeEnabled(context)", retention)
        self.assertIn("AntiRecallRowMarkers.contains(context.hostContext(), talker, serverId)", retention)
        self.assertIn("messageObjectTalker", self.feature)
        self.assertIn("messageObjectSvrId", self.feature)
        self.assertIn("fixSelfRecallUpdateValues(context, param.args)", self.feature)
        direction = function(self.feature, "messageObjectIsSend")
        self.assertIn("is Boolean -> return value", direction)
        self.assertIn("is Number -> return value.toInt() == 1", direction)
        self.assertIn('KavaReflector.invokeMethod(msg, "getIsSend")', direction)

    def test_marker_storage_is_talker_scoped_positive_id_and_bounded(self):
        self.assertIn('private const val MAX_KEYS = 4096', self.markers)
        self.assertIn('validIds = ids.filterTo(linkedSetOf()) { it > 0L }', self.markers)
        self.assertIn('keys.toList().takeLast(MAX_KEYS).toSet()', self.markers)
        self.assertIn('putStringSet(AntiRecallSettings.KEY_RECALLED_KEYS, bounded)', self.markers)
        self.assertIn('encode(talker, id) in load(context)', self.markers)
        self.assertIn('catch (_: ClassCastException)', self.markers)
        self.assertIn('private fun encode(talker: String, id: Long): String = "$talker:$id"', self.markers)
        self.assertIn('fun invalidate()', self.markers)

    def test_row_binding_refresh_and_recycle_are_scoped_and_reversible(self):
        self.assertIn('AntiRecallRowBadgeController(context, ::logError)', self.feature)
        self.assertIn('scheduleRowBadgeHooks()', self.feature)
        self.assertIn('WxEnhFeatureLocator.swipeBinding(context)', self.controller)
        self.assertIn('listOf(binding.full, binding.payload)', self.controller)
        self.assertIn('KavaReflector.invoke(owner.item, param.thisObject, pending.position)', self.controller)
        self.assertIn('WX8081_TEXT_BUBBLE_ID = 0x7f0a0f9c', self.controller)
        self.assertIn('context.dexFinder().hostProfile == WeChatHostProfile.WX_8081', self.controller)
        self.assertIn('root.findViewById<View>(WX8081_TEXT_BUBBLE_ID)', self.controller)
        self.assertIn('AntiRecallRowMarkers.contains(', self.controller)
        self.assertIn('Events.RecalledRowMarkersChanged::class.java', self.controller)
        identity = function(self.controller, "identity")
        self.assertIn('"getTalker"', identity)
        self.assertIn('"field_talker"', identity)
        self.assertIn('"getMsgSvrId"', identity)
        self.assertIn('"field_msgSvrId"', identity)
        self.assertNotIn('messageDetails(', self.controller)
        self.assertIn('lookupSvrIds', self.controller)
        self.assertIn('candidate.name == "onViewRecycled"', self.controller)
        self.assertNotIn('RecalledRowBadge', self.hooker)

    def test_badge_uses_reversible_alpha_overlay_and_directional_placement(self):
        self.assertIn('const val RECALL_ALPHA = 0.5f', self.badge)
        self.assertIn('text = "已撤回"', self.badge)
        self.assertIn('row.overlay.add(badge)', self.badge)
        self.assertIn('(root as? ViewGroup)?.overlay?.remove(binding.badge)', self.badge)
        self.assertIn('target.alpha = binding.originalAlpha * RECALL_ALPHA', self.badge)
        self.assertIn('binding.originalAlpha * RECALL_ALPHA', self.badge)
        self.assertIn('RecalledBadgePlacement.place(', self.badge)
        self.assertIn('val below = !isSelf && right + width + 2 * gap > rowWidth', self.placement)
        self.assertIn('isSelf -> targetLeft - width - gap', self.placement)
        self.assertIn('below -> right - width', self.placement)
        self.assertIn('else -> right + gap', self.placement)
        self.assertIn('val y = if (below) maxOf(targetBottom, belowAnchorBottom) + gap else targetBottom - height', self.placement)
        self.assertIn('root.addOnLayoutChangeListener(layoutListener)', self.badge)
        self.assertIn('target.addOnLayoutChangeListener(layoutListener)', self.badge)
        self.assertIn('target.getDrawingRect(bounds)', self.badge)
        self.assertIn('row.offsetDescendantRectToMyCoords(target, bounds)', self.badge)
        self.assertIn('MESSAGE_DETAILS_TIME_TAG = "yoo_message_details_view"', self.badge)
        self.assertIn('belowAnchorBottom = maxOf(targetBounds.bottom, timeBounds?.bottom ?: targetBounds.bottom)', self.badge)
        listener = self.badge.split("val listener = object : ViewTreeObserver.OnPreDrawListener", 1)[1]
        self.assertIn("current !== binding || position(root, target, badge, isSelf, binding)", listener)
        self.assertIn("private fun position(", self.badge)
        self.assertIn("row.width <= 0 || row.height <= 0", self.badge)
        self.assertIn("targetBounds.width() <= 0 || targetBounds.height() <= 0", self.badge)
        self.assertIn('observer.removeOnPreDrawListener(this)', listener)
        outgoing = function(self.controller, "isOutgoing")
        self.assertIn('KavaReflector.readField(message, "field_isSend")', outgoing)
        self.assertIn("is Boolean -> raw", outgoing)


class UpstreamOptionContracts(unittest.TestCase):
    def test_local_reference_is_exact_b9863a7(self):
        result = subprocess.run(["git", "-C", str(REFERENCE), "rev-parse", "HEAD"], check=True,
                                text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        self.assertEqual("b9863a7be030823f1d53ec0f1db69b07c4d74fec", result.stdout.strip())

    def test_options_and_template_inventory_match_pinned_upstream(self):
        upstream = REFERENCE / "app/src/main/java/h/Hchat"
        upstream_root = (upstream / "ui/miuix/MiuixSettingsPage.kt").read_text(encoding="utf-8")
        upstream_sections = (upstream / "ui/miuix/MiuixSettingsPageSections.kt").read_text(encoding="utf-8")
        upstream_message = function(upstream_root, "MessageDetailsConfigPage")
        self.assertEqual(MESSAGE_KEYS, message_keys(upstream_message, "put"))
        self.assertTrue(APK_MESSAGE_KEYS.isdisjoint(message_keys(upstream_message, "get")))
        self.assertTrue(APK_MESSAGE_KEYS.isdisjoint(message_keys(upstream_message, "put")))
        self.assertEqual(VARIABLES, variables(function(upstream_root, "messageDetailsVariables")))
        upstream_presets = upstream_root.split("internal fun messageDetailsTimeFormatChoices(", 1)[1].split("internal fun messageDetailsVariables(", 1)[0]
        self.assertEqual(TIME_FORMATS, set(re.findall(r'value = "([^"]+)"', upstream_presets)))
        for name, prefix in (("GameEmojiMiuixPage", "GameEmojiSettings"), ("ChatTimeStyleMiuixPage", "ChatTimeStyleSettings")):
            old = set(re.findall(prefix + r"\.(KEY_\w+)", function(upstream_sections, name)))
            current = set(re.findall(prefix + r"\.(KEY_\w+)", function(source("ui/miuix/MiuixSettingsPageSections.kt"), name)))
            self.assertTrue(old.issubset(current), f"Missing upstream keys in {name}: {old - current}")

    def test_preference_keys_values_defaults_and_ranges_match_upstream(self):
        upstream = REFERENCE / "app/src/main/java/h/Hchat/hooks/items"
        pairs = (("gameemoji/GameEmojiSettings.kt", "gameemoji/GameEmojiSettings.kt"),
                 ("chattime/ChatTimeStyleSettings.kt", "chattime/ChatTimeStyleSettings.kt"),
                 ("statuslimit/StatusTextLimitSettings.kt", "statuslimit/StatusTextLimitSettings.kt"),
                 ("hchatextra/HchatExtraSettings.kt", "yooextra/YooExtraSettings.kt"))
        for old_path, new_path in pairs:
            old = dict(re.findall(r"const val ([A-Z_]+)\s*=\s*([^\r\n]+)", (upstream / old_path).read_text(encoding="utf-8")))
            current = dict(re.findall(r"const val ([A-Z_]+)\s*=\s*([^\r\n]+)", source("hooks/items/" + new_path)))
            expected = {name: value for name, value in old.items()
                        if name != "PREFS_NAME" and ("extra/" not in old_path or "MESSAGE_DETAILS" in name)}
            self.assertTrue(expected)
            for name, value in expected.items():
                self.assertEqual(value, current.get(name), f"Settings contract changed: {new_path}/{name}")


class ProductIntegrationContracts(unittest.TestCase):
    def test_three_ids_visible_and_home_indexed(self):
        catalog = source("product/FeatureCatalog.java")
        visible = catalog.split("private static final List<String> IDS", 1)[1].split("private FeatureCatalog()", 1)[0]
        values = dict(re.findall(r'public static final String (\w+)\s*=\s*"([^"]+)"', catalog))
        registered = {values[name] for name in re.findall(r"\b[A-Z][A-Z_]+\b", visible) if name in values}
        home = expand_catalog(source("ui/HomeFeatureIndex.kt"))
        for feature_id in IDS:
            self.assertIn(feature_id, registered)
            self.assertIn('"' + feature_id + '"', home)

    def test_home_toggles_and_detail_policy_cover_all_three_new_ids(self):
        toggles = expand_catalog(source("ui/FeatureControlRow.kt"))
        for feature_id in IDS:
            self.assertRegex(toggles, '"' + feature_id + r'"\s+to\s+TogglePreference\(')
        policy = expand_catalog(source("ui/FeatureUiPolicy.kt"))
        direct = policy.split("private val directSwitchIds", 1)[1].split("fun hasDetails(", 1)[0]
        for feature_id in IDS[:2]:
            self.assertNotIn('"' + feature_id + '"', direct)
        self.assertIn('"status_text_limit"', direct)
        row = source("ui/FeatureControlRow.kt")
        self.assertIn("onOpen = if (hasDetails) onOpen else null", row)
        self.assertIn("onCheckedChange = onToggle", row)
