package storagefix;

import android.content.SharedPreferences;
import dev.yoo.migration.LegacyNames;
import dev.yoo.preferences.YooStorage;
import dev.yoo.utils.HLog;
import io.fastkv.FastKV;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

/** Tests the real Kotlin importer, replacing only Context/SharedPreferences/FastKV/log IO. */
public class YooStorageTest {
    private static final String NAME = "Yoo_global_config";
    private static final String OLD_NAME = "Hchat_global_config";
    private static final String MIGRATED = "__yoo_legacy_prefs_migrated_v1";
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Before public void resetBoundaries() { FastKV.reset(); HLog.reset(); }
    private FixtureContext context(String label) throws IOException {
        File data = temporary.newFolder(label);
        File files = new File(data, "files");
        assertTrue(files.mkdir());
        return new FixtureContext("storagefixture." + label + "." + temporary.getRoot().getName(), data, files);
    }
    private File oldRoot(FixtureContext context) { return new File(context.getDataDir(), "Hchat8078"); }
    private File currentRoot(FixtureContext context) { return new File(context.getDataDir(), "Yoo8078"); }
    private Map<String, Object> eightValues() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("bool", true);
        values.put("int", 42);
        values.put("long", 9_000_000_123L);
        values.put("float", 1.25f);
        values.put("string", "中文😀\r\nHchat");
        values.put("set", new LinkedHashSet<>(Arrays.asList("资源甲", "emoji😀")));
        values.put("empty-string", "");
        values.put("empty-set", Collections.emptySet());
        return values;
    }
    private Map<String, byte[]> snapshot(File root) throws IOException {
        Map<String, byte[]> result = new LinkedHashMap<>();
        try (Stream<Path> paths = Files.walk(root.toPath())) {
            for (Path file : paths.filter(Files::isRegularFile).collect(Collectors.toList())) {
                result.put(root.toPath().relativize(file).toString(), Files.readAllBytes(file));
            }
        }
        return result;
    }
    private void unchanged(Map<String, byte[]> expected, File root) throws IOException {
        Map<String, byte[]> actual = snapshot(root);
        assertEquals(expected.keySet(), actual.keySet());
        expected.forEach((name, bytes) -> assertArrayEquals(name, bytes, actual.get(name)));
    }
    private void sourceNeverEdited(FastKV.Store source) {
        assertEquals(0, source.editCalls);
        assertEquals(0, source.commitCalls);
        assertEquals(0, source.applyCalls);
        assertEquals(0, source.closeCalls);
    }
    private void loggedFailure() {
        assertFalse("Production failure must reach HLog", HLog.failures.isEmpty());
        assertTrue(HLog.messages.stream().anyMatch(message -> message.contains("旧配置承接失败")));
    }

    @Test public void storageDirectoryUsesCurrentNameAndDataDirFallback() throws Exception {
        FixtureContext host = context("host");
        assertEquals(new File(host.getDataDir(), "Yoo8078"), YooStorage.storageDir(host));
        assertTrue(YooStorage.storageDir(host).isDirectory());
        FixtureContext fallback = context("fallback");
        fallback.failDataDir = true;
        assertEquals(new File(fallback.getFilesDir(), "Yoo8078"), YooStorage.storageDir(fallback));
        assertTrue(YooStorage.storageDir(fallback).isDirectory());
    }

    @Test public void opensExactLegacyRootAndMappedPrefsNameWhileWritingCurrentName() throws Exception {
        FixtureContext host = context("host");
        FastKV.Store source = FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        SharedPreferences imported = YooStorage.preferences(host, NAME);
        assertEquals(2, FastKV.builds.size());
        assertEquals(currentRoot(host), FastKV.builds.get(0).directory);
        assertEquals(NAME, FastKV.builds.get(0).name);
        assertEquals(oldRoot(host), FastKV.builds.get(1).directory);
        assertEquals(OLD_NAME, FastKV.builds.get(1).name);
        assertTrue(imported.edit().putString("new-key", "new-value").commit());
        assertEquals("new-value", FastKV.record(currentRoot(host), NAME).persistedSnapshot().get("new-key"));
        assertFalse(source.memorySnapshot().containsKey("new-key"));
        sourceNeverEdited(source);
        FastKV.seed(oldRoot(host), "hchat_module_updates", Collections.singletonMap("version", 140));
        assertEquals(140, YooStorage.preferences(host, "yoo_module_updates").getInt("version", 0));
        assertEquals("hchat_module_updates", FastKV.builds.get(3).name);
    }

    @Test public void importsAllEightTypedValuesWithoutDroppingAKey() throws Exception {
        FixtureContext host = context("host");
        Map<String, Object> values = eightValues();
        FastKV.seed(oldRoot(host), OLD_NAME, values);
        SharedPreferences imported = YooStorage.preferences(host, NAME);
        assertTrue(imported.getBoolean("bool", false));
        assertEquals(42, imported.getInt("int", 0));
        assertEquals(9_000_000_123L, imported.getLong("long", 0));
        assertEquals(1.25f, imported.getFloat("float", 0), 0.0f);
        assertEquals(values.get("string"), imported.getString("string", null));
        assertEquals(values.get("set"), imported.getStringSet("set", null));
        assertEquals("", imported.getString("empty-string", null));
        assertEquals(Collections.emptySet(), imported.getStringSet("empty-set", null));
        Map<String, ?> all = imported.getAll();
        assertEquals(9, all.size());
        values.forEach((key, value) -> {
            assertTrue(key, all.containsKey(key));
            if (value instanceof Set<?>) assertTrue(key, all.get(key) instanceof Set<?>);
            else assertEquals(key, value.getClass(), all.get(key).getClass());
            assertEquals(key, value, all.get(key));
        });
    }

    @Test public void leavesSourceAllAndEveryBackingFileUnchanged() throws Exception {
        FixtureContext host = context("host");
        FastKV.Store source = FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        Map<String, Object> before = source.memorySnapshot();
        Map<String, byte[]> files = snapshot(oldRoot(host));
        SharedPreferences imported = YooStorage.preferences(host, NAME);
        assertTrue(imported.edit().putStringSet("set", Collections.singleton("new target set")).commit());
        assertEquals(before, source.memorySnapshot());
        assertEquals(before, source.persistedSnapshot());
        assertEquals(1, source.allReads);
        sourceNeverEdited(source);
        unchanged(files, oldRoot(host));
    }

    @Test public void existingNewValuesWinIncludingFalseZeroAndEmptyValues() throws Exception {
        FixtureContext host = context("host");
        FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        Map<String, Object> newer = new LinkedHashMap<>();
        newer.put("bool", false);
        newer.put("int", 0);
        newer.put("string", "");
        newer.put("set", Collections.emptySet());
        newer.put("new-only", "new data");
        FastKV.seed(currentRoot(host), NAME, newer);
        SharedPreferences imported = YooStorage.preferences(host, NAME);
        newer.forEach((name, value) -> assertEquals(name, value, imported.getAll().get(name)));
        assertEquals(9_000_000_123L, imported.getLong("long", 0));
        assertEquals(10, imported.getAll().size());
    }

    @Test public void successfulMigrationPersistsCompletionAndCacheDoesNotReimport() throws Exception {
        FixtureContext host = context("host");
        FastKV.Store source = FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        SharedPreferences first = YooStorage.preferences(host, NAME);
        FastKV.Store target = FastKV.record(currentRoot(host), NAME);
        assertEquals(Boolean.TRUE, target.persistedSnapshot().get(MIGRATED));
        assertTrue(target.commitCalls > 0);
        assertTrue(target.commitBatches.stream().anyMatch(batch -> Boolean.TRUE.equals(batch.get(MIGRATED))));
        int commits = target.commitCalls;
        assertSame(first, YooStorage.preferences(host, NAME));
        assertEquals(commits, target.commitCalls);
        assertEquals(1, source.allReads);
        assertTrue(HLog.failures.toString(), HLog.failures.isEmpty());
    }

    @Test public void existingCompletionMarkerSkipsLegacyOpenAndAnyEditor() throws Exception {
        FixtureContext host = context("host");
        FastKV.Store source = FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        Map<String, Object> complete = new LinkedHashMap<>();
        complete.put(MIGRATED, true);
        complete.put("new-only", "retained");
        FastKV.Store target = FastKV.seed(currentRoot(host), NAME, complete);
        SharedPreferences result = YooStorage.preferences(host, NAME);
        assertEquals(complete, result.getAll());
        assertEquals(1, FastKV.builds.size());
        assertEquals(0, source.allReads);
        assertEquals(0, target.editCalls);
        sourceNeverEdited(source);
    }

    @Test public void missingLegacyBackingFilesSkipsImportWithoutCompletionMarker() throws Exception {
        FixtureContext host = context("host");
        FastKV.Store source = FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        FastKV.deleteBacking(oldRoot(host), OLD_NAME);
        SharedPreferences current = YooStorage.preferences(host, NAME);
        assertFalse(current.contains(MIGRATED));
        assertTrue(current.getAll().isEmpty());
        assertEquals(1, FastKV.builds.size());
        assertEquals(0, source.allReads);
        sourceNeverEdited(source);
    }

    @Test public void sourceReadFailureLogsAndDoesNotMarkComplete() throws Exception {
        FixtureContext host = context("host");
        FastKV.Store source = FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        Map<String, byte[]> files = snapshot(oldRoot(host));
        source.failNextReadAll = true;
        SharedPreferences current = YooStorage.preferences(host, NAME);
        loggedFailure();
        assertFalse(current.getBoolean(MIGRATED, false));
        assertFalse(FastKV.record(currentRoot(host), NAME).persistedSnapshot().containsKey(MIGRATED));
        assertEquals(0, FastKV.record(currentRoot(host), NAME).commitCalls);
        sourceNeverEdited(source);
        unchanged(files, oldRoot(host));
    }

    @Test public void commitFailureLogsAndDoesNotExposeCompletedMigration() throws Exception {
        FixtureContext host = context("host");
        FastKV.Store source = FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        Map<String, byte[]> files = snapshot(oldRoot(host));
        FastKV.Store target = FastKV.seed(currentRoot(host), NAME, Collections.emptyMap());
        // This legal boundary failure applies memory first, then reports failed disk persistence.
        target.failNextCommitAfterMemory = true;
        SharedPreferences current = YooStorage.preferences(host, NAME);
        loggedFailure();
        assertFalse("Failed commit exposed a completed migration in live preferences",
                current.getBoolean(MIGRATED, false));
        assertNotEquals(Boolean.TRUE, target.persistedSnapshot().get(MIGRATED));
        sourceNeverEdited(source);
        unchanged(files, oldRoot(host));
    }

    @Test public void explicitReopenAfterDeletionResetsWithoutRestoringLegacyAgain() throws Exception {
        FixtureContext host = context("host");
        FastKV.Store source = FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        Map<String, byte[]> files = snapshot(oldRoot(host));
        SharedPreferences initial = YooStorage.preferences(host, NAME);
        FastKV.Store initialStore = FastKV.record(currentRoot(host), NAME);
        assertTrue(initial.getBoolean(MIGRATED, false));
        FastKV.deleteBacking(currentRoot(host), NAME);
        SharedPreferences reopened = YooStorage.reopenIfFilesMissing(host, NAME);
        assertNotSame(initial, reopened);
        assertEquals(1, initialStore.closeCalls);
        assertTrue(reopened.getAll().isEmpty());
        assertFalse(reopened.getBoolean(MIGRATED, false));
        assertSame(reopened, YooStorage.preferences(host, NAME));
        assertEquals(1, source.allReads);
        assertEquals(3, FastKV.builds.size());
        assertEquals(currentRoot(host), FastKV.builds.get(2).directory);
        assertEquals(NAME, FastKV.builds.get(2).name);
        sourceNeverEdited(source);
        unchanged(files, oldRoot(host));
    }

    @Test public void applicationHostDataDirAndNewModulePrivateDirStayIsolated() throws Exception {
        FixtureContext host = context("host");
        FastKV.Store source = FastKV.seed(oldRoot(host), OLD_NAME, eightValues());
        Map<String, byte[]> files = snapshot(oldRoot(host));
        FixtureContext activity = context("activity");
        activity.application = host;
        SharedPreferences hostPreferences = YooStorage.preferences(activity, NAME);
        assertTrue(hostPreferences.getBoolean("bool", false));
        FixtureContext sameHost = new FixtureContext(host.getPackageName(), host.getDataDir(), host.getFilesDir());
        assertSame(hostPreferences, YooStorage.preferences(sameHost, NAME));
        FixtureContext moduleBase = context("module");
        FixtureContext module = new FixtureContext(LegacyNames.CURRENT_APPLICATION_ID,
                moduleBase.getDataDir(), moduleBase.getFilesDir());
        SharedPreferences modulePreferences = YooStorage.preferences(module, NAME);
        assertTrue(modulePreferences.getAll().isEmpty());
        assertFalse(modulePreferences.getBoolean("bool", false));
        assertTrue(modulePreferences.edit().putString("module-only", "isolated").commit());
        assertFalse(hostPreferences.contains("module-only"));
        assertNotEquals(YooStorage.storageDir(host), YooStorage.storageDir(module));
        assertFalse(new File(module.getDataDir(), "Hchat8078").exists());
        assertEquals(1, source.allReads);
        sourceNeverEdited(source);
        unchanged(files, oldRoot(host));
    }
}
