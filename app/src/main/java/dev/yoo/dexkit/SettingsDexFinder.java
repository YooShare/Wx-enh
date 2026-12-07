package dev.yoo.dexkit;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.SparseArray;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.BaseAdapter;

import dev.yoo.utils.HLog;
import dev.yoo.utils.KavaReflector;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.result.ClassData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** Independent top-bar and QuickTerminate plus-menu contracts; no list-entry injection. */
public class SettingsDexFinder {
    private static final String TAG = "[Yoo:SettingsDex]";
    private static final String MAIN_SETTINGS =
            "com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI";
    // Existing reference SettingsDexFinder.resolveModernFramework() and baseline
    // WECHAT_8078_TOPBAR_EVIDENCE document this inheritance anchor. The reference
    // itself still uses a fixed Activity name; the unique-descendant search is new.
    private static final String BASE_SETTINGS =
            "com.tencent.mm.plugin.setting.ui.setting_new.base.BaseSettingPrefUI";
    private static final String CORE_PREFS = "Yoo_settings_topbar_dex_cache";
    private static final String PLUS_PREFS = "Yoo_settings_plus_dex_cache";
    private static final String SCHEMA = "settings-topbar-structure-v4";
    private static final String ACTIVITY = SCHEMA + ".activity";
    private static final String ACTIVITY_RUNTIME = SCHEMA + ".runtime";
    private static final String MENU = SCHEMA + ".menu";
    private static final String CREATE = SCHEMA + ".create";
    private static final String RESUME = SCHEMA + ".resume";
    private static final String PLUS_ADAPTER = "settings-plus-unique-v4.adapter";
    private static final String PLUS_CLICK = "settings-plus-unique-v4.click";
    private static final int MAX_SETTINGS_CLASSES = 128;

    private final DexKitBridge dexKit;
    private final ClassLoader classLoader;
    private final Context context;

    public Class<?> mainSettingsUIClass;
    public Class<?> plusSubMenuHelperClass;
    public Method plusSubMenuAdapterMethod;
    public Method plusSubMenuOnItemClickMethod;

    public SettingsDexFinder(DexKitBridge dexKit, ClassLoader classLoader) {
        this(dexKit, classLoader, null);
    }

    public SettingsDexFinder(DexKitBridge dexKit, ClassLoader classLoader, Context context) {
        this.dexKit = dexKit;
        this.classLoader = classLoader;
        this.context = context;
    }

    public void resolveAll() { resolveAll(true); }

    public void resolveAll(boolean includePlusMenu) {
        resolveCore();
        if (includePlusMenu) resolvePlusMenu();
    }

    public boolean resolveCore() {
        mainSettingsUIClass = null;
        try {
            String key = runtimeKey(); // Re-read on every attempt, including retries.
            SharedPreferences prefs = preferences(CORE_PREFS);
            Class<?> base = KavaReflector.loadClass(BASE_SETTINGS, classLoader);
            if (base == null || !Activity.class.isAssignableFrom(base)) {
                HLog.e(TAG + " 顶栏继承锚不可用: " + BASE_SETTINGS);
                return false;
            }
            // Preserve the current named fast path; still verify its actual runtime contract.
            Class<?> target = KavaReflector.loadClass(MAIN_SETTINGS, classLoader);
            if (!validTopBarActivity(target, base)) target = loadCoreCache(prefs, key, base);
            if (target == null) target = findUniqueSettingsActivity(base);
            if (target == null || !runtimeUnchanged(key)) return false;
            mainSettingsUIClass = target;
            saveCoreCache(prefs, key, target);
            return true;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Throwable failure) {
            HLog.e(TAG + " 顶栏定位失败", failure);
            return false;
        }
    }

    public boolean resolvePlusMenu() {
        plusSubMenuHelperClass = null;
        plusSubMenuAdapterMethod = null;
        plusSubMenuOnItemClickMethod = null;
        try {
            String key = runtimeKey();
            SharedPreferences prefs = preferences(PLUS_PREFS);
            Class<?> target = loadPlusCache(prefs, key);
            if (target == null) {
                FindClass query = new FindClass();
                ClassMatcher matcher = new ClassMatcher();
                matcher.usingEqStrings("MicroMsg.PlusSubMenuHelper");
                query.matcher(matcher);
                Set<Class<?>> candidates = new LinkedHashSet<>();
                for (ClassData data : dexKit.findClass(query)) {
                    Class<?> candidate = KavaReflector.loadClass(data.getName(), classLoader);
                    if (validPlusHelper(candidate)) candidates.add(candidate);
                }
                if (candidates.size() != 1) {
                    HLog.e(TAG + " PlusSubMenuHelper 唯一性校验失败: " + candidates.size());
                    return false;
                }
                target = candidates.iterator().next();
            }
            if (!runtimeUnchanged(key)) return false;
            plusSubMenuHelperClass = target;
            plusSubMenuAdapterMethod = findPlusAdapter(target);
            plusSubMenuOnItemClickMethod = findPlusClick(target);
            savePlusCache(prefs, key);
            return true;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Throwable failure) {
            HLog.e(TAG + " PlusSubMenuHelper 定位失败", failure);
            return false;
        }
    }

    private Class<?> findUniqueSettingsActivity(Class<?> base) {
        // Search only the evidenced settings inheritance tree, never all Activities.
        List<Class<?>> pending = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        Set<Class<?>> candidates = new LinkedHashSet<>();
        pending.add(base);
        for (int index = 0; index < pending.size(); index++) {
            Class<?> parent = pending.get(index);
            if (!visited.add(parent.getName())) continue;
            if (visited.size() > MAX_SETTINGS_CLASSES) {
                HLog.e(TAG + " 顶栏继承候选超过查询上限，停止定位");
                return null;
            }
            FindClass query = new FindClass();
            ClassMatcher matcher = new ClassMatcher();
            matcher.superClass(parent.getName());
            query.matcher(matcher);
            for (ClassData data : dexKit.findClass(query)) {
                Class<?> candidate = KavaReflector.loadClass(data.getName(), classLoader);
                if (candidate == null) {
                    HLog.e(TAG + " 顶栏候选无法加载，无法证明唯一性: " + data.getName());
                    return null;
                }
                if (candidate == base || !base.isAssignableFrom(candidate)) continue;
                if (!visited.contains(candidate.getName()) && !pending.contains(candidate)) {
                    pending.add(candidate);
                    if (pending.size() > MAX_SETTINGS_CLASSES) {
                        HLog.e(TAG + " 顶栏继承候选超过查询上限，停止定位");
                        return null;
                    }
                }
                if (validTopBarActivity(candidate, base)) candidates.add(candidate);
            }
        }
        if (candidates.size() != 1) {
            HLog.e(TAG + " 顶栏 Activity 唯一性校验失败: " + candidates.size());
            return null;
        }
        return candidates.iterator().next();
    }

    private boolean validTopBarActivity(Class<?> type, Class<?> base) {
        return type != null && type != base && !type.isInterface()
                && !KavaReflector.isAbstract(type.getModifiers())
                && Activity.class.isAssignableFrom(type) && base.isAssignableFrom(type)
                && topBarMethod(type) != null
                && uniqueConcreteVoid(type, "onCreate", Bundle.class) != null
                && uniqueConcreteVoid(type, "onResume") != null;
    }

    private Method topBarMethod(Class<?> type) {
        return uniqueConcreteVoid(type, "addTextOptionMenu", int.class, String.class,
                MenuItem.OnMenuItemClickListener.class);
    }

    private Method uniqueConcreteVoid(Class<?> type, String name, Class<?>... params) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            Method match = null;
            for (Method method : KavaReflector.declaredMethods(current)) {
                if (!name.equals(method.getName()) || !Arrays.equals(params, method.getParameterTypes())) continue;
                if (match != null) return null;
                match = method;
            }
            if (match != null) {
                return match.getReturnType() == void.class && !KavaReflector.isStatic(match)
                        && !KavaReflector.isAbstract(match) ? match : null;
            }
        }
        return null;
    }

    private boolean validPlusHelper(Class<?> type) {
        return type != null && !type.isInterface() && !KavaReflector.isAbstract(type.getModifiers())
                && findPlusClick(type) != null && findPlusAdapter(type) != null
                && hasInstanceField(type, SparseArray.class) && hasInstanceField(type, Context.class);
    }

    private Method findPlusClick(Class<?> type) {
        Method found = null;
        for (Method method : KavaReflector.declaredMethods(type)) {
            Class<?>[] params = method.getParameterTypes();
            if ("onItemClick".equals(method.getName()) && method.getReturnType() == void.class
                    && !KavaReflector.isStatic(method) && !KavaReflector.isAbstract(method)
                    && params.length == 4 && AdapterView.class.isAssignableFrom(params[0])
                    && View.class.isAssignableFrom(params[1]) && params[2] == int.class && params[3] == long.class) {
                if (found != null) return null;
                found = method;
            }
        }
        return found;
    }

    private Method findPlusAdapter(Class<?> type) {
        Method found = null;
        for (Method method : KavaReflector.declaredMethods(type)) {
            if (!KavaReflector.isStatic(method) && !KavaReflector.isAbstract(method)
                    && method.getParameterCount() == 0 && BaseAdapter.class.isAssignableFrom(method.getReturnType())) {
                if (found != null) return null;
                found = method;
            }
        }
        return found;
    }

    private boolean hasInstanceField(Class<?> type, Class<?> fieldType) {
        for (Field field : KavaReflector.declaredFields(type)) {
            if (!KavaReflector.isStatic(field) && fieldType.isAssignableFrom(field.getType())) return true;
        }
        return false;
    }

    private SharedPreferences preferences(String name) {
        if (context == null) return null;
        try {
            return DexMethodCache.INSTANCE.prefs(context, name);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Throwable failure) {
            HLog.e(TAG + " 定位缓存不可用: " + name, failure);
            return null;
        }
    }

    private String runtimeKey() {
        return context != null ? DexMethodCache.INSTANCE.runtimeKey(context, classLoader) : "";
    }

    private boolean runtimeUnchanged(String key) {
        if (key.equals(runtimeKey())) return true;
        HLog.e(TAG + " 定位期间宿主 runtimeKey 已变化，等待重新定位");
        return false;
    }

    private Class<?> loadCoreCache(SharedPreferences prefs, String key, Class<?> base) {
        if (prefs == null || key.isEmpty()) return null;
        try {
            // Metadata is also bound to the FULL key; method-cache namespaces need not
            // clear unrelated entries when this runtime changes.
            if (!key.equals(prefs.getString(ACTIVITY_RUNTIME, ""))) return null;
            Method menu = DexMethodCache.INSTANCE.load(prefs, key, classLoader, MENU);
            Method create = DexMethodCache.INSTANCE.load(prefs, key, classLoader, CREATE);
            Method resume = DexMethodCache.INSTANCE.load(prefs, key, classLoader, RESUME);
            Class<?> target = KavaReflector.loadClass(prefs.getString(ACTIVITY, ""), classLoader);
            if (!validTopBarActivity(target, base) || !topBarMethod(target).equals(menu)
                    || !uniqueConcreteVoid(target, "onCreate", Bundle.class).equals(create)
                    || !uniqueConcreteVoid(target, "onResume").equals(resume)) return null;
            return target;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Throwable failure) {
            HLog.e(TAG + " 顶栏缓存校验失败", failure);
            return null;
        }
    }

    private void saveCoreCache(SharedPreferences prefs, String key, Class<?> target) {
        if (prefs == null || key.isEmpty()) return;
        try {
            if (!runtimeUnchanged(key)) return;
            DexMethodCache.INSTANCE.save(prefs, key, MENU, topBarMethod(target));
            DexMethodCache.INSTANCE.save(prefs, key, CREATE, uniqueConcreteVoid(target, "onCreate", Bundle.class));
            DexMethodCache.INSTANCE.save(prefs, key, RESUME, uniqueConcreteVoid(target, "onResume"));
            prefs.edit().putString(ACTIVITY_RUNTIME, key).putString(ACTIVITY, target.getName()).apply();
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Throwable failure) {
            HLog.e(TAG + " 顶栏缓存写入失败", failure);
        }
    }

    private Class<?> loadPlusCache(SharedPreferences prefs, String key) {
        if (prefs == null || key.isEmpty()) return null;
        try {
            Method adapter = DexMethodCache.INSTANCE.load(prefs, key, classLoader, PLUS_ADAPTER);
            Method click = DexMethodCache.INSTANCE.load(prefs, key, classLoader, PLUS_CLICK);
            if (adapter == null || click == null || adapter.getDeclaringClass() != click.getDeclaringClass()) return null;
            Class<?> target = adapter.getDeclaringClass();
            return validPlusHelper(target) && adapter.equals(findPlusAdapter(target))
                    && click.equals(findPlusClick(target)) ? target : null;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Throwable failure) {
            HLog.e(TAG + " 加号菜单缓存校验失败", failure);
            return null;
        }
    }

    private void savePlusCache(SharedPreferences prefs, String key) {
        if (prefs == null || key.isEmpty()) return;
        try {
            if (!runtimeUnchanged(key)) return;
            DexMethodCache.INSTANCE.save(prefs, key, PLUS_ADAPTER, plusSubMenuAdapterMethod);
            DexMethodCache.INSTANCE.save(prefs, key, PLUS_CLICK, plusSubMenuOnItemClickMethod);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Throwable failure) {
            HLog.e(TAG + " 加号菜单缓存写入失败", failure);
        }
    }
}
