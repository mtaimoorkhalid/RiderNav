package com.example.ridernav.navigation

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.ridernav.ui.TurnSign

/**
 * Feel-the-turn vibration: one short buzz about 100 m before a turn and a double buzz at the
 * turn. Uses the alarm channel so it still works with the phone in silent mode and in a pocket.
 */
class TurnBuzzer(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }
    private var warnedFor = ""
    private var turnedFor = ""

    /** [key] identifies the upcoming turn; each turn buzzes at most once per stage. */
    fun onApproach(key: String, metersToTurn: Double, sign: TurnSign) {
        if (!isRealTurn(sign)) return
        when {
            metersToTurn <= AT_TURN_METERS && turnedFor != key -> {
                turnedFor = key
                warnedFor = key
                buzz(longArrayOf(0, 90, 120, 90))
            }
            metersToTurn <= WARNING_METERS && warnedFor != key -> {
                warnedFor = key
                buzz(longArrayOf(0, 160))
            }
        }
    }

    /** Three quick pulses: a "Cross here" shortcut is coming up. Different from any turn buzz. */
    fun crossingAhead() = buzz(longArrayOf(0, 60, 90, 60, 90, 60))

    fun reset() {
        warnedFor = ""
        turnedFor = ""
    }

    /** Going straight on or a road changing name is not worth a buzz; turns, roundabouts and arrival are. */
    private fun isRealTurn(sign: TurnSign): Boolean {
        if (sign.isArrival || sign.isRoundabout) return true
        val straight = sign.modifier == null || sign.modifier == "straight"
        return !(straight && sign.type in setOf(null, "continue", "new name", "depart", "notification"))
    }

    private fun buzz(pattern: LongArray) {
        val vibrator = vibrator?.takeIf { it.hasVibrator() } ?: return
        val effect = VibrationEffect.createWaveform(pattern, -1)
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    companion object {
        const val WARNING_METERS = 100.0
        const val AT_TURN_METERS = 18.0
    }
}
