package dev.yoo.dexkit

/** Persistent identities compare every versioned component, including loader and locator schema. */
object DexCacheIdentity {
    const val FORMAT = "wxenh-runtime-v2"
    const val FEATURE_SCHEMA = "wxenh-features-v1"

    @JvmStatic
    fun sameRuntime(cachedKey: String?, runtimeKey: String?): Boolean =
        !cachedKey.isNullOrBlank() && !runtimeKey.isNullOrBlank() && cachedKey == runtimeKey

    /** Length framing keeps feature names and runtime values from aliasing each other. */
    @JvmStatic
    fun entryKey(runtimeKey: String, name: String): String =
        "dex.entry.v2:${runtimeKey.length}:$runtimeKey:${name.length}:$name"
}
