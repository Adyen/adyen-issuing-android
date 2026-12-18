package com.adyen.issuing.exampleapp.cardreveal.sdk

import com.adyen.issuing.card.reveal.ExperimentalCardRevealApi
import com.adyen.issuing.card.reveal.cardreveal.CardReveal
import com.adyen.issuing.card.reveal.cardreveal.data.CardDetails
import com.adyen.issuing.card.reveal.cardreveal.data.CardDetailsResult
import com.adyen.issuing.card.reveal.data.EncryptedKeyResult
import com.adyen.issuing.card.reveal.pinchange.PinChange
import com.adyen.issuing.card.reveal.pinchange.data.EncryptPinResult
import com.adyen.issuing.card.reveal.pinreveal.PinReveal
import com.adyen.issuing.card.reveal.pinreveal.data.PinResult
import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult
import com.adyen.issuing.exampleapp.cardreveal.sdk.backend.FakeSdkBackend
import com.adyen.issuing.exampleapp.cardreveal.sdk.backend.SdkBackend
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * When adapting the direct SDK flow, retain ownership and cleanup of sensitive arrays and SDK
 * instances. PIN encryption and submission are separate steps, so uncertain outcomes need care.
 */
@OptIn(ExperimentalCardRevealApi::class)
class CardRevealSdkRepositoryTest {
    private val backend = mockk<SdkBackend>()
    private val cardReveal = mockk<CardReveal>(relaxed = true)
    private val pinReveal = mockk<PinReveal>(relaxed = true)
    private val pinChange = mockk<PinChange>()
    private val repository = CardRevealSdkRepository(backend)

    @Before
    fun setUp() {
        mockkObject(CardReveal.Companion, PinReveal.Companion, PinChange.Companion)
        every { CardReveal.create() } returns cardReveal
        every { PinReveal.create() } returns pinReveal
        every { PinChange.create() } returns pinChange
        coEvery { backend.fetchPublicKey(any()) } returns "encoded-jwk"
        every { cardReveal.generateEncryptedKey(any()) } returns EncryptedKeyResult.Success("card-key")
        every { pinReveal.generateEncryptedKey(any()) } returns EncryptedKeyResult.Success("pin-key")
    }

    @After
    fun tearDown() = unmockkAll()

    /**
     * Checks the direct SDK card reveal flow: the PAN reveal key encrypts the request, the backend's ciphertext
     * is decrypted, and the SDK instance and its result arrays are then cleared. The caller receives its own
     * copy, so the SDK's copy must not stay in memory.
     */
    @Test
    fun `card reveal uses matching key and ciphertext then closes SDK and original result`() = runTest {
        coEvery { backend.revealCardDetails("PI-example", "card-key") } returns "ciphertext"
        val details = CardDetails("123".toCharArray(), "12345678".toCharArray(), CardDetails.Expiration("03", "2030"))
        every { cardReveal.decryptCardDetails("ciphertext") } returns CardDetailsResult.Success(details)
        val result = repository.revealCardDetails("PI-example") as RevealResult.CardDetails
        coVerify { backend.fetchPublicKey("panReveal") }
        verify { cardReveal.generateEncryptedKey("encoded-jwk".encodeToByteArray()) }
        verify(exactly = 1) { cardReveal.close() }
        assertArrayEquals(CharArray(8), details.pan)
        assertArrayEquals(CharArray(3), details.cvc)
        assertArrayEquals("12345678".toCharArray(), result.pan)
        result.close()
    }

    /**
     * Checks the direct SDK PIN reveal flow: the encrypted PIN block and token from the backend are decrypted,
     * then the SDK instance and its PIN array are cleared. Only the caller's copy should remain.
     */
    @Test
    fun `PIN reveal uses encrypted block and token and wipes original PIN`() = runTest {
        coEvery { backend.revealPin("PI-example", "pin-key") } returns SdkBackend.EncryptedPin("block", "token")
        val pin = PinResult.Success("1234".toCharArray())
        every { pinReveal.getPin("block", "token") } returns pin
        val result = repository.revealPin("PI-example") as RevealResult.Pin
        coVerify { backend.fetchPublicKey("pinReveal") }
        verify(exactly = 1) { pinReveal.close() }
        assertArrayEquals(CharArray(4), pin.pin)
        assertArrayEquals("1234".toCharArray(), result.pin)
        result.close()
    }

    /**
     * Checks that a PIN change is reported as complete only when the backend confirms it, and that the PIN
     * input is cleared either way. Encrypting the PIN only prepares the request; it does not change the PIN.
     */
    @Test
    fun `PIN encryption alone is not completion and all backend statuses map explicitly`() = runTest {
        every { pinChange.encryptPin(any(), any()) } returns EncryptPinResult.Success("block", "key", "token")
        val expected = mapOf(
            true to RevealResult.PinChanged,
            false to RevealResult.Error("PIN change not completed. Check its status with your backend.")
        )
        expected.forEach { (status, result) ->
            coEvery { backend.changePin("PI-example", "block", "key", "token") } returns status
            val pin = "1234".toCharArray()
            assertEquals(result, repository.changePin("PI-example", pin))
            assertArrayEquals(CharArray(4), pin)
        }
        coVerify(exactly = 2) { backend.fetchPublicKey("pinChange") }
    }

    /**
     * Checks that a PIN rejected during encryption is never sent to the backend, and that the input is cleared.
     * There is nothing valid to submit.
     */
    @Test
    fun `crypto failure does not call backend submission`() = runTest {
        every { pinChange.encryptPin(any(), any()) } returns EncryptPinResult.Failure.UnallowedPin()
        val pin = "1234".toCharArray()
        assertTrue(repository.changePin("PI-example", pin) is RevealResult.Error)
        assertArrayEquals(CharArray(4), pin)
        coVerify(exactly = 0) { backend.changePin(any(), any(), any(), any()) }
    }

    /**
     * Checks the message shown when the PIN change request fails after it was sent. The backend may already
     * have changed the PIN, so the app asks the user to check the status instead of submitting again.
     */
    @Test
    fun `lost PIN submission response advises checking status without resubmitting`() = runTest {
        every { pinChange.encryptPin(any(), any()) } returns EncryptPinResult.Success("block", "key", "token")
        coEvery { backend.changePin(any(), any(), any(), any()) } throws IllegalStateException("private response")
        val pin = "1234".toCharArray()

        assertEquals(
            RevealResult.Error("PIN change outcome is unknown. Check its status with your backend before retrying."),
            repository.changePin("PI-example", pin)
        )
        assertArrayEquals(CharArray(4), pin)
        coVerify(exactly = 1) { backend.changePin("PI-example", "block", "key", "token") }
    }

    /**
     * Checks that a timeout after sending the PIN change is treated like a lost response. The app cannot tell
     * whether the change was applied, so it reports the outcome as unknown.
     */
    @Test
    fun `backend timeout after PIN submission reports an unknown outcome`() = runTest {
        every { pinChange.encryptPin(any(), any()) } returns EncryptPinResult.Success("block", "key", "token")
        coEvery { backend.changePin(any(), any(), any(), any()) } coAnswers {
            withTimeout(1.milliseconds) {
                delay(2.milliseconds)
                true
            }
        }
        val pin = "1234".toCharArray()

        assertEquals(
            RevealResult.Error("PIN change outcome is unknown. Check its status with your backend before retrying."),
            repository.changePin("PI-example", pin)
        )
        assertArrayEquals(CharArray(4), pin)
        coVerify(exactly = 1) { backend.changePin("PI-example", "block", "key", "token") }
    }

    /**
     * Checks that cancelling while the PIN change is being sent rethrows the cancellation and still clears the
     * PIN input. Every exit path must clear the PIN, including the screen closing mid-request.
     */
    @Test
    fun `caller cancellation during PIN submission propagates and wipes input`() = runTest {
        every { pinChange.encryptPin(any(), any()) } returns EncryptPinResult.Success("block", "key", "token")
        val submitted = CompletableDeferred<Unit>()
        coEvery { backend.changePin(any(), any(), any(), any()) } coAnswers {
            submitted.complete(Unit)
            awaitCancellation()
        }
        val pin = "1234".toCharArray()
        var result: RevealResult? = null

        val request = launch { result = repository.changePin("PI-example", pin) }
        submitted.await()
        request.cancelAndJoin()

        assertTrue(request.isCancelled)
        assertNull(result)
        assertArrayEquals(CharArray(4), pin)
        coVerify(exactly = 1) { backend.changePin(any(), any(), any(), any()) }
    }

    /**
     * Checks that the placeholder backend fails with a setup message and that the PIN input is cleared. The
     * example must never appear to change a PIN without a real backend.
     */
    @Test
    fun `placeholder backend fails clearly and wipes input before key retrieval failure`() = runTest {
        val pin = "1234".toCharArray()
        try {
            CardRevealSdkRepository(FakeSdkBackend()).changePin("PI-example", pin)
            throw AssertionError("The fake must never simulate success")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("Configure an authenticated"))
        }
        assertArrayEquals(CharArray(4), pin)
    }

    /**
     * Checks that the SDK instances are closed when the backend fails before a reveal completes. Closing them
     * on every path means nothing they hold stays in memory after an error.
     */
    @Test
    fun `backend failure closes reveal instances`() = runTest {
        coEvery { backend.fetchPublicKey(any()) } throws IllegalStateException("offline")
        try {
            repository.revealCardDetails("PI-example")
        } catch (_: IllegalStateException) {
            // UI maps exceptions to neutral guidance.
        }
        try {
            repository.revealPin("PI-example")
        } catch (_: IllegalStateException) {
            // UI maps exceptions to neutral guidance.
        }
        verify(exactly = 1) { cardReveal.close() }
        verify(exactly = 1) { pinReveal.close() }
    }
}
