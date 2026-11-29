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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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

/** A quiet, vector-only scene for real backdrop sampling; no bundled wallpaper is required. */
@Composable
internal fun WxEnhGlassBackground(backdrop: KyantLayerBackdrop, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    Canvas(modifier.fillMaxSize().recordKyantBackdrop(backdrop)) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val base = if (dark) listOf(Color(0xFF08131E), Color(0xFF102532), Color(0xFF0D1925))
        else listOf(Color(0xFFEAF6FA), Color(0xFFDCEEF4), Color(0xFFF4F8FB))
        drawRect(Brush.linearGradient(base, start = Offset.Zero, end = Offset(size.width, size.height)))
        val cyan = if (dark) Color(0xFF1B8999).copy(alpha = 0.38f)
        else Color(0xFF75D4DC).copy(alpha = 0.36f)
        val blue = if (dark) Color(0xFF315C9D).copy(alpha = 0.42f)
        else Color(0xFF83ACEC).copy(alpha = 0.28f)
        val light = if (dark) Color(0xFF387888).copy(alpha = 0.17f)
        else Color.White.copy(alpha = 0.75f)
        drawCircle(
            Brush.radialGradient(listOf(cyan, Color.Transparent), center = Offset(size.width * 0.05f, size.height * 0.28f), radius = size.width * 0.95f),
            radius = size.width * 0.95f, center = Offset(size.width * 0.05f, size.height * 0.28f)
        )
        drawCircle(
            Brush.radialGradient(listOf(blue, Color.Transparent), center = Offset(size.width * 1.05f, size.height * 0.65f), radius = size.width * 1.1f),
            radius = size.width * 1.1f, center = Offset(size.width * 1.05f, size.height * 0.65f)
        )
        // This broad soft edge gives the lens a restrained but visible refractive contour.
        drawOval(
            brush = Brush.linearGradient(listOf(light, Color.Transparent)),
            topLeft = Offset(-size.width * 0.36f, size.height * 0.15f),
            size = androidx.compose.ui.geometry.Size(size.width * 1.4f, size.height * 0.52f)
        )
    }
}

/** Real drawBackdrop blur/lens/highlight, plus an explicit pre-RenderEffect legible surface. */
@Composable
internal fun Modifier.wxEnhGlassSurface(
    backdrop: KyantBackdrop? = LocalWxEnhGlassBackdrop.current,
    radius: Dp = 24.dp,
    frosted: Boolean = false,
    accent: Boolean = false
): Modifier {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(radius)
    val blurSupported = isRenderEffectSupported()
    val shaderSupported = isRuntimeShaderSupported()
    val surface = when {
        !blurSupported && dark -> Color(0xFF152936).copy(alpha = 0.96f)
        !blurSupported -> Color(0xFFF5FAFD).copy(alpha = 0.96f)
        dark -> Color(0xFF102330).copy(alpha = if (frosted) 0.66f else 0.58f)
        else -> Color.White.copy(alpha = if (frosted) 0.64f else 0.55f)
    }
    val edge = if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.68f)
    if (backdrop == null) {
        val fallback = if (dark) Color(0xFF152936).copy(alpha = 0.96f)
        else Color(0xFFF5FAFD).copy(alpha = 0.96f)
        return clip(shape).background(fallback).border(0.65.dp, edge, shape)
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur((if (frosted) 18.dp else 10.dp).toPx())
            if (shaderSupported) {
                lens(10.dp.toPx(), (if (frosted) 14.dp else 20.dp).toPx(), chromaticAberration = false)
            }
        },
        highlight = { Highlight.Default.copy(width = 0.75.dp, alpha = if (dark) 0.55f else 0.82f) },
        shadow = { Shadow(radius = 14.dp, color = Color.Black.copy(alpha = if (dark) 0.13f else 0.055f)) },
        onDrawSurface = {
            drawRect(surface)
            if (accent) drawRect(Color(0xFF168CA4).copy(alpha = if (dark) 0.34f else 0.19f))
        }
    )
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
    val off = if (dark) Color(0xFF768996).copy(alpha = 0.42f) else Color(0xFF718896).copy(alpha = 0.24f)
    val on = if (dark) Color(0xFF35B4C7) else Color(0xFF168DA8)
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
                        blur(3.dp.toPx())
                        lens(4.dp.toPx(), 8.dp.toPx())
                    },
                    highlight = { Highlight.Default.copy(width = 0.75.dp, alpha = 0.85f) },
                    shadow = { Shadow(radius = 3.dp, color = Color.Black.copy(alpha = 0.12f)) },
                    onDrawSurface = { drawRect(Color.White.copy(alpha = if (isRuntimeShaderSupported()) 0.72f else 0.95f)) }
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
            .wxEnhGlassSurface(radius = 28.dp, frosted = true, accent = filled)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        color = if (filled && !dark) Color(0xFF07566A) else MiuixTheme.colorScheme.onSurface,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center
    )
}
