package com.omnifile.app.design

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.omnifile.app.R
import com.omnifile.app.data.Prefs
import com.omnifile.engine.Family

data class Glow(val x: Float, val y: Float, val rx: Float, val ry: Float, val color: Color, val stop: Float)
data class Palette(val id: String, val name: String, val dark: Boolean, val bg: Color, val glows: List<Glow>, val ink: Color, val ink2: Color, val panel: Color, val tint: Color, val edge: Color, val shine: Color, val solid: Color, val accent: Color, val onAccent: Color, val shadow: Color) {
    /** File colours belong to the files, not the theme, so they stay put; only their depth follows light and dark. */
    fun family(f: Family): Color = if (dark) when (f) { Family.PDF -> Color(0xFFFF6B63); Family.DOC -> Color(0xFF6AA4FF); Family.SHEET -> Color(0xFF4FD08D); Family.SLIDE -> Color(0xFFFF9D57); Family.IMAGE -> Color(0xFFD18BFF); Family.VIDEO -> Color(0xFFFF7FB2); Family.AUDIO -> Color(0xFF4FD3D6); Family.ARCHIVE -> Color(0xFFE5BD5B); Family.CODE, Family.OTHER -> Color(0xFFA3B1C6) }
    else when (f) { Family.PDF -> Color(0xFFC92F2B); Family.DOC -> Color(0xFF1F62D6); Family.SHEET -> Color(0xFF10794A); Family.SLIDE -> Color(0xFFB7500C); Family.IMAGE -> Color(0xFF8A35C4); Family.VIDEO -> Color(0xFFC02568); Family.AUDIO -> Color(0xFF0C7480); Family.ARCHIVE -> Color(0xFF886108); Family.CODE, Family.OTHER -> Color(0xFF4B5A70) }
    val danger get() = family(Family.PDF); val good get() = family(Family.SHEET)
}

@OptIn(ExperimentalTextApi::class)
private fun sans(w: Int, wd: Float) = Font(R.font.instrument_sans, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.width(wd)))
val Sans = FontFamily(listOf(400, 500, 550, 600, 650, 700).map { sans(it, 100f) })
val Condensed = FontFamily(sans(700, 75f))
@OptIn(ExperimentalTextApi::class) val Mono = FontFamily(listOf(400, 600).map { Font(R.font.jetbrains_mono, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

object Type {
    val title = TextStyle(fontFamily = Sans, fontWeight = FontWeight(650), fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-.03).em)
    val section = TextStyle(fontFamily = Sans, fontWeight = FontWeight(600), fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = (-.015).em)
    val body = TextStyle(fontFamily = Sans, fontWeight = FontWeight(400), fontSize = 16.sp, lineHeight = 22.sp)
    val name = TextStyle(fontFamily = Sans, fontWeight = FontWeight(550), fontSize = 16.sp, lineHeight = 21.sp)
    val detail = TextStyle(fontFamily = Sans, fontWeight = FontWeight(400), fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
    val label = TextStyle(fontFamily = Sans, fontWeight = FontWeight(550), fontSize = 12.sp, lineHeight = 15.sp)
    val ext = TextStyle(fontFamily = Condensed, fontWeight = FontWeight(700), fontSize = 14.sp, letterSpacing = .02.em)
}

/** Everything a component needs to know about how the app looks right now. */
class Omni(val p: Palette, val prefs: Prefs, val motion: Float, val lowPower: Boolean) {
    val glass = if (prefs.liquid) prefs.glass else 0f
    fun radius(base: Int): Dp = (base * (.35f + .65f * prefs.corner)).dp
    val pad = if (prefs.compact) 14.dp else 20.dp
    val gap = if (prefs.compact) 12.dp else 18.dp
    val row = if (prefs.compact) 56.dp else 66.dp
    /** Springs from the motion table; with reduced motion they become short fades. */
    fun <T> press(): FiniteAnimationSpec<T> = if (motion < .05f) snap() else spring(.55f, 700f)
    fun <T> glide(): FiniteAnimationSpec<T> = if (motion < .05f) snap() else spring(.80f, 500f)
    fun <T> open(): FiniteAnimationSpec<T> = if (motion < .05f) tween(120) else spring(.85f, 380f)
    fun ms(t: Int) = (t * motion).toInt().coerceAtLeast(if (motion < .05f) 60 else 1)
}
val LocalOmni = staticCompositionLocalOf<Omni> { error("OmniTheme is missing") }
val omni: Omni @Composable get() = LocalOmni.current

fun Prefs.palette(systemDark: Boolean): Palette {
    val id = when (mode) { "light" -> lightTheme; "dark" -> darkTheme; else -> if (systemDark) darkTheme else lightTheme }
    var p = Themes.firstOrNull { it.id == id } ?: Themes[0]
    accent?.let { a -> val c = Color(a); p = p.copy(accent = c, onAccent = if (c.luminance() > .36f) Color(0xFF101317) else Color.White) }
    background?.let { b -> val c = Color(b); p = p.copy(bg = c, glows = if (c.luminance() > .5f == !p.dark) listOf(Glow(.88f, -.08f, 1.1f, .55f, lerp(c, p.accent, .28f), .72f)) else p.glows) }
    if (glow < .995f) p = p.copy(glows = p.glows.map { it.copy(color = it.color.copy(alpha = it.color.alpha * glow.coerceIn(0f, 1f))) })
    return p
}

@Composable fun OmniTheme(prefs: Prefs, content: @Composable () -> Unit) {
    val ctx = LocalContext.current; val target = prefs.palette(isSystemInDarkTheme())
    val system = remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
    val motion = if (prefs.followSystemMotion && system == 0f) 0f else prefs.motion
    val weak = remember { (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).let { it.isLowRamDevice || it.memoryClass < 192 } }
    // Battery saver turns the live glass off until it ends.
    val power = remember { ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager }; var saving by remember { mutableStateOf(power.isPowerSaveMode) }
    DisposableEffect(Unit) { val r = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context?, i: android.content.Intent?) { saving = power.isPowerSaveMode } }; ctx.registerReceiver(r, android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)); onDispose { ctx.unregisterReceiver(r) } }
    val low = weak || saving
    val spec = tween<Color>(if (motion < .05f) 0 else 420)
    @Composable fun a(c: Color) = animateColorAsState(c, spec, label = "theme").value
    val p = target.copy(bg = a(target.bg), ink = a(target.ink), ink2 = a(target.ink2), panel = a(target.panel), tint = a(target.tint), edge = a(target.edge), solid = a(target.solid), accent = a(target.accent), onAccent = a(target.onAccent))
    val m = if (p.dark) darkColorScheme(primary = p.accent, onPrimary = p.onAccent, background = p.bg, onBackground = p.ink, surface = p.solid, onSurface = p.ink, onSurfaceVariant = p.ink2, error = p.danger, outline = p.edge, surfaceContainerHigh = p.solid, surfaceContainerHighest = p.solid, surfaceContainer = p.solid, secondaryContainer = p.accent, onSecondaryContainer = p.onAccent)
    else lightColorScheme(primary = p.accent, onPrimary = p.onAccent, background = p.bg, onBackground = p.ink, surface = p.solid, onSurface = p.ink, onSurfaceVariant = p.ink2, error = p.danger, outline = p.edge, surfaceContainerHigh = p.solid, surfaceContainerHighest = p.solid, surfaceContainer = p.solid, secondaryContainer = p.accent, onSecondaryContainer = p.onAccent)
    val light = rememberLight(prefs.tilt && prefs.liquid && prefs.glass > .02f && motion > .05f && !low)
    CompositionLocalProvider(LocalOmni provides Omni(p, prefs, motion, low), LocalLight provides light) {
        MaterialTheme(m) { CompositionLocalProvider(LocalContentColor provides p.ink, LocalTextStyle provides Type.body, content = content) }
    }
}

/** Dark glass over a film, whatever the theme, so the controls stay glass and the picture stays the brightest thing. */
@Composable fun Darkroom(on: Boolean, content: @Composable () -> Unit) { val o = omni; if (!on || o.p.dark) { content(); return }
    val n = Themes.first { it.id == "amoled" }; val p = remember(o.p) { n.copy(accent = Color.White, onAccent = Color(0xFF101317)) }
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(Unit) { val c = (view.context as? android.app.Activity)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }; c?.isAppearanceLightStatusBars = false; c?.isAppearanceLightNavigationBars = false; onDispose { c?.isAppearanceLightStatusBars = true; c?.isAppearanceLightNavigationBars = true } }
    CompositionLocalProvider(LocalOmni provides Omni(p, o.prefs, o.motion, o.lowPower), LocalContentColor provides p.ink) { content() } }

/** The light table: the theme's colour with soft pools of light. */
fun Modifier.lightTable(p: Palette): Modifier = drawBehind {
    drawRect(p.bg)
    p.glows.forEach { g ->
        val c = Offset(g.x * size.width, g.y * size.height); val rx = g.rx * size.width; val ry = g.ry * size.height; val r = maxOf(rx, ry).coerceAtLeast(1f)
        scale(rx / r, ry / r, c) { drawRect(Brush.radialGradient(0f to g.color, g.stop to g.color.copy(alpha = 0f), center = c, radius = r), topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2, r * 2)) }
    }
}
