package dev.wxenh.product;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Wx-enh's explicit product boundary; identifiers remain stable for stored configurations. */
public final class FeatureCatalog {
    public static final String ANTI_RECALL = "anti_recall";
    public static final String SNS_ANTI_RECALL = "sns_anti_recall";
    public static final String MUSIC = "qq_music_order";
    public static final String SCHEDULE = "scheduled_task";
    public static final String TERMINATE = "quick_terminate";
    public static final String LOCAL_PLUGINS = "script_plugin";
    public static final String GESTURES = "swipe_quote";
    public static final String MOMENTS_ADS = "remove_moments_ads";
    public static final String INPUT_HINT = "input_hint";
    public static final String SCAN_CAMERA = "fake_scan_camera";

    private static final List<String> IDS = Collections.unmodifiableList(Arrays.asList(
            ANTI_RECALL, SNS_ANTI_RECALL, MUSIC, SCHEDULE, TERMINATE, LOCAL_PLUGINS,
            GESTURES, MOMENTS_ADS, INPUT_HINT, SCAN_CAMERA));

    private FeatureCatalog() {}
    public static List<String> visibleIds() { return IDS; }
    public static boolean contains(String id) { return id != null && IDS.contains(id); }
}
