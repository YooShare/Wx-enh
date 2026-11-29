package dev.yoo.ui.miuix

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.blur.Backdrop

/** Retained page ABI; product layout is implemented independently in dev.wxenh.ui. */
@Composable
internal fun WxEnhGlassPageScaffold(
    title: String, largeTitle: String, scrollBehavior: ScrollBehavior, onBack: (() -> Unit)?,
    topBarActions: @Composable RowScope.() -> Unit,
    bottomBar: @Composable ((Backdrop) -> Unit)?,
    floatingActions: @Composable (() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit
) = dev.wxenh.ui.SettingsScaffold(title, largeTitle, scrollBehavior, onBack, topBarActions, bottomBar, floatingActions, content)
