package com.fly97.pulse.android.data.realtime

/**
 * 断线重连的指数退避 + 抖动：`min(MAX, BASE * 2^attempt) * (0.8 + 0.4 * random)`。
 * attempt 从 0 起（1s、2s、4s … 封顶 30s），抖动窗口 ±20%，
 * random ∈ [0, 1]（注入以便测试确定性）。
 */
object RealtimeBackoff {
    const val BASE_MS = 1_000L
    const val MAX_MS = 30_000L

    fun delayMs(attempt: Int, random: Double = Math.random()): Long {
        val safeAttempt = attempt.coerceIn(0, 6)
        val exponential = BASE_MS shl safeAttempt
        val capped = exponential.coerceAtMost(MAX_MS)
        val jitter = 0.8 + 0.4 * random.coerceIn(0.0, 1.0)
        return (capped * jitter).toLong()
    }
}
