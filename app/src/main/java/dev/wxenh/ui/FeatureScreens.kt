package dev.wxenh.ui

import android.content.Context
import androidx.compose.runtime.Composable
import dev.wxenh.product.FeatureCatalog
import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.miuix.AntiRecallMiuixPage
import h.Hchat.ui.miuix.FakeScanCameraMiuixPage
import h.Hchat.ui.miuix.InputHintMiuixPage
import h.Hchat.ui.miuix.QQMusicOrderMiuixPage
import h.Hchat.ui.miuix.QuickTerminateMiuixPage
import h.Hchat.ui.miuix.RemoveMomentsAdsMiuixPage
import h.Hchat.ui.miuix.ScheduledTaskMiuixPage
import h.Hchat.ui.miuix.SnsAntiRecallMiuixPage
import h.Hchat.ui.miuix.SwipeQuoteMiuixPage
import h.Hchat.ui.miuix.UnsupportedFeaturePage
import h.Hchat.ui.miuix.WxEnhLocalPluginPage

/** Only shipped features have navigation roots; excluded legacy screens can be removed by R8. */
@Composable
internal fun FeatureScreen(context: Context, provider: FeatureSettingsProvider, onBack: () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsNavigateBack provides onBack) {
    when (provider.featureId()) {
        FeatureCatalog.ANTI_RECALL -> AntiRecallMiuixPage(context, provider, onBack)
        FeatureCatalog.SNS_ANTI_RECALL -> SnsAntiRecallMiuixPage(context, provider, onBack)
        FeatureCatalog.MUSIC -> QQMusicOrderMiuixPage(context, provider, onBack)
        FeatureCatalog.SCHEDULE -> ScheduledTaskMiuixPage(context, provider, onBack)
        FeatureCatalog.TERMINATE -> QuickTerminateMiuixPage(context, provider, onBack)
        FeatureCatalog.LOCAL_PLUGINS -> WxEnhLocalPluginPage(context, provider, onBack)
        FeatureCatalog.GESTURES -> SwipeQuoteMiuixPage(context, provider, onBack)
        FeatureCatalog.MOMENTS_ADS -> RemoveMomentsAdsMiuixPage(context, provider, onBack)
        FeatureCatalog.INPUT_HINT -> InputHintMiuixPage(context, provider, onBack)
        FeatureCatalog.SCAN_CAMERA -> FakeScanCameraMiuixPage(context, provider, onBack)
        else -> UnsupportedFeaturePage(provider, onBack)
    }
    }
}
