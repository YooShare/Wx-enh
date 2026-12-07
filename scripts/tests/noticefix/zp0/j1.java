package zp0;

/** Mutable account fixture with a marker-shaped return contract and injectable wrong service. */
public final class j1 {
    public static Object currentService;
    public static int serviceGetterCalls;
    public static Class<?> lastRequestedService;
    public static eq0.a v(Class<?> serviceClass) {
        serviceGetterCalls++;
        lastRequestedService = serviceClass;
        return (eq0.a) currentService;
    }
    public static void reset() {
        currentService = null;
        serviceGetterCalls = 0;
        lastRequestedService = null;
    }
}
