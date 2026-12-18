package com.adyen.issuing.exampleapp.common

import android.app.Activity
import io.mockk.mockk
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * When adapting the host lifecycle wiring, supply only a resumed Activity to Wallet operations.
 * These checks guard against using a paused host or losing its replacement during recreation.
 */
class ResumedActivityProviderTest {
    /**
     * Checks that no Activity is offered before the host resumes. Google Wallet screens need a visible
     * Activity, so starting too early must fail clearly instead of using a missing host.
     */
    @Test(expected = IllegalStateException::class)
    fun `no Activity is available before resume`() {
        ResumedActivityProvider().requireActivity()
    }

    /**
     * Checks that a paused Activity is no longer offered. A paused host cannot reliably show Google Wallet
     * screens or receive their results.
     */
    @Test(expected = IllegalStateException::class)
    fun `paused Activity is not returned`() {
        val provider = ResumedActivityProvider()
        val activity = mockk<Activity>()
        provider.onResume(activity)
        provider.onPause(activity)
        provider.requireActivity()
    }

    /**
     * Checks that a pause from an old Activity leaves its replacement available. Lifecycle callbacks from two
     * instances can overlap, and the current host must not be lost.
     */
    @Test
    fun `pausing old Activity cannot clear its replacement`() {
        val provider = ResumedActivityProvider()
        val first = mockk<Activity>()
        val second = mockk<Activity>()
        provider.onResume(first)
        provider.onResume(second)
        provider.onPause(first)
        assertSame(second, provider.requireActivity())
    }
}
