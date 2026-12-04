package com.adyen.issuing.exampleapp.ui.cardreveal

import com.adyen.issuing.exampleapp.cardreveal.CardRevealRepository
import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult
import com.adyen.issuing.exampleapp.common.IntegrationVariant
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Transient display state. [pinLength] exposes only the number of entered digits, never the PIN.
 * [result] can own sensitive arrays: do not save, serialize or log this state.
 */
data class CardRevealUiState(val result: RevealResult? = null, val busy: Boolean = false, val pinLength: Int = 0)

/**
 * Example ownership and lifecycle handling for sensitive card data and keypad PIN entry.
 *
 * Confine calls to the main thread and use a screen-owned scope such as `viewModelScope`.
 * Forward resume/pause events, call [hide] when leaving the screen or changing integration,
 * and clear state when its owner is destroyed. Only PIN length is published to the UI; digits
 * remain in a wipeable array and are handed to the repository in a dedicated copy.
 *
 * Hiding clears current values and suppresses late results without cancelling the backend request.
 * This matters for PIN changes that may already be submitted. Do not automatically retry after
 * an uncertain outcome. A stale reveal result is closed rather than displayed.
 *
 * Array zeroing limits retention but cannot erase immutable strings created by Compose for display.
 * Pair this cleanup with a secure window and exclusion from saved state, logs and telemetry.
 */
class CardRevealStateHolder(
    private val scope: CoroutineScope,
    private val paymentInstrumentId: String,
    private val sdkRepository: CardRevealRepository,
    private val sessionsRepository: CardRevealRepository
) {
    private val mutableState = MutableStateFlow(CardRevealUiState())
    val state = mutableState.asStateFlow()
    private val pin = CharArray(4)
    private var pinLength = 0
    private var resumed = false
    private var sessionInvalidated = false
    private var job: Job? = null

    // Incremented by hide() so a result that arrives after hiding or backgrounding is wiped, not shown.
    private var generation = 0

    val isBusy: Boolean get() = job?.isActive == true
    val isSessionInvalidated: Boolean get() = sessionInvalidated || sessionsRepository.isSessionInvalidated

    fun onResume() {
        resumed = true
    }

    fun onPause() {
        resumed = false
        hide()
    }

    /** Blocks entry and reveal actions and wipes current or late results after another card feature detects tamper. */
    fun invalidateSession() {
        sessionInvalidated = true
        hide()
    }

    /**
     * Wipes revealed arrays and PIN entry, and prevents the current request from publishing a late result.
     * Requests are not cancelled: a PIN change may already have reached the backend.
     */
    fun hide() {
        generation++
        (mutableState.value.result as? Closeable)?.close()
        pin.fill('\u0000')
        pinLength = 0
        mutableState.value = CardRevealUiState(busy = isBusy)
    }

    fun enterDigit(digit: Char) {
        if (!canStart() || digit !in '0'..'9' || pinLength == pin.size) return
        pin[pinLength++] = digit
        mutableState.value = mutableState.value.copy(pinLength = pinLength)
    }

    fun deleteDigit() {
        if (isBusy || pinLength == 0) return
        pin[--pinLength] = '\u0000'
        mutableState.value = mutableState.value.copy(pinLength = pinLength)
    }

    fun revealCardDetails(variant: IntegrationVariant) = start(variant) { it.revealCardDetails(paymentInstrumentId) }

    fun revealPin(variant: IntegrationVariant) = start(variant) { it.revealPin(paymentInstrumentId) }

    /**
     * Submits a dedicated copy only after four digits have been entered; entry is cleared immediately.
     * The repository owns and wipes the copy, with additional cleanup here on every exit path.
     */
    fun changePin(variant: IntegrationVariant) {
        if (!canStart() || pinLength != pin.size) return
        val newPin = pin.copyOf()
        start(variant) {
            try {
                it.changePin(paymentInstrumentId, newPin)
            } finally {
                newPin.fill('\u0000')
            }
        }
    }

    private fun canStart() = resumed && !isBusy && !isSessionInvalidated

    private fun start(variant: IntegrationVariant, operation: suspend (CardRevealRepository) -> RevealResult) {
        if (!canStart()) return
        hide()
        val requestGeneration = generation
        mutableState.value = CardRevealUiState(busy = true)
        job = scope.launch {
            val result = try {
                operation(if (variant == IntegrationVariant.SDK) sdkRepository else sessionsRepository)
            } catch (e: CancellationException) {
                mutableState.value = mutableState.value.copy(busy = false)
                throw e
            } catch (_: Exception) {
                RevealResult.Error("Configure your authenticated Card Reveal backend or check your integration.")
            }
            if (requestGeneration == generation) {
                mutableState.value = CardRevealUiState(result = result)
            } else {
                (result as? Closeable)?.close()
                mutableState.value = mutableState.value.copy(busy = false)
            }
        }
    }
}
