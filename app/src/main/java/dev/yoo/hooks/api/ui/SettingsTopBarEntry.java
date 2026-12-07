package dev.yoo.hooks.api.ui;

import android.app.Activity;
import android.os.Bundle;
import android.view.MenuItem;

import java.lang.reflect.Method;
import java.util.concurrent.CancellationException;

import dev.yoo.compat.xposed.XC_MethodHook;
import dev.yoo.hooks.core.HookRegistry;
import dev.yoo.ui.SettingsUI;
import dev.yoo.utils.HLog;
import dev.yoo.utils.KavaReflector;

/**
 * 微信 8.0.78 / 8.0.80 MainSettingsUI 的原生右上角文字入口。
 *
 * 目标类不声明生命周期方法，必须递归找到真实 owner 再 Hook，并按实例过滤。
 * 已核对该版本三参 addTextOptionMenu：原生按 id 替换描述符并刷新菜单，
 * 文字 action 默认 SHOW_AS_ACTION_ALWAYS。不要依赖 getMenu 或混淆 controller。
 */
final class SettingsTopBarEntry {
    static final int MENU_ID = -1464350006;
    static final String TITLE = "Wx-enh";
    private static final String TAG = "[Yoo:SettingsTopBar] ";

    private SettingsTopBarEntry() {}

    static boolean hook(Class<?> mainSettingsUIClass) {
        XC_MethodHook.Unhook createHook = null;
        try {
            if (mainSettingsUIClass == null
                    || !Activity.class.isAssignableFrom(mainSettingsUIClass)) {
                throw new IllegalStateException("MainSettingsUI Activity 未解析");
            }
            Method onCreate = requireConcreteVoid(KavaReflector.findMethodRecursive(
                    mainSettingsUIClass, "onCreate", Bundle.class), "onCreate(Bundle)");
            Method onResume = requireConcreteVoid(KavaReflector.findMethodRecursive(
                    mainSettingsUIClass, "onResume"), "onResume()");
            Method addTextOptionMenu = requireConcreteVoid(KavaReflector.findMethodRecursive(
                    mainSettingsUIClass, "addTextOptionMenu", int.class, String.class,
                    MenuItem.OnMenuItemClickListener.class),
                    "addTextOptionMenu(int,String,MenuItem.OnMenuItemClickListener)");

            createHook = hookLifecycle(mainSettingsUIClass, onCreate, addTextOptionMenu);
            if (createHook == null) throw new IllegalStateException("onCreate Hook 无句柄");
            if (hookLifecycle(mainSettingsUIClass, onResume, addTextOptionMenu) == null) {
                throw new IllegalStateException("onResume Hook 无句柄");
            }
            return true;
        } catch (CancellationException cancelled) {
            if (createHook != null) HookRegistry.get().unhook(createHook);
            throw cancelled;
        } catch (Throwable error) {
            if (createHook != null) HookRegistry.get().unhook(createHook);
            HLog.e(TAG + "安装失败: " + error.getMessage(), error);
            return false;
        }
    }

    private static Method requireConcreteVoid(Method method, String signature) {
        if (method == null || method.getReturnType() != void.class
                || KavaReflector.isStatic(method) || KavaReflector.isAbstract(method)) {
            throw new IllegalStateException("原生方法不可用: " + signature);
        }
        return method;
    }

    private static XC_MethodHook.Unhook hookLifecycle(Class<?> mainSettingsUIClass,
                                                      Method lifecycle,
                                                      Method addTextOptionMenu) {
        return HookRegistry.get().hook(lifecycle, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !mainSettingsUIClass.isInstance(param.thisObject)
                        || !(param.thisObject instanceof Activity)) {
                    return;
                }
                Activity activity = (Activity) param.thisObject;
                if (activity.isFinishing() || activity.isDestroyed()) return;
                try {
                    addOrReplace(activity, addTextOptionMenu);
                } catch (Throwable error) {
                    HLog.e(TAG + "顶栏安装失败: " + lifecycle.toGenericString()
                            + " -> " + addTextOptionMenu.toGenericString(), error);
                }
            }
        });
    }

    private static void addOrReplace(Activity activity, Method addTextOptionMenu) throws Exception {
        MenuItem.OnMenuItemClickListener listener = item -> {
            SettingsUI.show(activity);
            return true;
        };
        // 每次创建/恢复都交给原生同 id 替换；不设永久 installed 标志，菜单重建可恢复。
        // 不 Hook onPrepareOptionsMenu：原生调用会刷新菜单，在 prepare 内调用会造成循环。
        KavaReflector.invokeOrThrow(addTextOptionMenu, activity, MENU_ID, TITLE, listener);
    }
}
