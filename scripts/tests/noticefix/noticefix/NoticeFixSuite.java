package noticefix;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.internal.TextListener;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;
import org.junit.runner.notification.RunListener;

/** Fail the offline suite if fixture assumptions silently skip any expected contract test. */
public final class NoticeFixSuite {
    public static void main(String[] names) throws Exception {
        Class<?>[] tests = new Class<?>[names.length];
        int expected = 0;
        for (int i = 0; i < names.length; i++) {
            tests[i] = Class.forName(names[i]);
            for (Method method : tests[i].getDeclaredMethods()) {
                if (method.isAnnotationPresent(Test.class)) expected++;
            }
        }
        AtomicInteger assumptions = new AtomicInteger();
        JUnitCore core = new JUnitCore();
        core.addListener(new TextListener(System.out));
        core.addListener(new RunListener() {
            @Override public void testAssumptionFailure(Failure failure) {
                assumptions.incrementAndGet();
                System.err.println("Unexpected skipped fixture test: " + failure);
            }
        });
        Result result = core.run(tests);
        if (!result.wasSuccessful() || result.getIgnoreCount() != 0 || assumptions.get() != 0
                || result.getRunCount() != expected || expected == 0) {
            System.err.println("Notice-fix suite incomplete: expected=" + expected
                    + " run=" + result.getRunCount() + " ignored=" + result.getIgnoreCount()
                    + " assumptions=" + assumptions.get());
            System.exit(1);
        }
        System.out.println("Notice-fix contracts fully executed: " + expected + " tests; skipped=0");
    }
}
