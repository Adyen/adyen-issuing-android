package com.adyen.issuing.exampleapp.common.backend

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeSessionsBackendTest {
    private val backend: SessionsBackend = FakeSessionsBackend()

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
