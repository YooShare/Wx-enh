package dev.yoo.scan;

/** Verified 8.0.78/3180 and 8.0.80/3220 QBar contract: scanUIScene=2, source=3, getA8KeyScene=4. */
public final class ScanSourcePolicy {
    private ScanSourcePolicy() {}

    public static boolean patch(Object[] args) {
        if (args == null || args.length != 16
                || !(args[3] instanceof Integer) || !(args[4] instanceof Integer)) return false;
        int source = (Integer) args[3];
        int scene = (Integer) args[4];
        if ((source == 1 && scene == 34) || (source == 4 && scene == 37)) {
            args[3] = 0;
            args[4] = 4;
            return true;
        }
        return false;
    }
}
