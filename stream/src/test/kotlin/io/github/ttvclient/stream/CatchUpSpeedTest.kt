package io.github.ttvclient.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class CatchUpSpeedTest {
    private fun speed(base: Float, offsetMs: Long, bufferMs: Long) =
        CatchUpSpeed.adjust(base, offsetMs * 1_000, bufferMs * 1_000)

    @Test fun speedsUpWhenFarBehindWithBuffer() {
        assertEquals(1.03f, speed(0.97f, 8_000, 5_000))
        assertEquals(1.08f, speed(1.08f, 8_000, 5_000))
    }

    @Test fun keepsCatchingUpDownToThreeSeconds() = assertEquals(1.03f, speed(0.97f, 3_500, 2_500))

    @Test fun neverSlowsDownWhenSlightlyBehind() = assertEquals(1f, speed(0.97f, 2_800, 2_500))

    @Test fun keepsPlayerSpeedNearLiveOrWithThinBuffer() {
        assertEquals(0.97f, speed(0.97f, 2_400, 2_500))
        assertEquals(0.97f, speed(0.97f, 11_000, 600))
    }
}
