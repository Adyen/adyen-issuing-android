package com.adyen.issuing.exampleapp.provisioning.sessions

import android.app.Activity
import android.content.Context
import com.adyen.issuing.exampleapp.common.backend.SessionsBackend
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import com.adyen.issuing.mobile.provisioning.client.data.CardAddress
import com.adyen.issuing.mobile.provisioning.sessions.CardholderAddress
import com.adyen.issuing.mobile.provisioning.sessions.ProvisioningSession
import com.adyen.issuing.mobile.provisioning.sessions.ProvisioningSessionConfiguration
import com.adyen.issuing.mobile.provisioning.sessions.SessionEnvironment
import com.adyen.issuing.mobile.provisioning.sessions.SessionTokenProvider
import com.adyen.issuing.mobile.provisioning.sessions.results.ProvisionResult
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Demonstrates the Sessions adapter's integration safeguards. When adapting it, keep fresh-token
 * retrieval, instrument scoping and fail-closed invalidation; UI mappings are example-specific.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProvisioningSessionsRepositoryTest {
    private val context = mockk<Context>()
    private val activity = mockk<Activity>()
    private val backend = mockk<SessionsBackend>()
    private val session = mockk<ProvisioningSession>()
    private val configuration = slot<ProvisioningSessionConfiguration>()
    private val tokenProvider = slot<SessionTokenProvider>()
    private val address = CardAddress()
    private val certificate = byteArrayOf(1, 2, 3)
    private lateinit var repository: ProvisioningSessionsRepository

    @Before
    fun setUp() {
        mockkObject(ProvisioningSession.Companion)
        every {
            ProvisioningSession.create(eq(context), capture(configuration), any(), capture(tokenProvider))
        } returns ProvisioningSessionCreateResult.Success(session)
        coEvery { session.provisioningState("PI-example") } returns ProvisioningState.CanProvision
        coEvery { backend.invalidateSession() } returns Unit
        repository = ProvisioningSessionsRepository(context, certificate, backend, { activity })
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    /**
     * Checks that the Sessions adapter passes the bounce flag to the SDK when no address is given. If the
     * adapter dropped the flag, a Wallet-started attempt would be treated as a normal one.
     */
    @Test
    fun `bounce flag is forwarded with the optional address`() = runTest {
        repository.getCardState("PI-example")
        coEvery { session.provisionCard("PI-example", "Business Card", null, true) } returns
            ProvisionResult.Success("example-token-id")
        assertEquals(
            CardState.AddedToWallet,
            repository.provisionCard("PI-example", "Business Card", null, true)
        )
        coVerify(exactly = 1) { session.provisionCard("PI-example", "Business Card", null, true) }
    }

    /**
     * Checks that the session is created with the example's certificate, payment instrument and environment,
     * and that every token request reaches the backend. The SDK asks for a token whenever it needs one, so
     * caching a token in the adapter could hand it an expired credential.
     */
    @Test
    fun `creation uses current configuration and retrieves a fresh wrapped token each time`() = runTest {
        coEvery { backend.fetchToken(setOf("PI-example")) } returnsMany listOf("first", "second")

        assertEquals(CardState.NotAddedToWallet, repository.getCardState("PI-example"))
        assertArrayEquals(certificate, configuration.captured.appCertificate)
        assertEquals(setOf("PI-example"), configuration.captured.paymentInstrumentIds)
        assertEquals(SessionEnvironment.Test, configuration.captured.environment)
        assertNotNull(tokenProvider.captured.retrieveToken(setOf("PI-example")))
        assertNotNull(tokenProvider.captured.retrieveToken(setOf("PI-example")))
        coVerify(exactly = 2) { backend.fetchToken(setOf("PI-example")) }
    }

    /**
     * Checks how eligibility results map to the card states the screen shows. The Add to Google Wallet button
     * should appear only when the card can actually be added.
     */
    @Test
    fun `provisioned and unsupported states map to the matching UI state`() = runTest {
        coEvery { session.provisioningState("PI-example") } returns ProvisioningState.Provisioned
        assertEquals(CardState.AddedToWallet, repository.getCardState("PI-example"))
        coEvery { session.provisioningState("PI-example") } returns ProvisioningState.CannotProvision.WalletNotSupported
        assertEquals(CardState.NotSupported, repository.getCardState("PI-example"))
    }

    /**
     * Checks that backend error details are replaced by a neutral message. Raw backend text can reveal internal
     * details and is not meant for cardholders.
     */
    @Test
    fun `backend error text is not shown to the user`() = runTest {
        coEvery { session.provisioningState("PI-example") } returns
            ProvisioningState.CannotProvision.HttpError.Authentication(null, "private backend detail")
        val state = repository.getCardState("PI-example")
        assertTrue(state is CardState.Error)
        assertTrue(!(state as CardState.Error).message.orEmpty().contains("private backend detail"))
    }

    /**
     * Checks that a failed session refresh leaves no usable session behind. Falling back to an older session
     * would run provisioning with stale configuration or credentials.
     */
    @Test
    fun `failed creation discards the previous session`() = runTest {
        repository.getCardState("PI-example")
        every { ProvisioningSession.create(any(), any(), any(), any()) } returns
            ProvisioningSessionCreateResult.Failure.ApplicationCertificateError
        assertTrue(repository.getCardState("PI-example") is CardState.Error)
        assertTrue(repository.provisionCard("PI-example", "Business Card", address) is CardState.Error)
        coVerify(exactly = 0) { session.provisionCard(any(), any(), any(), any()) }
    }

    /**
     * Checks that provisioning is refused before an eligibility check, or for a card other than the one
     * checked. This keeps the adapter tied to the card it set up; your backend must still authorize the card.
     */
    @Test
    fun `provisioning requires the same initialized payment instrument`() = runTest {
        assertTrue(repository.provisionCard("PI-example", "Business Card", address) is CardState.Error)
        repository.getCardState("PI-example")
        assertTrue(repository.provisionCard("other", "Business Card", address) is CardState.Error)
        coVerify(exactly = 0) { session.provisionCard(any(), any(), any(), any()) }
    }

    /**
     * Checks how provisioning results map to card states. A card that is already provisioned counts as added,
     * and cancellation shows the Add button again so the user can retry.
     */
    @Test
    fun `provision success already provisioned and cancellation use current result types`() = runTest {
        repository.getCardState("PI-example")
        coEvery { session.provisionCard("PI-example", "Business Card", CardholderAddress(), false) } returnsMany listOf(
            ProvisionResult.Success("example-token-id"),
            ProvisionResult.Failure.AlreadyProvisioned,
            ProvisionResult.Failure.ProvisioningCancelled
        )
        assertEquals(CardState.AddedToWallet, repository.provisionCard("PI-example", "Business Card", address))
        assertEquals(CardState.AddedToWallet, repository.provisionCard("PI-example", "Business Card", address))
        assertEquals(CardState.NotAddedToWallet, repository.provisionCard("PI-example", "Business Card", address))
    }

    /**
     * Checks that a tamper result during the eligibility check revokes the backend session once and blocks
     * every later call. A session flagged by tamper detection must not be used again.
     */
    @Test
    fun `state tamper failure revokes backend session and prevents reuse`() = runTest {
        coEvery { session.provisioningState("PI-example") } returns ProvisioningState.CannotProvision.TamperError(1234)
        assertEquals(CardState.SessionInvalidated, repository.getCardState("PI-example"))
        assertEquals(CardState.SessionInvalidated, repository.getCardState("PI-example"))
        assertEquals(CardState.SessionInvalidated, repository.provisionCard("PI-example", "Business Card", address))
        coVerify(exactly = 1) { backend.invalidateSession() }
        coVerify(exactly = 1) { session.provisioningState(any()) }
        coVerify(exactly = 0) { session.provisionCard(any(), any(), any(), any()) }
    }

    /**
     * Checks that the session is marked invalid as soon as tamper is detected, while backend revocation is
     * still running. The app must block further use without waiting for a network call.
     */
    @Test
    fun `tamper failure reports invalidation before backend revocation completes`() = runTest {
        val revocation = CompletableDeferred<Unit>()
        coEvery { backend.invalidateSession() } coAnswers { revocation.await() }
        coEvery { session.provisioningState("PI-example") } returns ProvisioningState.CannotProvision.TamperError(1234)
        assertFalse(repository.isSessionInvalidated)
        val state = async { repository.getCardState("PI-example") }
        runCurrent()
        assertTrue(repository.isSessionInvalidated)
        assertTrue(repository.sessionInvalidation.value)
        revocation.complete(Unit)
        assertEquals(CardState.SessionInvalidated, state.await())
    }

    /**
     * Checks that backend revocation continues when the screen cancels its request. Leaving the screen must not
     * leave a tampered session active on the server.
     */
    @Test
    fun `tamper revocation survives cancellation of the UI request`() = runTest {
        val revocation = CompletableDeferred<Unit>()
        var revoked = false
        coEvery { backend.invalidateSession() } coAnswers {
            revocation.await()
            revoked = true
        }
        coEvery { session.provisioningState(any()) } returns ProvisioningState.CannotProvision.TamperError(1234)
        val request = async { repository.getCardState("PI-example") }
        runCurrent()

        request.cancel()
        runCurrent()
        assertTrue(repository.sessionInvalidation.value)
        assertFalse(request.isCompleted)
        assertFalse(revoked)
        assertEquals(CardState.SessionInvalidated, repository.provisionCard("PI-example", "Business Card", address))

        revocation.complete(Unit)
        request.join()
        assertTrue(revoked)
        coVerify(exactly = 1) { backend.invalidateSession() }
    }

    /**
     * Checks that the session stays blocked when backend revocation fails, for example while offline. A failed
     * revocation does not make the session safe to use again.
     */
    @Test
    fun `provision tamper failure remains blocked when backend revocation fails`() = runTest {
        repository.getCardState("PI-example")
        coEvery { session.provisionCard(any(), any(), any(), any()) } returns ProvisionResult.Failure.TamperError(1234)
        coEvery { backend.invalidateSession() } throws IllegalStateException("offline")
        assertEquals(CardState.SessionInvalidated, repository.provisionCard("PI-example", "Business Card", address))
        assertEquals(CardState.SessionInvalidated, repository.getCardState("PI-example"))
        coVerify(exactly = 1) { backend.invalidateSession() }
    }

    /**
     * Checks that coroutine cancellation is rethrown instead of being reported as an error. Cancellation means
     * the caller stopped waiting, for example because the screen closed, so no failure should be shown.
     */
    @Test
    fun `coroutine cancellation propagates`() = runTest {
        val cancellation = CancellationException("cancelled")
        coEvery { session.provisioningState(any()) } throws cancellation
        try {
            repository.getCardState("PI-example")
            throw AssertionError("Expected cancellation")
        } catch (caught: CancellationException) {
            assertSame(cancellation, caught)
        }
    }
}
