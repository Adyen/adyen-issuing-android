package com.adyen.issuing.exampleapp.cardreveal.sdk

import com.adyen.issuing.card.reveal.ExperimentalCardRevealApi
import com.adyen.issuing.card.reveal.cardreveal.CardReveal
import com.adyen.issuing.card.reveal.cardreveal.data.CardDetailsResult
import com.adyen.issuing.card.reveal.data.EncryptedKeyResult
import com.adyen.issuing.card.reveal.pinchange.PinChange
import com.adyen.issuing.card.reveal.pinchange.data.EncryptPinResult
import com.adyen.issuing.card.reveal.pinreveal.PinReveal
import com.adyen.issuing.card.reveal.pinreveal.data.PinResult
import com.adyen.issuing.exampleapp.cardreveal.CardRevealRepository
import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult
import com.adyen.issuing.exampleapp.cardreveal.sdk.backend.SdkBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/**
 * Demonstrates the direct SDK's manual cryptographic exchange with your authenticated [backend].
 *
 * Card and PIN reveal each create a closeable SDK instance, generate an encrypted key using an
 * operation-specific public key, then decrypt the matching backend response with that same
 * instance. Do not reuse an encrypted key with an unrelated response. Success arrays are copied
 * into UI-owned [RevealResult] objects before the original SDK results and instances are closed.
 *
 * PIN change encrypts a dedicated PIN array and sends only the encrypted block, encrypted key and
 * token to the backend. Local encryption is not a completed change: only backend confirmation
 * produces [RevealResult.PinChanged]. No automatic retry is performed.
 *
 * @param backend Your app's authenticated backend adapter, not a direct Adyen API client in the app.
 */
@OptIn(ExperimentalCardRevealApi::class)
class CardRevealSdkRepository(private val backend: SdkBackend) : CardRevealRepository {
    override val isSessionInvalidated = false

    override suspend fun revealCardDetails(paymentInstrumentId: String): RevealResult = CardReveal.create().use { sdk ->
        val key = sdk.generateEncryptedKey(backend.fetchPublicKey("panReveal").encodeToByteArray())
        if (key !is EncryptedKeyResult.Success) return RevealResult.Error("Could not encrypt the card reveal key")
        when (val result = sdk.decryptCardDetails(backend.revealCardDetails(paymentInstrumentId, key.encryptedKey))) {
            is CardDetailsResult.Success -> result.use {
                RevealResult.CardDetails(
                    it.cardDetails.pan.copyOf(),
                    it.cardDetails.cvc.copyOf(),
                    it.cardDetails.expiration.month,
                    it.cardDetails.expiration.year
                )
            }
            is CardDetailsResult.Failure -> RevealResult.Error("Could not decrypt card details")
        }
    }

    override suspend fun revealPin(paymentInstrumentId: String): RevealResult = PinReveal.create().use { sdk ->
        val key = sdk.generateEncryptedKey(backend.fetchPublicKey("pinReveal").encodeToByteArray())
        if (key !is EncryptedKeyResult.Success) return RevealResult.Error("Could not encrypt the PIN reveal key")
        val response = backend.revealPin(paymentInstrumentId, key.encryptedKey)
        when (val result = sdk.getPin(response.encryptedPinBlock, response.token)) {
            is PinResult.Success -> result.use { RevealResult.Pin(it.pin.copyOf()) }
            is PinResult.Failure -> RevealResult.Error("Could not decrypt the PIN")
        }
    }

    override suspend fun changePin(paymentInstrumentId: String, newPin: CharArray): RevealResult = try {
        val key = backend.fetchPublicKey("pinChange").encodeToByteArray()
        when (val result = PinChange.create().encryptPin(key, newPin)) {
            // Local encryption is not completion. Only the backend can confirm the change.
            is EncryptPinResult.Success -> try {
                if (backend.changePin(
                        paymentInstrumentId,
                        result.encryptedPinBlock,
                        result.encryptedKey,
                        result.token
                    )
                ) {
                    RevealResult.PinChanged
                } else {
                    RevealResult.Error("PIN change not completed. Check its status with your backend.")
                }
            } catch (e: Exception) {
                // A backend timeout throws CancellationException while this coroutine is still active.
                if (e is CancellationException && !currentCoroutineContext().isActive) throw e
                RevealResult.Error("PIN change outcome is unknown. Check its status with your backend before retrying.")
            }
            is EncryptPinResult.Failure.InvalidPin, is EncryptPinResult.Failure.UnallowedPin ->
                RevealResult.Error("Choose a different four-digit PIN")
            is EncryptPinResult.Failure -> RevealResult.Error("Could not encrypt the new PIN")
        }
    } finally {
        newPin.fill('\u0000')
    }
}
