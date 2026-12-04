package com.adyen.issuing.exampleapp.common.backend

/**
 * Non-functional placeholder shared by provisioning and Card Reveal Sessions.
 * Replace both methods with authenticated backend calls, including reliable revocation.
 * Neither method simulates success, and no live credentials or tokens are shipped with the example.
 */
class FakeSessionsBackend : SessionsBackend {
    override suspend fun fetchToken(paymentInstrumentIds: Set<String>): String =
        error("Configure an authenticated Sessions backend to obtain a fresh session token")

    override suspend fun invalidateSession(): Unit = error("Configure backend session revocation.")
}
