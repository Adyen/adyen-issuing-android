package com.adyen.issuing.exampleapp.cardreveal.sdk.backend

/**
 * Backend operations needed by the direct Card Reveal SDK example.
 *
 * Implement these as authenticated calls to your banking backend, which holds the Adyen API key
 * and authorizes the user and payment instrument for each operation. These method names and data
 * types are example application contracts, not SDK requirements. Treat encrypted payloads and
 * tokens as opaque, and exclude them from request/response logging.
 */
interface SdkBackend {
    /**
     * Retrieves an operation-specific public key through your backend using Adyen's `format=jwk`.
     *
     * @param purpose `panReveal`, `pinReveal` or `pinChange`, matching the operation being performed.
     * @return The base64-encoded `publicKey` field, not the full JSON response or decoded JWK.
     * The repository passes the UTF-8 bytes of this encoded value to the SDK.
     */
    suspend fun fetchPublicKey(purpose: String): String

    /**
     * Exchanges [encryptedKey] for the encrypted card-details response for [paymentInstrumentId].
     * Return the encrypted value expected by `CardReveal.decryptCardDetails`, without decoding it.
     */
    suspend fun revealCardDetails(paymentInstrumentId: String, encryptedKey: String): String

    /** Exchanges [encryptedKey] for the matching encrypted PIN block and token, without decoding them. */
    suspend fun revealPin(paymentInstrumentId: String, encryptedKey: String): EncryptedPin

    /**
     * Submits the encrypted PIN-change values produced together by `PinChange.encryptPin`.
     *
     * Return `true` only when your backend confirms completion, not merely HTTP request acceptance.
     * Return `false` for an unconfirmed outcome or throw on transport failure. The caller must check
     * backend status before retrying an uncertain change. Never send the plaintext PIN to this API.
     */
    suspend fun changePin(
        paymentInstrumentId: String,
        encryptedPinBlock: String,
        encryptedKey: String,
        token: String
    ): Boolean

    /** Matching opaque values from one PIN-reveal response; pass both unchanged to `PinReveal.getPin`. */
    class EncryptedPin(val encryptedPinBlock: String, val token: String)
}
