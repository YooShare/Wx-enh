package h.Hchat.ui

import java.util.Collections

object UIRegistry {
    private val providers = ArrayList<FeatureSettingsProvider>()

    @JvmStatic
    fun get(): UIRegistry = this

    fun registerProvider(provider: FeatureSettingsProvider?) {
        if (provider == null) return
        // This single-version build exposes exactly the requested three features.
        if (provider.featureId() !in setOf("anti_recall", "sns_anti_recall", "qq_music_order")) return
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
