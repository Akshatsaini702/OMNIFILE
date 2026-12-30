package com.omnifile.app.design

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.runtime.staticCompositionLocalOf
import com.omnifile.app.data.Prefs

/**
 * One place for every vibration. Each kind of action has its own pattern, checked against what the motor in this phone
 * can play, and each belongs to a group that can be turned off by itself.
 */
class Haptics(private val c: Context) {
    enum class Group { NAV, EDIT, FILES, ALERT, SLIDE, GESTURE }
    private class Beat(val id: Int, val strength: Float, val after: Int = 0)
    /** [gap] is the shortest pause since the last vibration, so fast repeats blend instead of buzzing. */
    private class Feel(val gap: Long, val plain: Int, vararg val beats: Beat)
    @Volatile var prefs = Prefs()
    private val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) (c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator else @Suppress("DEPRECATION") c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    private val power = c.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val able = HashMap<Int, Boolean>()
    private fun can(id: Int) = able.getOrPut(id) { Build.VERSION.SDK_INT >= 30 && v?.areAllPrimitivesSupported(id) == true }
    @Volatile private var last = 0L

    // ----- presses
    fun tick(g: Group = Group.NAV) = play(g, TAP)
    fun select(g: Group = Group.EDIT) = play(g, SELECT)
    /** The answer to any press that has no pattern of its own. Silent when the press already played one. */
    fun auto() { if (SystemClock.uptimeMillis() - last > 60) play(Group.NAV, TAP) }
    fun toggle(on: Boolean) = play(Group.NAV, if (on) ON else OFF)
    fun multi() = play(Group.FILES, HOLD)
    fun remove(g: Group = Group.EDIT) = play(g, REMOVE)
    // ----- moving about
    fun back() = play(Group.NAV, BACK)
    fun sheet(open: Boolean) = play(Group.NAV, if (open) RISE else FALL)
    /** A page or a card settling into place while scrolling. */
    fun page() = play(Group.GESTURE, PAGE)
    /** A drag passing the point where letting go does something. */
    fun edge() = play(Group.GESTURE, EDGE)
    fun lift() = play(Group.GESTURE, HOLD)
    fun drop() = play(Group.GESTURE, DROP)
    fun hover() = play(Group.GESTURE, HOVER)
    // ----- sliders and guides
    /** Alignment guides, page drops, slider stops. */
    fun snap(g: Group = Group.EDIT) = play(g, SNAP)
    fun step() = play(Group.SLIDE, STEP)
    fun limit() = play(Group.SLIDE, SNAP)
    // ----- results
    fun start() = play(Group.ALERT, START)
    fun done() = play(Group.ALERT, DONE)
    fun warn() = play(Group.ALERT, WARN)
    fun failed() = play(Group.ALERT, FAILED)

    private fun play(g: Group, f: Feel) {
        val p = prefs; if (!p.haptics || v?.hasVibrator() != true) return
        if (!when (g) { Group.NAV -> p.hapticNav; Group.EDIT -> p.hapticEdit; Group.FILES -> p.hapticFiles; Group.ALERT -> p.hapticAlerts; Group.SLIDE -> p.hapticSlide; Group.GESTURE -> p.hapticGesture }) return
        val now = SystemClock.uptimeMillis(); if (now - last < f.gap) return
        // Battery saver keeps the answers that matter and drops the running ticks.
        if ((g == Group.SLIDE || g == Group.GESTURE) && power?.isPowerSaveMode == true) return
        if (Build.VERSION.SDK_INT < 33) { @Suppress("DEPRECATION") if (Settings.System.getInt(c.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return }
        last = now; val k = when (p.hapticStrength) { 0 -> .45f; 1 -> .75f; else -> 1f }
        val e = if (Build.VERSION.SDK_INT >= 30 && f.beats.all { can(it.id) || can(plainer(it.id)) }) VibrationEffect.startComposition().apply { f.beats.forEach { b -> addPrimitive(if (can(b.id)) b.id else plainer(b.id), (b.strength * k).coerceIn(.05f, 1f), b.after) } }.compose() else VibrationEffect.createPredefined(f.plain)
        // Touch usage makes Android apply the person's own vibration setting.
        runCatching { if (Build.VERSION.SDK_INT >= 33) v?.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)) else v?.vibrate(e) }
    }
    private fun plainer(id: Int) = if (id == LOW || id == RISING || id == FALLING) TICK else CLICK
    private companion object {
        // Android's own numbers for these; the constants need a newer Android than this app's oldest.
        const val CLICK = 1; const val THUD = 2; const val RISING = 4; const val FALLING = 6; const val TICK = 7; const val LOW = 8
        val TAP = Feel(30, VibrationEffect.EFFECT_TICK, Beat(TICK, .5f)); val SELECT = Feel(30, VibrationEffect.EFFECT_CLICK, Beat(CLICK, .55f)); val ON = Feel(30, VibrationEffect.EFFECT_CLICK, Beat(TICK, .35f), Beat(CLICK, .7f, 45)); val OFF = Feel(30, VibrationEffect.EFFECT_TICK, Beat(CLICK, .4f), Beat(LOW, .5f, 45))
        val HOLD = Feel(0, VibrationEffect.EFFECT_HEAVY_CLICK, Beat(TICK, .6f), Beat(CLICK, .6f, 70)); val REMOVE = Feel(0, VibrationEffect.EFFECT_HEAVY_CLICK, Beat(FALLING, .5f), Beat(CLICK, .8f, 20)); val BACK = Feel(80, VibrationEffect.EFFECT_TICK, Beat(LOW, .7f)); val RISE = Feel(80, VibrationEffect.EFFECT_TICK, Beat(RISING, .3f)); val FALL = Feel(80, VibrationEffect.EFFECT_TICK, Beat(FALLING, .3f))
        val PAGE = Feel(140, VibrationEffect.EFFECT_TICK, Beat(LOW, .45f)); val EDGE = Feel(60, VibrationEffect.EFFECT_CLICK, Beat(CLICK, .45f)); val DROP = Feel(40, VibrationEffect.EFFECT_CLICK, Beat(THUD, .4f)); val HOVER = Feel(180, VibrationEffect.EFFECT_TICK, Beat(LOW, .25f)); val SNAP = Feel(40, VibrationEffect.EFFECT_TICK, Beat(TICK, 1f)); val STEP = Feel(45, VibrationEffect.EFFECT_TICK, Beat(LOW, .5f))
        val START = Feel(0, VibrationEffect.EFFECT_TICK, Beat(RISING, .5f)); val DONE = Feel(0, VibrationEffect.EFFECT_HEAVY_CLICK, Beat(TICK, .6f), Beat(CLICK, 1f, 70)); val WARN = Feel(0, VibrationEffect.EFFECT_DOUBLE_CLICK, Beat(CLICK, .7f), Beat(CLICK, .7f, 110)); val FAILED = Feel(0, VibrationEffect.EFFECT_DOUBLE_CLICK, Beat(CLICK, 1f), Beat(CLICK, .7f, 70), Beat(THUD, .8f, 70))
    }
}
val LocalHaptics = staticCompositionLocalOf<Haptics> { error("Haptics missing") }
