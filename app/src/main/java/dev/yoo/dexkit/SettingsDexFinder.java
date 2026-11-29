package dev.yoo.dexkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.SparseArray;
import android.view.View;
import android.widget.AdapterView;
import android.widget.BaseAdapter;

import dev.yoo.hooks.api.runtime.WeChatVersionApi;
import dev.yoo.preferences.YooStorage;
import dev.yoo.utils.KavaReflector;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.result.ClassData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import dev.yoo.compat.xposed.XposedBridge;

/**
 * 微信 8.0.78 (3180) 设置顶栏与 LauncherUI 加号菜单的定位和缓存。
 *
 * 顶栏只需要明文 MainSettingsUI；生命周期及原生文字菜单 API 由
 * SettingsTopBarEntry 经 KavaReflector 递归解析。不再定位或缓存列表代理结构。
 * 加号菜单 helper 的 DexKit 定位和独立缓存保持原样。
 */
public class SettingsDexFinder {

    private static final String TAG = "[Yoo:SettingsDex]";
    private static final String CACHE_PREFS = "Yoo_settings_dex_cache";
    private static final String CACHE_COMPLETE = "cache.complete";
    private static final String CACHE_SCHEMA_VERSION = "settings-topbar-v3";
    private static final String CACHE_KEY = "cache.key";
    private static final String CACHE_CORE_COMPLETE = "cache.core.complete";
    private static final String CACHE_PLUS_COMPLETE = "cache.plus.complete";
    private static final boolean VERBOSE = false;

    private final DexKitBridge dexKit;
    private final ClassLoader classLoader;
    private final SharedPreferences cachePrefs;
    private final String runtimeCacheKey;
    private boolean resolutionFailed;

    private static final String[] CORE_CACHE_FIELDS = {
            "mainSettingsUIClass"
    };
    private static final String[] PLUS_CACHE_FIELDS = {
            "plusSubMenuHelperClass", "plusSubMenuAdapterMethod",
            "plusSubMenuOnItemClickMethod"
    };

    public Class<?> mainSettingsUIClass;

    // ===== LauncherUI 右上角加号菜单 =====
    public Class<?> plusSubMenuHelperClass;              // MicroMsg.PlusSubMenuHelper
    public Method plusSubMenuAdapterMethod;              // 返回 BaseAdapter 的菜单适配器方法
    public Method plusSubMenuOnItemClickMethod;          // onItemClick(AdapterView, View, int, long)

    public SettingsDexFinder(DexKitBridge dexKit, ClassLoader classLoader) {
        this(dexKit, classLoader, null);
    }

    public SettingsDexFinder(DexKitBridge dexKit, ClassLoader classLoader, Context context) {
        this.dexKit = dexKit;
        this.classLoader = classLoader;
        this.cachePrefs = context != null ? YooStorage.preferences(context, CACHE_PREFS) : null;
        this.runtimeCacheKey = WeChatVersionApi.buildCacheKey(context, classLoader);
    }

    public void resolveAll() {
        resolveAll(true);
    }

    public void resolveAll(boolean includePlusMenu) {
        boolean coreReady = loadCache(false);
        if (!coreReady) {
            resolutionFailed = false;
            resolveMissingTargets();
            if (!resolutionFailed) saveCache(false);
        }
        if (includePlusMenu && !loadCache(true)) {
            resolutionFailed = false;
            resolvePlusSubMenuHelper();
            if (!resolutionFailed) saveCache(true);
        }
        logDetail("设置Dex 缓存处理完成: " + shortKey(runtimeCacheKey));
    }

    private void resolveMissingTargets() {
        mainSettingsUIClass = KavaReflector.loadClass(
                "com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI", classLoader);
        if (mainSettingsUIClass == null) {
            resolutionFailed = true;
            dev.yoo.utils.HLog.e(TAG + " 微信8.0.78(3180) 顶栏目标不可用: "
                    + "com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI");
        }
    }

    // ===== LauncherUI 右上角加号菜单 (MicroMsg.PlusSubMenuHelper) =====
    private void resolvePlusSubMenuHelper() {
        if (plusSubMenuHelperClass != null
                && plusSubMenuAdapterMethod != null
                && plusSubMenuOnItemClickMethod != null) {
            return;
        }
        try {
            FindClass fc = new FindClass();
            ClassMatcher cm = new ClassMatcher();
            cm.usingStrings(Arrays.asList("MicroMsg.PlusSubMenuHelper"));
            fc.matcher(cm);
            List<ClassData> results = dexKit.findClass(fc);
            for (ClassData cd : results) {
                try {
                    Class<?> cl = KavaReflector.loadClass(cd.getName(), classLoader);
                    Method clickMethod = findPlusSubMenuClickMethod(cl);
                    Method adapterMethod = findPlusSubMenuAdapterMethod(cl);
                    if (clickMethod == null || adapterMethod == null) continue;
                    if (!hasInstanceFieldAssignableTo(cl, SparseArray.class)) continue;
                    if (!hasInstanceFieldAssignableTo(cl, Context.class)) continue;

                    plusSubMenuHelperClass = cl;
                    plusSubMenuOnItemClickMethod = clickMethod;
                    plusSubMenuAdapterMethod = adapterMethod;
                    logDetail("PlusSubMenuHelper: " + cl.getName()
                            + ", adapter=" + adapterMethod.getName());
                    return;
                } catch (Throwable ignored) {
                }
            }
            logDetail("PlusSubMenuHelper 未找到");
        } catch (Throwable e) {
            resolutionFailed = true;
            dev.yoo.utils.HLog.e(TAG + " PlusSubMenuHelper 失败: " + e.getMessage(), e);
        }
    }

    private Method findPlusSubMenuClickMethod(Class<?> cl) {
        for (Method m : KavaReflector.declaredMethods(cl)) {
            Class<?>[] p = m.getParameterTypes();
            if ("onItemClick".equals(m.getName())
                    && m.getReturnType() == void.class
                    && p.length == 4
                    && AdapterView.class.isAssignableFrom(p[0])
                    && View.class.isAssignableFrom(p[1])
                    && p[2] == int.class
                    && p[3] == long.class) {
                return m;
            }
        }
        return null;
    }

    private Method findPlusSubMenuAdapterMethod(Class<?> cl) {
        for (Method m : KavaReflector.declaredMethods(cl)) {
            if (m.getParameterCount() == 0
                    && BaseAdapter.class.isAssignableFrom(m.getReturnType())) {
                return m;
            }
        }
        return null;
    }

    private boolean hasInstanceFieldAssignableTo(Class<?> cl, Class<?> targetType) {
        for (Field field : KavaReflector.declaredFields(cl)) {
            if (!KavaReflector.isStatic(field)
                    && targetType.isAssignableFrom(field.getType())) {
                return true;
            }
        }
        return false;
    }

    private void logDetail(String message) {
        if (VERBOSE) {
            XposedBridge.log(TAG + " " + message);
        }
    }

    private boolean loadCache(boolean includePlusMenu) {
        if (cachePrefs == null || runtimeCacheKey == null || runtimeCacheKey.length() == 0) return false;
        try {
            String savedKey = cachePrefs.getString(CACHE_KEY, "");
            if (!DexCacheIdentity.sameRuntime(savedKey, runtimeCacheKey)) {
                resetCacheForRuntimeKey();
                return false;
            }
            // Old list-entry schemas are discarded once, before loading descriptors.
            String completedSchema;
            try {
                completedSchema = cachePrefs.getString(CACHE_COMPLETE, "");
            } catch (ClassCastException e) {
                resetCacheForRuntimeKey();
                return false;
            }
            if (!CACHE_SCHEMA_VERSION.equals(completedSchema)) {
                resetCacheForRuntimeKey();
                return false;
            }
            boolean coreComplete = cachePrefs.getBoolean(CACHE_CORE_COMPLETE, false);
            boolean plusComplete = cachePrefs.getBoolean(CACHE_PLUS_COMPLETE, false);
            loadAllCachedTargets();
            if (!coreComplete || !cacheFieldsValid(CORE_CACHE_FIELDS)
                    || mainSettingsUIClass == null) return false;
            return !includePlusMenu || (plusComplete && cacheFieldsValid(PLUS_CACHE_FIELDS));
        } catch (Throwable e) {
            logDetail("读取设置Dex缓存失败: " + e.getMessage());
            return false;
        }
    }

    private void loadAllCachedTargets() {
        mainSettingsUIClass = loadClass("mainSettingsUIClass");
        plusSubMenuHelperClass = loadClass("plusSubMenuHelperClass");
        plusSubMenuAdapterMethod = loadMethod("plusSubMenuAdapterMethod");
        plusSubMenuOnItemClickMethod = loadMethod("plusSubMenuOnItemClickMethod");
    }

    private boolean cacheFieldsValid(String[] fields) {
        for (String key : fields) {
            String value = cachePrefs.getString(key, null);
            if (value == null) return false;
            if (!value.isEmpty() && cachedTarget(key) == null) return false;
        }
        return true;
    }

    private Object cachedTarget(String key) {
        if ("mainSettingsUIClass".equals(key)) return mainSettingsUIClass;
        if ("plusSubMenuHelperClass".equals(key)) return plusSubMenuHelperClass;
        if ("plusSubMenuAdapterMethod".equals(key)) return plusSubMenuAdapterMethod;
        if ("plusSubMenuOnItemClickMethod".equals(key)) return plusSubMenuOnItemClickMethod;
        return null;
    }

    private void resetCacheForRuntimeKey() {
        try {
            cachePrefs.edit().clear().putString(CACHE_KEY, runtimeCacheKey).commit();
        } catch (Throwable ignored) {
        }
    }

    private void saveCache(boolean plusOnly) {
        if (cachePrefs == null || runtimeCacheKey == null || runtimeCacheKey.length() == 0) return;
        try {
            String savedKey = cachePrefs.getString(CACHE_KEY, "");
            SharedPreferences.Editor editor = cachePrefs.edit();
            if (!DexCacheIdentity.sameRuntime(savedKey, runtimeCacheKey)) {
                editor.clear();
            }
            if (savedKey == null || savedKey.isEmpty() || !DexCacheIdentity.sameRuntime(savedKey, runtimeCacheKey)) {
                editor.putString(CACHE_KEY, runtimeCacheKey);
            }
            if (!plusOnly) {
                putClass(editor, "mainSettingsUIClass", mainSettingsUIClass);
            }
            if (plusOnly) {
                putClass(editor, "plusSubMenuHelperClass", plusSubMenuHelperClass);
                putMethod(editor, "plusSubMenuAdapterMethod", plusSubMenuAdapterMethod);
                putMethod(editor, "plusSubMenuOnItemClickMethod", plusSubMenuOnItemClickMethod);
            }
            editor.putBoolean(plusOnly ? CACHE_PLUS_COMPLETE : CACHE_CORE_COMPLETE, true);
            editor.putString(CACHE_COMPLETE, CACHE_SCHEMA_VERSION);
            editor.apply();
        } catch (Throwable e) {
            logDetail("保存设置Dex缓存失败: " + e.getMessage());
        }
    }

    private void putClass(SharedPreferences.Editor editor, String key, Class<?> value) {
        editor.putString(key, value != null ? value.getName() : "");
    }

    private void putMethod(SharedPreferences.Editor editor, String key, Method value) {
        editor.putString(key, value != null ? value.getDeclaringClass().getName() + "#" + value.getName() + descriptor(value) : "");
    }

    private String descriptor(Method method) {
        StringBuilder sb = new StringBuilder("(");
        Class<?>[] params = method.getParameterTypes();
        for (int i = 0; i < params.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(params[i].getName());
        }
        return sb.append(')').toString();
    }

    private Class<?> loadClass(String key) {
        try {
            String name = cachePrefs != null ? cachePrefs.getString(key, "") : "";
            if (name == null || name.isEmpty()) return null;
            return KavaReflector.loadClass(name, classLoader);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Method loadMethod(String key) {
        try {
            String spec = cachePrefs != null ? cachePrefs.getString(key, "") : "";
            if (spec == null || spec.length() == 0) return null;
            return loadMethodSpec(spec);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Method loadMethodSpec(String spec) {
        try {
            int hash = spec.indexOf('#');
            int left = spec.indexOf('(', hash + 1);
            int right = spec.indexOf(')', left + 1);
            if (hash <= 0 || left <= hash || right < left) return null;
            Class<?> owner = KavaReflector.loadClass(spec.substring(0, hash), classLoader);
            String name = spec.substring(hash + 1, left);
            String paramsText = spec.substring(left + 1, right);
            Class<?>[] params = parseParamTypes(paramsText);
            return KavaReflector.findDeclaredMethod(owner, name, params);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Class<?>[] parseParamTypes(String paramsText) throws ClassNotFoundException {
        if (paramsText == null || paramsText.length() == 0) return new Class<?>[0];
        String[] names = paramsText.split(",");
        Class<?>[] result = new Class<?>[names.length];
        for (int i = 0; i < names.length; i++) {
            result[i] = typeOf(names[i].trim());
        }
        return result;
    }

    private Class<?> typeOf(String name) throws ClassNotFoundException {
        if ("boolean".equals(name)) return boolean.class;
        if ("byte".equals(name)) return byte.class;
        if ("char".equals(name)) return char.class;
        if ("short".equals(name)) return short.class;
        if ("int".equals(name)) return int.class;
        if ("long".equals(name)) return long.class;
        if ("float".equals(name)) return float.class;
        if ("double".equals(name)) return double.class;
        if ("void".equals(name)) return void.class;
        return KavaReflector.loadClass(name, classLoader);
    }

    private String shortKey(String key) {
        if (key == null) return "";
        return key.length() <= 80 ? key : key.substring(0, 80) + "...";
    }
}
