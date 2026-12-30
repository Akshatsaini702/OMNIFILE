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
/** [on] is read while drawing, so a backdrop nobody is looking through costs nothing. */
fun Modifier.backdropSource(b: Backdrop, on: () -> Boolean = { true }): Modifier = onGloballyPositioned { b.origin = it.positionInRoot() }.drawWithContent { if (on()) { b.layer.record { this@drawWithContent.drawContent() }; drawLayer(b.layer) } else drawContent() }

/**
 * A real lens, not a blur with a border. Near the rim the surface curves, so the sample point slides inward along the
 * normal, a little more for red than for blue. The rim also mirrors what lies deeper under the glass, the side facing the
 * light shines, the far side falls into shade, and a trace of noise keeps soft gradients from banding.
 */
private const val LENS = """
uniform shader content; uniform float2 size; uniform float radius; uniform float edge; uniform float bend; uniform float split; uniform float dim; uniform float lift; uniform float shine; uniform float2 light;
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
  half3 mirror = content.eval(clamp(p - n * (edge * 2.1 - d), float2(0.0), hi)).rgb;
  col = mix(col, mirror, half(t * t * 0.34 * shine));
  half y = dot(col, half3(0.299, 0.587, 0.114)); col = mix(half3(y), col, 1.35);
  col = col * dim + lift;
  float face = dot(n, light);
  float rim = smoothstep(3.0, 0.0, abs(d - 1.5)); float lit = pow(max(face, 0.0), 2.5) + 0.55 * pow(max(-face, 0.0), 3.0);
  col += half3(shine * (rim * (0.10 + 0.90 * lit) + t * t * (0.05 + 0.13 * max(face, 0.0))));
  col -= half3(shine * t * t * 0.10 * max(-face, 0.0));
  col += half3(shine * 0.07 * smoothstep(-0.2, 1.1, dot(c / max(h.x, h.y), light)));
  float noise = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453) - 0.5; col += half3(noise / 170.0);
  return half4(clamp(col, 0.0, 1.0), 1.0);
}"""

/**
 * Floating glass for anything that sits over content. Falls back to blur on Android 12 and to a solid tint below that.
 * [dense] is for sheets and dialogs: thicker, more frosted glass that keeps long text readable over anything.
 */
@Composable fun Modifier.liquidGlass(radius: Dp, dense: Boolean = false): Modifier {
    val o = omni; val p = o.p; val b = LocalBackdrop.current; val s = (if (dense) o.glass * .62f else o.glass).coerceIn(0f, 1f); val light = LocalLight.current
    val layer = rememberGraphicsLayer(); var pos by remember { mutableStateOf(Offset.Zero) }
    val lens = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(LENS) else null }
    val live = b != null && Build.VERSION.SDK_INT >= 31 && s > .02f && !o.lowPower
    // Clearer glass needs less paint but must stay readable, so the shader also dims (or lifts) what is behind it, and the paint never drops below a floor.
    val floor = if (dense) (if (p.dark) .60f else .66f) else (if (p.dark) .26f else .32f); val alpha = if (!live) .96f else (.94f - (if (p.dark) .60f else .52f) * s + (.5f - o.prefs.clear) * .46f).coerceIn(floor, .97f)
    val blurPx = (26f - 21f * s) * (.4f + 1.2f * o.prefs.blur) * (if (dense) 1.7f else 1f); val shine = o.prefs.shine / .6f
    return this.onGloballyPositioned { pos = it.positionInRoot() }.drawBehind {
        val r = minOf(radius.toPx(), size.minDimension / 2); val shape = RoundRect(Rect(Offset.Zero, size), CornerRadius(r)); val path = Path().apply { addRoundRect(shape) }; val l = light.value
        drawIntoCanvas { c -> c.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.TRANSPARENT; setShadowLayer((if (dense) 34 else 20).dp.toPx(), -l.x * 5.dp.toPx(), 8.dp.toPx(), p.shadow.toArgb()) }) }
        if (live) {
            layer.record { drawRect(p.bg); translate(b!!.origin.x - pos.x, b.origin.y - pos.y) { drawLayer(b.layer) } }
            if (Build.VERSION.SDK_INT >= 31) {
                val blur = RenderEffect.createBlurEffect(blurPx.dp.toPx() / 2.6f + .1f, blurPx.dp.toPx() / 2.6f + .1f, Shader.TileMode.CLAMP)
                layer.renderEffect = (if (lens != null && Build.VERSION.SDK_INT >= 33) {
                    val edge = minOf((if (dense) 30 else 24).dp.toPx(), size.minDimension * .48f)
                    lens.setFloatUniform("size", size.width, size.height); lens.setFloatUniform("radius", r); lens.setFloatUniform("edge", edge); lens.setFloatUniform("bend", edge * 1.7f * s); lens.setFloatUniform("split", .10f * s); lens.setFloatUniform("light", l.x, l.y)
                    lens.setFloatUniform("dim", if (p.dark) 1f - (if (dense) .9f else .45f) * s else 1f - .42f * s); lens.setFloatUniform("lift", if (p.dark) 0f else .40f * s); lens.setFloatUniform("shine", (if (p.dark) .75f * s else .9f * s) * shine)
                    RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(lens, "content"), blur)
                } else blur).asComposeRenderEffect()
            }
            clipPath(path) { drawLayer(layer) }
        }
        drawPath(path, p.tint.copy(alpha = alpha)); rim(r, p, (.35f + .65f * s) * (.4f + .6f * shine).coerceAtMost(1.3f), l)
    }
}

/** Light catching the border: bright where it faces the light, a glint where it leaves the glass again. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.rim(r: Float, p: Palette, k0: Float, l: Offset) {
    val w = 1.1.dp.toPx(); val c = p.shine.copy(alpha = 1f); val k = k0.coerceIn(0f, 1.4f); fun a(x: Float) = c.copy(alpha = (x * k).coerceIn(0f, 1f))
    val v = l / l.getDistance().coerceAtLeast(.01f); val reach = (kotlin.math.abs(v.x) * size.width + kotlin.math.abs(v.y) * size.height) / 2; val from = center + v * reach; val to = center - v * reach
    drawRoundRect(Brush.linearGradient(0f to a(.70f), .26f to a(.18f), .52f to a(.05f), .78f to a(.16f), 1f to a(.52f), start = from, end = to), topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), cornerRadius = CornerRadius(maxOf(0f, r - w / 2)), style = Stroke(w))
    if (!p.dark) drawRoundRect(Color.Black.copy(alpha = .06f), cornerRadius = CornerRadius(r), style = Stroke(.6.dp.toPx()))
}

/** Quiet glass for groups that sit on the light table itself: tint and rim, no blur, so lists stay fast. */
@Composable fun Modifier.panel(radius: Dp): Modifier { val o = omni; val p = o.p; val light = LocalLight.current; val shine = o.prefs.shine / .6f
    return drawBehind { val l = light.value; val r = minOf(radius.toPx(), size.minDimension / 2)
        drawRoundRect(lerp(p.solid, p.panel, .25f + .75f * o.glass).let { if (o.glass < .05f) p.solid else p.panel }, cornerRadius = CornerRadius(r))
        drawRoundRect(Brush.verticalGradient(listOf(p.shine.copy(alpha = (p.shine.alpha * .28f * o.glass * shine).coerceAtMost(1f)), Color.Transparent), endY = minOf(size.height, 40.dp.toPx())), cornerRadius = CornerRadius(r))
        // The lower edge gathers a little shade, which is what makes the pane look thick.
        if (o.glass > .05f && size.height > 60.dp.toPx()) drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, p.shadow.copy(alpha = p.shadow.alpha * .16f * o.glass)), startY = size.height - 26.dp.toPx(), endY = size.height), cornerRadius = CornerRadius(r)); rim(r, p, .55f * (.4f + .6f * shine), l) } }

/** The selected item inside floating glass: a droplet with its own rim. */
@Composable fun Modifier.droplet(radius: Dp): Modifier { val p = omni.p; val light = LocalLight.current
    return drawBehind { val r = minOf(radius.toPx(), size.minDimension / 2); drawRoundRect(p.ink.copy(alpha = if (p.dark) .16f else .09f), cornerRadius = CornerRadius(r)); drawRoundRect(Brush.verticalGradient(listOf(p.shine.copy(alpha = .30f), Color.Transparent, p.shine.copy(alpha = .16f))), cornerRadius = CornerRadius(r)); rim(r, p, .8f, light.value) } }
