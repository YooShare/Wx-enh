package h.Hchat.ui.miuix

/*
 * Wx-enh glass surfaces use Kyant0/AndroidLiquidGlass (Backdrop 2.0.1).
 * Source reference: eb4a0ea2e17542ea28c2e71088f7dd9acf77aad5.
 * The toggle composition is a compact, accessibility-first adaptation of the
 * Apache-2.0 catalog LiquidToggle example, not a copy of its gesture engine.
 * Third-party source/license records are packaged under assets/third_party/.
 */

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop as KyantBackdrop
import com.kyant.backdrop.backdrops.LayerBackdrop as KyantLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop as recordKyantBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.isRenderEffectSupported
import com.kyant.backdrop.isRuntimeShaderSupported
import com.kyant.backdrop.shadow.Shadow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Only the page's background is offered to cards: a card never samples itself. */
internal val LocalWxEnhGlassBackdrop = staticCompositionLocalOf<KyantBackdrop?> { null }

/** A small neutral palette, shared with the page surfaces rather than a decorative wallpaper. */
internal object WxEnhGlassPalette {
    val LightBackground = Color(0xFFF7F8FA)
    val DarkBackground = Color(0xFF17191B)
    val LightSurface = Color.White
    val DarkSurface = Color(0xFF24272A)
    val LightAccent = Color(0xFF3D8B78)
    val DarkAccent = Color(0xFF74B8A3)
}

/** The catalog wallpaper is optional: genuine backdrop sampling works on a neutral scene too. */
@Composable
internal fun WxEnhGlassBackground(backdrop: KyantLayerBackdrop, modifier: Modifier = Modifier) {
    val background = if (isSystemInDarkTheme()) WxEnhGlassPalette.DarkBackground
    else WxEnhGlassPalette.LightBackground
    Canvas(modifier.fillMaxSize().recordKyantBackdrop(backdrop)) {
        drawRect(background)
    }
}

/** Real drawBackdrop blur/lens/highlight, plus an explicit pre-RenderEffect legible surface. */
@Composable
internal fun Modifier.wxEnhGlassSurface(
    backdrop: KyantBackdrop? = LocalWxEnhGlassBackdrop.current,
    radius: Dp = 20.dp,
    frosted: Boolean = false,
    accent: Boolean = false
): Modifier {
    val dark = isSystemInDarkTheme()
    // Existing callers can retain their old radius tokens without restoring oversized bubbles.
    val shape = RoundedCornerShape(radius.coerceAtMost(20.dp))
    val blurSupported = isRenderEffectSupported()
    val shaderSupported = isRuntimeShaderSupported()
    val surfaceBase = if (dark) WxEnhGlassPalette.DarkSurface else WxEnhGlassPalette.LightSurface
    val accentColor = if (dark) WxEnhGlassPalette.DarkAccent else WxEnhGlassPalette.LightAccent
    val surface = surfaceBase.copy(alpha = when {
        !blurSupported -> 0.97f
        frosted -> 0.78f
        else -> 0.86f
    })
    val edge = if (dark) Color.White.copy(alpha = 0.07f)
    else Color(0xFF18211E).copy(alpha = 0.055f)
    if (backdrop == null) {
        return clip(shape).background(surfaceBase.copy(alpha = 0.97f)).border(0.5.dp, edge, shape)
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur((if (frosted) 12.dp else 6.dp).toPx())
            if (shaderSupported) {
                lens(3.dp.toPx(), 4.dp.toPx(), chromaticAberration = false)
            }
        },
        highlight = { Highlight.Default.copy(width = 0.5.dp, alpha = if (dark) 0.22f else 0.36f) },
        shadow = {
            if (frosted) Shadow(radius = 4.dp, color = Color.Black.copy(alpha = if (dark) 0.045f else 0.018f))
            else null
        },
        onDrawSurface = {
            drawRect(surface)
            if (accent) drawRect(accentColor.copy(alpha = if (dark) 0.16f else 0.095f))
        }
    ).border(0.5.dp, edge, shape)
}

@Composable
internal fun WxEnhGlassSwitchRow(
    checked: Boolean,
    title: String,
    summary: String,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.46f }
            .semantics(mergeDescendants = true) { stateDescription = if (checked) "已开启" else "已关闭" }
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
            if (summary.isNotBlank()) {
                Text(summary, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
            }
        }
        WxEnhGlassToggleThumb(checked)
    }
}

/** The row owns switch semantics and gestures; the visual thumb has no duplicate click target. */
@Composable
private fun WxEnhGlassToggleThumb(checked: Boolean) {
    val backdrop = LocalWxEnhGlassBackdrop.current
    val trackBackdrop = rememberKyantLayerBackdrop()
    val dark = isSystemInDarkTheme()
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 440f),
        label = "wxEnhGlassToggle"
    )
    val density = LocalDensity.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val shift = with(density) { (2.dp.toPx() + 22.dp.toPx() * progress) * direction }
    val capsule: Shape = RoundedCornerShape(50)
    val off = if (dark) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.12f)
    val on = if (dark) WxEnhGlassPalette.DarkAccent else WxEnhGlassPalette.LightAccent
    val track = androidx.compose.ui.graphics.lerp(off, on, progress)
    Box(Modifier.size(56.dp, 32.dp).clearAndSetSemantics {}, contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxSize().recordKyantBackdrop(trackBackdrop).clip(capsule).background(track))
        val sampled = if (backdrop == null) trackBackdrop else rememberCombinedBackdrop(backdrop, trackBackdrop)
        Box(
            Modifier
                .graphicsLayer { translationX = shift }
                .drawBackdrop(
                    backdrop = sampled,
                    shape = { capsule },
                    effects = {
                        blur(2.dp.toPx())
                        lens(2.dp.toPx(), 4.dp.toPx())
                    },
                    highlight = { Highlight.Default.copy(width = 0.5.dp, alpha = 0.48f) },
                    shadow = { Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.065f)) },
                    onDrawSurface = { drawRect(Color.White.copy(alpha = if (isRuntimeShaderSupported()) 0.88f else 0.97f)) }
                )
                .size(30.dp, 28.dp)
        )
    }
}

@Composable
internal fun WxEnhGlassActionButton(text: String, modifier: Modifier, filled: Boolean, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Text(
        text = text,
        modifier = modifier
            .wxEnhGlassSurface(radius = 20.dp, frosted = true, accent = filled)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        color = when {
            filled && dark -> Color(0xFFBFE4D7)
            filled -> Color(0xFF236353)
            else -> MiuixTheme.colorScheme.onSurface
        },
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center
    )
}
