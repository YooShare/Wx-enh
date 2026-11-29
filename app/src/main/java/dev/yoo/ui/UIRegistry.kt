package dev.yoo.ui

import java.util.Collections

object UIRegistry {
    private val providers = ArrayList<FeatureSettingsProvider>()

    @JvmStatic
    fun get(): UIRegistry = this

    fun registerProvider(provider: FeatureSettingsProvider?) {
        if (provider == null) return
        // One immutable product catalog avoids divergent UI/assembly allowlists.
        if (!dev.wxenh.product.FeatureCatalog.contains(provider.featureId())) return
        unregisterProvider(provider.featureId())
        providers.add(provider)
    }

    fun unregisterProvider(featureId: String?) {
        if (featureId == null) return
        providers.removeIf { provider -> featureId == provider.featureId() }
    }

    fun getAllProviders(): List<FeatureSettingsProvider> {
        return Collections.unmodifiableList(ArrayList(providers))
    }

    fun clear() {
        providers.clear()
    }
}
