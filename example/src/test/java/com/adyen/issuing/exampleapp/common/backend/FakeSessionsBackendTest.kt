package com.adyen.issuing.exampleapp.common.backend

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The placeholder must fail honestly: adapting the example requires a real authenticated backend
 * for token issuance and revocation, not simulated credentials or a successful no-op.
 */
class FakeSessionsBackendTest {
    private val backend: SessionsBackend = FakeSessionsBackend()

    /**
     * Checks that the placeholder backend fails when asked for a session token. A fake token would hide that a
     * real authenticated backend is still needed.
     */
    @Test
    fun `token retrieval fails rather than returning a fake credential`() = runTest {
        try {
            backend.fetchToken(setOf("PI-example"))
            throw AssertionError("Expected unconfigured backend failure")
        } catch (error: IllegalStateException) {
            assertEquals(
                "Configure an authenticated Sessions backend to obtain a fresh session token",
                error.message
            )
        }
    }

    /**
     * Checks that the placeholder backend fails when asked to revoke a session. Pretending to succeed would
     * hide that a session flagged by tamper detection is still active on the server.
     */
    @Test
    fun `revocation fails rather than pretending the backend session was revoked`() = runTest {
        try {
            backend.invalidateSession()
            throw AssertionError("Expected unconfigured revocation failure")
        } catch (error: IllegalStateException) {
            assertEquals("Configure backend session revocation.", error.message)
        }
    }
}
