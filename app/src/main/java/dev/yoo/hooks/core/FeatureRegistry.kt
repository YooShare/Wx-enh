package dev.yoo.hooks.core

import dev.wxenh.product.FeatureAssembly

/** Stable facade retained for existing module and script integrations. */
object FeatureRegistry {
    @JvmStatic
    fun createDefaultManager(): FeatureManager = FeatureAssembly.create()
}
