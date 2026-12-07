package dev.yoo.hooks.api.ui;

import dev.yoo.hooks.core.HookRegistry;

public final class SettingsTopBarResultTest {
    private static int checks;
    private static void check(boolean value, String reason) {
        checks++;
        if (!value) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        HookRegistry registry = HookRegistry.get();
        registry.reset();
        check(!SettingsTopBarEntry.hook(null), "missing Activity reports false");
        registry.reset();
        registry.failOnHook = 2;
        check(!SettingsTopBarEntry.hook(SettingsTopBarRegression.MainSettingsUI.class), "partial hook failure reports false");
        check(registry.hooks.isEmpty(), "partial topbar installation rolls back");
        registry.reset();
        check(SettingsTopBarEntry.hook(SettingsTopBarRegression.MainSettingsUI.class), "complete topbar hook reports true");
        check(registry.hooks.size() == 2, "success means both lifecycle hooks installed");
        System.out.println("SettingsTopBarResultTest: PASS " + checks + " assertions");
    }
}
