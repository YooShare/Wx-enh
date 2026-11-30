package dev.yoo.hooks.items.script.agent

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import dev.yoo.BuildConfig
import dev.yoo.R
import dev.yoo.loader.utils.NativeLibraryLoader
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector

// 模块资源表兜底：用 R.string.app_name 探测哪张表能直接用编译期 id（反射取表有坑）
object ModuleResources {

    private const val FAILURE_LOG_INTERVAL_NANOS = 60_000_000_000L

    private val PROBE_ID = R.string.app_name
    private val failureLogAt = HashMap<String, Long>(2)

    @Volatile
    private var primary: Resources? = null

    @Volatile
    private var tables: List<Resources> = emptyList()

    @Volatile
    private var loaded = false

    fun get(context: Context): Resources? {
        ensure(context)
        return primary
    }

    fun text(context: Context, resId: Int): CharSequence? =
        lookup(context, resId) { res, id -> res.getText(id) }

    fun drawable(context: Context, resId: Int): Drawable? =
        lookup(context, resId) { res, id -> res.getDrawable(id, null) }

    fun name(context: Context, resId: Int): String? =
        lookup(context, resId) { res, id -> res.getResourceName(id) }

    fun entryName(context: Context, resId: Int): String? =
        name(context, resId)?.substringAfterLast('/')

    private inline fun <T> lookup(context: Context, resId: Int, block: (Resources, Int) -> T): T? {
        if (resId == 0) return null
        ensure(context)
        for (table in tables) {
            runCatching { block(table, resId) }.getOrNull()?.let { return it }
            val shifted = shiftedId(table, resId)
            if (shifted != resId) {
                runCatching { block(table, shifted) }.getOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun shiftedId(table: Resources, resId: Int): Int {
        val runtime = runCatching {
            table.getIdentifier("app_name", "string", BuildConfig.APPLICATION_ID)
        }.getOrDefault(0)
        if (runtime == 0) return resId
        val delta = runtime - PROBE_ID
        return if (delta == 0) resId else resId + delta
    }

    private fun ensure(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val list = load(context.applicationContext ?: context)
            tables = list
            primary = list.firstOrNull()
            loaded = primary != null
        }
    }

    private fun idCapable(table: Resources): Boolean =
        table.getResourceName(PROBE_ID) == "${BuildConfig.APPLICATION_ID}:string/app_name"

    private fun load(context: Context): List<Resources> {
        runCatching {
            NativeLibraryLoader.getRegisteredModuleApkPath()?.let { loadApk(context, it) }
        }.onSuccess { res ->
            if (res != null) return listOf(res)
        }.onFailure { logFailure("apk", it) }

        // PM visibility is only a fallback; never ask it to load module code.
        runCatching {
            val res = context.createPackageContext(
                BuildConfig.APPLICATION_ID,
                Context.CONTEXT_IGNORE_SECURITY,
            ).resources
            check(idCapable(res)) { "模块资源 R.string.app_name 的名称或所属包不匹配" }
            res
        }.onSuccess { return listOf(it) }
            .onFailure { logFailure("pkg", it) }

        return emptyList()
    }

    private fun loadApk(context: Context, apk: String): Resources {
        val am = KavaReflector.newInstance(KavaReflector.findConstructor(AssetManager::class.java))
            as? AssetManager ?: error("无法创建模块 AssetManager")
        try {
            val addAssetPath = KavaReflector.findMethod(
                AssetManager::class.java, "addAssetPath", String::class.java,
            ) ?: error("找不到 AssetManager.addAssetPath")
            val cookie = (KavaReflector.invokeOrThrow(addAssetPath, am, apk) as? Number)?.toInt() ?: 0
            check(cookie > 0) { "addAssetPath 未挂载模块 APK" }
            val host = context.resources
            val res = Resources(am, host.displayMetrics, host.configuration)
            check(idCapable(res)) { "模块资源 R.string.app_name 的名称或所属包不匹配" }
            return res
        } catch (failure: Throwable) {
            runCatching { am.close() }
            throw failure
        }
    }

    // Called under ensure's lock. Failures remain retryable without flooding each resource lookup.
    private fun logFailure(source: String, failure: Throwable) {
        val now = System.nanoTime()
        val last = failureLogAt[source]
        if (last == null || now - last >= FAILURE_LOG_INTERVAL_NANOS) {
            failureLogAt[source] = now
            HLog.e("挂载模块资源表($source)失败", failure)
        }
    }
}
