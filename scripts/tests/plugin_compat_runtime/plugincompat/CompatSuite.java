package plugincompat;

import me.yun.bsh.rust.BshEngine;
import org.junit.Test;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;

public final class CompatSuite {
    public static void main(String[] args) throws Exception {
        BshEngine.setLibraryLoader(() -> System.load(args[0]));
        Class<?>[] types = {RuntimeCompatibilityTest.class, RuntimeCompatibilityExtendedTest.class};
        int discovered = 0;
        for (Class<?> type : types) {
            for (java.lang.reflect.Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(Test.class)) discovered++;
            }
        }
        Result result = JUnitCore.runClasses(types);
        for (org.junit.runner.notification.Failure failure : result.getFailures()) System.err.println(failure.getTrace());
        if (discovered != 34 || !result.wasSuccessful() || result.getRunCount() != discovered
                || result.getIgnoreCount() != 0 || result.getAssumptionFailureCount() != 0) {
            throw new AssertionError("Plugin runtime suite incomplete: discovered=" + discovered
                    + ", ran=" + result.getRunCount() + ", failed=" + result.getFailureCount());
        }
        System.out.println("Yoo real Rust plugin compatibility PASS: discovered=34; ran=34; ignored=0; assumptions=0");
    }
}
