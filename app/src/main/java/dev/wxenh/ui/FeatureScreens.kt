package dev.wxenh.ui

import android.content.Context
import androidx.compose.runtime.Composable
import dev.wxenh.product.FeatureCatalog
import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.miuix.AntiRecallMiuixPage
import dev.yoo.ui.miuix.InputHintMiuixPage
import dev.yoo.ui.miuix.QQMusicOrderMiuixPage
import dev.yoo.ui.miuix.ScheduledTaskMiuixPage
import dev.yoo.ui.miuix.SnsAntiRecallMiuixPage
import dev.yoo.ui.miuix.SwipeQuoteMiuixPage
import dev.yoo.ui.miuix.UnsupportedFeaturePage
import dev.yoo.ui.miuix.WxEnhLocalPluginPage

/** Only shipped features have navigation roots; excluded legacy screens can be removed by R8. */
@Composable
internal fun FeatureScreen(context: Context, provider: FeatureSettingsProvider, onBack: () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsNavigateBack provides onBack) {
    when (provider.featureId()) {
        FeatureCatalog.ANTI_RECALL -> AntiRecallMiuixPage(context, provider, onBack)
        FeatureCatalog.SNS_ANTI_RECALL -> SnsAntiRecallMiuixPage(context, provider, onBack)
        FeatureCatalog.MUSIC -> QQMusicOrderMiuixPage(context, provider, onBack)
        FeatureCatalog.SCHEDULE -> ScheduledTaskMiuixPage(context, provider, onBack)
        FeatureCatalog.LOCAL_PLUGINS -> WxEnhLocalPluginPage(context, provider, onBack)
        FeatureCatalog.GESTURES -> SwipeQuoteMiuixPage(context, provider, onBack)
        FeatureCatalog.INPUT_HINT -> InputHintMiuixPage(context, provider, onBack)
        else -> UnsupportedFeaturePage(provider, onBack)
    }
    }
}
