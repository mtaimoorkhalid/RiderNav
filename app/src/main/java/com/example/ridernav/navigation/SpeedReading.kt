package com.example.ridernav.navigation

import kotlin.math.roundToInt

/**
 * The speed shown in the bubble: the GPS chip's own speed, lightly smoothed, in whole
 * km/h. 0 when standing (below [zeroBelowKmh]); null ("–") when there has been no good fix for
 * [staleMillis] or accuracy is worse than [maxAccuracyMeters], so a stale number is never shown.
 */
class SpeedReading(private val staleMillis: Long = 3_000, private val maxAccuracyMeters: Double = 25.0,
                   private val zeroBelowKmh: Double = 3.0, private val weight: Double = 0.5) {
    private var smoothed: Double? = null
    private var lastFixAt = Long.MIN_VALUE

    fun update(speedMps: Double?, accuracyMeters: Double?, timeMillis: Long) {
        if (speedMps == null || !speedMps.isFinite() || speedMps < 0) return
        if (accuracyMeters != null && accuracyMeters > maxAccuracyMeters) return
        val kmh = speedMps * 3.6
        smoothed = smoothed?.let { it * (1 - weight) + kmh * weight } ?: kmh
        lastFixAt = timeMillis
    }

    /** Whole km/h to show at [nowMillis], or null for "–". */
    fun kmh(nowMillis: Long): Int? {
        val value = smoothed ?: return null
        if (nowMillis - lastFixAt > staleMillis) return null
        return if (value < zeroBelowKmh) 0 else value.roundToInt()
    }

    fun reset() {
        smoothed = null
        lastFixAt = Long.MIN_VALUE
    }

    companion object {
        /** Klass II mopeds are limited to 25 km/h; the bubble turns orange from 26. */
        fun tooFast(kmh: Int?): Boolean = kmh != null && kmh >= 26
    }
}
