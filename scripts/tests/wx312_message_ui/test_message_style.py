"""Message-time UI source checks plus regressions that must be rejected.

These inspect real call sites and shared component definitions. They do not
measure Compose pixels, touch targets, IME relocation or device theme output.
"""
from collections import Counter
import re
import unittest

from verify_yoo_ui_source import calls, function, mask, row_around_hint
from test_source_contracts import (
    STYLE_DRAFTS, condition_spans, contains, preference_puts, source,
)


INPUT_NAMES = ("MessageDetailsStyleColorRow", "VariableInputRow", "InputRow", "NumberInputRow", "PopupChoiceRow")


def require_typography(message):
    for name in INPUT_NAMES[1:]:
        for args, _, _ in calls(message, name):
            if not re.search(r"\buseSettingsRowTypography\s*=\s*true\b", mask(args)):
                raise AssertionError(name + " lost home typography")


def require_gray_surface(message, helper):
    for name in ("InputRow", "NumberInputRow"):
        for args, _, _ in calls(message, name):
            if not re.search(r"\buseSecondaryVariantSurface\s*=\s*true\b", mask(args)):
                raise AssertionError(name + " lost gray input surface")
    fields = calls(helper, "BasicTextField")
    if len(fields) != 1 or ".background(MiuixTheme.colorScheme.secondaryVariant)" not in fields[0][0]:
        raise AssertionError("color input lost existing theme-aware gray surface")


def require_title_hint(helper):
    args, body, _ = row_around_hint(helper)
    if "SettingsRowTitle(title, modifier = Modifier.weight(1f, fill = false))" not in body:
        raise AssertionError("color title no longer uses the home title component")
    if "Arrangement.spacedBy" in args or ".padding(" in args:
        raise AssertionError("title row adds spacing to the shared hint's own 8dp")
    if body.index("SettingsRowTitle(") > body.index("InteractionHint()"):
        raise AssertionError("hint must follow the title")
    if helper.index("InteractionHint()") > helper.index("FeatureSummaryText("):
        raise AssertionError("hint must precede the description")


def require_immediate_switches(message):
    for name, state, key in (
        ("setEnabled", "enabled", "KEY_MESSAGE_DETAILS"),
        ("setClickShow", "clickShow", "KEY_MESSAGE_DETAILS_CLICK"),
    ):
        setter = function(message, name)
        if preference_puts(setter) != [("putBoolean", "YooExtraSettings." + key)]:
            raise AssertionError(name + " must write only its own immediate key")
        if len(calls(setter, "edit")) != 1 or len(calls(setter, "apply")) != 1:
            raise AssertionError(name + " must apply exactly one immediate edit")
        assignments = set(re.findall(r"(?m)^\s*(\w+)\s*=(?!=)", mask(setter)))
        if assignments != {state} or not re.search(r"\b" + state + r"\s*=\s*value\b", mask(setter)):
            raise AssertionError(name + " must update only its own state")
        if re.search(r"\b(?:saveValues|resetValues|clear|remove|commit)\s*\(", mask(setter)):
            raise AssertionError(name + " must not commit or reset style drafts")


class MessageStyleContracts(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.root = source("ui/miuix/MiuixSettingsPage.kt")
        cls.message = function(cls.root, "MessageDetailsConfigPage")
        cls.helper = function(source("ui/miuix/MessageDetailsStyleColorRow.kt"), "MessageDetailsStyleColorRow")
        cls.pages = source("ui/miuix/MiuixSettingsPagePages.kt")
        cls.components = source("ui/SettingsComponents.kt")

    def test_every_text_number_and_choice_row_uses_home_typography(self):
        require_typography(self.message)
        expected = {"VariableInputRow": 1, "InputRow": 1, "NumberInputRow": 5, "PopupChoiceRow": 1}
        self.assertEqual(expected, {name: len(calls(self.message, name)) for name in expected})
        for name, tokens in (
            ("SettingsRowTitle", ("fontSize = 15.sp", "FontWeight.Medium", "colorScheme.onSurface")),
            ("FeatureSummaryText", ("fontSize = 12.sp", "colorScheme.onSurfaceVariantSummary")),
        ):
            for token in tokens:
                self.assertIn(token, function(self.components, name))
        for name in ("InputRow", "VariableInputRow"):
            shared = function(self.pages, name)
            self.assertIn("if (useSettingsRowTypography) SettingsRowTitle(title)", shared)
            self.assertIn("if (useSettingsRowTypography) FeatureSummaryText(summary)", shared)

    def test_home_and_page_switches_share_the_actual_title_summary_components(self):
        for name in ("HomeFeatureRow", "SettingsSwitchRow"):
            shared = function(self.components, name)
            self.assertEqual(1, len(calls(shared, "SettingsRowTitle")))
            self.assertEqual(1, len(calls(shared, "FeatureSummaryText")))
            self.assertEqual(1, len(calls(shared, "SettingsSwitch")))
        home_hint = row_around_hint(function(self.components, "HomeFeatureRow"))
        self.assertIn("Modifier.weight(1f, fill = false)", home_hint[1])
        self.assertNotIn("Arrangement.spacedBy", home_hint[0])
        self.assertNotIn(".padding(", home_hint[0])
        self.assertIn("Modifier.padding(start = 8.dp)", function(self.components, "InteractionHint"))
        switch = function(self.pages, "SwitchRow", "checked: Boolean")
        self.assertIn("YooGlassSwitchRow(", switch)
        glass = source("ui/miuix/YooGlass.kt")
        self.assertRegex(glass, r"fun YooGlassSwitchRow\([\s\S]*?\)\s*=\s*"
                               r"SettingsSwitchRow\(checked, title, summary, enabled, onCheckedChange\)")

    def test_time_selector_preserves_theme_tokens_menu_selection_and_home_sizes(self):
        popup = function(self.pages, "PopupChoiceRow")
        self.assertIn("if (useSettingsRowTypography)", popup)
        self.assertIn("colors = MiuixTheme.colorScheme", popup)
        self.assertIn("headline1 = textStyles.headline1.copy(fontSize = 15.sp)", popup)
        self.assertIn("body2 = textStyles.body2.copy(fontSize = 12.sp)", popup)
        self.assertIn("content = dropdown", popup)
        self.assertIn("options.indexOfFirst { it.value == currentValue }", popup)
        menu = calls(popup, "WindowDropdownMenu")
        self.assertEqual(1, len(menu))
        for token in ("text = option.label", "selected = index == selectedIndex",
                      "onClick = { onValueChanged(option.value) }", "collapseOnSelection = true"):
            self.assertIn(token, menu[0][0])

    def test_both_immediate_switches_write_only_their_own_key(self):
        require_immediate_switches(self.message)

    def test_immediate_switch_contract_rejects_accidental_style_or_unrelated_writes(self):
        for extra in ('.putString(YooExtraSettings.KEY_MESSAGE_DETAILS_FORMAT, format)',
                      '.putBoolean("unrelated_setting", value)'):
            with self.subTest(extra=extra), self.assertRaisesRegex(AssertionError, "own immediate key"):
                require_immediate_switches(self.message.replace(
                    ".putBoolean(YooExtraSettings.KEY_MESSAGE_DETAILS, value).apply()",
                    ".putBoolean(YooExtraSettings.KEY_MESSAGE_DETAILS, value)" + extra + ".apply()", 1))
        with self.assertRaisesRegex(AssertionError, "style drafts"):
            require_immediate_switches(self.message.replace(
                "        enabled = value", "        saveValues()\n        enabled = value", 1))

    def test_all_fields_keep_the_existing_theme_aware_gray_rectangle(self):
        require_gray_surface(self.message, self.helper)
        variable = function(self.pages, "VariableInputRow")
        self.assertIn("useSecondaryVariantSurface = true", calls(variable, "SettingsTextFieldSurface")[0][0])
        surface = function(self.pages, "SettingsTextFieldSurface")
        self.assertIn("RoundedCornerShape(10.dp)", surface)
        self.assertIn(".background(MiuixTheme.colorScheme.secondaryVariant)", surface)
        self.assertIn("useSecondaryVariantSurface = useSecondaryVariantSurface", function(self.pages, "NumberInputRow"))

    def test_color_and_reset_hint_reuse_home_title_description_and_single_gap(self):
        require_title_hint(self.helper)
        self.assertIn('FeatureSummaryText("$summary，支持 #RRGGBB / #AARRGGBB")', self.helper)
        self.assertEqual(4, len(calls(self.message, "MessageDetailsStyleColorRow")))
        self.assertEqual([], calls(self.message, "ColorPickerRow"))
        action = function(self.pages, "SettingsActionRow")
        self.assertIn("useSettingsRowTypography = true", action)
        action_row = function(self.pages, "SettingsStyledSelectRow")
        self.assertIn("SettingsRowTitle(title, modifier = Modifier.weight(1f, fill = false))", action_row)
        self.assertIn("FeatureSummaryText(summary)", action_row)
        hint_row = row_around_hint(action_row)
        self.assertNotIn("Arrangement.spacedBy", hint_row[0])
        self.assertNotIn(".padding(", hint_row[0])

    def test_color_editor_keeps_original_solid_picker_reset_and_draft_callbacks(self):
        self.assertIn("var expanded by remember { mutableStateOf(false) }", self.helper)
        self.assertIn("expanded = !expanded", self.helper)
        self.assertIn("onValueChange(it.take(9))", self.helper)
        self.assertIn("ColorPreviewDot(MemberTitleStore.cleanColor(value))", self.helper)
        picker = calls(self.helper, "PsColorPicker")
        self.assertEqual(1, len(picker))
        self.assertIn("value = MemberTitleStore.cleanColor(value)", picker[0][0])
        self.assertIn("onValueChange = onValueChange", picker[0][0])
        self.assertIn(".clickable(onClick = onReset)", self.helper)
        self.assertEqual([], preference_puts(self.helper))
        for state, default in (("lightBg", "LIGHT_BG"), ("lightText", "LIGHT_TEXT"),
                               ("darkBg", "DARK_BG"), ("darkText", "DARK_TEXT")):
            rows = [args + body for args, body, _ in calls(self.message, "MessageDetailsStyleColorRow")
                    if "onReset = { " + state + " =" in args]
            self.assertEqual(1, len(rows))
            self.assertIn(state + " = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_" + default, rows[0])
            self.assertIn(state + " = it.take(9)", rows[0])

    def test_all_twelve_inputs_require_master_but_not_click_and_keep_four_signed_margins(self):
        nodes = list(re.finditer(r"\b(?:" + "|".join(INPUT_NAMES) + r")\s*\(", mask(self.message)))
        self.assertEqual(12, len(nodes))
        enabled, click = condition_spans(self.message, "enabled"), condition_spans(self.message, "clickShow")
        self.assertTrue(all(contains(enabled, node.start()) and not contains(click, node.start()) for node in nodes))
        margins = [args for args, _, _ in calls(self.message, "NumberInputRow") if "allowNegative = true" in args]
        self.assertEqual(4, len(margins))
        self.assertEqual({"marginLeft", "marginTop", "marginRight", "marginBottom"},
                         set(re.findall(r"\bmargin(?:Left|Top|Right|Bottom)\b", " ".join(margins))))
        self.assertEqual(3, len(calls(self.message, "SwitchRow")))
        self.assertIn("YooGlassSwitchRow(", function(self.pages, "SwitchRow", "checked: Boolean"))

    def test_restore_action_only_resets_drafts_and_two_immediate_switches(self):
        actions = [body for args, body, _ in calls(self.message, "SettingsActionRow") if '"恢复默认"' in args]
        self.assertEqual(1, len(actions))
        self.assertIn("resetValues()", actions[0])
        self.assertIn('"已关闭消息时间，请保存默认样式"', actions[0])
        self.assertEqual([], preference_puts(actions[0]))
        self.assertNotRegex(mask(actions[0]), r"\b(?:saveValues|edit|apply|commit|clear|remove)\s*\(")
        reset = function(self.message, "resetValues")
        self.assertEqual(STYLE_DRAFTS, set(re.findall(r"(?m)^\s*(\w+)\s*=(?!=)", mask(reset))))
        self.assertEqual([], preference_puts(reset))
        self.assertNotRegex(mask(reset), r"\b(?:saveValues|edit|apply|commit|clear|remove)\s*\(")
        bare_calls = re.findall(r"(?<![\w.])([A-Za-z]\w*)\s*\(", mask(reset).split("{", 1)[1])
        self.assertEqual(Counter({"setEnabled": 1, "setClickShow": 1}), Counter(bare_calls))

    def test_contracts_reject_removed_opt_in_gray_surface_and_double_hint_gap(self):
        with self.assertRaisesRegex(AssertionError, "typography"):
            require_typography(self.message.replace("useSettingsRowTypography = true", "useSettingsRowTypography = false", 1))
        with self.assertRaisesRegex(AssertionError, "gray input"):
            require_gray_surface(self.message.replace("useSecondaryVariantSurface = true", "useSecondaryVariantSurface = false", 1), self.helper)
        with self.assertRaisesRegex(AssertionError, "color input"):
            require_gray_surface(self.message, self.helper.replace(".background(MiuixTheme.colorScheme.secondaryVariant)", "", 1))
        with self.assertRaisesRegex(AssertionError, "spacing"):
            require_title_hint(self.helper.replace("Row(verticalAlignment = Alignment.CenterVertically)",
                               "Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically)", 1))
