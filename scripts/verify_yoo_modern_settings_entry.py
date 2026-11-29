#!/usr/bin/env python3
"""Check the current modern-settings source contracts (stdlib only).

Usage: python3 scripts/verify_yoo_modern_settings_entry.py [--root CHECKOUT]
Reads exactly the three production sources below. Comments are ignored and
checks are scoped to token-balanced method/branch bodies, not documentation or
saved examples. This is a deliberately narrow source regression guard, NOT a
Java/Kotlin compiler, DexKit query, APK/ABI check, ART test or device/UI test.
It does not import project code, build anything, or access user/plugin data.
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
}
CORE_FIELDS = (
    'settingItemClassesProviderClass', 'baseSettingItemClass', 'settingLocationClass',
    'settingGroupMainClass', 'settingGroupAccountInfoClass', 'settingGroupPersonalInfoClass',
    'settingAdditionHeaderSearchClass', 'baseSettingPrefUIClass', 'baseSettingUIClass',
    'mainSettingsUIClass', 'methodAccountInfoReturns1', 'methodAccountInfoSettingKey',
)
PLUS_FIELDS = (
    'plusSubMenuHelperClass', 'plusSubMenuAdapterMethod', 'plusSubMenuOnItemClickMethod',
)
LEGACY_NAMES = (
    'preferenceClass', 'iconPreferenceClass', 'methodSetKey', 'methodSetTitle',
    'methodGetKey', 'methodAddPref', 'settingsUIClass', 'PREF_CLASS', 'PREFS_KEY',
    'resolvePreferenceClass', 'resolveIconPreference', 'resolveSetKey',
    'resolveSetTitle', 'resolveGetKey', 'resolveAddPreference',
    'resolveSettingsActivity', 'injectLegacy',
)
# Literals are single tokens, so braces and comment markers inside them are data.
LEXER = re.compile(
    r'(?P<comment>//[^\n]*|/\*[\s\S]*?\*/)'
    r'|(?P<literal>"""[\s\S]*?"""|"(?:\\[\s\S]|[^"\\])*"'
    r"|'(?:\\[\s\S]|[^'\\])*')"
    r'|[A-Za-z_$][\w$]*|0[xX][0-9a-fA-F]+|\d+(?:\.\d+)?[fFlLdD]?'
    r'|==|!=|<=|>=|&&|\|\||->|::|[^\s]'
)


def require(condition, message):
    # Unlike assert, this remains active with python -O.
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
    finder, injector, feature = (sources[key] for key in ('finder', 'injector', 'feature'))
    checks = []

    def check(name, run):
        try:
            run()
            checks.append({'name': name, 'status': 'PASS'})
        except ValueError as error:
            checks.append({'name': name, 'status': 'FAIL', 'error': str(error)})

    def no_legacy():
        for source in (finder, injector, feature):
            source.forbid(*LEGACY_NAMES,
                          '"com.tencent.mm.plugin.setting.ui.setting.SettingsUI"',
                          '"com.tencent.mm.ui.base.preference.Preference"',
                          '"com.tencent.mm.ui.base.preference.IconPreference"',
                          '"onPreferenceTreeClick"', '"getPreferenceScreen"')
        hook = injector.body('public void hookSettings()')
        hook.need('injectModernMethod2();', 'hookLauncherPlusMenu();')
        hook.forbid('hookLauncherUi();', 'hookLauncherPlusLongPress();')

    def feature_wiring():
        feature.body('override fun install(context: FeatureContext)').body(
            'DexInstallScheduler.runDexKitTask').need('installSettingsHook(context)')
        install = feature.body('private fun installSettingsHook(context: FeatureContext)')
        install.need('SettingsDexFinder(context.dexKitBridge(), context.hostClassLoader(), context.hostContext())',
                     'settingsDexFinder.resolveAll(true)',
                     'SettingsInjector(context.hostContext(), context.hostClassLoader(), settingsDexFinder, entrySettings)',
                     'injector.hookSettings()')
        require(install.position('settingsDexFinder.resolveAll(true)')
                < install.position('injector.hookSettings()'), 'resolve must precede hook installation')

    def dynamic_finder():
        framework = finder.body('private void resolveModernFramework()')
        framework.need('mainSettingsUIClass = forNameOrNull("com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI")',
                       'resolveSettingItemClassesProvider();', 'resolveBaseSettingItem();',
                       'resolveSettingLocation();', 'resolveAccountInfoReturns1();',
                       'resolveAccountInfoSettingKey();')
        finder.body('private void resolveSettingItemClassesProvider()').need(
            'cm.usingEqStrings("Repairer_Setting");', 'hasNoArgMapReturningMethod(cl)')
        finder.body('private boolean hasNoArgMapReturningMethod(Class<?> cl)').need(
            'm.getParameterCount() == 0', 'java.util.Map.class.isAssignableFrom(m.getReturnType())')
        finder.body('private void resolveBaseSettingItem()').need(
            'baseSettingItemClass = resolveBaseSettingItemFromKnownItem();',
            'cm.usingEqStrings("", "activity", "context", "intent");',
            'implementsNewTipsInterface(cl)')
        finder.body('private Class<?> resolveBaseSettingItemFromKnownItem()').need(
            'settingGroupAccountInfoClass.getSuperclass()', 'hasAppCompatActivityConstructor(current)',
            'hasSettingItemContract(current)', 'current = current.getSuperclass();')
        finder.body('private boolean hasAppCompatActivityConstructor(Class<?> cl)').need(
            'pTypes.length == 1', 'pTypes[0].getName().contains("AppCompatActivity")')
        contract = finder.body('private boolean hasSettingItemContract(Class<?> cl)')
        for return_type in ('String', 'Class', 'int'):
            contract.need('countNoArgMethodsInHierarchy(cl, ' + return_type + '.class) > 0')
        finder.body('private int countNoArgMethodsInHierarchy(Class<?> cl, Class<?> returnType)').need(
            'm.getParameterCount() == 0 && m.getReturnType() == returnType',
            'current = current.getSuperclass();')
        finder.body('private void resolveSettingLocation()').need(
            'cm.usingEqStrings("SettingLocation(parentGroup=", ", frontItem=");')
        finder.body('private void resolveAccountInfoReturns1()').need(
            'mm.declaredClass(settingGroupAccountInfoClass.getName());',
            'mm.usingNumbers(1);', 'mm.returnType("int");')
        finder.body('private void resolveAccountInfoSettingKey()').need(
            'mm.paramCount(0);', 'mm.returnType("java.lang.String");',
            'mm.usingStrings(Arrays.asList("SettingGroup_Main_AccountInfo"));')

    def cache_inventory():
        for name, expected in (('CORE_CACHE_FIELDS', CORE_FIELDS), ('PLUS_CACHE_FIELDS', PLUS_FIELDS)):
            array = finder.body('private static final String[] ' + name + ' =')
            actual = tuple(json.loads(value) for value in array.values if value != ',')
            require(actual == expected, name + ': unexpected, missing or duplicate descriptor field')
        load = finder.body('private void loadAllCachedTargets()')
        save = finder.body('private void saveCache(boolean plusOnly)')
        core_save, plus_save = save.body('if (!plusOnly)'), save.body('if (plusOnly)')
        target = finder.body('private Object cachedTarget(String key)')
        for name in CORE_FIELDS + PLUS_FIELDS:
            is_method = name.startswith('method') or name.endswith('Method')
            kind = 'Method' if is_method else 'Class'
            finder.need('public ' + ('Method' if is_method else 'Class<?>') + ' ' + name + ';')
            load.need(name + ' = load' + kind + '("' + name + '");')
            target.need('if ("' + name + '".equals(key)) return ' + name + ';')
            (core_save if name in CORE_FIELDS else plus_save).need(
                'put' + kind + '(editor, "' + name + '", ' + name + ');')

    def cache_schema():
        finder.need('private static final String CACHE_SCHEMA_VERSION = "modern-settings-v2";')
        load = finder.body('private boolean loadCache(boolean includePlusMenu)')
        for branch in ('if (!DexCacheIdentity.sameRuntime(savedKey, runtimeCacheKey))',
                       'catch (ClassCastException e)',
                       'if (!CACHE_SCHEMA_VERSION.equals(completedSchema))'):
            load.body(branch).need('resetCacheForRuntimeKey();', 'return false;')
        load.need('completedSchema = cachePrefs.getString(CACHE_COMPLETE, "");',
                  'cachePrefs.getBoolean(CACHE_CORE_COMPLETE, false)',
                  'cachePrefs.getBoolean(CACHE_PLUS_COMPLETE, false)',
                  'if (!coreComplete || !cacheFieldsValid(CORE_CACHE_FIELDS)) return false;',
                  'return !includePlusMenu || (plusComplete && cacheFieldsValid(PLUS_CACHE_FIELDS));')
        require(load.position('if (!CACHE_SCHEMA_VERSION.equals(completedSchema))')
                < load.position('loadAllCachedTargets();'), 'schema must be checked before loading descriptors')
        finder.forbid('getBoolean(CACHE_COMPLETE', 'putBoolean(CACHE_COMPLETE')
        finder.body('private void resetCacheForRuntimeKey()').need(
            'cachePrefs.edit().clear().putString(CACHE_KEY, runtimeCacheKey).commit();')
        finder.body('private void saveCache(boolean plusOnly)').need(
            'editor.putBoolean(plusOnly ? CACHE_PLUS_COMPLETE : CACHE_CORE_COMPLETE, true);',
            'editor.putString(CACHE_COMPLETE, CACHE_SCHEMA_VERSION);', 'editor.apply();')
        finder.need('this.runtimeCacheKey = WeChatVersionApi.buildCacheKey(context, classLoader);')
        resolve = finder.body('public void resolveAll(boolean includePlusMenu)')
        resolve.need('boolean coreReady = loadCache(false);')
        resolve.body('if (!coreReady)').need('resolveMissingTargets();', 'saveCache(false);')
        resolve.body('if (includePlusMenu && !loadCache(true))').need(
            'resolvePlusSubMenuHelper();', 'saveCache(true);')
        require(resolve.values.count('resolveMissingTargets') == 1,
                'core resolution must remain guarded by cache miss')
        require(resolve.values.count('resolvePlusSubMenuHelper') == 1,
                'plus resolution must remain guarded by cache miss')
        finder.body('private void resolveMissingTargets()').need('resolveModernFramework();')

    def proxy_and_click():
        modern = injector.body('private void injectModernMethod2()')
        modern.need('Class<?> groupSettingItemClass = dex.settingGroupMainClass;',
                    'Class<?> parentSettingItemClass = dex.settingAdditionHeaderSearchClass;',
                    'Class<?> childSettingItemClass = dex.settingGroupPersonalInfoClass;',
                    'ProxyBuilder.forClass(dex.baseSettingItemClass).dexCache(dexCacheDir).parentClassLoader(classLoader).constructorArgTypes(activityClass).handler(handler).buildProxyClass()',
                    'ProxyBuilder.setInvocationHandler(param.thisObject, handler);')
        handler = modern.body('InvocationHandler handler = (proxy, method, args) ->')
        handler.body('if (fOnClick.equals(name) && args != null && args.length > 0)').need(
            'Context ctx = (Context) args[0];', 'showModuleSettingsPage(ctx);', 'return null;')
        handler.body('if (fStringId.equals(name))').need('return SETTING_ITEM_ID;')
        handler.body('if (fNameResId.equals(name))').need('return YOO_SETTING_ITEM_NAME_RES_ID;')
        handler.body('if (fLocation.equals(name))').need(
            'modernLocationParentClass', 'modernLocationFrontClass',
            'return newSettingLocation(parentClass, frontClass);')
        show = injector.body('private void showModuleSettingsPage(Context context)')
        require(show.values == tokens('SettingsUI.show(context);'),
                'settings click must exclusively delegate to SettingsUI.show(context)')

    def ordering_and_coexistence():
        modern = injector.body('private void injectModernMethod2()')
        chain = modern.body('for (Method m : KavaReflector.declaredMethods(childSettingItemClass))')
        chain.need('m.getReturnType() == dex.settingLocationClass', 'XCallback.PRIORITY_HIGHEST',
                   'Object oldLocation = param.getResult();',
                   'readSettingLocationClass(oldLocation, 0, groupSettingItemClass)',
                   'readSettingLocationClass(oldLocation, 1, parentSettingItemClass)',
                   'modernLocationParentClass = parentClass;', 'modernLocationFrontClass = frontClass;',
                   'newSettingLocation(parentClass, proxyClass)', 'param.setResult(location);')
        chain.body('if (m.getReturnType() == dex.settingLocationClass)').body(
            'HookRegistry.get().hook(m, new XC_MethodHook(dev.yoo.compat.xposed.callbacks.XCallback.PRIORITY_HIGHEST)').body(
            'protected void afterHookedMethod(MethodHookParam param)').body('try').body(
            'if (frontClass == proxyClass)').need('return;')
        injector.body('private Object newSettingLocation(Class<?> parentClass, Class<?> frontClass)').need(
            'KavaReflector.findConstructor(dex.settingLocationClass, Class.class, Class.class)',
            'parentClass, frontClass')
        injector.body('private Class<?> readSettingLocationClass(Object location, int index, Class<?> fallback)').need(
            'KavaReflector.declaredFields(location.getClass())', 'field.getType() != Class.class',
            'KavaReflector.readField(field, location)', 'seen == index && value instanceof Class<?>')

    def provider_and_main_page():
        modern = injector.body('private void injectModernMethod2()')
        provider = modern.body('HookRegistry.get().hook(providerMethod, new XC_MethodHook()')
        provider.need('Map<Object, Object> patched = new LinkedHashMap<>();',
                      'patched.putAll((Map<?, ?>) map);',
                      'findSettingsPageKey(map, groupSettingItemClass, parentSettingItemClass, childSettingItemClass)',
                      'for (Object item : (Iterable<?>) value) { newSet.add(item); }',
                      'newSet.add(finalProxyClass);', 'patched.put(pageKey, newSet);',
                      'param.setResult(patched);')
        provider.forbid('map.clear(', 'map.remove(')
        provider.body('protected void afterHookedMethod(MethodHookParam param)').body('try').body(
            'if (hasBaseSettingItemValue(map))').need('patched.put(SETTING_ITEM_ID, item);')
        injector.body('private Method findSettingItemClassesProviderMethod()').need(
            'm.getParameterCount() == 0 && Map.class.isAssignableFrom(m.getReturnType())')
        modern.need('hookSuperImportUIComponents(dex.baseSettingPrefUIClass, finalProxyClass, true);',
                    'hookSuperImportUIComponents(dex.mainSettingsUIClass, finalProxyClass, false);')
        injector.body('private void hookSuperImportUIComponents(Class<?> ownerClass, Class<?> proxyClass, boolean mainOnly)').need(
            '!dex.mainSettingsUIClass.isInstance(param.thisObject)', 'itemClasses.add(proxyClass);')

    def title_and_id():
        injector.need('private static final String PREFS_TITLE = "Wx-enh";',
                      'private static final String SETTING_ITEM_ID = "SettingGroup_Main_Other_WxEnh";',
                      'private static final int YOO_SETTING_ITEM_NAME_RES_ID = -1464350001;',
                      'private static final int YOO_PLUS_MENU_ID = -1464350002;',
                      'private static final int YOO_PLUS_LONG_PRESS_TAG = -1464350003;',
                      'private static final int QUICK_READ_PLUS_MENU_ID = -1464350004;',
                      'private static final int PLUGIN_AGENT_PLUS_MENU_ID = -1464350005;',
                      'private static final int QUICK_TERMINATE_PLUS_MENU_ID = 0x57584551;',
                      'private static final String QUICK_TERMINATE_PLUS_MENU_TITLE = "快捷终止";')
        title = injector.body('private void hookTitleStringResource()')
        title.need('if (contextGetStringUnhook != null) return;',
                   'Context.class, "getString", int.class',
                   'if ((int) param.args[0] == YOO_SETTING_ITEM_NAME_RES_ID) { param.setResult(PREFS_TITLE); }',
                   'HookRegistry.get().add(contextGetStringUnhook);')

    def plus_menu():
        finder.body('private void resolvePlusSubMenuHelper()').need(
            'cm.usingStrings(Arrays.asList("MicroMsg.PlusSubMenuHelper"));',
            'findPlusSubMenuClickMethod(cl)', 'findPlusSubMenuAdapterMethod(cl)',
            'hasInstanceFieldAssignableTo(cl, SparseArray.class)',
            'hasInstanceFieldAssignableTo(cl, Context.class)')
        finder.body('private Method findPlusSubMenuClickMethod(Class<?> cl)').need(
            '"onItemClick".equals(m.getName())', 'p.length == 4',
            'AdapterView.class.isAssignableFrom(p[0])', 'View.class.isAssignableFrom(p[1])',
            'p[2] == int.class', 'p[3] == long.class')
        for name in ('isPlusMenuEnabled', 'isQuickReadPlusMenuEnabled',
                     'isPluginAgentPlusMenuEnabled', 'isPlusLongPressEnabled'):
            require(injector.body('private boolean ' + name + '()').values == tokens('return false;'),
                    name + ' must remain disabled')
        injector.body('private boolean isQuickTerminatePlusMenuEnabled()').need(
            'return QuickTerminateRuntime.isEnabled(hostContext);')
        hook = injector.body('private void hookLauncherPlusMenu()')
        hook.need('HookRegistry.get().hook(dex.plusSubMenuAdapterMethod, new XC_MethodHook()',
                  'HookRegistry.get().hook(dex.plusSubMenuOnItemClickMethod, new XC_MethodHook()',
                  'appendEnabledPlusMenuItems(param.thisObject, adapter);',
                  'if (itemId == QUICK_TERMINATE_PLUS_MENU_ID) { QuickTerminateRuntime.terminateCurrentProcess(); return; }',
                  'hookPlusMenuPopulateAndShowMethods(dex.plusSubMenuHelperClass);')
        injector.body('private void appendEnabledPlusMenuItems(Object helper, BaseAdapter adapter)').need(
            'if (isQuickTerminatePlusMenuEnabled() && !containsPlusMenuItem(items, QUICK_TERMINATE_PLUS_MENU_ID, QUICK_TERMINATE_PLUS_MENU_TITLE))',
            'appendPlusMenuItem(items, sampleWrapper.getClass(), sampleItem, QUICK_TERMINATE_PLUS_MENU_ID, QUICK_TERMINATE_PLUS_MENU_TITLE)')

    for name, run in (
        ('legacy implementation absent; modern and shared plus hooks retained', no_legacy),
        ('feature installs through the shared DexKit serial gate', feature_wiring),
        ('dynamic modern framework discovery contracts retained', dynamic_finder),
        ('only modern/core and plus descriptor inventories persisted', cache_inventory),
        ('versioned completion marker, runtime identity and cache-hit gates', cache_schema),
        ('dynamic BaseSettingItem proxy and SettingsUI.show callback', proxy_and_click),
        ('SettingLocation parent/front chaining and coexistence', ordering_and_coexistence),
        ('provider copies existing entries and imports MainSettingsUI components', provider_and_main_page),
        ('original title and all setting/plus identities preserved', title_and_id),
        ('dynamic shared plus menu and QuickTerminate dispatch preserved', plus_menu),
    ):
        check(name, run)
    return checks


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=ROOT, help='Actual checkout root to read')
    args = parser.parse_args()
    report = {
        'status': 'FAIL', 'mode': 'current-source-static-contracts',
        'scope': 'Token-scoped source regression guard only; no compilation, DexKit, APK, ART or device/UI verification.',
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
