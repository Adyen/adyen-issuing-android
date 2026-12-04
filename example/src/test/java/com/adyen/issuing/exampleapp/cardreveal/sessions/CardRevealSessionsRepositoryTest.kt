package com.adyen.issuing.exampleapp.cardreveal.sessions

import android.content.Context
import com.adyen.issuing.card.reveal.ExperimentalCardRevealApi
import com.adyen.issuing.card.reveal.sessions.CardSession
import com.adyen.issuing.card.reveal.sessions.CardSessionConfiguration
import com.adyen.issuing.card.reveal.sessions.SessionEnvironment
import com.adyen.issuing.card.reveal.sessions.SessionTokenProvider
import com.adyen.issuing.card.reveal.sessions.results.CardSessionCreateResult
import com.adyen.issuing.card.reveal.sessions.results.ChangePinResult
import com.adyen.issuing.card.reveal.sessions.results.RevealCardDetailsResult
import com.adyen.issuing.card.reveal.sessions.results.RevealPinResult
import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult
import com.adyen.issuing.exampleapp.common.backend.SessionsBackend
import com.adyen.issuing.exampleapp.provisioning.sessions.ProvisioningSessionsRepository
import com.adyen.issuing.mobile.provisioning.sessions.ProvisioningSession
import com.adyen.issuing.mobile.provisioning.sessions.SessionTokenProvider as ProvisioningTokenProvider
import com.adyen.issuing.mobile.provisioning.sessions.results.ProvisioningSessionCreateResult
import com.adyen.issuing.mobile.provisioning.sessions.results.ProvisioningState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalCardRevealApi::class)
class CardRevealSessionsRepositoryTest {
    private val context = mockk<Context>()
    private val backend = mockk<SessionsBackend>()
    private val session = mockk<CardSession>()
    private val configuration = slot<CardSessionConfiguration>()
    private val provider = slot<SessionTokenProvider>()
    private lateinit var repository: CardRevealSessionsRepository

    @Before
    fun setUp() {
        mockkObject(CardSession.Companion)
        every { CardSession.create(eq(context), capture(configuration), capture(provider)) } returns
            CardSessionCreateResult.Success(session)
        coEvery { backend.invalidateSession() } returns Unit
        repository = CardRevealSessionsRepository(context, byteArrayOf(1, 2), backend)
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun `creation uses Test scoped IDs DER bytes and a fresh token provider`() = runTest {
        coEvery { session.revealPin(any()) } returns RevealPinResult.Failure.SessionTokenRetrievalFailed(null)
        coEvery { backend.fetchToken(any()) } returnsMany listOf("first", "second")
        repository.revealPin("PI-example")
        assertEquals(SessionEnvironment.Test, configuration.captured.environment)
        assertEquals(setOf("PI-example"), configuration.captured.paymentInstrumentIds)
        assertArrayEquals(byteArrayOf(1, 2), configuration.captured.appCertificate)
        provider.captured.retrieveToken(setOf("PI-example"))
        provider.captured.retrieveToken(setOf("PI-example"))
        coVerify(exactly = 2) { backend.fetchToken(setOf("PI-example")) }
    }

    @Test
    fun `provisioning and card reveal share the backend but fetch tokens independently`() = runTest {
        mockkObject(ProvisioningSession.Companion)
        val provisioningSession = mockk<ProvisioningSession>()
        val provisioningProvider = slot<ProvisioningTokenProvider>()
        every { ProvisioningSession.create(eq(context), any(), any(), capture(provisioningProvider)) } returns
            ProvisioningSessionCreateResult.Success(provisioningSession)
        coEvery { provisioningSession.provisioningState(any()) } returns ProvisioningState.CanProvision
        coEvery { session.revealPin(any()) } returns RevealPinResult.Failure.SessionTokenRetrievalFailed(null)
        coEvery { backend.fetchToken(setOf("PI-example")) } returnsMany
            listOf("provisioning-first", "reveal-first", "provisioning-second", "reveal-second")
        val provisioningRepository = ProvisioningSessionsRepository(
            context,
            byteArrayOf(1, 2),
            backend,
            { error("No Activity needed for this test") }
        )

        provisioningRepository.getCardState("PI-example")
        repository.revealPin("PI-example")
        provisioningProvider.captured.retrieveToken(setOf("PI-example"))
        provider.captured.retrieveToken(setOf("PI-example"))
        provisioningProvider.captured.retrieveToken(setOf("PI-example"))
        provider.captured.retrieveToken(setOf("PI-example"))

        coVerify(exactly = 4) { backend.fetchToken(setOf("PI-example")) }
    }

    @Test
    fun `reveal results are copied and original SDK arrays are wiped`() = runTest {
        val card = RevealCardDetailsResult.Success("12345678".toCharArray(), "123".toCharArray(), "03", "2030")
        val pin = RevealPinResult.Success("1234".toCharArray())
        coEvery { session.revealCardDetails(any()) } returns card
        coEvery { session.revealPin(any()) } returns pin
        val details = repository.revealCardDetails("PI-example") as RevealResult.CardDetails
        val revealedPin = repository.revealPin("PI-example") as RevealResult.Pin
        assertArrayEquals("12345678".toCharArray(), details.pan)
        assertArrayEquals("1234".toCharArray(), revealedPin.pin)
        assertArrayEquals(CharArray(8), card.pan)
        assertArrayEquals(CharArray(3), card.cvc)
        assertArrayEquals(CharArray(4), pin.pin)
        details.close()
        revealedPin.close()
    }

    @Test
    fun `PIN success means accepted and every exit clears the input`() = runTest {
        coEvery { session.changePin(any(), any()) } returns ChangePinResult.Success
        val pin = "1234".toCharArray()
        assertEquals(RevealResult.PinChangeAccepted, repository.changePin("PI-example", pin))
        assertArrayEquals(CharArray(4), pin)
        coEvery { session.changePin(any(), any()) } throws CancellationException()
        val cancelledPin = "1234".toCharArray()
        try {
            repository.changePin("PI-example", cancelledPin)
        } catch (_: CancellationException) {
            // Cancellation propagates, not a user-visible error.
        }
        assertArrayEquals(CharArray(4), cancelledPin)
    }

    @Test
    fun `all operations invalidate on tamper and remain blocked when revocation fails`() = runTest {
        coEvery { session.revealCardDetails(any()) } returns RevealCardDetailsResult.Failure.TamperError(1234)
        coEvery { session.revealPin(any()) } returns RevealPinResult.Failure.TamperError(1234)
        coEvery { session.changePin(any(), any()) } returns ChangePinResult.Failure.TamperError(1234)
        coEvery { backend.invalidateSession() } throws IllegalStateException("offline")
        val operations: List<suspend (CardRevealSessionsRepository) -> RevealResult> = listOf(
            { it.revealCardDetails("PI-example") },
            { it.revealPin("PI-example") },
            { it.changePin("PI-example", "1234".toCharArray()) }
        )
        operations.forEach { operation ->
            val current = CardRevealSessionsRepository(context, byteArrayOf(1, 2), backend)
            assertEquals(RevealResult.SessionInvalidated, operation(current))
            assertTrue(current.isSessionInvalidated)
            assertEquals(RevealResult.SessionInvalidated, current.revealPin("PI-example"))
        }
        coVerify(exactly = 3) { backend.invalidateSession() }
    }

    @Test
    fun `revocation continues after cancellation and blocks operations immediately`() = runTest {
        val revoked = CompletableDeferred<Unit>()
        coEvery { session.revealPin(any()) } returns RevealPinResult.Failure.TamperError(1234)
        coEvery { backend.invalidateSession() } coAnswers { revoked.await() }
        val request = async { repository.revealPin("PI-example") }
        runCurrent()
        assertTrue(repository.isSessionInvalidated)
        request.cancel()
        assertEquals(RevealResult.SessionInvalidated, repository.revealCardDetails("PI-example"))
        revoked.complete(Unit)
        request.join()
        coVerify(exactly = 1) { backend.invalidateSession() }
    }

    @Test
    fun `failed creation permits retry and clears a PIN even without a session`() = runTest {
        every { CardSession.create(any(), any(), any()) } returns
            CardSessionCreateResult.Failure.ApplicationCertificateError
        val pin = "1234".toCharArray()
        assertTrue(repository.changePin("PI-example", pin) is RevealResult.Error)
        assertArrayEquals(CharArray(4), pin)
        every { CardSession.create(any(), any(), any()) } returns CardSessionCreateResult.Success(session)
        coEvery { session.revealPin(any()) } returns RevealPinResult.Success("1234".toCharArray())
        (repository.revealPin("PI-example") as RevealResult.Pin).close()
    }
}
