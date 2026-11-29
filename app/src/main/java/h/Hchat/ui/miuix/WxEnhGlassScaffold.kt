package h.Hchat.ui.miuix

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop as recordKyantBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.Backdrop as LegacyBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop as recordLegacyBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberLegacyBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The effect graph has no self-sampling cycle:
 * background -> cards; background + scroll content -> header and action capsules.
 * The old Miuix Backdrop argument is retained solely as the existing callback ABI.
 */
@Composable
internal fun WxEnhGlassPageScaffold(
    title: String,
    largeTitle: String,
    scrollBehavior: ScrollBehavior,
    onBack: (() -> Unit)?,
    topBarActions: @Composable RowScope.() -> Unit,
    bottomBar: @Composable ((LegacyBackdrop) -> Unit)?,
    content: @Composable (PaddingValues) -> Unit
) {
    RegisterSettingsBackHandler(onBack)
    val backgroundBackdrop = rememberKyantLayerBackdrop()
    val contentBackdrop = rememberKyantLayerBackdrop()
    val controlsBackdrop = rememberCombinedBackdrop(backgroundBackdrop, contentBackdrop)
    val legacyLayer = rememberGraphicsLayer()
    val legacyBackdrop = rememberLegacyBackdrop(legacyLayer)
    val density = LocalDensity.current
    var actionHeightPx by remember { mutableIntStateOf(0) }
    val navigationInset = navigationButtonBottomInset()
    val navigationGap = if (navigationInset > 0.dp) NAVIGATION_BUTTON_EXTRA_GAP else 0.dp
    val bottomAvoidance = navigationInset + navigationGap
    val actionHeight = if (bottomBar == null) 0.dp else with(density) { actionHeightPx.toDp() }

    Box(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.fillMaxSize().recordLegacyBackdrop(legacyBackdrop)) {
            WxEnhGlassBackground(backgroundBackdrop)
            CompositionLocalProvider(LocalWxEnhGlassBackdrop provides backgroundBackdrop) {
                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = {
                        CompositionLocalProvider(LocalWxEnhGlassBackdrop provides controlsBackdrop) {
                            Box(
                                Modifier.fillMaxWidth().statusBarsPadding()
                                    .padding(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 6.dp)
                                    .wxEnhGlassSurface(backdrop = controlsBackdrop, radius = 20.dp, frosted = true)
                            ) {
                                TopAppBar(
                                    title = title,
                                    largeTitle = largeTitle,
                                    color = Color.Transparent,
                                    titleColor = MiuixTheme.colorScheme.onSurface,
                                    largeTitleColor = MiuixTheme.colorScheme.onSurface,
                                    scrollBehavior = scrollBehavior,
                                    navigationIcon = {
                                        onBack?.let { back ->
                                            Box(
                                                Modifier.size(48.dp).clickable(role = Role.Button, onClick = back),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Image(
                                                    imageVector = NavIcons.Back,
                                                    contentDescription = "返回",
                                                    colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurface),
                                                    modifier = Modifier.size(23.dp)
                                                )
                                            }
                                        }
                                    },
                                    actions = topBarActions,
                                    defaultWindowInsetsPadding = false
                                )
                            }
                        }
                    },
                    bottomBar = {},
                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                ) { padding ->
                    Box(Modifier.fillMaxSize().recordKyantBackdrop(contentBackdrop)) {
                        content(
                            PaddingValues(
                                top = padding.calculateTopPadding(),
                                // Existing route-specific padding is preserved. Measured action
                                // height additionally keeps large-font controls clear of the list.
                                bottom = padding.calculateBottomPadding() + bottomAvoidance + actionHeight
                            )
                        )
                    }
                }
            }
        }
        if (bottomBar != null) {
            CompositionLocalProvider(LocalWxEnhGlassBackdrop provides controlsBackdrop) {
                Box(
                    Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                        .padding(bottom = bottomAvoidance)
                        .onSizeChanged { actionHeightPx = it.height }
                ) {
                    bottomBar(legacyBackdrop)
                }
            }
        }
    }
}
