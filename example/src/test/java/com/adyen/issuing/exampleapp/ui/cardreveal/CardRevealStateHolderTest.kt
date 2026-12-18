package com.adyen.issuing.exampleapp.ui.cardreveal

import com.adyen.issuing.exampleapp.cardreveal.CardRevealRepository
import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult
import com.adyen.issuing.exampleapp.common.IntegrationVariant
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Demonstrates sensitive UI-state ownership. When adapting the screen, clear arrays and PIN entry
 * on hide/pause, reject stale responses and keep invalidation effective across integration choices.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CardRevealStateHolderTest {
    private val sdk = mockk<CardRevealRepository>()
    private val sessions = mockk<CardRevealRepository>()

    private fun TestScope.holder(): CardRevealStateHolder {
        every { sessions.isSessionInvalidated } returns false
        return CardRevealStateHolder(backgroundScope, "PI-example", sdk, sessions).also {
            it.onResume()
        }
    }

    /**
     * Checks that hiding clears revealed card details, zeroes their arrays and clears PIN entry. Sensitive
     * values must leave memory when they leave the screen.
     */
    @Test
    fun `hide clears revealed arrays and PIN entry`() = runTest {
        val result = RevealResult.CardDetails("12345678".toCharArray(), "123".toCharArray(), "03", "2030")
        coEvery { sessions.revealCardDetails(any()) } returns result
        val holder = holder()
        holder.revealCardDetails(IntegrationVariant.SESSIONS)
        runCurrent()
        holder.enterDigit('1')
        holder.hide()
        assertNull(holder.state.value.result)
        assertEquals(0, holder.state.value.pinLength)
        assertArrayEquals(CharArray(8), result.pan)
        assertArrayEquals(CharArray(3), result.cvc)
    }

    /**
     * Checks that a reveal response arriving after the screen paused is wiped instead of shown, and that a
     * second tap is ignored while the first request runs. Data requested before the user left must not appear
     * when they return.
     */
    @Test
    fun `late reveal after pause and resume is wiped and duplicate taps remain blocked`() = runTest {
        val response = CompletableDeferred<RevealResult>()
        coEvery { sessions.revealPin(any()) } coAnswers { response.await() }
        val holder = holder()
        holder.revealPin(IntegrationVariant.SESSIONS)
        runCurrent()
        holder.onPause()
        holder.onResume()
        holder.revealPin(IntegrationVariant.SDK)
        val result = RevealResult.Pin("1234".toCharArray())
        response.complete(result)
        runCurrent()
        assertNull(holder.state.value.result)
        assertArrayEquals(CharArray(4), result.pin)
        coVerify(exactly = 0) { sdk.revealPin(any()) }
        coVerify(exactly = 1) { sessions.revealPin(any()) }
    }

    /**
     * Checks that PIN entry keeps only four digits, clears as soon as it is submitted, ignores a second
     * submission and zeroes the submitted PIN when the request finishes. The PIN must not stay in memory longer
     * than the request needs it.
     */
    @Test
    fun `PIN entry accepts only four digits and clears on submission and completion`() = runTest {
        var submitted: CharArray? = null
        val response = CompletableDeferred<RevealResult>()
        coEvery { sdk.changePin(any(), any()) } coAnswers {
            submitted = secondArg()
            response.await()
        }
        val holder = holder()
        "12x345".forEach(holder::enterDigit)
        assertEquals(4, holder.state.value.pinLength)
        holder.changePin(IntegrationVariant.SDK)
        runCurrent()
        assertArrayEquals("1234".toCharArray(), submitted)
        assertEquals(0, holder.state.value.pinLength)
        holder.hide()
        holder.changePin(IntegrationVariant.SDK)
        response.complete(RevealResult.PinChanged)
        runCurrent()
        assertArrayEquals(CharArray(4), submitted)
        assertNull(holder.state.value.result)
        coVerify(exactly = 1) { sdk.changePin(any(), any()) }
    }

    /**
     * Checks that delete removes the last digit and that pausing clears the entry and ignores input until
     * resume. PIN digits must not survive the app going to the background.
     */
    @Test
    fun `delete and background clear PIN without saving it`() = runTest {
        val holder = holder()
        holder.enterDigit('1')
        holder.enterDigit('2')
        holder.deleteDigit()
        assertEquals(1, holder.state.value.pinLength)
        holder.onPause()
        holder.enterDigit('3')
        assertEquals(0, holder.state.value.pinLength)
    }

    /**
     * Checks that a failed PIN change shows a neutral message and still zeroes the submitted PIN. Error paths
     * need the same cleanup as success, and backend details must not reach the screen.
     */
    @Test
    fun `exceptions expose only neutral text and wipe submitted PIN`() = runTest {
        var submitted: CharArray? = null
        coEvery { sdk.changePin(any(), any()) } coAnswers {
            submitted = secondArg()
            error("secret backend payload")
        }
        val holder = holder()
        "1234".forEach(holder::enterDigit)
        holder.changePin(IntegrationVariant.SDK)
        runCurrent()
        assertArrayEquals(CharArray(4), submitted)
        val message = (holder.state.value.result as RevealResult.Error).message
        assertTrue(!message.contains("secret"))
    }

    /**
     * Checks that after the Sessions integration is invalidated, neither integration can reveal data and PIN
     * entry is ignored. Switching the example's integration selector must not get around a tamper result.
     */
    @Test
    fun `invalidated session cannot be bypassed with the SDK`() = runTest {
        val holder = holder()
        every { sessions.isSessionInvalidated } returns true
        holder.revealCardDetails(IntegrationVariant.SDK)
        holder.revealPin(IntegrationVariant.SESSIONS)
        holder.enterDigit('1')
        runCurrent()
        coVerify(exactly = 0) { sdk.revealCardDetails(any()) }
        coVerify(exactly = 0) { sessions.revealPin(any()) }
        assertEquals(0, holder.state.value.pinLength)
    }

    /**
     * Checks that a timed-out reveal clears the busy state and that the next reveal works. A timeout must not
     * leave the screen stuck in progress.
     */
    @Test
    fun `backend timeout clears progress and permits another reveal`() = runTest {
        coEvery { sessions.revealPin(any()) } coAnswers {
            withTimeout(1.milliseconds) {
                delay(2.milliseconds)
                RevealResult.Pin("1234".toCharArray())
            }
        }
        val holder = holder()
        holder.revealPin(IntegrationVariant.SESSIONS)
        runCurrent()
        testScheduler.advanceTimeBy(2)
        runCurrent()

        assertFalse(holder.state.value.busy)
        assertFalse(holder.isBusy)
        assertNull(holder.state.value.result)
        val result = RevealResult.Pin("1234".toCharArray())
        coEvery { sessions.revealPin(any()) } returns result
        holder.revealPin(IntegrationVariant.SESSIONS)
        runCurrent()
        assertEquals(result, holder.state.value.result)
        holder.hide()
    }
}
