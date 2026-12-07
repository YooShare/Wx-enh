package dev.yoo.product;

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
    public static final String TYPING_REPORT_BLOCK = "block_typing_report";
    public static final String EMOJI_SAVE = "emoji_save";
    public static final String CALL_MEDIA_LIMIT = "call_media_limit";
    public static final String PROFILE_ID = "profile_id";
    public static final String GAME_EMOJI = "game_emoji_result";
    public static final String MESSAGE_TIME = "yoo_message_time";
    public static final String CHAT_TIME_STYLE = "chat_time_style";
    public static final String STATUS_TEXT_LIMIT = "status_text_limit";

    private static final List<String> IDS = Collections.unmodifiableList(Arrays.asList(
            ANTI_RECALL, SNS_ANTI_RECALL, MUSIC, SCHEDULE, TERMINATE, LOCAL_PLUGINS,
            GESTURES, MOMENTS_ADS, INPUT_HINT, SCAN_CAMERA, TYPING_REPORT_BLOCK,
            EMOJI_SAVE, CALL_MEDIA_LIMIT, PROFILE_ID, GAME_EMOJI, MESSAGE_TIME,
            CHAT_TIME_STYLE, STATUS_TEXT_LIMIT));

    private FeatureCatalog() {}
    public static List<String> visibleIds() { return IDS; }
    public static boolean contains(String id) { return id != null && IDS.contains(id); }
}
