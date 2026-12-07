package dev.yoo.tests;

import android.content.Context;
import android.util.SparseArray;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI;
import com.tencent.mm.plugin.setting.ui.setting_new.base.BaseSettingPrefUI;
import dev.yoo.dexkit.DexMethodCache;
import dev.yoo.dexkit.SettingsDexFinder;
import dev.yoo.utils.KavaReflector;
import org.luckypray.dexkit.DexKitBridge;

public final class SettingsLocatorTest {
    private static final String MAIN = "com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI";
    private static final String BASE = "com.tencent.mm.plugin.setting.ui.setting_new.base.BaseSettingPrefUI";
    private static final ClassLoader LOADER = SettingsLocatorTest.class.getClassLoader();
    private static int checks;
    private static void check(boolean value, String reason) {
        checks++;
        if (!value) throw new AssertionError(reason);
    }
    private static void reset() {
        KavaReflector.hidden.clear();
        KavaReflector.aliases.clear();
        DexMethodCache.stores.clear();
        DexMethodCache.descriptors.clear();
        DexMethodCache.runtime = "com.tencent.mm|8.1.0|4000|client|apk|patch|loader-A";
    }
    private static SettingsDexFinder finder(DexKitBridge bridge) {
        return new SettingsDexFinder(bridge, LOADER, new Context());
    }
    public static void main(String[] args) {
        reset();
        DexKitBridge bridge = new DexKitBridge();
        bridge.failCore = true;
        SettingsDexFinder finder = finder(bridge);
        check(finder.resolveCore(), "existing named fast path has priority");
        check(finder.mainSettingsUIClass == MainSettingsUI.class && bridge.scans == 0, "named path never queries dex");

        reset();
        KavaReflector.hidden.add(MAIN);
        bridge = new DexKitBridge();
        bridge.activities.add(RenamedOne.class);
        finder = finder(bridge);
        check(finder.resolveCore() && finder.mainSettingsUIClass == RenamedOne.class, "unique renamed settings descendant");
        check(bridge.scans > 0, "renamed path searches evidenced inheritance tree");
        int scanned = bridge.scans;
        check(finder(bridge).resolveCore() && bridge.scans == scanned, "valid runtime/schema cache avoids new dex scan");
        DexMethodCache.runtime += "-loader-B";
        check(finder.resolveCore() && bridge.scans > scanned, "same finder refreshes runtime key for changed loader");
        scanned = bridge.scans;
        DexMethodCache.runtime = DexMethodCache.runtime.replace("|patch|", "|new-tinker-patch|");
        check(finder.resolveCore() && bridge.scans > scanned, "Tinker identity change does not reuse old activity metadata");

        reset();
        KavaReflector.hidden.add(MAIN);
        bridge = new DexKitBridge();
        finder = finder(bridge);
        check(!finder.resolveCore() && finder.mainSettingsUIClass == null, "zero activities fail closed");
        bridge.activities.add(RenamedOne.class);
        bridge.activities.add(RenamedTwo.class);
        check(!finder.resolveCore() && finder.mainSettingsUIClass == null, "multiple valid activities fail closed, no first result");
        bridge.activities.remove(RenamedTwo.class);
        check(finder.resolveCore(), "failed lookup is not cached as complete and can recover");

        reset();
        KavaReflector.hidden.add(MAIN);
        bridge = new DexKitBridge();
        bridge.activities.add(AbstractSettings.class);
        check(!finder(bridge).resolveCore(), "abstract settings activity rejected");
        KavaReflector.aliases.put(BASE, NoMenuBase.class);
        bridge.activities.clear();
        bridge.activities.add(WrongMenuActivity.class);
        check(!finder(bridge).resolveCore(), "wrong native menu signature rejected");
        KavaReflector.aliases.put(BASE, Object.class);
        check(!finder(bridge).resolveCore(), "non-Activity inheritance anchor rejected");

        reset();
        KavaReflector.hidden.add(MAIN);
        bridge = new DexKitBridge();
        bridge.failCore = true;
        bridge.plus.add(PlusHelper.class);
        finder = finder(bridge);
        finder.resolveAll(true);
        check(finder.mainSettingsUIClass == null && finder.plusSubMenuHelperClass == PlusHelper.class, "core query failure leaves plus independent");
        scanned = bridge.scans;
        check(finder.resolvePlusMenu() && bridge.scans == scanned, "plus cache hit avoids query");
        DexMethodCache.runtime += "-new-apk";
        check(finder.resolvePlusMenu() && bridge.scans > scanned, "plus cache respects full runtime key");

        reset();
        bridge = new DexKitBridge();
        bridge.failPlus = true;
        finder = finder(bridge);
        finder.resolveAll(true);
        check(finder.mainSettingsUIClass == MainSettingsUI.class && finder.plusSubMenuHelperClass == null, "plus query failure leaves core independent");
        bridge.failPlus = false;
        bridge.plus.add(PlusHelper.class);
        bridge.plus.add(OtherPlusHelper.class);
        check(!finder.resolvePlusMenu(), "ambiguous plus helpers fail closed");
        bridge.plus.clear();
        bridge.plus.add(AmbiguousAdapter.class);
        check(!finder.resolvePlusMenu(), "multiple no-argument adapter signatures rejected");
        bridge.plus.clear();
        bridge.plus.add(PlusHelper.class);
        check(finder.resolvePlusMenu(), "plus retries recover from earlier failures");
        System.out.println("SettingsLocatorTest: PASS " + checks + " assertions (real resolver, synthetic DexKit/reflection/cache fixtures)");
    }
    public static final class RenamedOne extends BaseSettingPrefUI {}
    public static final class RenamedTwo extends BaseSettingPrefUI {}
    public abstract static class AbstractSettings extends BaseSettingPrefUI {}
    public static class NoMenuBase extends android.app.Activity {}
    public static class WrongMenuActivity extends NoMenuBase {
        public void addTextOptionMenu(int id, CharSequence title, MenuItem.OnMenuItemClickListener listener) {}
    }
    public static class PlusHelper {
        public SparseArray<Object> items;
        public Context context;
        public BaseAdapter adapter() { return null; }
        public void onItemClick(AdapterView parent, View view, int position, long id) {}
    }
    public static class OtherPlusHelper {
        public SparseArray<Object> items;
        public Context context;
        public BaseAdapter adapter() { return null; }
        public void onItemClick(AdapterView parent, View view, int position, long id) {}
    }
    public static class AmbiguousAdapter {
        public SparseArray<Object> items;
        public Context context;
        public BaseAdapter first() { return null; }
        public BaseAdapter second() { return null; }
        public void onItemClick(AdapterView parent, View view, int position, long id) {}
    }
}
