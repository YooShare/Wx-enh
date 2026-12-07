package dev.yoo.compat;

/** Native OpenIM customer-service talkers, verified in the 8.0.78/8.0.80 APKs. */
public final class CustomerServiceContactContract {
    private static final String SUFFIX = "@kefu.openim";

    private CustomerServiceContactContract() {}

    public static boolean isCustomerService(String username) {
        return username != null && username.length() > SUFFIX.length()
                && username.equals(username.trim()) && username.endsWith(SUFFIX);
    }
}
