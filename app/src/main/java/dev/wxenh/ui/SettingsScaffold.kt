package dev.wxenh.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yoo.ui.PageViewportPolicy
import androidx.compose.ui.draw.clipToBounds
import dev.yoo.ui.miuix.RegisterSettingsBackHandler
import dev.yoo.ui.miuix.navigationButtonBottomInset
import dev.yoo.ui.miuix.NAVIGATION_BUTTON_EXTRA_GAP
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalSettingsNavigateBack = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Fixed title, genuine nested back navigation, measured right-hand action clearance. */
@Composable
internal fun SettingsScaffold(
    title: String,
    largeTitle: String,
    scrollBehavior: ScrollBehavior,
    onBack: (() -> Unit)?,
    topBarActions: @Composable RowScope.() -> Unit,
    bottomBar: @Composable ((Backdrop) -> Unit)?,
    floatingActions: @Composable (() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit
) {
    val inheritedBack = LocalSettingsNavigateBack.current
    val registry = dev.yoo.ui.miuix.LocalSettingsBackHandlerRegistry.current
    val back: (() -> Unit)? = onBack ?: inheritedBack?.let { fallback ->
        { if (registry?.handle() != true) fallback() }
    }
    RegisterSettingsBackHandler(onBack)
    val density = LocalDensity.current
    var headerHeight by remember { mutableIntStateOf(0) }
    var actionHeight by remember { mutableIntStateOf(0) }
    // Product pages draw a fixed title rather than the Miuix collapsing app bar.
    // A left-unbounded height limit makes the library consume all upward list drags forever.
    SideEffect {
        scrollBehavior.state.heightOffsetLimit = 0f
        scrollBehavior.state.heightOffset = 0f
    }
    val navigationInset = navigationButtonBottomInset()
    val safeNavigationInset = maxOf(navigationInset, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    val bottomInset = safeNavigationInset + if (navigationInset > 0.dp) NAVIGATION_BUTTON_EXTRA_GAP else 0.dp
    val floatingLift = 32.dp
    val background = if (isSystemInDarkTheme()) SettingsPalette.DarkBackground else SettingsPalette.LightBackground
    // Only legacy callers need a Backdrop. Product floating actions have no optical layer.
    val useLegacy = floatingActions == null && bottomBar != null
    val backdrop = if (useLegacy) rememberLayerBackdrop(rememberGraphicsLayer()) else null
    BoxWithConstraints(Modifier.fillMaxSize().background(background).imePadding()) {
        val geometry = with(density) {
            PageViewportPolicy.measure(
                height = constraints.maxHeight,
                header = headerHeight,
                bottom = bottomInset.roundToPx(),
                actions = actionHeight,
                hasActions = floatingActions != null || useLegacy,
                desiredLift = if (floatingActions != null) floatingLift.roundToPx() else 0,
                minimumContent = 72.dp.roundToPx()
            )
        }
        val contentTop = with(density) { geometry.header.toDp() }
        val contentBottom = with(density) { geometry.contentBottom.toDp() }
        // Real constraints, not list padding: relocation and scrolling see only the unobscured viewport.
        Box(
            Modifier.fillMaxSize().padding(top = contentTop, bottom = contentBottom).clipToBounds()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
        ) {
            content(PaddingValues())
        }
        Box(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(background)
            .onSizeChanged { headerHeight = it.height }.statusBarsPadding().heightIn(min = 64.dp)) {
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 64.dp, vertical = 18.dp))
            back?.let { navigate ->
                Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp).size(54.dp)
                    .settingsClick(onClick = navigate), contentAlignment = Alignment.Center) {
                    Text("返回", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                }
            }
            Row(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically, content = topBarActions)
        }
        if (floatingActions != null) {
            // With landscape, IME or large text, the action stack stays inside the available page.
            val availableHeight = with(density) { geometry.actionLimit.toDp() }
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottomInset + with(density) { geometry.actionLift.toDp() })
                .widthIn(max = (maxWidth - 32.dp).coerceAtLeast(48.dp))
                .heightIn(max = availableHeight).onSizeChanged { actionHeight = it.height }
                .verticalScroll(rememberScrollState())) {
                floatingActions()
            }
        } else if (bottomBar != null && backdrop != null) {
            Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = bottomInset)
                .onSizeChanged { actionHeight = it.height }) { bottomBar(backdrop) }
        }
    }
}
