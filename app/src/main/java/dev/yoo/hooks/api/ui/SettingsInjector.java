package dev.yoo.hooks.api.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CancellationException;

import dev.yoo.compat.xposed.XC_MethodHook;
import dev.yoo.compat.xposed.XposedBridge;
import dev.yoo.compat.xposed.XposedHelpers;

import dev.yoo.dexkit.SettingsDexFinder;
import dev.yoo.hooks.core.HookRegistry;
import dev.yoo.hooks.items.quickread.QuickMarkReadRuntime;
import dev.yoo.feature.terminate.QuickTerminateRuntime;
import dev.yoo.hooks.items.settings.SettingsEntrySettings;
import dev.yoo.ui.SettingsUI;
import dev.yoo.utils.KavaReflector;

/**
 * SettingsInjector - 微信 8.0.78 / 8.0.80 设置页的原生顶栏入口。
 *
 * SettingsTopBarEntry 只在 MainSettingsUI 安装 Wx-enh 文字 action；
 * 不修改设置列表，加号菜单沿用共享 Hook，仅展示快捷终止。
 */
public class SettingsInjector {

    private static final String TAG = "[Yoo:SettingsInjector]";
    private static final String PREFS_TITLE = "Wx-enh";
    private static final String MODULE_TAG = "Yoo";
    private static final int YOO_PLUS_MENU_ID = -1464350002;
    private static final int YOO_PLUS_LONG_PRESS_TAG = -1464350003;
    private static final int QUICK_READ_PLUS_MENU_ID = -1464350004;
    private static final String QUICK_READ_PLUS_MENU_TITLE = "全部已读";
    private static final int QUICK_TERMINATE_PLUS_MENU_ID = 0x57584551; // Wx-enh-specific menu identity
    private static final String QUICK_TERMINATE_PLUS_MENU_TITLE = "快捷终止";
    private static final int PLUGIN_AGENT_PLUS_MENU_ID = -1464350005;
    private static final String PLUGIN_AGENT_PLUS_MENU_TITLE = "插件 Agent";

    private final Context hostContext;
    private final ClassLoader classLoader;
    private final SettingsDexFinder dex;
    private final HashSet<Class<?>> plusMenuAdapterViewHookedClasses = new HashSet<>();

    public SettingsInjector(Context context, ClassLoader classLoader, SettingsDexFinder dex,
                            SettingsEntrySettings entrySettings) {
        this.hostContext = context != null && context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        this.classLoader = classLoader;
        this.dex = dex;
        // Keep the public constructor signature; top-bar entry has no proxy/cache directory.
    }

    /**
     * 安装全部注入 Hook（对应 WeKit onEnable）。
     */
    public void hookSettings() {
        hookSettingsTopBar();
        // Module configuration stays in native Settings; the plus menu only adds QuickTerminate.
        hookPlusMenu();
    }

    public boolean hookSettingsTopBar() {
        return SettingsTopBarEntry.hook(dex.mainSettingsUIClass);
    }

    public boolean hookPlusMenu() {
        return hookLauncherPlusMenu();
    }

    private boolean isPlusMenuEnabled() {
        return false; // Wx-enh configuration is only in native WeChat Settings.
    }

    private boolean isQuickReadPlusMenuEnabled() {
        return false; // Keep the unrelated global read-all menu absent.
    }

    private boolean isQuickTerminatePlusMenuEnabled() {
        return QuickTerminateRuntime.isEnabled(hostContext);
    }

    private boolean isPluginAgentPlusMenuEnabled() {
        return false; // Agent is excluded even when an old preference exists.
    }

    private boolean isPlusMenuHookRequired() {
        return isPlusMenuEnabled()
                || isPluginAgentPlusMenuEnabled()
                || isQuickReadPlusMenuEnabled()
                || isQuickTerminatePlusMenuEnabled();
    }

    private boolean isPlusLongPressEnabled() {
        return false;
    }

    // ========================================================================
    // hookLauncherUi — 对应 WeKit hookLauncherUi()
    // ========================================================================

    /**
     * Hook LauncherUI 的 onCreate 和 onNewIntent。
     * 当 Intent 包含模块 extra 时，打开模块设置页。
     */
    private void hookLauncherUi() {
        try {
            Class<?> launcherClass = KavaReflector.loadClass(
                    "com.tencent.mm.ui.LauncherUI", classLoader);
            if (launcherClass == null) return;

            // Hook onCreate
            HookRegistry.get().add(XposedHelpers.findAndHookMethod(launcherClass, "onCreate",
                    android.os.Bundle.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Activity activity = (Activity) param.thisObject;
                                Intent intent = activity.getIntent();
                                if (intent != null && intent.hasExtra(MODULE_TAG)) {
                                    new Handler(Looper.getMainLooper()).postDelayed(
                                            () -> showModuleSettingsPage(activity), 500);
                                }
                            } catch (Throwable ignored) {}
                        }
                    }));

            // Hook onNewIntent
            HookRegistry.get().add(XposedHelpers.findAndHookMethod(launcherClass, "onNewIntent",
                    Intent.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Activity activity = (Activity) param.thisObject;
                                Intent intent = (Intent) param.args[0];
                                if (intent != null && intent.hasExtra(MODULE_TAG)) {
                                    showModuleSettingsPage(activity);
                                }
                            } catch (Throwable ignored) {}
                        }
                    }));

        } catch (Throwable e) {
            dev.yoo.utils.HLog.e(TAG + " [LauncherUI] Hook 失败: " + e.getMessage(), e);
        }
    }

    // ========================================================================
    // hookLauncherPlusLongPress — LauncherUI 右上角加号长按入口
    // ========================================================================

    private void hookLauncherPlusLongPress() {
        try {
            hookLauncherPlusActionViewConstructors();
        } catch (Throwable e) {
            dev.yoo.utils.HLog.e(TAG + " [PlusLongPress] Hook 失败: " + e.getMessage(), e);
        }
    }

    private boolean hookLauncherPlusActionViewConstructors() {
        try {
            Class<?> plusActionViewClass = KavaReflector.loadClass(
                    "com.tencent.mm.ui.HomeUI$PlusActionView", classLoader);
            if (plusActionViewClass == null) return false;
            for (XC_MethodHook.Unhook unhook : XposedBridge.hookAllConstructors(
                    plusActionViewClass,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                markPlusView(resolvePlusActionRealView(param.thisObject));
                            } catch (Throwable e) {
                                dev.yoo.utils.HLog.e(TAG + " [PlusLongPress] 绑定加号入口失败: " + e.getMessage(), e);
                            }
                        }
                    })) {
                HookRegistry.get().add(unhook);
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private void markPlusView(View plusView) {
        if (plusView == null) return;
        if (isMarkedPlusView(plusView)) return;
        plusView.setTag(YOO_PLUS_LONG_PRESS_TAG, Boolean.TRUE);
        plusView.setOnLongClickListener(view -> {
            return openPlusLongPressSettings(view);
        });
    }

    private boolean isMarkedPlusView(View view) {
        return view != null && Boolean.TRUE.equals(view.getTag(YOO_PLUS_LONG_PRESS_TAG));
    }

    private boolean openPlusLongPressSettings(View view) {
        try {
            if (view == null) return false;
            Context context = view.getContext();
            if (context == null) return false;
            showModuleSettingsPage(context);
            return true;
        } catch (Throwable e) {
            dev.yoo.utils.HLog.e(TAG + " [PlusLongPress] 长按打开失败: " + e.getMessage(), e);
            return false;
        }
    }

    private View resolvePlusActionRealView(Object plusAction) {
        if (plusAction instanceof View) {
            return (View) plusAction;
        }
        if (plusAction == null || !classNameContains(plusAction.getClass(), "HomeUI$PlusActionView")) {
            return null;
        }
        try {
            Object value = KavaReflector.invokeMethod(plusAction, "h");
            return value instanceof View ? (View) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean classNameContains(Class<?> clazz, String needle) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            String name = current.getName();
            if (name.contains(needle)) {
                return true;
            }
            current = current.getSuperclass();
        }
        return false;
    }

    // ========================================================================
    // hookLauncherPlusMenu — LauncherUI 右上角加号菜单入口
    // ========================================================================

    private boolean hookLauncherPlusMenu() {
        if (dex.plusSubMenuHelperClass == null
                || dex.plusSubMenuAdapterMethod == null
                || dex.plusSubMenuOnItemClickMethod == null) {
            dev.yoo.utils.HLog.e(TAG + " [PlusMenu] 定位未完成，等待独立补装");
            return false;
        }

        List<XC_MethodHook.Unhook> attempt = new ArrayList<>();
        try {
            attempt.add(HookRegistry.get().hook(dex.plusSubMenuAdapterMethod, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        BaseAdapter adapter = param.getResult() instanceof BaseAdapter
                                ? (BaseAdapter) param.getResult()
                                : null;
                        appendEnabledPlusMenuItems(param.thisObject, adapter);
                    } catch (Throwable e) {
                        dev.yoo.utils.HLog.e(TAG + " [PlusMenu] 添加入口失败: " + e.getMessage(), e);
                    }
                }
            }));

            attempt.add(HookRegistry.get().hook(dex.plusSubMenuOnItemClickMethod, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args == null || param.args.length < 3) return;
                        int position = (int) param.args[2];
                        int itemId = readPlusMenuItemId(param.thisObject, position);
                        if (itemId == Integer.MIN_VALUE) {
                            return;
                        }

                        param.setResult(null);
                        dismissPlusMenu(param.thisObject);
                        if (itemId == QUICK_TERMINATE_PLUS_MENU_ID) {
                            QuickTerminateRuntime.terminateCurrentProcess();
                            return;
                        }

                        Context context = findContextFieldValue(param.thisObject);
                        if (context == null) return;
                        if (itemId == YOO_PLUS_MENU_ID) {
                            showModuleSettingsPage(context);
                        } else if (itemId == PLUGIN_AGENT_PLUS_MENU_ID) {
                            showScriptPluginAgentPage(context);
                        } else if (itemId == QUICK_READ_PLUS_MENU_ID) {
                            QuickMarkReadRuntime.markAllRead(context, true);
                        }
                    } catch (Throwable e) {
                        dev.yoo.utils.HLog.e(TAG + " [PlusMenu] 处理菜单点击失败: " + e.getMessage(), e);
                    }
                }
            }));

            hookPlusMenuPopulateAndShowMethods(dex.plusSubMenuHelperClass, attempt);
            if (attempt.contains(null)) throw new IllegalStateException("PlusMenu Hook 无句柄");
            return true;
        } catch (CancellationException cancelled) {
            rollbackPlusHooks(attempt);
            throw cancelled;
        } catch (Throwable e) {
            rollbackPlusHooks(attempt);
            dev.yoo.utils.HLog.e(TAG + " [PlusMenu] Hook 失败: " + e.getMessage(), e);
            return false;
        }
    }

    private void rollbackPlusHooks(List<XC_MethodHook.Unhook> attempt) {
        for (int index = attempt.size() - 1; index >= 0; index--) {
            try {
                HookRegistry.get().unhook(attempt.get(index));
            } catch (Throwable failure) {
                dev.yoo.utils.HLog.e(TAG + " [PlusMenu] 回滚失败", failure);
            }
        }
    }

    private void appendEnabledPlusMenuItems(Object helper, BaseAdapter adapter) {
        SparseArray<Object> items = findSparseArrayFieldValue(helper);
        if (items == null) return;
        boolean changed = false;
        if (!isPlusMenuEnabled()) {
            changed |= removePlusMenuItem(items, YOO_PLUS_MENU_ID, PREFS_TITLE);
        }
        if (!isQuickReadPlusMenuEnabled()) {
            changed |= removePlusMenuItem(items, QUICK_READ_PLUS_MENU_ID, QUICK_READ_PLUS_MENU_TITLE);
        }
        if (!isQuickTerminatePlusMenuEnabled()) {
            changed |= removePlusMenuItem(
                    items,
                    QUICK_TERMINATE_PLUS_MENU_ID,
                    QUICK_TERMINATE_PLUS_MENU_TITLE);
        }
        if (!isPluginAgentPlusMenuEnabled()) {
            changed |= removePlusMenuItem(
                    items,
                    PLUGIN_AGENT_PLUS_MENU_ID,
                    PLUGIN_AGENT_PLUS_MENU_TITLE);
        }
        if (!isPlusMenuHookRequired()) {
            if (changed && adapter != null) adapter.notifyDataSetChanged();
            return;
        }
        if (containsPlusMenuItem(items, YOO_PLUS_MENU_ID, PREFS_TITLE)
                && containsPlusMenuItem(items, QUICK_READ_PLUS_MENU_ID, QUICK_READ_PLUS_MENU_TITLE)
                && containsPlusMenuItem(items, PLUGIN_AGENT_PLUS_MENU_ID, PLUGIN_AGENT_PLUS_MENU_TITLE)
                && containsPlusMenuItem(
                        items,
                        QUICK_TERMINATE_PLUS_MENU_ID,
                        QUICK_TERMINATE_PLUS_MENU_TITLE)) {
            ensurePlusMenuAdapterViewHook(adapter);
            if (adapter != null) {
                adapter.notifyDataSetChanged();
            }
            return;
        }

        Object sampleWrapper = firstSparseArrayValue(items);
        if (sampleWrapper == null) return;

        Object sampleItem = findNestedItemObject(sampleWrapper);
        if (sampleItem == null) return;

        ensurePlusMenuAdapterViewHook(adapter);
        if (isPlusMenuEnabled()
                && !containsPlusMenuItem(items, YOO_PLUS_MENU_ID, PREFS_TITLE)) {
            changed |= appendPlusMenuItem(items, sampleWrapper.getClass(), sampleItem, YOO_PLUS_MENU_ID, PREFS_TITLE);
        }
        if (isPluginAgentPlusMenuEnabled()
                && !containsPlusMenuItem(
                        items,
                        PLUGIN_AGENT_PLUS_MENU_ID,
                        PLUGIN_AGENT_PLUS_MENU_TITLE)) {
            changed |= appendPlusMenuItem(
                    items,
                    sampleWrapper.getClass(),
                    sampleItem,
                    PLUGIN_AGENT_PLUS_MENU_ID,
                    PLUGIN_AGENT_PLUS_MENU_TITLE);
        }
        if (isQuickReadPlusMenuEnabled()
                && !containsPlusMenuItem(items, QUICK_READ_PLUS_MENU_ID, QUICK_READ_PLUS_MENU_TITLE)) {
            changed |= appendPlusMenuItem(
                    items,
                    sampleWrapper.getClass(),
                    sampleItem,
                    QUICK_READ_PLUS_MENU_ID,
                    QUICK_READ_PLUS_MENU_TITLE);
        }
        if (isQuickTerminatePlusMenuEnabled()
                && !containsPlusMenuItem(
                        items,
                        QUICK_TERMINATE_PLUS_MENU_ID,
                        QUICK_TERMINATE_PLUS_MENU_TITLE)) {
            changed |= appendPlusMenuItem(
                    items,
                    sampleWrapper.getClass(),
                    sampleItem,
                    QUICK_TERMINATE_PLUS_MENU_ID,
                    QUICK_TERMINATE_PLUS_MENU_TITLE);
        }
        if (changed && adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private boolean appendPlusMenuItem(SparseArray<Object> items, Class<?> wrapperClass,
                                       Object sampleItem, int itemId, String title) {
        Object item = createPlusMenuItem(sampleItem, itemId, title);
        if (item == null) return false;
        Object wrapper = createPlusMenuWrapper(wrapperClass, item);
        if (wrapper == null) return false;
        items.put(nextPlusMenuPositionKey(items), wrapper);
        return true;
    }

    @SuppressWarnings("unchecked")
    private SparseArray<Object> findSparseArrayFieldValue(Object helper) {
        if (helper == null) return null;
        Class<?> current = helper.getClass();
        while (current != null && current != Object.class) {
            for (Field field : KavaReflector.declaredFields(current)) {
                if (!KavaReflector.isStatic(field)
                        && SparseArray.class.isAssignableFrom(field.getType())) {
                    Object value = KavaReflector.readField(field, helper);
                    if (value instanceof SparseArray<?>) {
                        return (SparseArray<Object>) value;
                    }
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private Context findContextFieldValue(Object helper) {
        if (helper == null) return null;
        Class<?> current = helper.getClass();
        while (current != null && current != Object.class) {
            for (Field field : KavaReflector.declaredFields(current)) {
                if (!KavaReflector.isStatic(field)
                        && Context.class.isAssignableFrom(field.getType())) {
                    Object value = KavaReflector.readField(field, helper);
                    if (value instanceof Context) {
                        return (Context) value;
                    }
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private boolean containsPlusMenuItem(SparseArray<Object> items, int itemId, String title) {
        for (int i = 0; i < items.size(); i++) {
            if (isPlusMenuWrapper(items.valueAt(i), itemId, title)) {
                return true;
            }
        }
        return false;
    }

    private boolean removePlusMenuItem(SparseArray<Object> items, int itemId, String title) {
        boolean removed = false;
        for (int i = items.size() - 1; i >= 0; i--) {
            if (isPlusMenuWrapper(items.valueAt(i), itemId, title)) {
                items.removeAt(i);
                removed = true;
            }
        }
        return removed;
    }

    private int nextPlusMenuPositionKey(SparseArray<Object> items) {
        int key = Math.max(0, items.size());
        while (items.get(key) != null) {
            key++;
        }
        return key;
    }

    private Object firstSparseArrayValue(SparseArray<Object> items) {
        return items.size() > 0 ? items.valueAt(0) : null;
    }

    private int readPlusMenuItemId(Object helper, int position) {
        SparseArray<Object> items = findSparseArrayFieldValue(helper);
        if (items == null) return Integer.MIN_VALUE;
        if (position >= 0 && position < items.size()) {
            Object wrapperByIndex = items.valueAt(position);
            int idByIndex = plusMenuWrapperId(wrapperByIndex);
            if (idByIndex != Integer.MIN_VALUE) return idByIndex;
        }
        Object wrapperByKey = items.get(position);
        return plusMenuWrapperId(wrapperByKey);
    }

    private int plusMenuWrapperId(Object wrapper) {
        if (isPlusMenuWrapper(wrapper, YOO_PLUS_MENU_ID, PREFS_TITLE)) {
            return YOO_PLUS_MENU_ID;
        }
        if (isPlusMenuWrapper(wrapper, QUICK_READ_PLUS_MENU_ID, QUICK_READ_PLUS_MENU_TITLE)) {
            return QUICK_READ_PLUS_MENU_ID;
        }
        if (isPlusMenuWrapper(
                wrapper,
                QUICK_TERMINATE_PLUS_MENU_ID,
                QUICK_TERMINATE_PLUS_MENU_TITLE)) {
            return QUICK_TERMINATE_PLUS_MENU_ID;
        }
        if (isPlusMenuWrapper(
                wrapper,
                PLUGIN_AGENT_PLUS_MENU_ID,
                PLUGIN_AGENT_PLUS_MENU_TITLE)) {
            return PLUGIN_AGENT_PLUS_MENU_ID;
        }
        return Integer.MIN_VALUE;
    }

    private boolean isPlusMenuWrapper(Object wrapper, int itemId, String title) {
        Object item = findNestedItemObject(wrapper);
        if (item == null) return false;
        boolean allowTitleFallback = itemId == YOO_PLUS_MENU_ID;
        boolean hasTargetTitle = false;
        boolean hasTargetId = false;
        for (Field field : KavaReflector.declaredFields(item.getClass())) {
            if (KavaReflector.isStatic(field)) continue;
            Object value = KavaReflector.readField(field, item);
            if (value instanceof Integer && (Integer) value == itemId) {
                hasTargetId = true;
            } else if (value instanceof CharSequence && title.contentEquals((CharSequence) value)) {
                hasTargetTitle = true;
            } else if (value instanceof String && title.equals(value)) {
                hasTargetTitle = true;
            }
        }
        if (hasTargetId || (allowTitleFallback && hasTargetTitle)) return true;

        for (Field field : KavaReflector.declaredFields(wrapper.getClass())) {
            if (KavaReflector.isStatic(field)) continue;
            Object value = KavaReflector.readField(field, wrapper);
            if (value instanceof Integer && (Integer) value == itemId) {
                return true;
            }
            if (allowTitleFallback
                    && value instanceof CharSequence
                    && title.contentEquals((CharSequence) value)) {
                return true;
            }
            if (allowTitleFallback
                    && value instanceof String
                    && title.equals(value)) {
                return true;
            }
            if (value != null && value != item) {
                Class<?> valueClass = value.getClass();
                if (!valueClass.isPrimitive()
                        && !valueClass.getName().startsWith("java.")
                        && allowTitleFallback
                        && hasPlusMenuTextField(value, title)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasPlusMenuTextField(Object target, String title) {
        for (Field field : KavaReflector.declaredFields(target.getClass())) {
            if (KavaReflector.isStatic(field)) continue;
            Object value = KavaReflector.readField(field, target);
            if (value instanceof CharSequence && title.contentEquals((CharSequence) value)) {
                return true;
            }
            if (value instanceof String && title.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private Object findNestedItemObject(Object wrapper) {
        if (wrapper == null) return null;
        for (Field field : KavaReflector.declaredFields(wrapper.getClass())) {
            if (KavaReflector.isStatic(field)) continue;
            Object value = KavaReflector.readField(field, wrapper);
            if (value == null) continue;
            if (hasIntInstanceFields(value.getClass())) {
                return value;
            }
        }
        return null;
    }

    private boolean hasIntInstanceFields(Class<?> cl) {
        for (Field field : KavaReflector.declaredFields(cl)) {
            if (!KavaReflector.isStatic(field) && field.getType() == int.class) {
                return true;
            }
        }
        return false;
    }

    private Object createPlusMenuItem(Object sampleItem, int itemId, String title) {
        Class<?> itemClass = sampleItem.getClass();
        Object[] args = new Object[] {
                itemId,
                title,
                "",
                0,
                0
        };
        Object item = KavaReflector.newInstanceByArgs(itemClass, args);
        if (item != null) return item;

        Object[] shortArgs = new Object[] {
                itemId,
                title,
                "",
                0
        };
        return KavaReflector.newInstanceByArgs(itemClass, shortArgs);
    }

    private Object createPlusMenuWrapper(Class<?> wrapperClass, Object item) {
        return KavaReflector.newInstanceByArgs(wrapperClass, new Object[] { item });
    }

    private void ensurePlusMenuAdapterViewHook(BaseAdapter adapter) {
        if (adapter == null) return;
        Class<?> adapterClass = adapter.getClass();
        synchronized (plusMenuAdapterViewHookedClasses) {
            if (plusMenuAdapterViewHookedClasses.contains(adapterClass)) return;
            Method getViewMethod = findAdapterGetViewMethod(adapterClass);
            if (getViewMethod == null) return;
            HookRegistry.get().hook(getViewMethod, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args == null || param.args.length < 1) return;
                        Object result = param.getResult();
                        if (!(result instanceof View)) return;
                        int position = (int) param.args[0];
                        Object helper = findPlusMenuHelperFieldValue(param.thisObject);
                        int itemId = readPlusMenuItemId(helper, position);
                        if (itemId == Integer.MIN_VALUE) return;
                        applyPlusMenuIcon((View) result, itemId);
                    } catch (Throwable e) {
                        dev.yoo.utils.HLog.e(TAG + " [PlusMenu] 设置菜单图标失败: " + e.getMessage(), e);
                    }
                }
            });
            plusMenuAdapterViewHookedClasses.add(adapterClass);
        }
    }

    private Method findAdapterGetViewMethod(Class<?> adapterClass) {
        Class<?> current = adapterClass;
        while (current != null && current != Object.class) {
            for (Method method : KavaReflector.declaredMethods(current)) {
                Class<?>[] p = method.getParameterTypes();
                if ("getView".equals(method.getName())
                        && !KavaReflector.isStatic(method)
                        && p.length == 3
                        && p[0] == int.class
                        && View.class.isAssignableFrom(p[1])
                        && ViewGroup.class.isAssignableFrom(p[2])
                        && View.class.isAssignableFrom(method.getReturnType())) {
                    return method;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private Object findPlusMenuHelperFieldValue(Object adapter) {
        if (adapter == null || dex.plusSubMenuHelperClass == null) return null;
        Class<?> current = adapter.getClass();
        while (current != null && current != Object.class) {
            for (Field field : KavaReflector.declaredFields(current)) {
                if (!KavaReflector.isStatic(field)
                        && dex.plusSubMenuHelperClass.isAssignableFrom(field.getType())) {
                    Object value = KavaReflector.readField(field, adapter);
                    if (value != null) return value;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private BaseAdapter findBaseAdapterFieldValue(Object helper) {
        if (helper == null) return null;
        Class<?> current = helper.getClass();
        while (current != null && current != Object.class) {
            for (Field field : KavaReflector.declaredFields(current)) {
                if (!KavaReflector.isStatic(field)
                        && BaseAdapter.class.isAssignableFrom(field.getType())) {
                    Object value = KavaReflector.readField(field, helper);
                    if (value instanceof BaseAdapter) {
                        return (BaseAdapter) value;
                    }
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private void hookPlusMenuPopulateAndShowMethods(Class<?> helperClass,
                                                    List<XC_MethodHook.Unhook> attempt) {
        HashSet<Method> methods = new HashSet<>();
        for (Method populateMethod : findPlusMenuPopulateMethods(helperClass)) {
            if (!methods.add(populateMethod)) continue;
            attempt.add(HookRegistry.get().hook(populateMethod, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    appendPlusMenuItemSafely(param.thisObject);
                }
            }));
        }

        for (Method showMethod : findPlusMenuBaseShowMethods(helperClass)) {
            if (!methods.add(showMethod)) continue;
            attempt.add(HookRegistry.get().hook(showMethod, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    appendPlusMenuItemSafely(param.thisObject);
                }
            }));
        }
    }

    private void appendPlusMenuItemSafely(Object helper) {
        try {
            BaseAdapter adapter = findBaseAdapterFieldValue(helper);
            appendEnabledPlusMenuItems(helper, adapter);
        } catch (Throwable e) {
            dev.yoo.utils.HLog.e(TAG + " [PlusMenu] 显示时添加入口失败: " + e.getMessage(), e);
        }
    }

    private HashSet<Method> findPlusMenuPopulateMethods(Class<?> helperClass) {
        HashSet<Method> result = new HashSet<>();
        if (helperClass == null) return result;
        for (Method method : KavaReflector.declaredMethods(helperClass)) {
            if (!KavaReflector.isStatic(method)
                    && method.getReturnType() == boolean.class
                    && method.getParameterCount() == 0) {
                result.add(method);
            }
        }
        return result;
    }

    private HashSet<Method> findPlusMenuBaseShowMethods(Class<?> helperClass) {
        HashSet<Method> result = new HashSet<>();
        Class<?> current = helperClass == null ? null : helperClass.getSuperclass();
        while (current != null && current != Object.class) {
            for (Method method : KavaReflector.declaredMethods(current)) {
                Class<?>[] p = method.getParameterTypes();
                if (!KavaReflector.isStatic(method)
                        && method.getReturnType() == boolean.class
                        && (p.length == 0 || (p.length == 1 && p[0] == int.class))) {
                    result.add(method);
                }
            }
            current = current.getSuperclass();
        }
        return result;
    }

    private void applyYooPlusMenuIcon(View rowView) {
        ImageView imageView = findFirstImageView(rowView);
        if (imageView == null) return;
        imageView.setVisibility(View.VISIBLE);
        imageView.setImageTintList(null);
        imageView.setColorFilter(null);
        imageView.setAlpha(1.0f);
        imageView.setImageDrawable(new YooAgentIconDrawable(
                Color.WHITE,
                YooAgentIconDrawable.Frame.ROUNDED_RECTANGLE));
    }

    private void applyPlusMenuIcon(View rowView, int itemId) {
        if (itemId == QUICK_TERMINATE_PLUS_MENU_ID) {
            applyQuickTerminatePowerIcon(rowView);
        } else {
            applyYooPlusMenuIcon(rowView);
        }
    }

    private void applyQuickTerminatePowerIcon(View rowView) {
        ImageView imageView = findFirstImageView(rowView);
        if (imageView == null) return;
        Drawable icon = rowView.getContext().getDrawable(android.R.drawable.ic_lock_power_off);
        if (icon == null) return;
        icon = icon.mutate();
        icon.setTint(Color.WHITE);
        imageView.setVisibility(View.VISIBLE);
        imageView.setAlpha(1.0f);
        imageView.setImageDrawable(icon);
        imageView.setImageTintMode(PorterDuff.Mode.SRC_IN);
        imageView.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        imageView.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
    }

    private ImageView findFirstImageView(View view) {
        if (view instanceof ImageView) {
            return (ImageView) view;
        }
        if (!(view instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            ImageView found = findFirstImageView(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private TextView findFirstTextView(View view) {
        if (view instanceof TextView) {
            return (TextView) view;
        }
        if (!(view instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            TextView found = findFirstTextView(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private void dismissPlusMenu(Object helper) {
        try {
            Object result = KavaReflector.invokeMethod(helper, "a");
        } catch (Throwable ignored) {
        }
    }

    // ========================================================================
    // 设置页
    // ========================================================================

    private void showModuleSettingsPage(Context context) {
        SettingsUI.show(context);
    }

    private void showScriptPluginAgentPage(Context context) {
        SettingsUI.showScriptPluginAgent(context);
    }

}
