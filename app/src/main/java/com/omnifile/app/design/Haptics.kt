package com.omnifile.app.design

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.runtime.staticCompositionLocalOf
import com.omnifile.app.data.Prefs

/** One place for every vibration, so each has a purpose and the person can turn it down or off. */
class Haptics(private val c: Context) {
    enum class Group { NAV, EDIT, FILES, ALERT }
    @Volatile var prefs = Prefs()
    private val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) (c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator else @Suppress("DEPRECATION") c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    private val rich = Build.VERSION.SDK_INT >= 30 && v?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_TICK) == true
    private var last = 0L

    fun tick(g: Group = Group.NAV) = play(g, 30, listOf(TICK to .5f), VibrationEffect.EFFECT_TICK)
    fun select(g: Group = Group.EDIT) = play(g, 30, listOf(CLICK to .55f), VibrationEffect.EFFECT_CLICK)
    /** Alignment guides, page drops, slider stops. */
    fun snap(g: Group = Group.EDIT) = play(g, 40, listOf(TICK to 1f), VibrationEffect.EFFECT_TICK)
    fun multi() = play(Group.FILES, 0, listOf(TICK to .6f, CLICK to .6f), VibrationEffect.EFFECT_CLICK)
    fun remove(g: Group = Group.EDIT) = play(g, 0, listOf(CLICK to .8f), VibrationEffect.EFFECT_HEAVY_CLICK)
    fun start() = play(Group.ALERT, 0, listOf(TICK to .8f), VibrationEffect.EFFECT_TICK)
    fun done() = play(Group.ALERT, 0, listOf(TICK to .6f, CLICK to 1f), VibrationEffect.EFFECT_HEAVY_CLICK)
    fun failed() = play(Group.ALERT, 0, listOf(CLICK to 1f, CLICK to .7f, CLICK to 1f), VibrationEffect.EFFECT_DOUBLE_CLICK)

    private fun play(g: Group, minGap: Long, parts: List<Pair<Int, Float>>, fallback: Int) {
        val p = prefs; if (!p.haptics || v?.hasVibrator() != true) return
        if (!when (g) { Group.NAV -> p.hapticNav; Group.EDIT -> p.hapticEdit; Group.FILES -> p.hapticFiles; Group.ALERT -> p.hapticAlerts }) return
        val now = android.os.SystemClock.uptimeMillis(); if (now - last < minGap) return; last = now
        if (Build.VERSION.SDK_INT < 33) { @Suppress("DEPRECATION") if (Settings.System.getInt(c.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return }
        val k = when (p.hapticStrength) { 0 -> .45f; 1 -> .75f; else -> 1f }
        val e = if (rich && Build.VERSION.SDK_INT >= 30) VibrationEffect.startComposition().apply { parts.forEachIndexed { i, (id, s) -> addPrimitive(id, (s * k).coerceIn(.05f, 1f), if (i == 0) 0 else 70) } }.compose() else VibrationEffect.createPredefined(fallback)
        // Touch usage makes Android apply the person's own vibration setting.
        runCatching { if (Build.VERSION.SDK_INT >= 33) v?.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)) else v?.vibrate(e) }
    }
    private companion object { const val CLICK = 1; const val TICK = 7 }
}
val LocalHaptics = staticCompositionLocalOf<Haptics> { error("Haptics missing") }
