package dev.yoo.hooks.api.ui;

import android.app.Activity;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import dev.yoo.dexkit.SettingsDexFinder;
import dev.yoo.hooks.core.HookRegistry;
import dev.yoo.hooks.items.settings.SettingsEntrySettings;
import java.util.concurrent.CancellationException;

public final class SettingsInjectorFailureTest {
    private static int checks;
    private static final HookRegistry REGISTRY = HookRegistry.get();
    private static void check(boolean value, String reason) {
        checks++;
        if (!value) throw new AssertionError(reason);
    }
    private static SettingsInjector injector(Class<?> screen) throws Exception {
        SettingsDexFinder finder = new SettingsDexFinder();
        finder.mainSettingsUIClass = screen;
        finder.plusSubMenuHelperClass = PlusHelper.class;
        finder.plusSubMenuAdapterMethod = PlusHelper.class.getDeclaredMethod("adapter");
        finder.plusSubMenuOnItemClickMethod = PlusHelper.class.getDeclaredMethod("onItemClick", AdapterView.class, View.class, int.class, long.class);
        return new SettingsInjector(null, SettingsInjectorFailureTest.class.getClassLoader(), finder, new SettingsEntrySettings(null));
    }
    public static void main(String[] args) throws Exception {
        REGISTRY.reset();
        SettingsInjector missing = new SettingsInjector(null, SettingsInjectorFailureTest.class.getClassLoader(), new SettingsDexFinder(), new SettingsEntrySettings(null));
        check(!missing.hookSettingsTopBar() && !missing.hookPlusMenu(), "missing targets report false independently");
        check(REGISTRY.handles.isEmpty(), "missing targets register no hooks");

        REGISTRY.reset();
        SettingsInjector entry = injector(null);
        entry.hookSettings();
        check(REGISTRY.handles.size() == 4, "legacy wrapper still tries plus when topbar is missing");

        for (int failAt : new int[]{1, 2, 3, 4}) {
            REGISTRY.reset();
            REGISTRY.failOn = failAt;
            entry = injector(Screen.class);
            check(!entry.hookPlusMenu(), "plus injected failure reports false at " + failAt);
            check(REGISTRY.handles.isEmpty(), "all partial plus hooks rolled back at " + failAt);
        }
        REGISTRY.reset();
        REGISTRY.cancelOn = 2;
        entry = injector(Screen.class);
        boolean propagated = false;
        try { entry.hookPlusMenu(); } catch (CancellationException expected) { propagated = true; }
        check(propagated && REGISTRY.handles.isEmpty(), "plus cancellation propagates after rollback");

        REGISTRY.reset();
        REGISTRY.cancelOn = 2;
        entry = injector(Screen.class);
        propagated = false;
        try { entry.hookSettingsTopBar(); } catch (CancellationException expected) { propagated = true; }
        check(propagated && REGISTRY.handles.isEmpty(), "topbar cancellation propagates after rollback");

        REGISTRY.reset();
        entry = injector(Screen.class);
        check(entry.hookSettingsTopBar(), "topbar success reflects two hooks");
        REGISTRY.failOn = 4;
        check(!entry.hookPlusMenu(), "plus failure is visible after topbar success");
        check(REGISTRY.handles.size() == 2, "plus rollback leaves installed topbar hooks alone");
        check(REGISTRY.handles.stream().allMatch(h -> h.member.getName().equals("onCreate") || h.member.getName().equals("onResume")), "only lifecycle hooks retained");
        REGISTRY.failOn = 0;
        check(entry.hookPlusMenu() && REGISTRY.handles.size() == 6, "plus retry adds complete group after rollback");
        System.out.println("SettingsInjectorFailureTest: PASS " + checks + " assertions (real installer; signature/hook fixtures, no Android UI)");
    }
    public static class Screen extends Activity {
        @Override protected void onCreate(Bundle bundle) {}
        @Override protected void onResume() {}
        public void addTextOptionMenu(int id, String title, MenuItem.OnMenuItemClickListener listener) {}
    }
    public static class PlusBase { public boolean showMenu() { return false; } }
    public static class PlusHelper extends PlusBase {
        public BaseAdapter adapter() { return null; }
        public void onItemClick(AdapterView parent, View view, int position, long id) {}
        public boolean populate() { return false; }
    }
}
