package dev.yoo.migration;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Old names belong only at read/import boundaries; this class performs zero storage IO. */
public final class LegacyNames {
    public static final String LEGACY_NAMESPACE = "h.Hchat";
    public static final String CURRENT_NAMESPACE = "dev.yoo";
    public static final String LEGACY_CLASS_PREFIX = LEGACY_NAMESPACE + ".";
    public static final String CURRENT_CLASS_PREFIX = CURRENT_NAMESPACE + ".";
    public static final String LEGACY_APPLICATION_ID = "h.Hchat.wx8078";
    public static final String PREVIOUS_APPLICATION_ID = "dev.yoo.wx8078";
    public static final String CURRENT_APPLICATION_ID = "dev.yoo.wxenh";
    public static final String LEGACY_NAME = "Hchat";
    public static final String CURRENT_NAME = "Yoo";
    public static final String LEGACY_CONFIG_PREFIX = "Hchat_";
    public static final String CURRENT_CONFIG_PREFIX = "Yoo_";
    public static final String LEGACY_LOWER_CONFIG_PREFIX = "hchat_";
    public static final String CURRENT_LOWER_CONFIG_PREFIX = "yoo_";
    public static final String LEGACY_STORAGE_DIR_NAME = "Hchat8078";
    public static final String CURRENT_STORAGE_DIR_NAME = "Yoo8078";
    public static final String LEGACY_MEDIA_DIR_NAME = LEGACY_NAME;
    public static final String CURRENT_MEDIA_DIR_NAME = CURRENT_NAME;
    public static final String SCRIPT_PLUGIN_DIR_NAME = "脚本插件";
    public static final String LEGACY_SCRIPT_PLUGIN_PATH = LEGACY_NAME + "/" + SCRIPT_PLUGIN_DIR_NAME;
    public static final String CURRENT_SCRIPT_PLUGIN_PATH = CURRENT_NAME + "/" + SCRIPT_PLUGIN_DIR_NAME;
    public static final String LEGACY_GLOBAL_CONFIG = "Hchat_global_config";
    public static final String CURRENT_GLOBAL_CONFIG = "Yoo_global_config";
    public static final String LEGACY_FEATURE_CONFIG_PREFIX = "Hchat_feature_";
    public static final String CURRENT_FEATURE_CONFIG_PREFIX = "Yoo_feature_";
    public static final String LEGACY_SCRIPT_PLUGIN_CONFIG = "Hchat_script_plugin_config";
    public static final String CURRENT_SCRIPT_PLUGIN_CONFIG = "Yoo_script_plugin_config";
    public static final String LEGACY_BACKUP_FORMAT = "HchatConfigBackup";
    public static final String CURRENT_BACKUP_FORMAT = "YooConfigBackup";
    public static final String LEGACY_PLUGIN_EXPORT_FORMAT = "hchat-script-plugins";
    public static final String CURRENT_PLUGIN_EXPORT_FORMAT = "yoo-script-plugins";
    public static final String LEGACY_PLUGIN_MANIFEST_FILE = "hchat-plugin-manifest.json";
    public static final String CURRENT_PLUGIN_MANIFEST_FILE = "yoo-plugin-manifest.json";

    /** Single-name mappings, never recursive replacement of paths or user/plugin contents. */
    public static final Map<String, String> LEGACY_TO_CURRENT_FILE_NAMES;
    public static final Map<String, String> CURRENT_TO_LEGACY_FILE_NAMES;
    static {
        Map<String, String> names = new LinkedHashMap<>();
        names.put(LEGACY_NAME, CURRENT_NAME);
        names.put(LEGACY_STORAGE_DIR_NAME, CURRENT_STORAGE_DIR_NAME);
        names.put(LEGACY_GLOBAL_CONFIG, CURRENT_GLOBAL_CONFIG);
        names.put(LEGACY_SCRIPT_PLUGIN_CONFIG, CURRENT_SCRIPT_PLUGIN_CONFIG);
        names.put(LEGACY_BACKUP_FORMAT, CURRENT_BACKUP_FORMAT);
        names.put(LEGACY_PLUGIN_MANIFEST_FILE, CURRENT_PLUGIN_MANIFEST_FILE);
        LEGACY_TO_CURRENT_FILE_NAMES = Collections.unmodifiableMap(names);
        Map<String, String> reverse = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : names.entrySet()) {
            reverse.put(entry.getValue(), entry.getKey());
        }
        CURRENT_TO_LEGACY_FILE_NAMES = Collections.unmodifiableMap(reverse);
    }

    private LegacyNames() {}

    /** Resolve an old FastKV/preferences basename for fallback reads; unknown names stay intact. */
    public static String toLegacyConfigName(String currentName) {
        return configName(currentName, CURRENT_CONFIG_PREFIX, LEGACY_CONFIG_PREFIX,
                CURRENT_LOWER_CONFIG_PREFIX, LEGACY_LOWER_CONFIG_PREFIX);
    }

    public static String toCurrentConfigName(String legacyName) {
        return configName(legacyName, LEGACY_CONFIG_PREFIX, CURRENT_CONFIG_PREFIX,
                LEGACY_LOWER_CONFIG_PREFIX, CURRENT_LOWER_CONFIG_PREFIX);
    }

    public static String toLegacyFileName(String currentName) {
        String mapped = CURRENT_TO_LEGACY_FILE_NAMES.get(Objects.requireNonNull(currentName));
        return mapped != null ? mapped : toLegacyConfigName(currentName);
    }

    public static String toCurrentFileName(String legacyName) {
        String mapped = LEGACY_TO_CURRENT_FILE_NAMES.get(Objects.requireNonNull(legacyName));
        return mapped != null ? mapped : toCurrentConfigName(legacyName);
    }

    private static String configName(String value, String from, String to,
                                     String lowerFrom, String lowerTo) {
        Objects.requireNonNull(value, "name");
        if (value.startsWith(from)) return to + value.substring(from.length());
        if (value.startsWith(lowerFrom)) return lowerTo + value.substring(lowerFrom.length());
        return value;
    }
}
