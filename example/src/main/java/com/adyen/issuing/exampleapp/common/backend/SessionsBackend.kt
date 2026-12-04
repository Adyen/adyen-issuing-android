package com.adyen.issuing.exampleapp.common.backend

/**
 * Shared application contract for provisioning and Card Reveal Sessions credentials and revocation.
 *
 * Implement authenticated banking-backend calls, not Adyen API calls with credentials in the app.
 * Your backend must authorize the user and requested instruments before obtaining a token from Adyen.
 * Sharing this adapter does not share SDK session objects or cache tokens.
 */
interface SessionsBackend {
    /**
     * Obtains a fresh session token for [paymentInstrumentIds] on each provider invocation.
     *
     * This example's shared backend supports provisioning and all three Card Reveal operations:
     * - `Network Token: Create`
     * - `PaymentInstrument: Card Reveal`
     * - `PaymentInstrument: Pin Reveal`
     * - `PaymentInstrument: Pin Change`
     *
     * Configure token policy on your backend for the features your app supports and the user's
     * permissions. Production flows should request only the roles they need.
     * Never cache or log tokens, and keep the Adyen API key server-side.
     *
     * Return the raw token for wrapping in the calling SDK's `SessionToken`, or throw on retrieval
     * failure. Both SDKs retry provider exceptions up to twice; returned tokens that fail local
     * validation are not retried. Do not implement an unbounded retry loop in this adapter.
     */
    suspend fun fetchToken(paymentInstrumentIds: Set<String>): String

    /**
     * Revokes the authenticated user's backend session after a `TamperError` from either feature.
     *
     * Local SDK disposal is not revocation. Arrange reliable server-side handling even when the
     * device loses connectivity. The example keeps operations blocked on failure and displays
     * neutral sign-in guidance rather than exposing tamper details.
     */
    suspend fun invalidateSession()
}
