#!/usr/bin/env python3
"""Focused static UI contracts; not Android rendering, gesture or IME evidence."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
UI = ROOT / 'app/src/main/java/dev/yoo/ui'
PRODUCT = ROOT / 'app/src/main/java/dev/yoo/ui'

def mask(text):
    pattern = r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|/\*[\s\S]*?\*/|//[^\n]*'
    return re.sub(pattern, lambda m: ' ' * len(m.group()), text)

def function(text, name, contains=None):
    clean = mask(text)
    found = []
    for match in re.finditer(r'\bfun\s+(?:<[^>]+>\s+)?' + re.escape(name) + r'\s*\(', clean):
        start = clean.index('(', match.start()); depth = 1; end = start + 1
        while depth:
            if clean[end] == '(': depth += 1
            elif clean[end] == ')': depth -= 1
            end += 1
        opening = clean.find('{', end)
        if opening < 0: continue
        depth = 1; pos = opening + 1
        while depth:
            if clean[pos] == '{': depth += 1
            elif clean[pos] == '}': depth -= 1
            pos += 1
        body = text[match.start():pos]
        if contains is None or contains in body: found.append(body)
    if len(found) != 1: raise AssertionError((name, 'matches', len(found)))
    return found[0]

def main():
    checks = []
    def check(label, condition):
        if not condition: raise AssertionError(label)
        checks.append(label)
    pages = (UI/'miuix/MiuixSettingsPagePages.kt').read_text()
    sections = (UI/'miuix/MiuixSettingsPageSections.kt').read_text()
    root = (UI/'miuix/MiuixSettingsPage.kt').read_text()
    select = function(pages, 'SelectRow')
    title_row = select[select.index('Column('):]
    check('SelectRow hint is inside title column before summary', title_row.index('InteractionHint()') < title_row.index('if (summary.isNotBlank())'))
    check('SelectRow title does not push badge to far edge', 'Modifier.weight(1f, fill = false)' in title_row)
    action = function(pages, 'ActionRow')
    check('ActionRow delegates to the same title/hint row', 'SelectRow(title = title, summary = summary, onClick = onClick)' in action)
    qq = function(sections, 'QQMusicOrderMainPage')
    plugin = function(pages, 'ScriptPluginSettingsContent')
    check('QQ chat picker still uses ActionRow and original callback', '允许他人点歌的聊天' in qq and 'onPickTalkers' in qq and 'ActionRow(' in qq)
    check('Plugin management entry uses same ActionRow', 'ActionRow("本地插件管理"' in plugin)
    check('QQ singer and final AppID inputs remain editable', 'if (customSingerEnabled)' in qq and 'InputRow("AppID"' in qq and 'KEY_APP_ID, it).commit()' in qq)
    field = function(pages, 'InputRow')
    check('Focused inputs react to keyboard height', 'LaunchedEffect(focused, imeBottom)' in field and 'if (focused)' in field and 'WindowInsets.ime.getBottom' in field)
    check('Relocation follows layout without stealing focus', 'withFrameNanos' in field and 'bringIntoViewRequester.bringIntoView()' in field and 'requestFocus' not in field)
    check('Relocation attaches to whole field row', '.bringIntoViewRequester(bringIntoViewRequester)' in field and '.onFocusChanged { focused = it.isFocused }' in field)
    toolbar = function(pages, 'ScriptPluginSelectionToolbar')
    check('Both selection buttons use compact component', toolbar.count('CompactSelectionAction(') == 2)
    check('Selection callbacks and enabled state preserved', 'onClick = onSelectAll' in toolbar and 'onClick = onInvert' in toolbar and toolbar.count('enabled = enabled') == 2)
    chip = (UI/'CompactSelectionAction.kt').read_text()
    check('Compact visuals retain accessible hit size', 'minWidth = 48.dp, minHeight = 48.dp' in chip and 'min = 28.dp' in chip and 'fontSize = 12.sp' in chip)
    host = function(root, 'show', 'originalSoftInputMode')
    check('Host retains non-adjust flags while requesting resize', 'SOFT_INPUT_MASK_ADJUST.inv()' in host and 'SOFT_INPUT_ADJUST_RESIZE' in host)
    close = function(host, 'closePage')
    check('Close conditionally restores owned window mode', 'window.attributes.softInputMode == resizedSoftInputMode' in close and 'window.setSoftInputMode(originalSoftInputMode)' in close)
    scaffold = (PRODUCT/'SettingsScaffold.kt').read_text()
    check('Fixed title stops indefinite Miuix drag consumption', 'scrollBehavior.state.heightOffsetLimit = 0f' in scaffold and 'scrollBehavior.state.heightOffset = 0f' in scaffold)
    check('Content has actual unobscured constraints', 'PageViewportPolicy.measure(' in scaffold and '.padding(top = contentTop, bottom = contentBottom).clipToBounds()' in scaffold and 'content(PaddingValues())' in scaffold)
    check('Action column is height limited and independently scrollable', 'geometry.actionLimit.toDp()' in scaffold and '.verticalScroll(rememberScrollState())' in scaffold)
    actions = function((UI/'SettingsFloatingActions.kt').read_text(), 'SettingsFloatingActions')
    button = function((UI/'SettingsComponents.kt').read_text(), 'SettingsActionButton')
    check('Floating action labels use an explicit centered button box', 'contentAlignment = Alignment.Center' in actions and 'Box(' in actions and '.heightIn(min = 48.dp)' in actions and actions.index('Box(') < actions.index('Text('))
    check('Floating action callbacks and disabled state remain on the button surface', '.settingsClick(enabled = action.enabled, onClick = action.onClick)' in actions and 'if (action.enabled) 1f else 0.42f' in actions)
    check('Regular action labels use the same centered button geometry', 'contentAlignment = Alignment.Center' in button and 'Box(' in button and '.heightIn(min = 48.dp)' in button and button.index('Box(') < button.index('Text('))
    home = (UI/'SettingsHome.kt').read_text()
    check('Home search gap remains compact', 'calculateTopPadding() + 2.dp' in home and 'padding(horizontal = 12.dp, vertical = 6.dp)' in home)
    for source, names in ((root, ('InputHintMiuixPage','SnsAntiRecallMiuixPage')),
                          (sections, ('AntiRecallMiuixPage','QQMusicOrderMainPage','SwipeQuoteMiuixPage','ScheduledTaskMainPage','ScheduledTaskEditorPage')),
                          (pages, ('ContactPickerPage','FavoritePickerPage','ScriptPluginManagerPage'))):
        for name in names:
            body = function(source, name)
            check(name + ' explicit back without bottom return', 'onBack = onBack' in body and 'BottomActionBar(' not in body and 'bottomBar =' not in body)
    print(f'Yoo focused static UI contracts PASS: {len(checks)} checks; Android rendering/gesture/IME runtime not executed.')
    for label in checks: print('PASS ' + label)

if __name__ == '__main__': main()
