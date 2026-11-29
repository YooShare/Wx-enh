package gp0;

/** Mutable current-account registry; intentionally permits invalid service fixtures. */
public final class j1 {
    public static Object currentService;
    public static int serviceGetterCalls;
    public static Class<?> lastRequestedService;
    public static Object v(Class<?> serviceClass) {
        serviceGetterCalls++;
        lastRequestedService = serviceClass;
        return currentService;
    }
    public static void reset() {
        currentService = null;
        serviceGetterCalls = 0;
        lastRequestedService = null;
    }
}
