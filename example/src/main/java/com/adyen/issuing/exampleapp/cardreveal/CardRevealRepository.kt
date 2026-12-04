package com.adyen.issuing.exampleapp.cardreveal

import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult

/**
 * Example application contract shared by the direct Card Reveal SDK and Sessions integrations.
 *
 * Call operations sequentially for the authenticated user's payment instrument. The UI layer
 * handles backend exceptions and propagates coroutine cancellation. This interface is not an
 * SDK type; your app can use its own repository structure.
 *
 * The caller owns successful reveal results and must close them after display or when the screen
 * is hidden. Never log or persist their contents. A failed or cancelled PIN change can have an
 * uncertain backend outcome; check its status instead of automatically submitting it again.
 */
interface CardRevealRepository {
    /** Blocks further Sessions operations after tamper detection, even while revocation is pending. */
    val isSessionInvalidated: Boolean

    /** Reveals PAN, CVC and expiry; the caller must close a returned [RevealResult.CardDetails]. */
    suspend fun revealCardDetails(paymentInstrumentId: String): RevealResult

    /** Reveals the existing PIN; the caller must close a returned [RevealResult.Pin]. */
    suspend fun revealPin(paymentInstrumentId: String): RevealResult

    /**
     * Takes ownership of [newPin] and clears it on every exit path, including failure or cancellation.
     *
     * Pass a dedicated array that the caller will not reuse. [RevealResult.PinChanged] means the
     * direct backend confirmed completion; [RevealResult.PinChangeAccepted] means Sessions accepted
     * the request, not that the new PIN is already active.
     */
    suspend fun changePin(paymentInstrumentId: String, newPin: CharArray): RevealResult
}
