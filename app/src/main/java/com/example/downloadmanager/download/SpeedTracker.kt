package com.example.downloadmanager.download

/**
 * Smooths transfer speed with an exponential moving average so the displayed rate and ETA
 * don't jump around with every network hiccup. Pure Kotlin: time is passed in by the caller.
 */
class SpeedTracker(
    startMs: Long,
    startBytes: Long,
    private val alpha: Double = 0.3
) {
    private var lastMs = startMs
    private var lastBytes = startBytes
    private var ema = -1.0 // negative = no sample yet

    val bytesPerSecond: Long get() = if (ema < 0) 0L else ema.toLong()

    /** Records progress at [nowMs] and returns the smoothed speed in bytes/second. */
    fun sample(nowMs: Long, bytes: Long): Long {
        val dt = nowMs - lastMs
        if (dt <= 0) return bytesPerSecond
        val instant = ((bytes - lastBytes).coerceAtLeast(0L)) * 1000.0 / dt
        ema = if (ema < 0) instant else alpha * instant + (1 - alpha) * ema
        lastMs = nowMs
        lastBytes = bytes
        return bytesPerSecond
    }
}

/** Seconds until done, rounded up, or null when it can't be estimated. */
fun etaSeconds(remainingBytes: Long, bytesPerSecond: Long): Long? =
    if (remainingBytes <= 0 || bytesPerSecond <= 0) null
    else (remainingBytes + bytesPerSecond - 1) / bytesPerSecond

/** "45s", "3m 20s", "2h 05m", "1d 4h". */
fun formatDuration(seconds: Long): String = when {
    seconds < 60 -> "${seconds}s"
    seconds < 3_600 -> "${seconds / 60}m ${seconds % 60}s"
    seconds < 86_400 -> "${seconds / 3_600}h ${"%02d".format((seconds % 3_600) / 60)}m"
    else -> "${seconds / 86_400}d ${(seconds % 86_400) / 3_600}h"
}
