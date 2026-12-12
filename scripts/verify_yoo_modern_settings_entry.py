#!/usr/bin/env python3
"""Check the current native settings-topbar source contracts (stdlib only).

Usage: python3 scripts/verify_yoo_modern_settings_entry.py [--root CHECKOUT]
       python3 scripts/verify_yoo_modern_settings_entry.py --self-test
The historical filename is retained for callers. Reads the six production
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
    'method_cache': 'app/src/main/java/dev/yoo/dexkit/DexMethodCache.kt',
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

    def position(self, fragment, last=False):
        wanted = tokens(fragment)
        positions = range(len(self.values) - len(wanted) + 1)
        for index in reversed(positions) if last else positions:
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

    def body(self, header, last=False):
        start = self.position(header, last=last) + len(tokens(header))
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
    method_cache = sources['method_cache']
    checks = []

    def check(name, run):
        try:
            run()
            checks.append({'name': name, 'status': 'PASS'})
        except ValueError as error:
            checks.append({'name': name, 'status': 'FAIL', 'error': str(error)})

    def entry_wiring():
        hook = injector.body('public void hookSettings()')
        hook.need('hookSettingsTopBar();', 'hookPlusMenu();')
        hook.forbid('hookLauncherUi();', 'hookLauncherPlusLongPress();')
        require(injector.body('public boolean hookSettingsTopBar()').values ==
                tokens('return SettingsTopBarEntry.hook(dex.mainSettingsUIClass);'),
                'topbar must return its actual hook result')
        require(injector.body('public boolean hookPlusMenu()').values ==
                tokens('return hookLauncherPlusMenu();'), 'plus must return its actual hook result')
        injector.need('public SettingsInjector(Context context, ClassLoader classLoader, SettingsDexFinder dex, SettingsEntrySettings entrySettings)')
        finder.need('public SettingsDexFinder(DexKitBridge dexKit, ClassLoader classLoader)',
                    'public SettingsDexFinder(DexKitBridge dexKit, ClassLoader classLoader, Context context)')
        finder.body('public void resolveAll()').need('resolveAll(true);')
        feature.body('override fun install(context: FeatureContext)').body(
            'DexInstallScheduler.runDexKitTask').need(
                'installOrSchedule(context, topBar = true)', 'installOrSchedule(context, topBar = false)')
        schedule = feature.body('private fun installOrSchedule(context: FeatureContext, topBar: Boolean)')
        schedule.need('val key = if (topBar) "$ID.topbar" else "$ID.plus"',
                      'if (installPart(context, topBar)) { DexInstallScheduler.markInstalled(key) }',
                      'DexInstallScheduler.schedule(', 'stage = DexInstallScheduler.Stage.BRIDGE',
                      'priority = if (topBar) -100 else -90', '{ installPart(context, topBar) }')
        install = feature.body('private fun installPart(context: FeatureContext, topBar: Boolean): Boolean')
        install.need('val generation = HookRegistry.get().installationGeneration()',
                     'if ((if (topBar) topBarGeneration else plusGeneration) == generation) return true',
                     'SettingsDexFinder(context.dexKitBridge(), context.hostClassLoader(), context.hostContext())',
                     'val resolved = if (topBar) finder.resolveCore() else finder.resolvePlusMenu()',
                     'if (!resolved) return false',
                     'SettingsInjector(context.hostContext(), context.hostClassLoader(), finder, SettingsEntrySettings(context.hostContext()))',
                     'val installed = if (topBar) injector.hookSettingsTopBar() else injector.hookPlusMenu()')
        install.body('if (installed)').need(
            'if (topBar) topBarGeneration = generation else plusGeneration = generation')
        require(install.position('if (!resolved) return false') < install.position('val installed ='),
                'resolution must succeed before hook installation')
        install.body('catch (cancelled: CancellationException)').need('throw cancelled')
        install.body('catch (e: Throwable)').need('HLog.e(', 'false')
        feature.body('override fun onDestroy(context: FeatureContext)').need(
            'topBarGeneration = -1L', 'plusGeneration = -1L')
        feature.forbid('Thread', 'Thread.sleep', 'installWithRetry')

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
        hook = topbar.body('static boolean hook(Class<?> mainSettingsUIClass)')
        hook.need('!Activity.class.isAssignableFrom(mainSettingsUIClass)',
                  'requireConcreteVoid(KavaReflector.findMethodRecursive(mainSettingsUIClass, "onCreate", Bundle.class), "onCreate(Bundle)")',
                  'requireConcreteVoid(KavaReflector.findMethodRecursive(mainSettingsUIClass, "onResume"), "onResume()")',
                  'requireConcreteVoid(KavaReflector.findMethodRecursive(mainSettingsUIClass, "addTextOptionMenu", int.class, String.class, MenuItem.OnMenuItemClickListener.class), "addTextOptionMenu(int,String,MenuItem.OnMenuItemClickListener)")',
                  'createHook = hookLifecycle(mainSettingsUIClass, onCreate, addTextOptionMenu);',
                  'if (createHook == null) throw new IllegalStateException(',
                  'if (hookLifecycle(mainSettingsUIClass, onResume, addTextOptionMenu) == null)',
                  'return true;')
        require(hook.position('Method addTextOptionMenu') < hook.position('createHook = hookLifecycle'),
                'all native methods must be resolved before installing hooks')
        topbar.body('private static Method requireConcreteVoid(Method method, String signature)').need(
            'method == null || method.getReturnType() != void.class',
            'KavaReflector.isStatic(method) || KavaReflector.isAbstract(method)',
            'throw new IllegalStateException', 'return method;')
        hook.body('catch (Throwable error)').need(
            'if (createHook != null) HookRegistry.get().unhook(createHook);', 'HLog.e(', 'return false;')
        hook.body('catch (CancellationException cancelled)').need(
            'if (createHook != null) HookRegistry.get().unhook(createHook);', 'throw cancelled;')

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
        for name in CORE_FIELDS + PLUS_FIELDS:
            is_method = name.endswith('Method')
            finder.need('public ' + ('Method' if is_method else 'Class<?>') + ' ' + name + ';')
        actual_fields = re.findall(r'public (?:Class < \? >|Method) (\w+) ;', ' '.join(finder.values))
        require(tuple(actual_fields) == CORE_FIELDS + PLUS_FIELDS, 'unexpected settings descriptor inventory')
        finder.need('private static final int MAX_SETTINGS_CLASSES = 128;',
                    'private static final String MAIN_SETTINGS = "com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI";',
                    'private static final String BASE_SETTINGS = "com.tencent.mm.plugin.setting.ui.setting_new.base.BaseSettingPrefUI";')
        core = finder.body('public boolean resolveCore()')
        core.need('mainSettingsUIClass = null;', 'String key = runtimeKey();',
                  'KavaReflector.loadClass(BASE_SETTINGS, classLoader)',
                  'Class<?> target = KavaReflector.loadClass(MAIN_SETTINGS, classLoader);',
                  'if (!validTopBarActivity(target, base)) target = loadCoreCache(prefs, key, base);',
                  'if (target == null) target = findUniqueSettingsActivity(base);',
                  'if (target == null || !runtimeUnchanged(key)) return false;',
                  'mainSettingsUIClass = target;', 'saveCoreCache(prefs, key, target);')
        unique = finder.body('private Class<?> findUniqueSettingsActivity(Class<?> base)')
        unique.need('matcher.superClass(parent.getName());', 'if (!visited.add(parent.getName())) continue;',
                    'if (visited.size() > MAX_SETTINGS_CLASSES)', 'if (pending.size() > MAX_SETTINGS_CLASSES)',
                    'if (candidate == null)', 'if (candidate == base || !base.isAssignableFrom(candidate)) continue;',
                    'if (validTopBarActivity(candidate, base)) candidates.add(candidate);')
        unique.body('if (candidate == null)').need('return null;')
        unique.body('if (candidates.size() != 1)').need('return null;')
        valid = finder.body('private boolean validTopBarActivity(Class<?> type, Class<?> base)')
        valid.need('type != null && type != base && !type.isInterface()',
                   '!KavaReflector.isAbstract(type.getModifiers())',
                   'Activity.class.isAssignableFrom(type) && base.isAssignableFrom(type)',
                   'topBarMethod(type) != null',
                   'uniqueConcreteVoid(type, "onCreate", Bundle.class) != null',
                   'uniqueConcreteVoid(type, "onResume") != null')
        finder.body('private Method topBarMethod(Class<?> type)').need(
            'return uniqueConcreteVoid(type, "addTextOptionMenu", int.class, String.class, MenuItem.OnMenuItemClickListener.class);')
        finder.body('private Method uniqueConcreteVoid(Class<?> type, String name, Class<?>... params)').need(
            'current = current.getSuperclass()', 'Arrays.equals(params, method.getParameterTypes())',
            'if (match != null) return null;', 'match.getReturnType() == void.class',
            '!KavaReflector.isStatic(match)', '!KavaReflector.isAbstract(match)')

    def versioned_cache_reuse():
        finder.need('private static final String SCHEMA = "settings-topbar-structure-v4";',
                    'private static final String CORE_PREFS = "Yoo_settings_topbar_dex_cache";',
                    'private static final String PLUS_PREFS = "Yoo_settings_plus_dex_cache";',
                    'private static final String PLUS_ADAPTER = "settings-plus-unique-v4.adapter";',
                    'private static final String PLUS_CLICK = "settings-plus-unique-v4.click";')
        for name, suffix in (('ACTIVITY', 'activity'), ('ACTIVITY_RUNTIME', 'runtime'),
                             ('MENU', 'menu'), ('CREATE', 'create'), ('RESUME', 'resume')):
            finder.need('private static final String ' + name + ' = SCHEMA + ".' + suffix + '";')
        finder.body('private String runtimeKey()').need(
            'return context != null ? DexMethodCache.INSTANCE.runtimeKey(context, classLoader) : "";')
        finder.body('private boolean runtimeUnchanged(String key)').need(
            'if (key.equals(runtimeKey())) return true;', 'return false;')
        core_load = finder.body('private Class<?> loadCoreCache(SharedPreferences prefs, String key, Class<?> base)')
        core_load.need('if (prefs == null || key.isEmpty()) return null;',
                       'if (!key.equals(prefs.getString(ACTIVITY_RUNTIME, ""))) return null;',
                       'KavaReflector.loadClass(prefs.getString(ACTIVITY, ""), classLoader)',
                       '!validTopBarActivity(target, base) || !topBarMethod(target).equals(menu)',
                       '!uniqueConcreteVoid(target, "onCreate", Bundle.class).equals(create)',
                       '!uniqueConcreteVoid(target, "onResume").equals(resume)')
        core_save = finder.body('private void saveCoreCache(SharedPreferences prefs, String key, Class<?> target)')
        core_save.need('if (!runtimeUnchanged(key)) return;',
                       'prefs.edit().putString(ACTIVITY_RUNTIME, key).putString(ACTIVITY, target.getName()).apply();')
        for name, value in (('MENU', 'topBarMethod(target)'),
                            ('CREATE', 'uniqueConcreteVoid(target, "onCreate", Bundle.class)'),
                            ('RESUME', 'uniqueConcreteVoid(target, "onResume")')):
            core_load.need('DexMethodCache.INSTANCE.load(prefs, key, classLoader, ' + name + ')')
            core_save.need('DexMethodCache.INSTANCE.save(prefs, key, ' + name + ', ' + value + ');')
        plus_load = finder.body('private Class<?> loadPlusCache(SharedPreferences prefs, String key)')
        plus_load.need('if (prefs == null || key.isEmpty()) return null;',
                       'adapter == null || click == null || adapter.getDeclaringClass() != click.getDeclaringClass()',
                       'validPlusHelper(target) && adapter.equals(findPlusAdapter(target))',
                       'click.equals(findPlusClick(target)) ? target : null')
        plus_save = finder.body('private void savePlusCache(SharedPreferences prefs, String key)')
        plus_save.need('if (!runtimeUnchanged(key)) return;')
        for name, value in (('PLUS_ADAPTER', 'plusSubMenuAdapterMethod'), ('PLUS_CLICK', 'plusSubMenuOnItemClickMethod')):
            plus_load.need('DexMethodCache.INSTANCE.load(prefs, key, classLoader, ' + name + ')')
            plus_save.need('DexMethodCache.INSTANCE.save(prefs, key, ' + name + ', ' + value + ');')
        for scope in (core_load, plus_load):
            scope.body('catch (CancellationException cancelled)').need('throw cancelled;')
            scope.body('catch (Throwable failure)').need('return null;')
        method_cache.need('WeChatVersionApi.buildCacheKey(context, classLoader)',
                          'DexCacheIdentity.entryKey(runtimeKey, name)',
                          'if (runtimeKey.isBlank() || name.isBlank()) return null',
                          'it.toDexDescriptor() == descriptor && isCurrentType(it.declaringClass, loader)',
                          'isCurrentType(it.returnType, loader)',
                          'it.parameterTypes.all { type -> isCurrentType(type, loader) }',
                          'KavaReflector.loadClass(type.name, loader) === type')
        resolve = finder.body('public void resolveAll(boolean includePlusMenu)')
        require(resolve.values == tokens('resolveCore(); if (includePlusMenu) resolvePlusMenu();'),
                'public combined resolver must retain independent parts')
        plus = finder.body('public boolean resolvePlusMenu()')
        require(plus.position('Class<?> target = loadPlusCache(prefs, key);') <
                plus.position('if (target == null)'), 'plus cache must precede guarded DEX query')
        plus.body('if (target == null)').need('dexKit.findClass(query)')
        require(plus.values.count('findClass') == 1, 'plus must query only on cache miss')

    def shared_plus_discovery_and_hooks():
        finder.body('public boolean resolvePlusMenu()').need(
            'plusSubMenuHelperClass = null;', 'plusSubMenuAdapterMethod = null;',
            'plusSubMenuOnItemClickMethod = null;',
            'matcher.usingEqStrings("MicroMsg.PlusSubMenuHelper");',
            'if (validPlusHelper(candidate)) candidates.add(candidate);',
            'if (!runtimeUnchanged(key)) return false;',
            'plusSubMenuAdapterMethod = findPlusAdapter(target);',
            'plusSubMenuOnItemClickMethod = findPlusClick(target);')
        finder.body('public boolean resolvePlusMenu()').body('if (target == null)').body(
            'if (candidates.size() != 1)').need('return false;')
        finder.body('private boolean validPlusHelper(Class<?> type)').need(
            '!KavaReflector.isAbstract(type.getModifiers())',
            'findPlusClick(type) != null && findPlusAdapter(type) != null',
            'hasInstanceField(type, SparseArray.class) && hasInstanceField(type, Context.class)')
        finder.body('private Method findPlusClick(Class<?> type)').need(
            '"onItemClick".equals(method.getName())', 'method.getReturnType() == void.class',
            '!KavaReflector.isStatic(method) && !KavaReflector.isAbstract(method)', 'params.length == 4',
            'AdapterView.class.isAssignableFrom(params[0])', 'View.class.isAssignableFrom(params[1])',
            'params[2] == int.class', 'params[3] == long.class', 'if (found != null) return null;')
        finder.body('private Method findPlusAdapter(Class<?> type)').need(
            '!KavaReflector.isStatic(method) && !KavaReflector.isAbstract(method)',
            'method.getParameterCount() == 0 && BaseAdapter.class.isAssignableFrom(method.getReturnType())',
            'if (found != null) return null;')
        hook = injector.body('private boolean hookLauncherPlusMenu()')
        hook.need('HookRegistry.get().hook(dex.plusSubMenuAdapterMethod, new XC_MethodHook()',
                  'HookRegistry.get().hook(dex.plusSubMenuOnItemClickMethod, new XC_MethodHook()',
                  'appendEnabledPlusMenuItems(param.thisObject, adapter);',
                  'if (itemId == Integer.MIN_VALUE) { return; }',
                  'param.setResult(null);', 'dismissPlusMenu(param.thisObject);',
                  'QuickTerminateRuntime.terminateCurrentProcess();',
                  'hookPlusMenuPopulateAndShowMethods(dex.plusSubMenuHelperClass, attempt);',
                  'if (attempt.contains(null)) throw new IllegalStateException(', 'return true;')
        for header in ('catch (CancellationException cancelled)', 'catch (Throwable e)'):
            hook.body(header, last=True).need('rollbackPlusHooks(attempt);',
                                              'throw cancelled;' if 'Cancellation' in header else 'return false;')
        injector.body('private void rollbackPlusHooks(List<XC_MethodHook.Unhook> attempt)').need(
            'for (int index = attempt.size() - 1; index >= 0; index--)',
            'HookRegistry.get().unhook(attempt.get(index));')
        append = injector.body('private void appendEnabledPlusMenuItems(Object helper, BaseAdapter adapter)')
        append.body('if (!isQuickTerminatePlusMenuEnabled())').need(
            'removePlusMenuItem(items, QUICK_TERMINATE_PLUS_MENU_ID, QUICK_TERMINATE_PLUS_MENU_TITLE)',
            'if (changed && adapter != null) adapter.notifyDataSetChanged();', 'return;')
        append.need('containsPlusMenuItem(items, QUICK_TERMINATE_PLUS_MENU_ID, QUICK_TERMINATE_PLUS_MENU_TITLE)',
                    'appendPlusMenuItem(items, sampleWrapper.getClass(), sampleItem, QUICK_TERMINATE_PLUS_MENU_ID, QUICK_TERMINATE_PLUS_MENU_TITLE)',
                    'ensurePlusMenuAdapterViewHook(adapter);')
        injector.body('private int plusMenuWrapperId(Object wrapper)').need(
            'return isPlusMenuWrapper(wrapper, QUICK_TERMINATE_PLUS_MENU_ID, QUICK_TERMINATE_PLUS_MENU_TITLE) ? QUICK_TERMINATE_PLUS_MENU_ID : Integer.MIN_VALUE;')
        injector.body('private Object createPlusMenuItem(Object sampleItem, int itemId, String title)').need(
            'Object[] args = new Object[] { itemId, title, "", 0, 0 };',
            'KavaReflector.newInstanceByArgs(itemClass, args)',
            'Object[] shortArgs = new Object[] { itemId, title, "", 0 };',
            'KavaReflector.newInstanceByArgs(itemClass, shortArgs)')
        injector.body('private boolean appendPlusMenuItem(SparseArray<Object> items, Class<?> wrapperClass, Object sampleItem, int itemId, String title)').need(
            'items.put(nextPlusMenuPositionKey(items), wrapper);')
        injector.body('private int nextPlusMenuPositionKey(SparseArray<Object> items)').need(
            'int key = Math.max(0, items.size());', 'while (items.get(key) != null) { key++; }')
        injector.body('private int readPlusMenuItemId(Object helper, int position)').need(
            'items.valueAt(position)', 'items.get(position)', 'plusMenuWrapperId(wrapperByKey)')

    def plus_identity_and_product_scope():
        injector.need('private static final int QUICK_TERMINATE_PLUS_MENU_ID = 0x57584551;',
                      'private static final String QUICK_TERMINATE_PLUS_MENU_TITLE = "快捷终止";')
        injector.forbid('PREFS_TITLE', 'YOO_PLUS_MENU_ID', 'YOO_PLUS_LONG_PRESS_TAG',
                        'QUICK_READ_PLUS_MENU_ID', 'PLUGIN_AGENT_PLUS_MENU_ID',
                        'isPlusMenuEnabled', 'isQuickReadPlusMenuEnabled',
                        'isPluginAgentPlusMenuEnabled', 'isPlusLongPressEnabled',
                        'hookLauncherPlusLongPress', 'showModuleSettingsPage')
        injector.body('private boolean isQuickTerminatePlusMenuEnabled()').need(
            'return QuickTerminateRuntime.isEnabled(hostContext);')
        injector.body('private void hookPlusMenuPopulateAndShowMethods(Class<?> helperClass, List<XC_MethodHook.Unhook> attempt)').need(
            'findPlusMenuPopulateMethods(helperClass)', 'findPlusMenuBaseShowMethods(helperClass)',
            'if (!methods.add(populateMethod)) continue;', 'if (!methods.add(showMethod)) continue;',
            'attempt.add(HookRegistry.get().hook(populateMethod, new XC_MethodHook()',
            'attempt.add(HookRegistry.get().hook(showMethod, new XC_MethodHook()',
            'appendPlusMenuItemSafely(param.thisObject);')
        injector.body('private HashSet<Method> findPlusMenuPopulateMethods(Class<?> helperClass)').need(
            '!KavaReflector.isStatic(method)', 'method.getReturnType() == boolean.class',
            'method.getParameterCount() == 0')
        injector.body('private HashSet<Method> findPlusMenuBaseShowMethods(Class<?> helperClass)').need(
            'helperClass.getSuperclass()', 'current = current.getSuperclass()',
            'method.getReturnType() == boolean.class', '(p.length == 0 || (p.length == 1 && p[0] == int.class))')

    for name, run in (
        ('native topbar and shared plus wiring; public constructors retained', entry_wiring),
        ('replaced list/proxy/provider/location/fake-resource paths removed', old_paths_absent),
        ('recursive concrete lifecycle and exact three-argument native API', recursive_native_resolution),
        ('after hooks are MainSettingsUI-scoped and skip failed/dead Activity', scoped_after_lifecycle),
        ('module-specific identity and SettingsUI.show-only native listener', native_identity_and_callback),
        ('no prepare/invalidate loops, global hooks or hand-built topbar', no_refresh_or_ui_workarounds),
        ('topbar inheritance, concrete native shape and unique bounded candidates', cache_inventory),
        ('v4 runtime-scoped descriptors revalidated and reused independently', versioned_cache_reuse),
        ('shared dynamic plus discovery and QuickTerminate dispatch preserved', shared_plus_discovery_and_hooks),
        ('QuickTerminate-only identity, dynamic fill/show hooks; removed entries absent', plus_identity_and_product_scope),
    ):
        check(name, run)
    return checks


def self_test(texts):
    """Reject representative regressions in memory; never rewrite production files."""
    cases = (
        ('native lifecycle rollback', 'topbar',
         'if (createHook != null) HookRegistry.get().unhook(createHook);', '', 2),
        ('failed lifecycle guard', 'topbar', 'param.hasThrowable() || ', '', 3),
        ('independent plus install', 'feature', 'installOrSchedule(context, topBar = false)', '', 0),
        ('concrete topbar shape', 'finder', '&& topBarMethod(type) != null', '', 6),
        ('runtime cache identity', 'finder',
         'if (!key.equals(prefs.getString(ACTIVITY_RUNTIME, ""))) return null;', '', 7),
        ('unique plus candidate', 'finder',
         'if (candidates.size() != 1)', 'if (candidates.size() == 0)', 8),
        ('plus rollback', 'injector', 'rollbackPlusHooks(attempt);', '', 8),
        ('legacy plus identity', 'injector', 'private static final String TAG =',
         'private static final int QUICK_READ_PLUS_MENU_ID = -1464350004; private static final String TAG =', 9),
    )
    results = []
    for name, key, old, new, check_index in cases:
        require(old in texts[key], 'self-test mutation anchor changed: ' + name)
        changed = dict(texts)
        changed[key] = changed[key].replace(old, new)
        checks = verify({source_key: Scope(tokens(text), FILES[source_key])
                         for source_key, text in changed.items()})
        require(checks[check_index]['status'] == 'FAIL', 'missed expected regression: ' + name)
        results.append({'name': name, 'status': 'REJECTED'})
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=ROOT, help='Actual checkout root to read')
    parser.add_argument('--self-test', action='store_true', help='Reject eight in-memory source regressions')
    args = parser.parse_args()
    report = {
        'status': 'FAIL', 'mode': 'current-source-static-topbar-contracts',
        'scope': 'Token-scoped source guard only; not compilation, APK/DEX, ART/Xposed or device/UI verification.',
        'apk_verified': False, 'art_verified': False, 'device_ui_verified': False,
        'sources': {}, 'checks': [],
    }
    try:
        sources = {}
        texts = {}
        for key, relative in FILES.items():
            path = args.root / relative
            text = path.read_text(encoding='utf-8')
            require(bool(text.strip()), 'Empty source file: ' + str(path))
            texts[key] = text
            sources[key] = Scope(tokens(text), relative)
            report['sources'][relative] = {
                'sha256': hashlib.sha256(text.encode('utf-8')).hexdigest(),
                'lines': len(text.splitlines()),
            }
        report['checks'] = verify(sources)
        require(len(report['checks']) == 10, 'Refusing empty or incomplete check inventory')
        if args.self_test:
            require(all(item['status'] == 'PASS' for item in report['checks']),
                    'self-test requires a passing source baseline')
            report['mutations'] = self_test(texts)
        report['status'] = ('PASS' if all(item['status'] == 'PASS' for item in report['checks']) else 'FAIL')
    except (OSError, UnicodeError, ValueError) as error:
        report['error'] = str(error)
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if report['status'] == 'PASS' else 1


if __name__ == '__main__':
    sys.exit(main())
