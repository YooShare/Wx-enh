package dev.yoo.migration;

import org.junit.Test;
import static org.junit.Assert.*;

public class LegacyNamesTest {
    @Test public void namespacesAndApplicationIdsKeepExactLegacyNames() {
        assertEquals("h.Hchat", LegacyNames.LEGACY_NAMESPACE);
        assertEquals("h.Hchat.", LegacyNames.LEGACY_CLASS_PREFIX);
        assertEquals("dev.yoo", LegacyNames.CURRENT_NAMESPACE);
        assertEquals("dev.yoo.", LegacyNames.CURRENT_CLASS_PREFIX);
        assertEquals("h.Hchat.wx8078", LegacyNames.LEGACY_APPLICATION_ID);
        assertEquals("dev.yoo.wx8078", LegacyNames.PREVIOUS_APPLICATION_ID);
        assertEquals("dev.yoo.wxenh", LegacyNames.CURRENT_APPLICATION_ID);
    }

    @Test public void storageAndScriptDirectoryNamesAreExplicit() {
        assertEquals("Hchat8078", LegacyNames.LEGACY_STORAGE_DIR_NAME);
        assertEquals("Yoo8078", LegacyNames.CURRENT_STORAGE_DIR_NAME);
        assertEquals("Hchat/脚本插件", LegacyNames.LEGACY_SCRIPT_PLUGIN_PATH);
        assertEquals("Yoo/脚本插件", LegacyNames.CURRENT_SCRIPT_PLUGIN_PATH);
    }

    @Test public void configNamesMapBothDirectionsIncludingFastKvSuffixes() {
        String[][] names = {
                {"Hchat_global_config", "Yoo_global_config"},
                {"Hchat_feature_antirecall", "Yoo_feature_antirecall"},
                {"Hchat_script_plugin_config", "Yoo_script_plugin_config"},
                {"Hchat_auto_reply_config.kva", "Yoo_auto_reply_config.kva"},
                {"hchat_module_updates", "yoo_module_updates"}
        };
        for (String[] pair : names) {
            assertEquals(pair[1], LegacyNames.toCurrentConfigName(pair[0]));
            assertEquals(pair[0], LegacyNames.toLegacyConfigName(pair[1]));
        }
        assertEquals("Hchat_feature_", LegacyNames.LEGACY_FEATURE_CONFIG_PREFIX);
        assertEquals("Yoo_feature_", LegacyNames.CURRENT_FEATURE_CONFIG_PREFIX);
    }

    @Test public void fileNamesAndBackupFormatsMapBothDirections() {
        for (String oldName : new String[]{"Hchat", "Hchat8078", "Hchat_global_config",
                "Hchat_script_plugin_config", "HchatConfigBackup"}) {
            String current = LegacyNames.toCurrentFileName(oldName);
            assertNotEquals(oldName, current);
            assertEquals(oldName, LegacyNames.toLegacyFileName(current));
        }
        assertEquals("YooConfigBackup", LegacyNames.CURRENT_BACKUP_FORMAT);
        assertEquals("HchatConfigBackup", LegacyNames.LEGACY_BACKUP_FORMAT);
        assertEquals("hchat-plugin-manifest.json", LegacyNames.LEGACY_PLUGIN_MANIFEST_FILE);
        assertEquals("yoo-plugin-manifest.json", LegacyNames.CURRENT_PLUGIN_MANIFEST_FILE);
        assertEquals(LegacyNames.LEGACY_PLUGIN_MANIFEST_FILE,
                LegacyNames.toLegacyFileName(LegacyNames.CURRENT_PLUGIN_MANIFEST_FILE));
        assertEquals("hchat-script-plugins", LegacyNames.LEGACY_PLUGIN_EXPORT_FORMAT);
        assertEquals("yoo-script-plugins", LegacyNames.CURRENT_PLUGIN_EXPORT_FORMAT);
    }

    @Test public void unrelatedOrEmbeddedNamesStayByteExact() {
        for (String name : new String[]{"plugin.json", "my_Hchat_config", "my_Yoo_config",
                "not.h.Hchat.Class", "HchatCustomPlugin", "YooCustomPlugin", "", "hchatty_config"}) {
            assertEquals(name, LegacyNames.toLegacyConfigName(name));
            assertEquals(name, LegacyNames.toCurrentConfigName(name));
            assertEquals(name, LegacyNames.toLegacyFileName(name));
            assertEquals(name, LegacyNames.toCurrentFileName(name));
        }
    }

    @Test public void publishedNameMapsAreImmutableAndMutualInverses() {
        assertEquals(LegacyNames.LEGACY_TO_CURRENT_FILE_NAMES.size(),
                LegacyNames.CURRENT_TO_LEGACY_FILE_NAMES.size());
        LegacyNames.LEGACY_TO_CURRENT_FILE_NAMES.forEach((oldName, current) ->
                assertEquals(oldName, LegacyNames.CURRENT_TO_LEGACY_FILE_NAMES.get(current)));
        try {
            LegacyNames.LEGACY_TO_CURRENT_FILE_NAMES.put("another", "changed");
            fail("Expected immutable mapping");
        } catch (UnsupportedOperationException expected) {
            assertEquals(6, LegacyNames.LEGACY_TO_CURRENT_FILE_NAMES.size());
        }
    }
}
