package com.aynthor.tvsender.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyFrameThrottleTest {
    @Test
    fun theFirstRequestIsAlwaysAllowed() {
        assertTrue(KeyFrameThrottle(1_000).tryAcquire(0))
    }

    @Test
    fun requestsInsideTheCooldownAreRefused() {
        val throttle = KeyFrameThrottle(1_000)
        throttle.tryAcquire(0)

        assertFalse(throttle.tryAcquire(999))
        assertTrue(throttle.tryAcquire(1_000))
    }

    @Test
    fun aForcedRequestRestartsTheCooldown() {
        val throttle = KeyFrameThrottle(1_000)

        throttle.markRequested(500)

        assertFalse(throttle.tryAcquire(1_499))
        assertTrue(throttle.tryAcquire(1_500))
    }
}
