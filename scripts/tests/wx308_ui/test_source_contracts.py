"""Check production source, not replicas of Android or Compose behavior."""
from pathlib import Path
import re
import subprocess
import unittest

from verify_yoo_ui_source import function, mask

ROOT = Path(__file__).resolve().parents[3]
JAVA = ROOT / "app/src/main/java/dev/yoo"
REFERENCE = None
IDS = ("game_emoji_result", "yoo_message_time", "chat_time_style", "status_text_limit")
MESSAGE_KEYS = {
    "KEY_MESSAGE_DETAILS", "KEY_MESSAGE_DETAILS_LIGHT_BG", "KEY_MESSAGE_DETAILS_LIGHT_TEXT",
    "KEY_MESSAGE_DETAILS_DARK_BG", "KEY_MESSAGE_DETAILS_DARK_TEXT", "KEY_MESSAGE_DETAILS_FORMAT",
    "KEY_MESSAGE_DETAILS_TIME_FORMAT", "KEY_MESSAGE_DETAILS_MARGIN_LEFT", "KEY_MESSAGE_DETAILS_MARGIN_TOP",
    "KEY_MESSAGE_DETAILS_MARGIN_RIGHT", "KEY_MESSAGE_DETAILS_MARGIN_BOTTOM", "KEY_MESSAGE_DETAILS_TEXT_SIZE",
    "KEY_MESSAGE_DETAILS_FORMAT_CONTENT",
}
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
        cls.chat = function(cls.sections, "ChatTimeStyleMiuixPage")
        cls.message = function(cls.root, "MessageDetailsConfigPage")

    def test_real_detail_dispatch_and_return_fallback(self):
        for feature, page in (("GameEmojiFeature.ID", "GameEmojiMiuixPage"),
                              ("MessageDetailsSettingsProvider.FEATURE_ID", "MessageDetailsConfigPage"),
                              ("ChatTimeStyleFeature.ID", "ChatTimeStyleMiuixPage"),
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
                       "ChatTimeStyleFeature.ID", "StatusTextLimitFeature.ID"):
            self.assertIn(marker + " ->", terms)

    def test_message_reads_and_saves_all_thirteen_upstream_keys(self):
        self.assertEqual(MESSAGE_KEYS, message_keys(self.message, "get"))
        self.assertEqual(MESSAGE_KEYS, message_keys(function(self.message, "saveValues"), "put"))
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

    def test_message_inputs_exist_only_inside_enabled_scope(self):
        spans = condition_spans(self.message, "enabled")
        calls = list(re.finditer(r"\b(?:ColorPickerRow|VariableInputRow|NumberInputRow|InputRow|PopupChoiceRow)\s*\(", mask(self.message)))
        self.assertEqual(12, len(calls))
        self.assertTrue(all(contains(spans, call.start()) for call in calls))
        self.assertTrue(contains(spans, self.message.index("checked = formatContent")))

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
        self.assertIn("ChatTimeStyleSettings.normalizeMode(it)", self.chat)
        self.assertIn("putBoolean(ChatTimeStyleSettings.KEY_ENABLE, it)", self.chat)
        self.assertIn("putString(ChatTimeStyleSettings.KEY_MODE, mode)", self.chat)
        self.assertIn("putString(ChatTimeStyleSettings.KEY_TIME_FORMAT, it)", self.chat)
        field = self.chat.index("InputRow(")
        self.assertTrue(contains(condition_spans(self.chat, "enabled"), field))
        self.assertTrue(contains(condition_spans(self.chat,
            r"mode\s*==\s*ChatTimeStyleSettings.MODE_CUSTOM\s*\|\|\s*mode\s*==\s*ChatTimeStyleSettings.MODE_EVERY"), field))

    def test_status_is_the_original_single_setting(self):
        status = function(self.root, "StatusTextLimitMiuixPage")
        self.assertIn("StatusTextLimitSettings.PREFS_NAME", status)
        self.assertIn("StatusTextLimitSettings.KEY_ENABLE", status)
        self.assertIn("StatusTextLimitSettings.DEFAULT_ENABLE", status)
        self.assertEqual(1, status.count("SwitchRow("))
        self.assertNotIn("InputRow(", status)

    def test_current_components_typography_and_runtime_picker_are_reused(self):
        self.assertEqual(2, self.game.count("useSettingsRowTypography = true"))
        self.assertEqual(1, self.chat.count("useSettingsRowTypography = true"))
        self.assertEqual(1, self.message.count("useSettingsRowTypography = true"))
        popup = function(self.pages, "PopupChoiceRow")
        self.assertIn("headline1 = textStyles.headline1.copy(fontSize = 15.sp)", popup)
        self.assertIn("body2 = textStyles.body2.copy(fontSize = 12.sp)", popup)
        runtime = source("hooks/items/gameemoji/GameEmojiFeature.kt")
        self.assertIn("VoiceForwardMiuixDialog.showChoices(", runtime)
        self.assertNotIn("AlertDialog", runtime)

    def test_all_four_existing_preference_files_are_in_config_backup(self):
        backup = self.root.split("internal object YooConfigBackup {", 1)[1].split("fun exportToUri(", 1)[0]
        for name in ("GameEmojiSettings", "YooExtraSettings", "ChatTimeStyleSettings", "StatusTextLimitSettings"):
            self.assertIn(name + ".PREFS_NAME", backup)


class UpstreamOptionContracts(unittest.TestCase):
    def test_local_reference_is_exact_b9863a7(self):
        result = subprocess.run(["git", "-C", str(REFERENCE), "rev-parse", "HEAD"], check=True,
                                text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        self.assertEqual("b9863a7be030823f1d53ec0f1db69b07c4d74fec", result.stdout.strip())

    def test_options_and_template_inventory_match_pinned_upstream(self):
        upstream = REFERENCE / "app/src/main/java/h/Hchat"
        upstream_root = (upstream / "ui/miuix/MiuixSettingsPage.kt").read_text(encoding="utf-8")
        upstream_sections = (upstream / "ui/miuix/MiuixSettingsPageSections.kt").read_text(encoding="utf-8")
        self.assertEqual(MESSAGE_KEYS, message_keys(function(upstream_root, "MessageDetailsConfigPage"), "put"))
        self.assertEqual(VARIABLES, variables(function(upstream_root, "messageDetailsVariables")))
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
    def test_four_ids_visible_and_home_indexed(self):
        catalog = source("product/FeatureCatalog.java")
        visible = catalog.split("private static final List<String> IDS", 1)[1].split("private FeatureCatalog()", 1)[0]
        values = dict(re.findall(r'public static final String (\w+)\s*=\s*"([^"]+)"', catalog))
        registered = {values[name] for name in re.findall(r"\b[A-Z][A-Z_]+\b", visible) if name in values}
        home = expand_catalog(source("ui/HomeFeatureIndex.kt"))
        for feature_id in IDS:
            self.assertIn(feature_id, registered)
            self.assertIn('"' + feature_id + '"', home)

    def test_home_toggles_and_detail_policy_cover_all_four_ids(self):
        toggles = expand_catalog(source("ui/FeatureControlRow.kt"))
        for feature_id in IDS:
            self.assertRegex(toggles, '"' + feature_id + r'"\s+to\s+TogglePreference\(')
        policy = expand_catalog(source("ui/FeatureUiPolicy.kt"))
        direct = policy.split("private val directSwitchIds", 1)[1].split("fun hasDetails(", 1)[0]
        for feature_id in IDS[:3]:
            self.assertNotIn('"' + feature_id + '"', direct)
        self.assertIn('"status_text_limit"', direct)
        row = source("ui/FeatureControlRow.kt")
        self.assertIn("onOpen = if (hasDetails) onOpen else null", row)
        self.assertIn("onCheckedChange = onToggle", row)
