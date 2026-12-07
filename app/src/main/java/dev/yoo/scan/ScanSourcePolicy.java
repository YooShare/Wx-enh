package dev.yoo.scan;

/**
 * QBar argument indexes in the 78/80 and supplied 81 bodies: scanUIScene=2, source=3, getA8KeyScene=4.
 * Only the located 16-argument body is patched. A wrapper's length never selects new indexes.
 */
public final class ScanSourcePolicy {
    private static final int SCAN_UI_SCENE = 2;
    private static final int SOURCE = 3;
    private static final int A8_KEY_SCENE = 4;

    private ScanSourcePolicy() {}

    public static boolean patch(Object[] args) {
        if (args == null || args.length != 16 || !(args[SCAN_UI_SCENE] instanceof Integer)
                || !(args[SOURCE] instanceof Integer) || !(args[A8_KEY_SCENE] instanceof Integer)) return false;
        int source = (Integer) args[SOURCE];
        int scene = (Integer) args[A8_KEY_SCENE];
        if ((source == 1 && scene == 34) || (source == 4 && scene == 37)) {
            args[SOURCE] = 0;
            args[A8_KEY_SCENE] = 4;
            return true;
        }
        return false;
    }
}
