package dev.yoo.preferences

import android.content.Context
import android.content.SharedPreferences
import dev.yoo.migration.LegacyNames
import dev.yoo.utils.HLog
import io.fastkv.FastKV
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/** New writes use Yoo. Existing host-private preferences are imported by value, never raw KV files. */
object YooStorage {
    private const val TAG = "[Yoo:Storage]"
    private const val MIGRATED = "__yoo_legacy_prefs_migrated_v1"
    private val cache = ConcurrentHashMap<String, SharedPreferences>()
    private val migrationLock = Any()

    @JvmStatic
    fun preferences(context: Context, name: String): SharedPreferences {
        val appContext = context.applicationContext ?: context
        val key = cacheKey(appContext, name)
        cache[key]?.let { return it }
        synchronized(cache) {
            return cache[key] ?: create(appContext, name).also { cache[key] = it }
        }
    }

    @JvmStatic
    fun reopenIfFilesMissing(context: Context, name: String): SharedPreferences {
        val appContext = context.applicationContext ?: context
        val dir = storageDir(appContext)
        if (hasBackingFile(dir, name)) return preferences(appContext, name)
        val key = cacheKey(appContext, name)
        synchronized(cache) {
            if (hasBackingFile(dir, name)) return preferences(appContext, name)
            val stale = cache.remove(key)
            if (stale is FastKV) runCatching { stale.close() }
                .onFailure { HLog.e("$TAG 关闭失效配置失败: $name", it) }
            // Explicit reopen after deletion remains a reset: never reimport a completed migration.
            return create(appContext, name, allowMigration = false).also { cache[key] = it }
        }
    }

    private fun create(context: Context, name: String, allowMigration: Boolean = true): SharedPreferences {
        val dir = storageDir(context)
        val preferences = FastKV.Builder(dir.absolutePath, name).build()
        if (allowMigration) importLegacyPreferences(context, dir, name, preferences)
        return preferences
    }

    private fun cacheKey(context: Context, name: String): String = "${context.packageName}:$name"
    private fun hasBackingFile(dir: File, name: String): Boolean =
        arrayOf(".kva", ".kvb", ".kvc").any { File(dir, name + it).isFile }

    @JvmStatic
    fun storageDir(context: Context): File {
        val base = runCatching { context.dataDir }.getOrElse { context.filesDir }
        val dir = File(base, LegacyNames.CURRENT_STORAGE_DIR_NAME)
        if (!dir.isDirectory && !dir.mkdirs()) HLog.e("$TAG 创建目录失败: ${dir.absolutePath}")
        return dir
    }

    /** Host context keeps the same dataDir across module IDs; Android app-private sandboxes stay separate. */
    private fun importLegacyPreferences(context: Context, target: File, name: String, current: SharedPreferences) {
        if (current.getBoolean(MIGRATED, false)) return
        synchronized(migrationLock) {
            if (current.getBoolean(MIGRATED, false)) return
            val base = runCatching { context.dataDir }.getOrElse { context.filesDir }
            val oldRoot = File(base, LegacyNames.LEGACY_STORAGE_DIR_NAME)
            val oldName = LegacyNames.toLegacyConfigName(name)
            if (!oldRoot.isDirectory || !hasBackingFile(oldRoot, oldName)) return
            try {
                require(oldRoot.canonicalFile.parentFile == base.canonicalFile)
                require(target.canonicalFile.parentFile == base.canonicalFile)
                RandomAccessFile(File(target, ".legacy-preferences.lock"), "rw").use { lockFile ->
                    lockFile.channel.lock().use {
                        if (!current.getBoolean(MIGRATED, false)) {
                            val legacy = FastKV.Builder(oldRoot.absolutePath, oldName).build()
                            val values = legacy.all
                            val editor = current.edit()
                            for ((key, value) in values) {
                                if (key == MIGRATED || current.contains(key)) continue
                                when (value) {
                                    is Boolean -> editor.putBoolean(key, value)
                                    is Int -> editor.putInt(key, value)
                                    is Long -> editor.putLong(key, value)
                                    is Float -> editor.putFloat(key, value)
                                    is String -> editor.putString(key, value)
                                    is Set<*> -> if (value.all { it is String }) {
                                        @Suppress("UNCHECKED_CAST")
                                        editor.putStringSet(key, value.toSet() as Set<String>)
                                    }
                                }
                            }
                            if (!editor.putBoolean(MIGRATED, true).commit()) {
                                // A testable/low-level editor may update memory before disk commit fails.
                                // Restore the live marker before returning so a later access can retry.
                                runCatching { current.edit().remove(MIGRATED).commit() }
                                throw IllegalStateException("旧配置导入写入失败")
                            }
                            // Keep the old KV and files untouched; FastKV may share a process cache.
                        }
                    }
                }
            } catch (failure: Throwable) {
                HLog.e("$TAG 旧配置承接失败，原配置保留: $name", failure)
            }
        }
    }
}
