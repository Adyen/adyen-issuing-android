package com.adyen.issuing.exampleapp.cardreveal.sdk.backend

/** Replace every method with a call to your authenticated backend. Never place an API key here. */
class FakeSdkBackend : SdkBackend {
    override suspend fun fetchPublicKey(purpose: String): String = notConfigured()
    override suspend fun revealCardDetails(paymentInstrumentId: String, encryptedKey: String): String = notConfigured()
    override suspend fun revealPin(paymentInstrumentId: String, encryptedKey: String): SdkBackend.EncryptedPin =
        notConfigured()
    override suspend fun changePin(
        paymentInstrumentId: String,
        encryptedPinBlock: String,
        encryptedKey: String,
        token: String
    ): Boolean = notConfigured()

    private fun notConfigured(): Nothing = error("Configure an authenticated Card Reveal SDK backend.")
}
