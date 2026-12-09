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

def calls(text, name):
    """Return balanced real call argument/body spans, ignoring strings/comments."""
    clean = mask(text)
    result = []
    for match in re.finditer(r'\b' + re.escape(name) + r'\s*\(', clean):
        start = clean.index('(', match.start())
        depth, end = 1, start + 1
        while end < len(clean) and depth:
            if clean[end] == '(': depth += 1
            elif clean[end] == ')': depth -= 1
            end += 1
        if depth: raise AssertionError(('unbalanced call', name))
        args_end = end
        while end < len(clean) and clean[end].isspace(): end += 1
        if end < len(clean) and clean[end] == '{':
            depth, pos = 1, end + 1
            while pos < len(clean) and depth:
                if clean[pos] == '{': depth += 1
                elif clean[pos] == '}': depth -= 1
                pos += 1
            if depth: raise AssertionError(('unbalanced lambda', name))
            end = pos
        else:
            end = args_end
        result.append((text[start + 1:args_end - 1], text[args_end:end], end - match.start()))
    return result

def compact_code(text):
    return re.sub(r'\s+', '', mask(text))

def row_around_hint(text):
    rows = [node for node in calls(text, 'Row') if 'InteractionHint(' in mask(node[1])]
    if not rows: raise AssertionError('Missing actual title/hint Row')
    return min(rows, key=lambda node: node[2])

def main():
    checks = []
    def check(label, condition):
        if not condition: raise AssertionError(label)
        checks.append(label)
    pages = (UI/'miuix/MiuixSettingsPagePages.kt').read_text(encoding='utf-8')
    sections = (UI/'miuix/MiuixSettingsPageSections.kt').read_text(encoding='utf-8')
    root = (UI/'miuix/MiuixSettingsPage.kt').read_text(encoding='utf-8')
    select = function(pages, 'SettingsStyledSelectRow')
    title_row = select[select.index('Column('):]
    check('SelectRow hint is inside title column before summary', title_row.index('InteractionHint()') < title_row.index('if (summary.isNotBlank())'))
    check('SelectRow title does not push badge to far edge', 'Modifier.weight(1f, fill = false)' in title_row)
    action = function(pages, 'ActionRow')
    check('ActionRow delegates to the same title/hint row', 'SelectRow(title = title, summary = summary, onClick = onClick)' in action)
    search_result = function(root, 'FeatureSearchResultRow')
    custom_avatar = function(sections, 'CustomFriendAvatarRow')
    group_row = function(sections, 'FeatureGroupRow')
    feature_row = function(sections, 'FeatureRow')
    label_row = function(pages, 'MessageBlockLabelListCard')
    market_row = function(sections, 'PluginMarketListRow')
    info_row = pages.split('internal fun InfoRow(\n', 1)[1].split(
        '\n@Composable\ninternal fun XiaozhiMcpStatusRow', 1)[0]
    hint_placements = (
        ('FeatureSearchResultRow', search_result, 'result.provider.title()', 'InteractionHint()', 'text = result.summary'),
        ('CustomFriendAvatarRow', custom_avatar, 'option.label', 'InteractionHint()', '点击更换或恢复微信头像'),
        ('FeatureGroupRow', group_row, 'group.title', 'InteractionHint()', 'group.providers.size'),
        ('FeatureRow', feature_row, 'provider.title()', 'InteractionHint()', 'provider.subtitle()'),
        ('MessageBlockLabelListCard', label_row, 'label.name', 'InteractionHint()', 'label.contactIds.size'),
        ('InfoRow', info_row, 'text = label', 'InteractionHint()', 'text = value'),
        ('PluginMarketListRow', market_row, 'plugin.name', 'InteractionHint()', 'buildString'),
    )
    check('Every single-tap hint follows the primary title and precedes its summary/value',
          all(body.index(title) < body.index(hint) < body.index(summary)
              for _, body, title, hint, summary in hint_placements))
    path_row = function(pages, 'PathSwitchRow')
    check('Path badge remains directly after its title',
          path_row.index('Text(title') < path_row.index('InteractionHint("路径")') < path_row.index('if (summary.isNotBlank())'))
    click_tag = function(pages, 'ClickHintTag')
    check('Legacy click-tag wrapper delegates to shared hint component', 'InteractionHint()' in click_tag and 'text = "单击"' not in click_tag)
    member_title = (ROOT/'app/src/main/java/dev/yoo/ui/miuix/MemberTitleMiuixDialog.kt').read_text(encoding='utf-8')
    member_color_row = member_title.split('text = label,',1)[1].split('Text(\n                        text = "${summary}',1)[0]
    check('Member-title color hint remains after the title and uses shared hint component',
          'dev.yoo.ui.InteractionHint()' in member_color_row and member_color_row.index('dev.yoo.ui.InteractionHint()') < len(member_color_row))
    qq = function(sections, 'QQMusicOrderMainPage')
    plugin = function(pages, 'ScriptPluginSettingsContent')
    check('QQ point-song switch keeps the requested type-76 explanation',
          'KEY_USE_MUSIC_VIDEO_CARD' in qq and 'type=76' in qq
          and '开启后使用 type=76切歌模式' in qq)
    qq_provider = (ROOT/'app/src/main/java/dev/yoo/feature/music/QQMusicOrderSettingsProvider.kt').read_text(encoding='utf-8')
    check('QQ point-song subtitle no longer describes switching between card formats',
          '搜索 QQ 音乐并发送卡片或歌曲语音' in qq_provider
          and '可同时发送并切换' not in qq_provider)
    check('QQ chat picker uses standardized ActionRow typography and original callback', '允许他人点歌的聊天' in qq and 'onPickTalkers' in qq and 'SettingsActionRow(' in qq)
    check('Plugin management entry uses standardized settings-row typography', 'SettingsActionRow("本地插件管理"' in plugin)
    check('QQ trigger/singer/AppID fields use unified settings typography and gray surface',
          qq.count('useSettingsRowTypography = true') == 3 and qq.count('useSecondaryVariantSurface = true') == 3)
    check('QQ AppID field keeps empty-value behavior and displays the built-in default as hint',
          'mutableStateOf(sp.getString(QQMusicOrderSettings.KEY_APP_ID, "").orEmpty())' in qq
          and 'title = "AppID"' in qq and 'placeholder = QQMusicOrderSettings.DEFAULT_APP_ID' in qq
          and 'KEY_APP_ID, it).commit()' in qq)
    field = function(pages, 'InputRow')
    check('Focused inputs react to keyboard height', 'LaunchedEffect(focused, imeBottom)' in field and 'if (focused)' in field and 'WindowInsets.ime.getBottom' in field)
    check('Relocation follows layout without stealing focus', 'withFrameNanos' in field and 'bringIntoViewRequester.bringIntoView()' in field and 'requestFocus' not in field)
    check('Relocation attaches to whole field row', '.bringIntoViewRequester(bringIntoViewRequester)' in field and '.onFocusChanged { focused = it.isFocused }' in field)
    popup = function(pages, 'PopupChoiceRow')
    components = (UI/'SettingsComponents.kt').read_text(encoding='utf-8')
    row_title = function(components, 'SettingsRowTitle')
    row_summary = function(components, 'FeatureSummaryText')
    check('Task dropdown row sizes match the unchanged home 15/12sp title and summary',
          'fontSize = 15.sp' in row_title and 'fontSize = 12.sp' in row_summary
          and 'headline1 = textStyles.headline1.copy(fontSize = 15.sp)' in popup
          and 'body2 = textStyles.body2.copy(fontSize = 12.sp)' in popup)
    check('Dropdown typography opt-in preserves default styling elsewhere',
          'useSettingsRowTypography: Boolean = false' in popup
          and 'if (useSettingsRowTypography)' in popup
          and 'colors = MiuixTheme.colorScheme' in popup and 'content = dropdown' in popup
          and re.search(r'else\s*\{\s*dropdown\(\)\s*\}', popup) is not None)
    check('Dropdown still uses the original menu, selection, values and collapse behavior',
          popup.count('WindowDropdownMenu(') == 1 and 'options.indexOfFirst { it.value == currentValue }' in popup
          and 'text = option.label' in popup and 'selected = index == selectedIndex' in popup
          and 'onClick = { onValueChanged(option.value) }' in popup
          and 'enabled = enabled' in popup and 'collapseOnSelection = true' in popup
          and 'fontWeight =' not in popup and 'insideMargin =' not in popup)
    editor = function(sections, 'ScheduledTaskEditorPage')
    check('Task editor target, channel and repeat selectors opt into home row sizes',
          all(re.search(r'currentValue\s*=\s*' + re.escape(value) +
                        r',\s*useSettingsRowTypography\s*=\s*true', editor)
              for value in ('task.targetType.toString()', 'task.sendChannel.toString()', 'task.repeatType.toString()')))
    chat_rows = function(sections, 'ScheduledTaskChatContentRows')
    check('Only task editor opts shared chat content selectors into home row sizes',
          'useSettingsRowTypography: Boolean = false' in chat_rows
          and 'useSettingsRowTypography = useSettingsRowTypography' in chat_rows
          and 'massSendOnly = task.sendChannel == ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL,\n                            useSettingsRowTypography = true' in editor)
    moments_rows = function(sections, 'ScheduledTaskMomentsContentRows')
    check('Task Moments-form selector uses the same opt-in without replacing its callback',
          'options = scheduledTaskMomentsTypeChoices()' in moments_rows
          and 'useSettingsRowTypography = true' in moments_rows
          and 'onValueChanged = { value ->' in moments_rows and 'onTaskChange(withScheduledTaskMomentsItems(' in moments_rows)
    toolbar = function(pages, 'ScriptPluginSelectionToolbar')
    check('Both selection buttons use compact component', toolbar.count('CompactSelectionAction(') == 2)
    check('Selection callbacks and enabled state preserved', 'onClick = onSelectAll' in toolbar and 'onClick = onInvert' in toolbar and toolbar.count('enabled = enabled') == 2)
    chip = (UI/'CompactSelectionAction.kt').read_text(encoding='utf-8')
    check('Compact visuals retain accessible hit size and configurable chip height',
          'minWidth = 48.dp, minHeight = 48.dp' in chip and 'visualMinHeight: Dp = 28.dp' in chip
          and 'heightIn(min = visualMinHeight)' in chip and 'fontSize = 12.sp' in chip)
    check('Plugin manager selection chips visually match text while preserving accessible touch bounds',
          toolbar.count('visualMinHeight = 24.dp') == 2 and 'vertical = 8.dp' in toolbar
          and 'sizeIn(minWidth = 48.dp, minHeight = 48.dp)' in chip)
    manager = function(pages, 'ScriptPluginManagerPage')
    check('Plugin manager search reuses the home field and original query/placeholder',
          'HomeSearchField(' in manager and 'placeholder = "搜索本地插件"' in manager
          and 'onQueryChange = { query = it }' in manager and 'SearchBarSurface(' not in manager)
    plugin_home = function(pages, 'ScriptPluginSettingsContent')
    plugin_row = function(pages, 'ScriptPluginRow')
    manager_row = function(pages, 'ScriptPluginManagerRow')
    check('Local plugin settings entry and feature row use unified 15/12sp typography',
          'SettingsActionRow("本地插件管理"' in plugin_home and 'fontSize = 15.sp' in plugin_row
          and 'fontSize = 12.sp' in plugin_row and 'maxLines = 2' in plugin_row)
    check('Manager selection pills align visually with the no-selection label and retain a 48dp target',
          'fontSize = 12.sp' in chip and 'visualMinHeight = 24.dp' in toolbar
          and '.sizeIn(minWidth = 48.dp, minHeight = 48.dp)' in chip)
    check('Plugin manager rows are denser but preserve selection, action, drag controls and metadata',
          '.padding(horizontal = 14.dp, vertical = 8.dp)' in manager_row
          and '.clickable { onSelectedChange(!selected) }' in manager_row
          and 'contentDescription = "管理插件"' in manager_row and 'detectDragGesturesAfterLongPress' in manager_row
          and 'plugin.id' in manager_row and 'plugin.author' in manager_row)
    path_switch = function(pages, 'PathSwitchRow')
    click_tag_wrapper = function(pages, 'ClickHintTag')
    member_title = (ROOT/'app/src/main/java/dev/yoo/ui/miuix/MemberTitleMiuixDialog.kt').read_text(encoding='utf-8')
    member_hint = member_title.split('text = label,',1)[1].split('Text(\n                        text = "${summary}',1)[0]
    check('Path and single-click badges all use the same shared chip style',
          'InteractionHint("路径")' in path_switch and 'InteractionHint()' in click_tag_wrapper
          and 'text = "单击"' not in click_tag_wrapper and 'dev.yoo.ui.InteractionHint()' in member_hint
          and 'text = "单击"' not in member_title)
    host = function(root, 'show', 'originalSoftInputMode')
    check('Host retains non-adjust flags while requesting resize', 'SOFT_INPUT_MASK_ADJUST.inv()' in host and 'SOFT_INPUT_ADJUST_RESIZE' in host)
    close = function(host, 'closePage')
    check('Close conditionally restores owned window mode', 'window.attributes.softInputMode == resizedSoftInputMode' in close and 'window.setSoftInputMode(originalSoftInputMode)' in close)
    scaffold = (PRODUCT/'SettingsScaffold.kt').read_text(encoding='utf-8')
    check('Fixed title stops indefinite Miuix drag consumption', 'scrollBehavior.state.heightOffsetLimit = 0f' in scaffold and 'scrollBehavior.state.heightOffset = 0f' in scaffold)
    check('Content has actual unobscured constraints', 'PageViewportPolicy.measure(' in scaffold and '.padding(top = contentTop, bottom = contentBottom).clipToBounds()' in scaffold and 'content(PaddingValues())' in scaffold)
    check('Existing action row spans the bottom and reserves its measured bounded height',
          'geometry.actionLimit.toDp()' in scaffold
          and 'Modifier.fillMaxWidth().align(Alignment.BottomCenter)' in scaffold
          and '.heightIn(max = availableHeight).onSizeChanged { actionHeight = it.height }' in scaffold
          and 'actions = actionHeight' in scaffold and 'desiredLift = 0' in scaffold)
    actions = function((UI/'SettingsFloatingActions.kt').read_text(encoding='utf-8'), 'SettingsFloatingActions')
    button = function((UI/'SettingsComponents.kt').read_text(encoding='utf-8'), 'SettingsActionButton')
    check('Floating action labels use an explicit centered button box', 'contentAlignment = Alignment.Center' in actions and 'Box(' in actions and '.heightIn(min = 48.dp)' in actions and actions.index('Box(') < actions.index('Text('))
    check('Floating action callbacks and disabled state remain on the button surface', '.settingsClick(enabled = action.enabled, onClick = action.onClick)' in actions and 'if (action.enabled) 1f else 0.42f' in actions)
    check('Regular action labels use the same centered button geometry', 'contentAlignment = Alignment.Center' in button and 'Box(' in button and '.heightIn(min = 48.dp)' in button and button.index('Box(') < button.index('Text('))
    home = (UI/'SettingsHome.kt').read_text(encoding='utf-8')
    check('Home search gap remains compact', 'calculateTopPadding() + 2.dp' in home and 'padding(horizontal = 12.dp, vertical = 6.dp)' in home)
    home_search = function(home, 'HomeSearchField')
    check('Reusable home search field keeps its icon, rounded gray surface, single-line field, and clear action',
          'HomeSearchIcon()' in home_search and 'RoundedCornerShape(18.dp)' in home_search
          and 'secondaryVariant' in home_search and 'singleLine = true' in home_search and '清除' in home_search)
    contact_picker = function(pages, 'ContactPickerPage')
    qq_route = function(sections, 'QQMusicOrderMiuixPage')
    check('Only QQ allowed-chat route uses its existing home search opt-in',
          'useHomeSearchStyle = true' in qq_route and qq_route.count('useHomeSearchStyle = true') == 1
          and 'useHomeSearchStyle: Boolean = false' in pages)
    check('QQ picker retains its copy, query callback, and focus/IME relocation with home search surface',
          'HomeSearchField(' in contact_picker and 'placeholder = searchSummary' in contact_picker
          and '昵称 / 群聊备注 / wxid' in contact_picker and 'onQueryChange = { query = it }' in contact_picker
          and 'homeSearchBringIntoViewRequester.bringIntoView()' in contact_picker
          and 'fieldModifier = Modifier.onFocusChanged' in contact_picker)
    scheduled_route = function(sections, 'ScheduledTaskMiuixPage')
    favorite_request = pages.split('internal data class FavoritePickerRequest(', 1)[1].split('internal enum class FavoritePickerFilter', 1)[0]
    favorite_picker = function(pages, 'FavoritePickerPage')
    check('Scheduled task contact and favorite pickers opt into home-style search without changing other defaults',
          'title = if (official) "选择原生群发好友" else "选择发送对象"' in scheduled_route
          and 'enableLabels = true' in scheduled_route and 'useHomeSearchStyle = true' in scheduled_route
          and scheduled_route.count('useHomeSearchStyle = true') == 2
          and 'useHomeSearchStyle: Boolean = false' in favorite_request)
    check('Scheduled favorite picker keeps its search copy, query/filter/selection logic and IME visibility',
          'if (request.useHomeSearchStyle)' in favorite_picker and 'placeholder = "标题 / 来源 / 标签"' in favorite_picker
          and 'onQueryChange = { query = it }' in favorite_picker
          and 'homeSearchBringIntoViewRequester.bringIntoView()' in favorite_picker
          and 'FavoritePickerFilterRow(selected = filter' in favorite_picker
          and 'item.displayTitle().lowercase(Locale.US).contains(lower)' in favorite_picker
          and 'item.displaySummary().lowercase(Locale.US).contains(lower)' in favorite_picker
          and 'item.tags.any { it.lowercase(Locale.US).contains(lower) }' in favorite_picker
          and 'selectedIds.contains(id)' in favorite_picker)
    settings_action = function(pages, 'SettingsActionRow')
    check('QQ standardized action row shares click hint and 15/12sp row typography',
          'SettingsStyledSelectRow(title, summary, useSettingsRowTypography = true' in settings_action
          and 'InteractionHint()' in select and 'SettingsRowTitle(title' in select and 'FeatureSummaryText(summary)' in select)
    # Check the real Composable wiring; these are static contracts, not touch tests.
    home_row = function(components, 'HomeFeatureRow')
    switch_row = function(components, 'SettingsSwitchRow')
    switch = function(components, 'SettingsSwitch')
    for name, body, minimum in (('HomeFeatureRow', home_row, 58), ('SettingsSwitchRow', switch_row, 54)):
        row_args, _, _ = calls(body, 'Row')[0]
        check(name + ' parent has no toggle or merged switch semantics',
              all(token not in mask(body) for token in ('settingsToggleable(', 'toggleable(', 'mergeDescendants', 'SettingsToggleVisual('))
              and len(calls(body, 'SettingsSwitch')) == 1
              and compact_code(calls(body, 'SettingsSwitch')[0][0]) == 'checked,title,enabled,onCheckedChange')
        check(name + ' uses compact height without padding outside the 48dp switch',
              'heightIn(min=' + str(minimum) + '.dp)' in compact_code(row_args)
              and not re.search(r'\b(?:vertical|top|bottom)\s*=', mask(row_args)))
    check('Home keeps only the optional original left detail callback',
          '.then(if (onOpen != null) Modifier.settingsClick(enabled, onOpen) else Modifier)' in home_row
          and home_row.count('settingsClick(') == 1 and 'onCheckedChange(' not in mask(home_row))
    check('Both switch title columns alone retain 9dp vertical spacing',
          all('top=9.dp,bottom=9.dp' in compact_code(calls(body, 'Column')[0][0]) for body in (home_row, switch_row)))
    check('Independent switch preserves width52 height48, state/title semantics and original callback',
          'size(width=52.dp,height=48.dp)' in compact_code(switch)
          and 'contentDescription = title' in switch and 'stateDescription = if (checked)' in switch
          and '.settingsToggleable(checked,enabled,onCheckedChange)' in compact_code(switch)
          and len(calls(switch, 'SettingsToggleVisual')) == 1)
    check('Switch role and visual44x26 remain on the independent accessible control',
          'enabled = enabled, role = Role.Switch, onValueChange = onValueChange' in components
          and 'Canvas(Modifier.size(44.dp, 26.dp).clearAndSetSemantics {})' in components
          and compact_code(components).count('.settingsToggleable(checked,enabled,onCheckedChange)') == 1)
    variable = function(pages, 'VariableInputRow')
    check('Only input row outer spacing shrinks to 12dp with original field behavior',
          '.padding(horizontal=16.dp,vertical=12.dp)' in compact_code(calls(field, 'Column')[0][0])
          and 'value = value' in field and 'onValueChange = onValueChange' in field
          and 'minLines = minLines' in field and 'placeholder.isNotEmpty()' in field)
    check('Variable input uses 12dp outer spacing and preserves token insertion and value callbacks',
          '.padding(horizontal=contentHorizontalPadding,vertical=12.dp)' in compact_code(calls(variable, 'Column')[0][0])
          and 'fieldValue.insertToken(token)' in variable and 'onValueChange(next.text)' in variable
          and 'onValueChange(it.text)' in variable and 'minLines = minLines' in variable)
    surface = function(pages, 'SettingsTextFieldSurface')
    check('Field surface, default inner spacing and requested minimum height remain unchanged',
          '.heightIn(min=minimumFieldHeight?:0.dp)' in compact_code(surface)
          and '.padding(horizontal=12.dp,vertical=10.dp)' in compact_code(calls(surface, 'Box')[0][0]))
    hint = function(components, 'InteractionHint')
    check('Home reference hint owns the single 8dp leading gap with unchanged 10sp typography',
          'Modifier.padding(start = 8.dp)' in hint and 'fontSize = 10.sp' in hint)
    for name, body in (('HomeFeatureRow', home_row), ('SettingsStyledSelectRow', select), ('PathSwitchRow', path_row), ('InfoRow', info_row)):
        args, content, _ = row_around_hint(body)
        check(name + ' title hint is centered without an additional gap or far-edge layout',
              'verticalAlignment=Alignment.CenterVertically' in compact_code(args)
              and 'horizontalArrangement' not in mask(args)
              and not calls(content, 'Spacer') and 'weight(1f,fill=false)' in compact_code(content))
    home_plugin = home.split('pluginMatches.forEachIndexed', 1)[1].split('if (index < pluginMatches.lastIndex)', 1)[0]
    check('Home plugin management hint follows its title without changing plugin row spacing',
          'weight(1f,fill=false)' in compact_code(home_plugin)
          and '.padding(horizontal=18.dp,vertical=12.dp)' in compact_code(home_plugin)
          and 'settingsClick(onClick=onOpenPluginManager)' in compact_code(home_plugin))
    check('Excluded select/info/color rows retain original outer spacing and no added minimum',
          '.padding(horizontal=18.dp,vertical=16.dp)' in compact_code(calls(select, 'Row')[0][0])
          and 'heightIn(' not in mask(select) and 'heightIn(' not in mask(info_row)
          and compact_code(info_row).count('.padding(horizontal=16.dp,vertical=15.dp)') == 2
          and '.padding(horizontal=16.dp,vertical=14.dp)' in compact_code(calls(function(pages, 'ColorPickerRow'), 'Column')[0][0]))
    popup_option = function(pages, 'PopupOptionRow')
    check('Excluded selection menus keep original inside margins and option wiring',
          all('insideMargin' not in mask(body) for body in (popup, popup_option))
          and 'options.getOrNull(index)?.let { onValueChanged(it.value) }' in popup_option
          and 'collapseOnSelection = true' in popup_option)
    check('Excluded contact and favorite rows preserve 14dp spacing and selection/preview callbacks',
          '.padding(horizontal=16.dp,vertical=14.dp)' in compact_code(calls(function(pages, 'ContactRow'), 'Row')[0][0])
          and '.padding(horizontal=16.dp,vertical=14.dp)' in compact_code(calls(function(pages, 'FavoriteListCard'), 'Row')[0][0])
          and 'FavoriteMediaThumbnail(item = item, onPreview = onPreview)' in function(pages, 'FavoriteListCard')
          and 'SelectionMark(selected = selected, multiSelect = multiSelect)' in function(pages, 'ContactRow'))
    check('Excluded plugin/path/command rows retain original spacing and independent actions',
          'top=8.dp,bottom=8.dp' in compact_code(calls(plugin_row, 'Row')[0][0])
          and 'top=11.dp,bottom=11.dp' in compact_code(calls(path_row, 'Column')[0][0])
          and '.padding(horizontal=16.dp,vertical=14.dp)' in compact_code(calls(function(pages, 'ScriptPluginManagerCommandRow'), 'Row')[0][0])
          and 'settingsClick(onClick = onInfoClick)' in path_row
          and all(token in plugin_row for token in ('onOpenSettings', 'onOpenManager', 'SettingsSwitch(checked, title')))
    for source, names in ((root, ('InputHintMiuixPage','SnsAntiRecallMiuixPage')),
                          (sections, ('AntiRecallMiuixPage','QQMusicOrderMainPage','SwipeQuoteMiuixPage','ScheduledTaskMainPage','ScheduledTaskEditorPage')),
                          (pages, ('ContactPickerPage','FavoritePickerPage','ScriptPluginManagerPage'))):
        for name in names:
            body = function(source, name)
            check(name + ' explicit back without bottom return', 'onBack = onBack' in body and 'BottomActionBar(' not in body and 'bottomBar =' not in body)
    print(f'Yoo focused static UI contracts PASS: {len(checks)} checks; Android rendering/gesture/IME runtime not executed.')
    for label in checks: print('PASS ' + label)

if __name__ == '__main__': main()
