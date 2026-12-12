package dev.yoo.runtime.resources

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Resources

object ModuleResourceContext {
    /** Module-only resources, with all non-resource identity and storage kept on the host. */
    @JvmStatic
    fun createModuleContext(hostContext: Context): Context? {
        val moduleRes = ModuleResources.get(hostContext) ?: return null
        return object : ContextWrapper(hostContext) {
            override fun getResources(): Resources = moduleRes
            override fun getAssets(): AssetManager = moduleRes.assets
        }
    }
}
