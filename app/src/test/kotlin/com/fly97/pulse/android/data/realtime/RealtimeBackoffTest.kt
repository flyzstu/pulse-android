package com.fly97.pulse.android.data.realtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RealtimeBackoffTest {

    @Test
    fun `grows exponentially with fixed jitter`() {
        // random=0.5 → 抖动系数 1.0，退避为纯指数
        assertEquals(1_000, RealtimeBackoff.delayMs(0, 0.5))
        assertEquals(2_000, RealtimeBackoff.delayMs(1, 0.5))
        assertEquals(4_000, RealtimeBackoff.delayMs(2, 0.5))
        assertEquals(8_000, RealtimeBackoff.delayMs(3, 0.5))
        assertEquals(16_000, RealtimeBackoff.delayMs(4, 0.5))
    }

    @Test
    fun `caps at 30 seconds`() {
        // attempt5 → 32s 指数 → 封顶 30s
        assertEquals(30_000, RealtimeBackoff.delayMs(5, 0.5))
        assertEquals(30_000, RealtimeBackoff.delayMs(50, 0.5))
    }

    @Test
    fun `jitter window is plus minus 20 percent`() {
        assertEquals(800, RealtimeBackoff.delayMs(0, 0.0))
        assertEquals(1_200, RealtimeBackoff.delayMs(0, 1.0))
        // 越界 random 被夹取，不产生负数/超大值
        assertEquals(800, RealtimeBackoff.delayMs(0, -5.0))
        assertEquals(1_200, RealtimeBackoff.delayMs(0, 9.0))
        assertTrue(RealtimeBackoff.delayMs(3, 0.9) > RealtimeBackoff.delayMs(3, 0.1))
    }
}
