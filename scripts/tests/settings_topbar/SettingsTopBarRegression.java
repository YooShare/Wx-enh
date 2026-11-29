package dev.yoo.hooks.api.ui;

import android.app.Activity;
import android.os.Bundle;
import android.view.MenuItem;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

import dev.yoo.hooks.core.HookRegistry;
import dev.yoo.ui.SettingsUI;
import dev.yoo.utils.HLog;

/**
 * Executes the actual SettingsTopBarEntry with explicit native/registry fixtures.
 * No Android UI, APK, ART, actual KavaRef or Xposed interception is exercised.
 */
public final class SettingsTopBarRegression {
    private static int checks;
    private static final int WA_ID = -1337;
    private static final int NATIVE_ID = 23;
    private static final HookRegistry REGISTRY = HookRegistry.get();

    private static void check(boolean condition, String description) {
        checks++;
        if (!condition) throw new AssertionError(description);
    }

    private static void reset() {
        REGISTRY.reset();
        HLog.reset();
        SettingsUI.reset();
    }

    private static Method lifecycle(String name) {
        for (HookRegistry.Registration hook : REGISTRY.hooks) {
            if (hook.member.getName().equals(name)) return (Method) hook.member;
        }
        throw new AssertionError("Missing lifecycle hook: " + name);
    }

    private static void fire(String name, Object receiver) throws Throwable {
        REGISTRY.fireAfter(lifecycle(name), receiver, null);
    }

    private static void nativeReplacementAndScope() throws Throwable {
        reset();
        SettingsTopBarEntry.hook(MainSettingsUI.class);
        check(REGISTRY.hooks.size() == 2, "exactly two lifecycle hooks");
        check(lifecycle("onCreate").getDeclaringClass() == BaseSettingPrefUI.class,
                "onCreate owner is inherited BaseSettingPrefUI, not MainSettingsUI");
        check(lifecycle("onResume").getDeclaringClass() == VASActivity.class,
                "onResume owner is inherited VASActivity, not MainSettingsUI");

        MainSettingsUI activity = new MainSettingsUI();
        Option wa = new Option("WA", item -> false);
        Option nativeOption = new Option("native", item -> false);
        activity.options.put(WA_ID, wa);
        activity.options.put(NATIVE_ID, nativeOption);
        fire("onCreate", activity);
        check(activity.nativeAdds == 1, "create calls native API once");
        check(activity.wrongOverloadAdds == 0, "exact int/String/listener overload selected");
        check(activity.options.size() == 3, "one module menu added");
        check(activity.options.get(WA_ID) == wa, "WA entry untouched");
        check(activity.options.get(NATIVE_ID) == nativeOption, "native entry untouched");
        Option first = activity.options.get(SettingsTopBarEntry.MENU_ID);
        check(first != null && "Wx-enh".equals(first.title), "native menu title preserved");
        check(SettingsTopBarEntry.MENU_ID == -1464350006, "module-specific menu identity");

        fire("onResume", activity);
        check(activity.nativeAdds == 2 && activity.options.size() == 3,
                "resume repeats same-id replacement, not duplicate insertion");
        check(first != activity.options.get(SettingsTopBarEntry.MENU_ID),
                "listener replaced rather than permanently skipping an Activity");
        for (int index = 0; index < 20; index++) fire("onResume", activity);
        check(activity.nativeAdds == 22, "each resume can recover native descriptors");
        check(activity.options.size() == 3, "twenty resumes do not duplicate the menu");
        activity.options.clear();
        activity.options.put(WA_ID, wa);
        fire("onResume", activity);
        check(activity.options.size() == 2 && activity.options.containsKey(SettingsTopBarEntry.MENU_ID),
                "native menu rebuild recovers without an installed boolean");
        check(activity.options.get(WA_ID) == wa, "rebuild recovery leaves other module untouched");

        MainSettingsUI recreated = new MainSettingsUI();
        fire("onCreate", recreated);
        check(recreated.nativeAdds == 1 && recreated.options.size() == 1,
                "new Activity receives its own entry");
        check(first.listener.onMenuItemClick(null), "old Activity listener consumes menu click");
        check(SettingsUI.shows == 1 && SettingsUI.lastActivity == activity,
                "old listener delegates only to SettingsUI with its Activity");
        check(recreated.options.get(SettingsTopBarEntry.MENU_ID).listener.onMenuItemClick(null),
                "new Activity listener consumes menu click");
        check(SettingsUI.shows == 2 && SettingsUI.lastActivity == recreated,
                "new listener opens the existing UI on the recreated Activity");

        OtherSettingsUI unrelated = new OtherSettingsUI();
        fire("onCreate", unrelated);
        fire("onResume", unrelated);
        check(unrelated.nativeAdds == 0, "shared owners do not inject other settings pages");
        VASActivity unrelatedActivity = new VASActivity();
        fire("onResume", unrelatedActivity);
        check(unrelatedActivity.nativeAdds == 0, "shared VASActivity is filtered");
        fire("onCreate", new Object());
        fire("onResume", null);
        check(HLog.errors == 0, "wrong/null receivers safely ignored");

        int before = activity.nativeAdds;
        activity.finishing = true;
        fire("onCreate", activity);
        fire("onResume", activity);
        check(activity.nativeAdds == before, "finishing Activity skipped for both hooks");
        activity.finishing = false;
        activity.destroyed = true;
        fire("onCreate", activity);
        fire("onResume", activity);
        check(activity.nativeAdds == before, "destroyed Activity skipped for both hooks");
        activity.destroyed = false;
        REGISTRY.fireAfter(lifecycle("onCreate"), activity, new IllegalStateException("create failed"));
        REGISTRY.fireAfter(lifecycle("onResume"), activity, new IllegalStateException("resume failed"));
        check(activity.nativeAdds == before, "failed original lifecycle never installs a menu");
        fire("onResume", activity);
        check(activity.nativeAdds == before + 1, "later successful resume still restores entry");
    }

    private static void failuresAndRollback() throws Throwable {
        reset();
        SettingsTopBarEntry.hook(MainSettingsUI.class);
        MainSettingsUI activity = new MainSettingsUI();
        activity.throwNextAdd = true;
        fire("onResume", activity);
        check(HLog.errors == 1 && HLog.lastError != null, "native failure logged with Throwable");
        check(HLog.lastMessage.contains("onResume") && HLog.lastMessage.contains("addTextOptionMenu"),
                "failure includes lifecycle/native descriptors");
        fire("onResume", activity);
        check(activity.options.containsKey(SettingsTopBarEntry.MENU_ID), "next resume recovers native call failure");

        reset();
        SettingsTopBarEntry.hook(null);
        check(REGISTRY.hooks.isEmpty() && HLog.errors == 1, "null target fails closed");
        reset();
        SettingsTopBarEntry.hook(String.class);
        check(REGISTRY.hooks.isEmpty() && HLog.errors == 1, "non-Activity target fails closed");
        reset();
        SettingsTopBarEntry.hook(MissingMenuUI.class);
        check(REGISTRY.hooks.isEmpty() && HLog.errors == 1, "missing exact native API fails before hooks");
        reset();
        SettingsTopBarEntry.hook(StaticMenuUI.class);
        check(REGISTRY.hooks.isEmpty() && HLog.errors == 1, "static native API rejected");
        reset();
        SettingsTopBarEntry.hook(AbstractMenuUI.class);
        check(REGISTRY.hooks.isEmpty() && HLog.errors == 1, "abstract native API rejected");
        reset();
        SettingsTopBarEntry.hook(WrongReturnMenuUI.class);
        check(REGISTRY.hooks.isEmpty() && HLog.errors == 1, "wrong native return type rejected");
        reset();
        SettingsTopBarEntry.hook(AbstractLifecycleUI.class);
        check(REGISTRY.hooks.isEmpty() && HLog.errors == 1, "abstract lifecycle rejected before hooks");
        reset();
        REGISTRY.failOnHook = 1;
        SettingsTopBarEntry.hook(MainSettingsUI.class);
        check(REGISTRY.hooks.isEmpty() && HLog.errors == 1, "first hook failure leaves no callbacks");
        reset();
        REGISTRY.failOnHook = 2;
        SettingsTopBarEntry.hook(MainSettingsUI.class);
        check(REGISTRY.hooks.isEmpty() && HLog.errors == 1, "second hook failure rolls back first callback");
        check(REGISTRY.hookAttempts == 2, "rollback scenario reaches second hook");
    }

    public static void main(String[] args) throws Throwable {
        nativeReplacementAndScope();
        failuresAndRollback();
        System.out.println("SettingsTopBarRegression: PASS " + checks + " assertions");
        System.out.println("JVM callback/fixture contracts only; NOT APK, ART/Xposed, KavaRef or device/UI verification.");
    }

    static final class Option {
        final String title;
        final MenuItem.OnMenuItemClickListener listener;
        Option(String title, MenuItem.OnMenuItemClickListener listener) {
            this.title = title;
            this.listener = listener;
        }
    }

    // Explicit model of the separately evidenced native same-id replacement.
    static class MMActivity extends Activity {
        final Map<Integer, Option> options = new LinkedHashMap<>();
        int nativeAdds;
        int wrongOverloadAdds;
        boolean throwNextAdd;
        public void addTextOptionMenu(int id, String title, MenuItem.OnMenuItemClickListener listener) {
            if (throwNextAdd) {
                throwNextAdd = false;
                throw new IllegalStateException("injected native failure");
            }
            nativeAdds++;
            options.remove(id);
            options.put(id, new Option(title, listener));
        }
        public void addTextOptionMenu(int id, String title, int icon, MenuItem.OnMenuItemClickListener listener) {
            wrongOverloadAdds++;
        }
        public void addTextOptionMenu(int id, CharSequence title, MenuItem.OnMenuItemClickListener listener) {
            wrongOverloadAdds++;
        }
    }
    static class VASActivityJava extends MMActivity {}
    static class VASActivity extends VASActivityJava {
        protected void onResume() {}
    }
    static class BaseMvvmActivity extends VASActivity {}
    static class BaseSettingUI extends BaseMvvmActivity {}
    static class BaseSettingPrefUI extends BaseSettingUI {
        protected void onCreate(Bundle bundle) {}
    }
    static final class MainSettingsUI extends BaseSettingPrefUI {}
    static final class OtherSettingsUI extends BaseSettingPrefUI {}

    static class BareLifecycleUI extends Activity {
        protected void onCreate(Bundle bundle) {}
        protected void onResume() {}
    }
    static final class MissingMenuUI extends BareLifecycleUI {
        public void addTextOptionMenu(int id, String title, int icon, MenuItem.OnMenuItemClickListener listener) {}
    }
    static final class StaticMenuUI extends BareLifecycleUI {
        public static void addTextOptionMenu(int id, String title, MenuItem.OnMenuItemClickListener listener) {}
    }
    abstract static class AbstractMenuUI extends BareLifecycleUI {
        public abstract void addTextOptionMenu(int id, String title, MenuItem.OnMenuItemClickListener listener);
    }
    static final class WrongReturnMenuUI extends BareLifecycleUI {
        public boolean addTextOptionMenu(int id, String title, MenuItem.OnMenuItemClickListener listener) {
            return true;
        }
    }
    abstract static class AbstractLifecycleUI extends MMActivity {
        protected abstract void onCreate(Bundle bundle);
        protected void onResume() {}
    }
}
