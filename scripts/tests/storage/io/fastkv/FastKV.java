package io.fastkv;

import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Generic storage boundary, not the FastKV engine. Builder preserves exactly the supplied
 * path/name; editors store only supplied typed values. No legacy names or import policy live
 * here. Tiny real backing files make production file-presence/reset checks observable.
 * A failed commit can update memory without persisting, as permitted by SharedPreferences.
 */
public final class FastKV implements SharedPreferences {
    private static final Map<String, Store> stores = new LinkedHashMap<>();
    public static final List<BuildRequest> builds = new ArrayList<>();
    private final Store store;

    private FastKV(Store store) { this.store = store; }
    private static String key(File directory, String name) {
        return directory.getAbsoluteFile().toPath().normalize() + "/" + name;
    }
    public static void reset() { stores.clear(); builds.clear(); }
    public static Store record(File directory, String name) { return stores.get(key(directory, name)); }
    public static Store seed(File directory, String name, Map<String, ?> values) {
        Store store = new Store(directory, name);
        store.memory.putAll(copy(values));
        store.persisted.putAll(copy(values));
        stores.put(key(directory, name), store);
        store.writeBacking();
        return store;
    }
    public static void deleteBacking(File directory, String name) throws IOException {
        for (String suffix : new String[]{".kva", ".kvb", ".kvc"}) {
            Files.deleteIfExists(directory.toPath().resolve(name + suffix));
        }
    }
    private static boolean hasBacking(File directory, String name) {
        for (String suffix : new String[]{".kva", ".kvb", ".kvc"}) {
            if (new File(directory, name + suffix).isFile()) return true;
        }
        return false;
    }
    private static Object copyValue(Object value) {
        return value instanceof Set<?> ? new LinkedHashSet<>((Set<?>) value) : value;
    }
    private static Map<String, Object> copy(Map<String, ?> values) {
        Map<String, Object> result = new LinkedHashMap<>();
        values.forEach((name, value) -> result.put(name, copyValue(value)));
        return result;
    }
    private static Map<String, Object> immutableSnapshot(Map<String, ?> values) {
        Map<String, Object> result = copy(values);
        result.replaceAll((name, value) -> value instanceof Set<?>
                ? Collections.unmodifiableSet((Set<?>) value) : value);
        return Collections.unmodifiableMap(result);
    }

    public static final class BuildRequest {
        public final File directory;
        public final String name;
        private BuildRequest(File directory, String name) { this.directory = directory; this.name = name; }
        @Override public String toString() { return directory + "/" + name; }
    }
    public static final class Store {
        public final File directory;
        public final String name;
        private final Map<String, Object> memory = new LinkedHashMap<>();
        private final Map<String, Object> persisted = new LinkedHashMap<>();
        public final List<Map<String, Object>> commitBatches = new ArrayList<>();
        public int editCalls;
        public int commitCalls;
        public int applyCalls;
        public int allReads;
        public int closeCalls;
        public boolean failNextReadAll;
        public boolean failNextCommitAfterMemory;
        private int backingRevision;
        private Store(File directory, String name) { this.directory = directory; this.name = name; }
        public Map<String, Object> memorySnapshot() { return immutableSnapshot(memory); }
        public Map<String, Object> persistedSnapshot() { return immutableSnapshot(persisted); }
        private void writeBacking() {
            try {
                Files.createDirectories(directory.toPath());
                byte[] bytes = ("storage-boundary-fixture:" + name + ":" + backingRevision++)
                        .getBytes(StandardCharsets.UTF_8);
                for (String suffix : new String[]{".kva", ".kvb", ".kvc"}) {
                    Files.write(directory.toPath().resolve(name + suffix), bytes);
                }
            } catch (IOException failure) { throw new UncheckedIOException(failure); }
        }
    }
    public static final class Builder {
        private final File directory;
        private final String name;
        public Builder(String directory, String name) { this.directory = new File(directory); this.name = name; }
        public FastKV build() {
            builds.add(new BuildRequest(directory, name));
            String key = key(directory, name);
            Store store = stores.get(key);
            if (store == null || !hasBacking(directory, name)) {
                store = new Store(directory, name);
                stores.put(key, store);
                store.writeBacking();
            }
            return new FastKV(store);
        }
    }

    @Override public Map<String, ?> getAll() {
        store.allReads++;
        if (store.failNextReadAll) {
            store.failNextReadAll = false;
            throw new IllegalStateException("injected storage getAll failure");
        }
        return immutableSnapshot(store.memory);
    }
    @Override public String getString(String name, String fallback) {
        return store.memory.containsKey(name) ? (String) store.memory.get(name) : fallback;
    }
    @SuppressWarnings("unchecked")
    @Override public Set<String> getStringSet(String name, Set<String> fallback) {
        return store.memory.containsKey(name)
                ? new LinkedHashSet<>((Set<String>) store.memory.get(name)) : fallback;
    }
    @Override public int getInt(String name, int fallback) {
        return store.memory.containsKey(name) ? (Integer) store.memory.get(name) : fallback;
    }
    @Override public long getLong(String name, long fallback) {
        return store.memory.containsKey(name) ? (Long) store.memory.get(name) : fallback;
    }
    @Override public float getFloat(String name, float fallback) {
        return store.memory.containsKey(name) ? (Float) store.memory.get(name) : fallback;
    }
    @Override public boolean getBoolean(String name, boolean fallback) {
        return store.memory.containsKey(name) ? (Boolean) store.memory.get(name) : fallback;
    }
    @Override public boolean contains(String name) { return store.memory.containsKey(name); }
    @Override public Editor edit() { store.editCalls++; return new PendingEditor(); }
    public void close() { store.closeCalls++; }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}

    private final class PendingEditor implements Editor {
        private final Map<String, Object> changes = new LinkedHashMap<>();
        private boolean cleared;
        @Override public Editor putString(String name, String value) { changes.put(name, value); return this; }
        @Override public Editor putStringSet(String name, Set<String> value) {
            changes.put(name, value == null ? null : new LinkedHashSet<>(value)); return this;
        }
        @Override public Editor putInt(String name, int value) { changes.put(name, value); return this; }
        @Override public Editor putLong(String name, long value) { changes.put(name, value); return this; }
        @Override public Editor putFloat(String name, float value) { changes.put(name, value); return this; }
        @Override public Editor putBoolean(String name, boolean value) { changes.put(name, value); return this; }
        @Override public Editor remove(String name) { changes.put(name, null); return this; }
        @Override public Editor clear() { cleared = true; return this; }
        private void change(Map<String, Object> destination) {
            if (cleared) destination.clear();
            changes.forEach((name, value) -> {
                if (value == null) destination.remove(name);
                else destination.put(name, copyValue(value));
            });
        }
        @Override public boolean commit() {
            store.commitCalls++;
            store.commitBatches.add(immutableSnapshot(changes));
            change(store.memory);
            if (store.failNextCommitAfterMemory) {
                store.failNextCommitAfterMemory = false;
                return false;
            }
            change(store.persisted);
            store.writeBacking();
            return true;
        }
        @Override public void apply() {
            store.applyCalls++;
            change(store.memory);
            change(store.persisted);
            store.writeBacking();
        }
    }
}
