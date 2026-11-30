package zp0;

/**
 * Mutable current-account registry. Object deliberately stands in for the eq0.a marker
 * boundary so tests can inject an invalid service; this is not a return-type ABI test.
 */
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
