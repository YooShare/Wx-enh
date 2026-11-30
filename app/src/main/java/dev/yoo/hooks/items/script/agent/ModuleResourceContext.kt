package dev.yoo.hooks.items.script.agent

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Resources
import dev.yoo.BuildConfig

class ModuleResourceContext private constructor(
    base: Context,
    moduleRes: Resources?,
) : ContextWrapper(base) {

    private val wrapped: Resources =
        if (moduleRes == null) base.resources else ModuleFallbackResources(base.resources, moduleRes)

    override fun getResources(): Resources = wrapped

    companion object {
        @Volatile
        private var cached: ModuleResourceContext? = null

        /** Module-only resources, with all non-resource identity and storage kept on the host. */
        @JvmStatic
        fun createModuleContext(hostContext: Context): Context? {
            val moduleRes = ModuleResources.get(hostContext) ?: return null
            return object : ContextWrapper(hostContext) {
                override fun getResources(): Resources = moduleRes
                override fun getAssets(): AssetManager = moduleRes.assets
            }
        }

        fun of(context: Context): Context {
            if (context.packageName == BuildConfig.APPLICATION_ID) return context
            cached?.let { return it }
            synchronized(this) {
                cached?.let { return it }
                val base = context.applicationContext ?: context
                val moduleRes = ModuleResources.get(base)
                val ctx = ModuleResourceContext(base, moduleRes)
                if (moduleRes != null) cached = ctx
                return ctx
            }
        }
    }
}
