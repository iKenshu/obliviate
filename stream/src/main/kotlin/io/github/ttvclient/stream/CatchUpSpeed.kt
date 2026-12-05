package io.github.ttvclient.stream

object CatchUpSpeed {
    const val BOOST = 1.03f
    private const val HOLD_ABOVE_US = 3_000_000L
    private const val BOOST_ABOVE_US = 4_000_000L
    private const val MIN_BUFFER_US = 2_000_000L

    // The player's target offset grows with every rebuffer, so on its own it would slow down while far behind.
    // With a thin buffer its choice stands: speeding up there would only stall again.
    fun adjust(speed: Float, liveOffsetUs: Long, bufferedUs: Long): Float = when {
        bufferedUs < MIN_BUFFER_US -> speed
        liveOffsetUs > BOOST_ABOVE_US -> maxOf(speed, BOOST)
        liveOffsetUs > HOLD_ABOVE_US -> maxOf(speed, 1f)
        else -> speed
    }
}
