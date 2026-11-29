package dev.yoo.ui.miuix

import androidx.compose.runtime.Composable
import dev.yoo.ui.PageAction
import dev.yoo.ui.PageActionPolicy
import dev.yoo.ui.SettingsFloatingActions

/** Small source-compatible call adapter; each page supplies its explicit navigation callback. */
@Composable
internal fun PageActionColumn(
    primaryText: String,
    onPrimaryClick: () -> Unit,
    secondaryText: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    middleText: String? = null,
    onMiddleClick: (() -> Unit)? = null,
    primaryEnabled: Boolean = true
) {
    val primary = PageAction(primaryText, onPrimaryClick, enabled = primaryEnabled, emphasized = true)
    val secondary = if (secondaryText != null && onSecondaryClick != null) PageAction(secondaryText, onSecondaryClick) else null
    val middle = if (middleText != null && onMiddleClick != null) PageAction(middleText, onMiddleClick) else null
    SettingsFloatingActions(PageActionPolicy.arrange(primary, secondary, middle))
}
