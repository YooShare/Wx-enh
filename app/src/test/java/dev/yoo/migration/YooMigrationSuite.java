package dev.yoo.migration;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.internal.TextListener;
import org.junit.runner.JUnitCore;
import org.junit.runner.Request;
import org.junit.runner.Result;
import org.junit.runner.Runner;
import org.junit.runner.notification.Failure;
import org.junit.runner.notification.RunListener;

/** Offline entry point rejects ignored tests, assumption skips and incomplete discovery. */
public final class YooMigrationSuite {
    public static void main(String[] names) throws Exception {
        Class<?>[] tests = new Class<?>[names.length];
        int annotated = 0;
        for (int i = 0; i < names.length; i++) {
            tests[i] = Class.forName(names[i]);
            for (Method method : tests[i].getDeclaredMethods()) {
                if (method.isAnnotationPresent(Test.class)) annotated++;
            }
        }
        Runner runner = Request.classes(tests).getRunner();
        int discovered = runner.getDescription().testCount();
        AtomicInteger assumptions = new AtomicInteger();
        JUnitCore core = new JUnitCore();
        core.addListener(new TextListener(System.out));
        core.addListener(new RunListener() {
            @Override public void testAssumptionFailure(Failure failure) {
                assumptions.incrementAndGet();
                System.err.println("Unexpected assumption skip: " + failure);
            }
        });
        Result result = core.run(runner);
        int skipped = result.getIgnoreCount() + assumptions.get();
        System.out.println("Yoo migration contracts: discovered=" + discovered
                + " annotated=" + annotated + " run=" + result.getRunCount()
                + " skipped=" + skipped + " failures=" + result.getFailureCount());
        if (!result.wasSuccessful() || skipped != 0 || discovered == 0
                || annotated != discovered || result.getRunCount() != discovered) {
            System.exit(1);
        }
    }
}
