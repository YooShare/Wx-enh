package dev.yoo.ui

import android.content.Context
import androidx.compose.runtime.Composable
import dev.yoo.product.FeatureCatalog
import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.miuix.AntiRecallMiuixPage
import dev.yoo.ui.miuix.CallMediaLimitMiuixPage
import dev.yoo.ui.miuix.EmojiSaveMiuixPage
import dev.yoo.ui.miuix.InputHintMiuixPage
import dev.yoo.ui.miuix.ProfileIdMiuixPage
import dev.yoo.ui.miuix.QQMusicOrderMiuixPage
import dev.yoo.ui.miuix.ScheduledTaskMiuixPage
import dev.yoo.ui.miuix.SnsAntiRecallMiuixPage
import dev.yoo.ui.miuix.SwipeQuoteMiuixPage
import dev.yoo.ui.miuix.TypingReportBlockMiuixPage
import dev.yoo.ui.miuix.UnsupportedFeaturePage
import dev.yoo.ui.miuix.YooLocalPluginPage

/** Only shipped features have navigation roots; excluded legacy screens can be removed by R8. */
@Composable
internal fun FeatureScreen(context: Context, provider: FeatureSettingsProvider, onBack: () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsNavigateBack provides onBack) {
    when (provider.featureId()) {
        FeatureCatalog.ANTI_RECALL -> AntiRecallMiuixPage(context, provider, onBack)
        FeatureCatalog.SNS_ANTI_RECALL -> SnsAntiRecallMiuixPage(context, provider, onBack)
        FeatureCatalog.MUSIC -> QQMusicOrderMiuixPage(context, provider, onBack)
        FeatureCatalog.SCHEDULE -> ScheduledTaskMiuixPage(context, provider, onBack)
        FeatureCatalog.LOCAL_PLUGINS -> YooLocalPluginPage(context, provider, onBack)
        FeatureCatalog.GESTURES -> SwipeQuoteMiuixPage(context, provider, onBack)
        FeatureCatalog.INPUT_HINT -> InputHintMiuixPage(context, provider, onBack)
        FeatureCatalog.TYPING_REPORT_BLOCK -> TypingReportBlockMiuixPage(context, provider, onBack)
        FeatureCatalog.EMOJI_SAVE -> EmojiSaveMiuixPage(context, provider, onBack)
        FeatureCatalog.CALL_MEDIA_LIMIT -> CallMediaLimitMiuixPage(context, provider, onBack)
        FeatureCatalog.PROFILE_ID -> ProfileIdMiuixPage(context, provider, onBack)
        else -> UnsupportedFeaturePage(provider, onBack)
    }
    }
}
