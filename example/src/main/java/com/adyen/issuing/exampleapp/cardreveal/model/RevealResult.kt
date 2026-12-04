package com.adyen.issuing.exampleapp.cardreveal.model

import java.io.Closeable

/**
 * UI-owned outcomes copied from SDK results, whose original arrays are closed in the repositories.
 *
 * [CardDetails] and [Pin] own their arrays, not borrowed references. Close them when replacing or
 * hiding a result. Closing zeroes those arrays but cannot erase any immutable String copies made
 * for display. Never put these values in saved state, storage, logs, analytics or crash reports.
 */
sealed interface RevealResult {
    /** Revealed card data. [close] wipes PAN and CVC; remove the result from UI state as well. */
    class CardDetails(val pan: CharArray, val cvc: CharArray, val month: String, val year: String) :
        RevealResult,
        Closeable {
        override fun close() {
            pan.fill('\u0000')
            cvc.fill('\u0000')
        }
    }

    /** Revealed PIN. [close] wipes the array; remove the result from UI state as well. */
    class Pin(val pin: CharArray) :
        RevealResult,
        Closeable {
        override fun close() {
            pin.fill('\u0000')
        }
    }

    /** The direct SDK backend confirmed that the PIN change completed. */
    data object PinChanged : RevealResult

    /** Sessions accepted the PIN change request; this does not confirm that the PIN is active. */
    data object PinChangeAccepted : RevealResult

    /** Stop operations and require a new authenticated session; do not bypass by switching variants. */
    data object SessionInvalidated : RevealResult

    /** Safe, user-facing text, not a raw backend response or a diagnostic containing payment data. */
    data class Error(val message: String) : RevealResult
}
