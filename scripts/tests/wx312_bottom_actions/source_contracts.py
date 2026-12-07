"""Focused Compose wiring contracts; this file does not render Android UI."""
from pathlib import Path
import json
import re


def mask(text):
    pattern = r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|/\*[\s\S]*?\*/|//[^\n]*'
    return re.sub(pattern, lambda match: ' ' * len(match.group()), text)


def function(text, name):
    clean = mask(text)
    matches = list(re.finditer(r'\bfun\s+' + re.escape(name) + r'\s*\(', clean))
    if len(matches) != 1:
        raise AssertionError(f'Expected one function {name}; found {len(matches)}')
    start = clean.index('(', matches[0].start())
    depth, end = 1, start + 1
    while depth:
        depth += (clean[end] == '(') - (clean[end] == ')')
        end += 1
    opening = clean.index('{', end)
    depth, end = 1, opening + 1
    while depth:
        depth += (clean[end] == '{') - (clean[end] == '}')
        end += 1
    return text[matches[0].start():end]


def floating_slots(text):
    clean = mask(text)
    for match in re.finditer(r'\bfloatingActions\s*=\s*\{', clean):
        opening = clean.index('{', match.start())
        depth, end = 1, opening + 1
        while depth:
            depth += (clean[end] == '{') - (clean[end] == '}')
            end += 1
        yield text[opening:end], text[:match.start()].count('\n') + 1


def run(root: Path):
    ui = root / 'app/src/main/java/dev/yoo/ui'
    scaffold = (ui / 'SettingsScaffold.kt').read_text(encoding='utf-8')
    renderer = function((ui / 'SettingsFloatingActions.kt').read_text(encoding='utf-8'), 'SettingsFloatingActions')
    adapter = function((ui / 'miuix/YooPageActions.kt').read_text(encoding='utf-8'), 'PageActionColumn')
    policy = (ui / 'PageActionPolicy.kt').read_text(encoding='utf-8')
    pages = (ui / 'miuix/MiuixSettingsPagePages.kt').read_text(encoding='utf-8')
    legacy = function(pages, 'BottomActionBar')
    checks = []

    def check(label, condition):
        if not condition:
            raise AssertionError(label)
        checks.append(label)

    footer = scaffold.split('if (hasActions) {', 1)[1]
    check('only existing action slots create a footer; pages without slots stay without one',
          'val useLegacy = floatingActions == null && bottomBar != null' in scaffold
          and 'val hasActions = floatingActions != null || useLegacy' in scaffold
          and 'floatingActions: @Composable (() -> Unit)? = null' in scaffold)
    check('one full-width bottom-center footer hosts only supplied action slots',
          'Modifier.fillMaxWidth().align(Alignment.BottomCenter)' in footer
          and 'if (floatingActions != null) floatingActions()' in footer
          and 'bottomBar(backdrop)' in footer)
    check('no right-hand, lifted or independently scrolling action column remains',
          all(token not in mask(scaffold + renderer) for token in
              ('Alignment.BottomEnd', 'floatingLift', 'verticalScroll(', 'horizontalScroll(', 'Column(', 'FlowRow('))
          and 'desiredLift = 0' in scaffold)
    check('footer height is measured after full-width layout and constrained to available window',
          '.onSizeChanged { actionHeight = it.height }' in footer
          and 'geometry.actionLimit.toDp()' in footer and '.heightIn(max = availableHeight)' in footer
          and 'height = constraints.maxHeight' in scaffold and 'actions = actionHeight' in scaffold)
    check('real measured footer reservation constrains the scrolling viewport',
          'PageViewportPolicy.measure(' in scaffold and 'geometry.contentBottom.toDp()' in scaffold
          and '.padding(top = contentTop, bottom = contentBottom).clipToBounds()' in scaffold
          and 'content(PaddingValues())' in scaffold)
    check('navigation and IME obstructions are unioned once with existing resource fallback',
          'WindowInsets.navigationBars.union(WindowInsets.ime)' in scaffold
          and '.union(WindowInsets(bottom = with(density) { (navigationInset + navigationGap).roundToPx() }))' in scaffold
          and '.windowInsetsPadding(safeBottomInsets.only(WindowInsetsSides.Bottom))' in scaffold
          and 'WindowInsets.ime.getBottom(density) == 0' in scaffold and '.imePadding()' not in scaffold)
    check('navigation spacing cannot give an empty footer a nonzero measured height',
          '.padding(bottom = navigationGap)' not in footer
          and '(navigationInset + navigationGap).roundToPx()' in scaffold)
    check('landscape side cutouts are excluded from actual row width',
          'WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)' in scaffold)
    check('existing header back and registration are retained without footer fallback injection',
          '.settingsClick(onClick = navigate)' in scaffold
          and 'val back: (() -> Unit)? = onBack ?: inheritedBack' in scaffold
          and 'RegisterSettingsBackHandler(onBack)' in scaffold
          and 'RegisterSettingsBackHandler' not in adapter
          and 'LocalSettingsFooterBack' not in scaffold + adapter
          and 'fallbackBack' not in policy + adapter
          and 'PageAction(' not in footer)
    check('one two and three existing buttons share one equal-width horizontal row',
          len(re.findall(r'\bRow\(', mask(renderer))) == 1
          and 'Modifier.fillMaxWidth()' in renderer and 'Modifier.weight(1f)' in renderer
          and 'actions.forEachIndexed' in renderer and 'widthIn(' not in renderer
          and 'if (actions.isEmpty()) return' in renderer)
    check('narrow-screen long labels wrap and grow the measured equal-height row',
          '.height(IntrinsicSize.Min)' in renderer and '.fillMaxHeight()' in renderer
          and '.heightIn(min = 48.dp)' in renderer and 'softWrap = true' in renderer
          and all(token not in mask(renderer) for token in ('maxLines', 'TextOverflow.Ellipsis', 'requiredWidth')))
    check('every action surface keeps its exact callback and own disabled gate',
          '.settingsClick(enabled = action.enabled, onClick = action.onClick)' in renderer
          and 'if (action.enabled) 1f else 0.42f' in renderer and 'action.emphasized' in renderer)
    check('primary disabled state and optional action null guards survive the adapter',
          'enabled = primaryEnabled' in adapter
          and 'secondaryText != null && onSecondaryClick != null' in adapter
          and 'middleText != null && onMiddleClick != null' in adapter
          and 'PageActionPolicy.arrange(primary, secondary, middle)' in adapter)
    check('former floating action policy preserves the baseline visible set and order',
          'listOfNotNull(secondary, middle, primary).filter { it.text.isNotBlank() && it.text != "返回" }' in policy)
    check('already-horizontal legacy bars retain original controls including primary return',
          'RegisterSettingsBackHandler(backAction)' in legacy and 'Row(' in mask(legacy)
          and len(re.findall(r'\bBottomBarButton\(', mask(legacy))) == 3
          and 'PageActionColumn(' not in mask(legacy)
          and all(f'text = {name}Text' in legacy and f'onClick = on{name.title()}Click' in legacy
                  for name in ('primary', 'secondary', 'middle'))
          and 'secondaryText != null && onSecondaryClick != null' in legacy
          and 'middleText != null && onMiddleClick != null' in legacy)

    baseline = json.loads((Path(__file__).parent / 'baseline_floating_slots.json').read_text(encoding='utf-8'))
    floating = []
    actual_slots = {}
    action_calls = 0
    for path in ui.rglob('*.kt'):
        text = path.read_text(encoding='utf-8')
        action_calls += len(re.findall(r'\bPageActionColumn\(', mask(text)))
        slots = list(floating_slots(text))
        if slots:
            actual_slots[path.relative_to(root).as_posix()] = [body for body, _ in slots]
        for body, line in slots:
            check(f'{path.name} floating slot delegates to the horizontal renderer', 'PageActionColumn(' in mask(body))
            floating.append((path.relative_to(ui).as_posix(), line))
    check('exactly the seven pre-existing floating page call sites are covered', len(floating) == 7)
    check('all PageActionColumn callers remain within the seven original slots', action_calls == len(floating) + 1)
    check(f'original constructors callbacks and visibility match baseline {baseline["baseline"][:8]} exactly',
          actual_slots == baseline['slots'])
    expected_pages = {
        'miuix/MiuixSettingsPage.kt': ('InputHintMiuixPage',),
        'miuix/MiuixSettingsPagePages.kt': ('ScriptPluginManagerPage', 'ContactPickerPage', 'FavoritePickerPage'),
        'miuix/MiuixSettingsPageSections.kt': ('ScheduledTaskEditorPage', 'AntiRecallMiuixPage'),
        'miuix/YooLocalPluginPage.kt': ('YooLocalPluginEditor',),
    }
    for relative, names in expected_pages.items():
        text = (ui / relative).read_text(encoding='utf-8')
        for name in names:
            check(f'{name} keeps its one original floating slot', len(list(floating_slots(function(text, name)))) == 1)
    local = function((ui / 'miuix/YooLocalPluginPage.kt').read_text(encoding='utf-8'), 'YooLocalPluginEditor')
    check('local editor retains its snapshot visibility gate, disabled save and original back',
          'onBack = ::requestBack' in local and 'if (snapshot != null) PageActionColumn(' in local
          and 'primaryEnabled = !saving && text != snapshot?.text' in local
          and 'onPrimaryClick = ::saveSource' in local)
    print(f'WX312 footer source contracts PASS: checks={len(checks)}; floating-page-sites={len(floating)}; Android/Compose rendering=not executed', flush=True)
    return {'checks': len(checks), 'floating_sites': floating}
