#!/usr/bin/env python3
"""Check the current native settings-topbar source contracts (stdlib only).

Usage: python3 scripts/verify_yoo_modern_settings_entry.py [--root CHECKOUT]
The historical filename is retained for callers. Reads the five production
sources below; ignores comments and scopes checks to token-balanced bodies.
This static source guard does NOT compile code, query DexKit, inspect an APK,
run ART/Xposed or verify a device UI. It cannot prove native rendering, position,
SHOW_AS_ACTION_ALWAYS, lifecycle timing or coexistence on an actual device.
"""
import argparse
import hashlib
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FILES = {
    'finder': 'app/src/main/java/dev/yoo/dexkit/SettingsDexFinder.java',
    'injector': 'app/src/main/java/dev/yoo/hooks/api/ui/SettingsInjector.java',
    'feature': 'app/src/main/java/dev/yoo/hooks/items/settings/SettingsFeature.kt',
    'topbar': 'app/src/main/java/dev/yoo/hooks/api/ui/SettingsTopBarEntry.java',
    'settings_ui': 'app/src/main/java/dev/yoo/ui/SettingsUI.kt',
}
CORE_FIELDS = ('mainSettingsUIClass',)
PLUS_FIELDS = (
    'plusSubMenuHelperClass', 'plusSubMenuAdapterMethod', 'plusSubMenuOnItemClickMethod',
)
REMOVED_LIST_NAMES = (
    'settingItemClassesProviderClass', 'baseSettingItemClass', 'settingLocationClass',
    'settingGroupMainClass', 'settingGroupAccountInfoClass', 'settingGroupPersonalInfoClass',
    'settingAdditionHeaderSearchClass', 'baseSettingPrefUIClass', 'baseSettingUIClass',
    'methodAccountInfoReturns1', 'methodAccountInfoSettingKey',
    'injectModernMethod2', 'ProxyBuilder', 'InvocationHandler', 'dexCacheDir',
    'modernLocationParentClass', 'modernLocationFrontClass', 'contextGetStringUnhook',
    'hookTitleStringResource', 'hookSuperImportUIComponents', 'newSettingLocation',
    'SETTING_ITEM_ID', 'YOO_SETTING_ITEM_NAME_RES_ID',
    'resolveSettingItemClassesProvider', 'resolveBaseSettingItem', 'resolveSettingLocation',
    'resolveAccountInfoReturns1', 'resolveAccountInfoSettingKey',
)
LEGACY_NAMES = (
    'preferenceClass', 'iconPreferenceClass', 'methodSetKey', 'methodSetTitle',
    'methodGetKey', 'methodAddPref', 'settingsUIClass', 'PREF_CLASS', 'PREFS_KEY',
    'resolvePreferenceClass', 'resolveIconPreference', 'resolveSetKey',
    'resolveSetTitle', 'resolveGetKey', 'resolveAddPreference',
    'resolveSettingsActivity', 'injectLegacy',
)
# Literals are single tokens, so their braces/comment markers are not structure.
LEXER = re.compile(
    r'(?P<comment>//[^\n]*|/\*[\s\S]*?\*/)'
    r'|(?P<literal>"""[\s\S]*?"""|"(?:\\[\s\S]|[^"\\])*"'
    r"|'(?:\\[\s\S]|[^'\\])*')"
    r'|[A-Za-z_$][\w$]*|0[xX][0-9a-fA-F]+|\d+(?:\.\d+)?[fFlLdD]?'
    r'|==|!=|<=|>=|&&|\|\||->|::|[^\s]'
)


def require(condition, message):
    # Active under python -O as well.
    if not condition:
        raise ValueError(message)


def tokens(text):
    return tuple(match.group() for match in LEXER.finditer(text)
                 if match.lastgroup != 'comment')


class Scope:
    def __init__(self, values, label):
        self.values = values
        self.label = label

    def position(self, fragment):
        wanted = tokens(fragment)
        for index in range(len(self.values) - len(wanted) + 1):
            if self.values[index:index + len(wanted)] == wanted:
                return index
        raise ValueError(self.label + ': missing source contract: ' + fragment)

    def need(self, *fragments):
        for fragment in fragments:
            self.position(fragment)

    def forbid(self, *fragments):
        for fragment in fragments:
            wanted = tokens(fragment)
            require(not any(self.values[index:index + len(wanted)] == wanted
                            for index in range(len(self.values) - len(wanted) + 1)),
                    self.label + ': forbidden source contract: ' + fragment)

    def body(self, header):
        start = self.position(header) + len(tokens(header))
        require(start < len(self.values) and self.values[start] == '{',
                self.label + ': expected body after ' + header)
        depth = 1
        for end in range(start + 1, len(self.values)):
            if self.values[end] == '{':
                depth += 1
            elif self.values[end] == '}':
                depth -= 1
                if depth == 0:
                    return Scope(self.values[start + 1:end], self.label + ' / ' + header)
        raise ValueError(self.label + ': unbalanced body after ' + header)


def verify(sources):
    finder, injector, feature, topbar, settings_ui = (
        sources[key] for key in ('finder', 'injector', 'feature', 'topbar', 'settings_ui'))
    checks = []

    def check(name, run):
        try:
            run()
            checks.append({'name': name, 'status': 'PASS'})
        except ValueError as error:
            checks.append({'name': name, 'status': 'FAIL', 'error': str(error)})

    def entry_wiring():
        hook = injector.body('public void hookSettings()')
        hook.need('SettingsTopBarEntry.hook(dex.mainSettingsUIClass);', 'hookLauncherPlusMenu();')
        hook.forbid('hookLauncherUi();', 'hookLauncherPlusLongPress();')
        injector.need('public SettingsInjector(Context context, ClassLoader classLoader, SettingsDexFinder dex, SettingsEntrySettings entrySettings)')
        finder.need('public SettingsDexFinder(DexKitBridge dexKit, ClassLoader classLoader)',
                    'public SettingsDexFinder(DexKitBridge dexKit, ClassLoader classLoader, Context context)')
        finder.body('public void resolveAll()').need('resolveAll(true);')
        feature.body('override fun install(context: FeatureContext)').body(
            'DexInstallScheduler.runDexKitTask').need('installSettingsHook(context)')
        install = feature.body('private fun installSettingsHook(context: FeatureContext)')
        install.need('SettingsDexFinder(context.dexKitBridge(), context.hostClassLoader(), context.hostContext())',
                     'settingsDexFinder.resolveAll(true)',
                     'SettingsInjector(context.hostContext(), context.hostClassLoader(), settingsDexFinder, entrySettings)',
                     'injector.hookSettings()')
        require(install.position('settingsDexFinder.resolveAll(true)')
                < install.position('injector.hookSettings()'), 'resolve must precede hook installation')

    def old_paths_absent():
        for source in (finder, injector, topbar):
            source.forbid(*(REMOVED_LIST_NAMES + LEGACY_NAMES),
                          '"com.tencent.mm.plugin.setting.ui.setting.SettingsUI"',
                          '"com.tencent.mm.ui.base.preference.Preference"',
                          '"com.tencent.mm.ui.base.preference.IconPreference"',
                          '"SettingGroup_Main_Other_WxEnh"',
                          '"Repairer_Setting"', '"SettingLocation(parentGroup="',
                          '"superImportUIComponents"', '"onPreferenceTreeClick"',
                          '"getPreferenceScreen"', '"getString"')

    def recursive_native_resolution():
        hook = topbar.body('static void hook(Class<?> mainSettingsUIClass)')
        hook.need('!Activity.class.isAssignableFrom(mainSettingsUIClass)',
                  'requireConcreteVoid(KavaReflector.findMethodRecursive(mainSettingsUIClass, "onCreate", Bundle.class), "onCreate(Bundle)")',
                  'requireConcreteVoid(KavaReflector.findMethodRecursive(mainSettingsUIClass, "onResume"), "onResume()")',
                  'requireConcreteVoid(KavaReflector.findMethodRecursive(mainSettingsUIClass, "addTextOptionMenu", int.class, String.class, MenuItem.OnMenuItemClickListener.class), "addTextOptionMenu(int,String,MenuItem.OnMenuItemClickListener)")',
                  'createHook = hookLifecycle(mainSettingsUIClass, onCreate, addTextOptionMenu);',
                  'hookLifecycle(mainSettingsUIClass, onResume, addTextOptionMenu);')
        require(hook.position('Method addTextOptionMenu') < hook.position('createHook = hookLifecycle'),
                'all native methods must be resolved before installing hooks')
        topbar.body('private static Method requireConcreteVoid(Method method, String signature)').need(
            'method == null || method.getReturnType() != void.class',
            'KavaReflector.isStatic(method) || KavaReflector.isAbstract(method)',
            'throw new IllegalStateException', 'return method;')
        hook.body('catch (Throwable error)').need(
            'if (createHook != null) HookRegistry.get().unhook(createHook);', 'HLog.e(')

    def scoped_after_lifecycle():
        lifecycle = topbar.body('private static XC_MethodHook.Unhook hookLifecycle(Class<?> mainSettingsUIClass, Method lifecycle, Method addTextOptionMenu)')
        lifecycle.need('return HookRegistry.get().hook(lifecycle, new XC_MethodHook()')
        after = lifecycle.body('protected void afterHookedMethod(MethodHookParam param)')
        after.need('param.hasThrowable() || !mainSettingsUIClass.isInstance(param.thisObject)',
                   '!(param.thisObject instanceof Activity)',
                   'Activity activity = (Activity) param.thisObject;',
                   'if (activity.isFinishing() || activity.isDestroyed()) return;',
                   'addOrReplace(activity, addTextOptionMenu);',
                   'lifecycle.toGenericString()', 'addTextOptionMenu.toGenericString()', 'HLog.e(')
        require(after.position('param.hasThrowable()') < after.position('addOrReplace('),
                'failed lifecycle must not install a menu')
        require(after.position('activity.isFinishing()') < after.position('addOrReplace('),
                'dead Activity must not install a menu')
        lifecycle.forbid('beforeHookedMethod', 'param.setResult', 'param.setThrowable')

    def native_identity_and_callback():
        topbar.need('static final int MENU_ID = -1464350006;',
                    'static final String TITLE = "Wx-enh";')
        add = topbar.body('private static void addOrReplace(Activity activity, Method addTextOptionMenu) throws Exception')
        listener = add.body('MenuItem.OnMenuItemClickListener listener = item ->')
        require(listener.values == tokens('SettingsUI.show(activity); return true;'),
                'native click must exclusively call existing SettingsUI.show(Activity) and consume')
        add.need('KavaReflector.invokeOrThrow(addTextOptionMenu, activity, MENU_ID, TITLE, listener);')
        require(topbar.values.count('MENU_ID') == 2, 'menu identity must only be declared and passed to native API')
        require(topbar.values.count('invokeOrThrow') == 1, 'one native menu invocation path required')
        show = injector.body('private void showModuleSettingsPage(Context context)')
        require(show.values == tokens('SettingsUI.show(context);'), 'existing settings delegate changed')
        require(settings_ui.body('fun show(context: Context)').values == tokens('MiuixSettingsPage.show(context)'),
                'existing Miuix settings boundary must remain unchanged')

    def no_refresh_or_ui_workarounds():
        topbar.forbid('Thread', 'Handler', 'Looper', '.post(', '.postDelayed(', '.postOnAnimation(',
                      '"onPrepareOptionsMenu"', '"onCreateOptionsMenu"', 'invalidateOptionsMenu',
                      'getMenu', '"getMenu"', 'removeAllOptionMenu', 'removeOptionMenu',
                      'Menu', 'Toolbar', 'TextView', 'ViewGroup', 'WindowManager', 'startActivity',
                      'Proxy', 'XposedHelpers', 'XposedBridge', 'getDeclaredMethod', 'getMethod',
                      'Class.forName', '.invoke(', 'boolean installed', 'boolean hooked',
                      'HashSet', 'WeakHashMap', 'setResult', 'setThrowable',
                      '"com.tencent.mm.ui.ha"', '"com.tencent.mm.ui.fb"', '"com.tencent.mm.ui.gb"')
        require(topbar.values.count('hookLifecycle') == 3,
                'only create/resume calls and one lifecycle helper are allowed')

    def cache_inventory():
        for name, expected in (('CORE_CACHE_FIELDS', CORE_FIELDS), ('PLUS_CACHE_FIELDS', PLUS_FIELDS)):
            array = finder.body('private static final String[] ' + name + ' =')
            actual = tuple(json.loads(value) for value in array.values if value != ',')
            require(actual == expected, name + ': unexpected, missing or duplicate descriptor field')
        finder.body('private void resolveMissingTargets()').need(
            'mainSettingsUIClass = KavaReflector.loadClass("com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI", classLoader);')
        finder.body('private void resolveMissingTargets()').forbid('dexKit', 'findClass', 'findMethod')
        load = finder.body('private void loadAllCachedTargets()')
        save = finder.body('private void saveCache(boolean plusOnly)')
        core_save, plus_save = save.body('if (!plusOnly)'), save.body('if (plusOnly)')
        target = finder.body('private Object cachedTarget(String key)')
        for name in CORE_FIELDS + PLUS_FIELDS:
            is_method = name.endswith('Method')
            kind = 'Method' if is_method else 'Class'
            finder.need('public ' + ('Method' if is_method else 'Class<?>') + ' ' + name + ';')
            load.need(name + ' = load' + kind + '("' + name + '");')
            target.need('if ("' + name + '".equals(key)) return ' + name + ';')
            (core_save if name in CORE_FIELDS else plus_save).need(
                'put' + kind + '(editor, "' + name + '", ' + name + ');')

    def versioned_cache_reuse():
        finder.need('private static final String CACHE_SCHEMA_VERSION = "settings-topbar-v3";',
                    'this.runtimeCacheKey = WeChatVersionApi.buildCacheKey(context, classLoader);')
        load = finder.body('private boolean loadCache(boolean includePlusMenu)')
        for branch in ('if (!DexCacheIdentity.sameRuntime(savedKey, runtimeCacheKey))',
                       'catch (ClassCastException e)',
                       'if (!CACHE_SCHEMA_VERSION.equals(completedSchema))'):
            load.body(branch).need('resetCacheForRuntimeKey();', 'return false;')
        load.need('completedSchema = cachePrefs.getString(CACHE_COMPLETE, "");',
                  'if (!coreComplete || !cacheFieldsValid(CORE_CACHE_FIELDS) || mainSettingsUIClass == null) return false;',
                  'return !includePlusMenu || (plusComplete && cacheFieldsValid(PLUS_CACHE_FIELDS));')
        require(load.position('if (!CACHE_SCHEMA_VERSION.equals(completedSchema))')
                < load.position('loadAllCachedTargets();'), 'schema must precede descriptor loading')
        finder.forbid('getBoolean(CACHE_COMPLETE', 'putBoolean(CACHE_COMPLETE')
        finder.body('private void resetCacheForRuntimeKey()').need(
            'cachePrefs.edit().clear().putString(CACHE_KEY, runtimeCacheKey).commit();')
        finder.body('private void saveCache(boolean plusOnly)').need(
            'editor.putBoolean(plusOnly ? CACHE_PLUS_COMPLETE : CACHE_CORE_COMPLETE, true);',
            'editor.putString(CACHE_COMPLETE, CACHE_SCHEMA_VERSION);', 'editor.apply();')
        resolve = finder.body('public void resolveAll(boolean includePlusMenu)')
        resolve.need('boolean coreReady = loadCache(false);')
        resolve.body('if (!coreReady)').need('resolveMissingTargets();', 'saveCache(false);')
        resolve.body('if (includePlusMenu && !loadCache(true))').need(
            'resolvePlusSubMenuHelper();', 'saveCache(true);')
        require(resolve.values.count('resolveMissingTargets') == 1,
                'core resolution must stay guarded by cache miss')
        require(resolve.values.count('resolvePlusSubMenuHelper') == 1,
                'plus resolution must stay guarded by cache miss')

    def shared_plus_discovery_and_hooks():
        finder.body('private void resolvePlusSubMenuHelper()').need(
            'cm.usingStrings(Arrays.asList("MicroMsg.PlusSubMenuHelper"));',
            'findPlusSubMenuClickMethod(cl)', 'findPlusSubMenuAdapterMethod(cl)',
            'hasInstanceFieldAssignableTo(cl, SparseArray.class)',
            'hasInstanceFieldAssignableTo(cl, Context.class)')
        finder.body('private Method findPlusSubMenuClickMethod(Class<?> cl)').need(
            '"onItemClick".equals(m.getName())', 'p.length == 4',
            'AdapterView.class.isAssignableFrom(p[0])', 'View.class.isAssignableFrom(p[1])',
            'p[2] == int.class', 'p[3] == long.class')
        hook = injector.body('private void hookLauncherPlusMenu()')
        hook.need('HookRegistry.get().hook(dex.plusSubMenuAdapterMethod, new XC_MethodHook()',
                  'HookRegistry.get().hook(dex.plusSubMenuOnItemClickMethod, new XC_MethodHook()',
                  'appendEnabledPlusMenuItems(param.thisObject, adapter);',
                  'if (itemId == QUICK_TERMINATE_PLUS_MENU_ID) { QuickTerminateRuntime.terminateCurrentProcess(); return; }',
                  'hookPlusMenuPopulateAndShowMethods(dex.plusSubMenuHelperClass);')
        injector.body('private void appendEnabledPlusMenuItems(Object helper, BaseAdapter adapter)').need(
            'if (isQuickTerminatePlusMenuEnabled() && !containsPlusMenuItem(items, QUICK_TERMINATE_PLUS_MENU_ID, QUICK_TERMINATE_PLUS_MENU_TITLE))',
            'appendPlusMenuItem(items, sampleWrapper.getClass(), sampleItem, QUICK_TERMINATE_PLUS_MENU_ID, QUICK_TERMINATE_PLUS_MENU_TITLE)')

    def plus_identity_and_product_scope():
        injector.need('private static final String PREFS_TITLE = "Wx-enh";',
                      'private static final int YOO_PLUS_MENU_ID = -1464350002;',
                      'private static final int YOO_PLUS_LONG_PRESS_TAG = -1464350003;',
                      'private static final int QUICK_READ_PLUS_MENU_ID = -1464350004;',
                      'private static final int PLUGIN_AGENT_PLUS_MENU_ID = -1464350005;',
                      'private static final int QUICK_TERMINATE_PLUS_MENU_ID = 0x57584551;',
                      'private static final String QUICK_TERMINATE_PLUS_MENU_TITLE = "快捷终止";')
        for name in ('isPlusMenuEnabled', 'isQuickReadPlusMenuEnabled',
                     'isPluginAgentPlusMenuEnabled', 'isPlusLongPressEnabled'):
            require(injector.body('private boolean ' + name + '()').values == tokens('return false;'),
                    name + ' must remain disabled')
        injector.body('private boolean isQuickTerminatePlusMenuEnabled()').need(
            'return QuickTerminateRuntime.isEnabled(hostContext);')
        injector.body('private void hookPlusMenuPopulateAndShowMethods(Class<?> helperClass)').need(
            'findPlusMenuPopulateMethods(helperClass)', 'findPlusMenuBaseShowMethods(helperClass)')

    for name, run in (
        ('native topbar and shared plus wiring; public constructors retained', entry_wiring),
        ('replaced list/proxy/provider/location/fake-resource paths removed', old_paths_absent),
        ('recursive concrete lifecycle and exact three-argument native API', recursive_native_resolution),
        ('after hooks are MainSettingsUI-scoped and skip failed/dead Activity', scoped_after_lifecycle),
        ('module-specific identity and SettingsUI.show-only native listener', native_identity_and_callback),
        ('no prepare/invalidate loops, global hooks or hand-built topbar', no_refresh_or_ui_workarounds),
        ('core is MainSettingsUI only; plus descriptor inventory retained', cache_inventory),
        ('v3 invalidates old schema once and reuses valid runtime cache', versioned_cache_reuse),
        ('shared dynamic plus discovery and QuickTerminate dispatch preserved', shared_plus_discovery_and_hooks),
        ('plus identities, fill/show hooks and disabled extra entries retained', plus_identity_and_product_scope),
    ):
        check(name, run)
    return checks


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=ROOT, help='Actual checkout root to read')
    args = parser.parse_args()
    report = {
        'status': 'FAIL', 'mode': 'current-source-static-topbar-contracts',
        'scope': 'Token-scoped source guard only; not compilation, APK/DEX, ART/Xposed or device/UI verification.',
        'apk_verified': False, 'art_verified': False, 'device_ui_verified': False,
        'sources': {}, 'checks': [],
    }
    try:
        sources = {}
        for key, relative in FILES.items():
            path = args.root / relative
            text = path.read_text(encoding='utf-8')
            require(bool(text.strip()), 'Empty source file: ' + str(path))
            sources[key] = Scope(tokens(text), relative)
            report['sources'][relative] = {
                'sha256': hashlib.sha256(text.encode('utf-8')).hexdigest(),
                'lines': len(text.splitlines()),
            }
        report['checks'] = verify(sources)
        require(len(report['checks']) == 10, 'Refusing empty or incomplete check inventory')
        report['status'] = ('PASS' if all(item['status'] == 'PASS' for item in report['checks']) else 'FAIL')
    except (OSError, UnicodeError, ValueError) as error:
        report['error'] = str(error)
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if report['status'] == 'PASS' else 1


if __name__ == '__main__':
    sys.exit(main())
