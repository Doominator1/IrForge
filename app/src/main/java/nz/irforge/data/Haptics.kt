package nz.irforge.data

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Event-specific haptics. Uses composed primitives (Android 11+) for crisp, distinct feels, falls back to
 * predefined effects (10) and then short one-shots. Every call is cheap, rate-limited and never throws.
 */
class Haptics(ctx: Context, private val settings: Settings) {
    enum class H { PRESS, RELEASE, HOLD_START, HOLD_TICK, SPAM_START, START, STOP, DONE, ERROR, SUCCESS, TICK, SNAP, SELECT, STEP }

    private val vib: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    } catch (_: Exception) { null }

    private val canCompose: Boolean = Build.VERSION.SDK_INT >= 30 && vib != null && try {
        vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_TICK,
            VibrationEffect.Composition.PRIMITIVE_THUD)
    } catch (_: Exception) { false }
    private val canLowTick: Boolean = Build.VERSION.SDK_INT >= 31 && canCompose && try {
        vib!!.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
    } catch (_: Exception) { false }

    val available get() = vib?.hasVibrator() == true
    private var last = 0L
    private var lastStep = 0L

    /** 0 = off, 1 = light, 2 = normal, 3 = strong */
    private val level get() = if (!settings.haptics.state.value) 0 else settings.hapticLevel.state.value.coerceIn(1, 3)

    fun play(h: H) {
        val v = vib ?: return
        val lvl = level; if (lvl == 0) return
        if (h == H.HOLD_TICK && !settings.hapticPerCode.state.value) return
        // rate-limit chatter (ticks while holding / rail scrubbing) but never drop important events
        val now = SystemClock.uptimeMillis()
        if (h == H.STEP || h == H.SNAP) {            // slider steps: own tiny limiter so every step fires
            if (h == H.STEP && now - lastStep < 6) return
            lastStep = now
        } else {
            val minGap = when (h) { H.HOLD_TICK -> 90L; H.TICK -> 25L; else -> 0L }
            if (minGap > 0 && now - last < minGap) return
            last = now
        }
        val k = when (lvl) { 1 -> 0.45f; 2 -> 0.75f; else -> 1f }
        try {
            if (canCompose) v.vibrate(compose(h, k)) else legacy(v, h, lvl)
        } catch (_: Exception) { }
    }

    private fun compose(h: H, k: Float): VibrationEffect {
        val c = VibrationEffect.startComposition()
        val CLICK = VibrationEffect.Composition.PRIMITIVE_CLICK
        val TICK = VibrationEffect.Composition.PRIMITIVE_TICK
        val THUD = VibrationEffect.Composition.PRIMITIVE_THUD
        val LOW = if (canLowTick && Build.VERSION.SDK_INT >= 31) VibrationEffect.Composition.PRIMITIVE_LOW_TICK else TICK
        fun s(x: Float) = (x * k).coerceIn(0.05f, 1f)
        when (h) {
            H.PRESS -> c.addPrimitive(CLICK, s(0.7f))                         // crisp, immediate on finger-down
            H.RELEASE -> c.addPrimitive(LOW, s(0.4f))
            H.HOLD_START -> { c.addPrimitive(THUD, s(0.8f)); c.addPrimitive(TICK, s(0.5f), 40) }
            H.HOLD_TICK -> c.addPrimitive(LOW, s(0.35f))                       // subtle pulse per code while held
            H.SPAM_START -> { c.addPrimitive(CLICK, s(0.8f)); c.addPrimitive(CLICK, s(0.8f), 50); c.addPrimitive(CLICK, s(0.8f), 50) }
            H.START -> { c.addPrimitive(TICK, s(0.6f)); c.addPrimitive(CLICK, s(0.9f), 60) }   // rising "go"
            H.STOP -> c.addPrimitive(THUD, s(1f))                              // solid, definite halt
            H.DONE -> { c.addPrimitive(CLICK, s(0.6f)); c.addPrimitive(CLICK, s(1f), 90) }
            H.SUCCESS -> { c.addPrimitive(TICK, s(0.7f)); c.addPrimitive(CLICK, s(1f), 70) }
            H.ERROR -> { c.addPrimitive(THUD, s(0.9f)); c.addPrimitive(THUD, s(0.9f), 110) }  // double low buzz
            H.TICK -> c.addPrimitive(LOW, s(0.5f))
            H.SNAP -> c.addPrimitive(CLICK, s(0.6f))
            H.SELECT -> c.addPrimitive(TICK, s(0.6f))
            H.STEP -> c.addPrimitive(TICK, s(0.55f))                           // one per slider step
        }
        return c.compose()
    }

    private fun legacy(v: Vibrator, h: H, lvl: Int) {
        if (Build.VERSION.SDK_INT >= 29) {
            val e = when (h) {
                H.PRESS, H.SNAP, H.SELECT -> VibrationEffect.EFFECT_CLICK
                H.RELEASE, H.TICK, H.HOLD_TICK, H.STEP -> VibrationEffect.EFFECT_TICK
                H.HOLD_START, H.STOP -> VibrationEffect.EFFECT_HEAVY_CLICK
                H.START, H.DONE, H.SUCCESS, H.SPAM_START, H.ERROR -> VibrationEffect.EFFECT_DOUBLE_CLICK
            }
            v.vibrate(VibrationEffect.createPredefined(e)); return
        }
        if (Build.VERSION.SDK_INT >= 26) {
            val amp = when (lvl) { 1 -> 70; 2 -> 150; else -> 255 }
            val ms = when (h) { H.TICK, H.HOLD_TICK, H.RELEASE, H.STEP -> 8L; H.PRESS, H.SNAP, H.SELECT -> 14L; H.HOLD_START, H.STOP -> 35L; else -> 20L }
            if (h == H.ERROR || h == H.DONE || h == H.START || h == H.SUCCESS || h == H.SPAM_START)
                v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, ms, 70, ms), intArrayOf(0, amp, 0, amp), -1))
            else v.vibrate(VibrationEffect.createOneShot(ms, amp))
        } else @Suppress("DEPRECATION") v.vibrate(12)
    }
}
