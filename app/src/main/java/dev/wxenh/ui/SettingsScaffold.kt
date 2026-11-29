package dev.wxenh.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import h.Hchat.ui.miuix.NavIcons
import h.Hchat.ui.miuix.RegisterSettingsBackHandler
import h.Hchat.ui.miuix.navigationButtonBottomInset
import h.Hchat.ui.miuix.NAVIGATION_BUTTON_EXTRA_GAP
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalSettingsNavigateBack = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Fixed, centered title and measured insets; ordinary content uses zero optical layers. */
@Composable
internal fun SettingsScaffold(
    title: String,
    largeTitle: String,
    scrollBehavior: ScrollBehavior,
    onBack: (() -> Unit)?,
    topBarActions: @Composable RowScope.() -> Unit,
    bottomBar: @Composable ((Backdrop) -> Unit)?,
    content: @Composable (PaddingValues) -> Unit
) {
    val inheritedBack = LocalSettingsNavigateBack.current
    val registry = h.Hchat.ui.miuix.LocalSettingsBackHandlerRegistry.current
    val back: (() -> Unit)? = onBack ?: inheritedBack?.let { fallback ->
        { if (registry?.handle() != true) fallback() }
    }
    // A page's nested picker keeps priority over the inferred root navigation action.
    RegisterSettingsBackHandler(onBack)
    val density = LocalDensity.current
    var headerHeight by remember { mutableIntStateOf(0) }
    var actionHeight by remember { mutableIntStateOf(0) }
    val navigationInset = navigationButtonBottomInset()
    val bottomInset = navigationInset + if (navigationInset > 0.dp) NAVIGATION_BUTTON_EXTRA_GAP else 0.dp
    val background = if (isSystemInDarkTheme()) SettingsPalette.DarkBackground else SettingsPalette.LightBackground
    // Legacy plugin bottom-bar callbacks can still sample a source; plain pages allocate none.
    val backdrop = if (bottomBar != null) rememberLayerBackdrop(rememberGraphicsLayer()) else null
    Box(Modifier.fillMaxSize().background(background).imePadding()) {
        Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
            content(PaddingValues(
                top = with(density) { headerHeight.toDp() },
                bottom = bottomInset + with(density) { if (bottomBar == null) 0.dp else actionHeight.toDp() }
            ))
        }
        Box(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(background)
            .onSizeChanged { headerHeight = it.height }.statusBarsPadding().heightIn(min = 64.dp)) {
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 64.dp, vertical = 18.dp))
            back?.let { navigate ->
                Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp).size(52.dp)
                    .clickable(role = Role.Button, onClick = navigate), contentAlignment = Alignment.Center) {
                    Image(NavIcons.Back, "返回", Modifier.size(23.dp),
                        colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurface))
                }
            }
            Row(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically, content = topBarActions)
        }
        if (bottomBar != null && backdrop != null) {
            Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = bottomInset)
                .onSizeChanged { actionHeight = it.height }) { bottomBar(backdrop) }
        }
    }
}
