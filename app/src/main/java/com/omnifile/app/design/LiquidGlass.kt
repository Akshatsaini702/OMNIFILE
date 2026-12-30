package com.omnifile.app.design

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What lies under the glass. A screen records its content here; glass drawn beside that content bends it. */
class Backdrop(internal val layer: GraphicsLayer) { internal var origin by mutableStateOf(Offset.Zero) }
val LocalBackdrop = compositionLocalOf<Backdrop?> { null }
@Composable fun rememberBackdrop(): Backdrop { val l = rememberGraphicsLayer(); return remember(l) { Backdrop(l) } }
fun Modifier.backdropSource(b: Backdrop): Modifier = onGloballyPositioned { b.origin = it.positionInRoot() }.drawWithContent { b.layer.record { this@drawWithContent.drawContent() }; drawLayer(b.layer) }

/**
 * A real lens, not a blur with a border. Near the rim the surface curves, so the sample point slides inward along the
 * normal, a little more for red than for blue, and the rim facing the light picks up a highlight.
 */
private const val LENS = """
uniform shader content; uniform float2 size; uniform float radius; uniform float edge; uniform float bend; uniform float split; uniform float dim; uniform float lift; uniform float shine;
float sd(float2 p, float2 b, float r) { float2 q = abs(p) - b + r; return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r; }
half4 main(float2 p) {
  float2 h = size * 0.5; float2 c = p - h; float d = -sd(c, h, radius);
  float2 e = float2(1.0, 0.0);
  float2 n = float2(sd(c + e.xy, h, radius) - sd(c - e.xy, h, radius), sd(c + e.yx, h, radius) - sd(c - e.yx, h, radius));
  n = n / max(length(n), 0.001);
  float t = clamp(1.0 - d / edge, 0.0, 1.0);
  float k = (1.0 - sqrt(max(1.0 - t * t, 0.0))) * bend;
  float2 hi = size - 1.0;
  half4 g = content.eval(clamp(p - n * k, float2(0.0), hi));
  half r = content.eval(clamp(p - n * k * (1.0 + split), float2(0.0), hi)).r;
  half b = content.eval(clamp(p - n * k * (1.0 - split), float2(0.0), hi)).b;
  half3 col = half3(r, g.g, b);
  half y = dot(col, half3(0.299, 0.587, 0.114)); col = mix(half3(y), col, 1.35);
  col = col * dim + lift;
  float rim = smoothstep(3.0, 0.0, abs(d - 1.5)); float lit = pow(abs(dot(n, float2(-0.62, -0.78))), 2.5);
  col += half3(shine * (rim * (0.10 + 0.85 * lit) + t * t * 0.10));
  return half4(clamp(col, 0.0, 1.0), 1.0);
}"""

/** Floating glass for anything that sits over content. Falls back to blur on Android 12 and to a solid tint below that. */
@Composable fun Modifier.liquidGlass(radius: Dp, strengthOverride: Float? = null): Modifier {
    val o = omni; val p = o.p; val b = LocalBackdrop.current; val s = (strengthOverride ?: o.glass).coerceIn(0f, 1f)
    val layer = rememberGraphicsLayer(); var pos by remember { mutableStateOf(Offset.Zero) }
    val lens = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(LENS) else null }
    val live = b != null && Build.VERSION.SDK_INT >= 31 && s > .02f && !o.lowPower
    // Clearer glass needs less paint but must stay readable, so the shader also dims (or lifts) what is behind it.
    val alpha = if (!live) .96f else .94f - (if (p.dark) .60f else .52f) * s
    val blurPx = (26f - 21f * s) * (.4f + 1.2f * o.prefs.blur)
    return this.onGloballyPositioned { pos = it.positionInRoot() }.drawBehind {
        val r = minOf(radius.toPx(), size.minDimension / 2); val shape = RoundRect(Rect(Offset.Zero, size), CornerRadius(r)); val path = Path().apply { addRoundRect(shape) }
        drawIntoCanvas { c -> c.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.TRANSPARENT; setShadowLayer(20.dp.toPx(), 0f, 8.dp.toPx(), p.shadow.toArgb()) }) }
        if (live) {
            layer.record { drawRect(p.bg); translate(b!!.origin.x - pos.x, b.origin.y - pos.y) { drawLayer(b.layer) } }
            if (Build.VERSION.SDK_INT >= 31) {
                val blur = RenderEffect.createBlurEffect(blurPx.dp.toPx() / 2.6f + .1f, blurPx.dp.toPx() / 2.6f + .1f, Shader.TileMode.CLAMP)
                layer.renderEffect = (if (lens != null && Build.VERSION.SDK_INT >= 33) {
                    val edge = minOf(24.dp.toPx(), size.minDimension * .48f)
                    lens.setFloatUniform("size", size.width, size.height); lens.setFloatUniform("radius", r); lens.setFloatUniform("edge", edge); lens.setFloatUniform("bend", edge * 1.7f * s); lens.setFloatUniform("split", .10f * s)
                    lens.setFloatUniform("dim", if (p.dark) 1f - .45f * s else 1f - .42f * s); lens.setFloatUniform("lift", if (p.dark) 0f else .40f * s); lens.setFloatUniform("shine", if (p.dark) .75f * s else .9f * s)
                    RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(lens, "content"), blur)
                } else blur).asComposeRenderEffect()
            }
            clipPath(path) { drawLayer(layer) }
        }
        drawPath(path, p.tint.copy(alpha = alpha)); rim(r, p, .35f + .65f * s)
    }
}

/** Light catching the border: bright at the top left, a glint at the bottom right. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.rim(r: Float, p: Palette, k: Float) {
    val w = 1.1.dp.toPx(); val c = p.shine.copy(alpha = 1f)
    drawRoundRect(Brush.linearGradient(0f to c.copy(alpha = .70f * k), .26f to c.copy(alpha = .18f * k), .52f to c.copy(alpha = .05f * k), .78f to c.copy(alpha = .16f * k), 1f to c.copy(alpha = .52f * k), start = Offset.Zero, end = Offset(size.width, size.height)), topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), cornerRadius = CornerRadius(maxOf(0f, r - w / 2)), style = Stroke(w))
    if (!p.dark) drawRoundRect(Color.Black.copy(alpha = .06f), cornerRadius = CornerRadius(r), style = Stroke(.6.dp.toPx()))
}

/** Quiet glass for groups that sit on the light table itself: tint and rim, no blur, so lists stay fast. */
@Composable fun Modifier.panel(radius: Dp): Modifier { val o = omni; val p = o.p
    return drawBehind { val r = minOf(radius.toPx(), size.minDimension / 2)
        drawRoundRect(lerp(p.solid, p.panel, .25f + .75f * o.glass).let { if (o.glass < .05f) p.solid else p.panel }, cornerRadius = CornerRadius(r))
        drawRoundRect(Brush.verticalGradient(listOf(p.shine.copy(alpha = p.shine.alpha * .28f * o.glass), Color.Transparent), endY = minOf(size.height, 40.dp.toPx())), cornerRadius = CornerRadius(r)); rim(r, p, .55f) } }

/** The selected item inside floating glass: a droplet with its own rim. */
@Composable fun Modifier.droplet(radius: Dp): Modifier { val p = omni.p
    return drawBehind { val r = minOf(radius.toPx(), size.minDimension / 2); drawRoundRect(p.ink.copy(alpha = if (p.dark) .16f else .09f), cornerRadius = CornerRadius(r)); drawRoundRect(Brush.verticalGradient(listOf(p.shine.copy(alpha = .30f), Color.Transparent, p.shine.copy(alpha = .16f))), cornerRadius = CornerRadius(r)); rim(r, p, .8f) } }
