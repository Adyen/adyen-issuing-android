package com.adyen.issuing.exampleapp.provisioning

import com.adyen.issuing.exampleapp.provisioning.model.CardState
import com.adyen.issuing.mobile.provisioning.client.data.CardAddress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Example application contract for adding a payment instrument to Google Wallet.
 *
 * Call [getCardState] for the selected instrument before [provisionCard], and serialize provisioning
 * attempts. Both implementations resolve the current resumed Activity on demand. This interface is
 * application code, not an SDK requirement; backend authorization remains your responsibility.
 */
interface ProvisioningRepository {
    /**
     * True as soon as a tamper error has invalidated the session, even while backend revocation is still in progress.
     */
    val isSessionInvalidated: Boolean get() = false

    /** Emits invalidation before backend revocation completes; direct SDK mode has no session to invalidate. */
    val sessionInvalidation: Flow<Boolean> get() = emptyFlow()

    /** Initializes the integration for this instrument and checks whether it can be added to Wallet. */
    suspend fun getCardState(paymentInstrumentId: String): CardState

    /**
     * Starts Wallet provisioning after [getCardState] reports [CardState.NotAddedToWallet].
     *
     * @param cardDisplayName Card label shown in Wallet, not the cardholder's name.
     * @param cardAddress Optional cardholder address required by your provisioning flow.
     * @param isBounceProvisioned True when Google Wallet started this flow (bounce provisioning).
     * Passed unchanged to the SDK; it only applies when adding a card that is not yet in the wallet.
     */
    suspend fun provisionCard(
        paymentInstrumentId: String,
        cardDisplayName: String,
        cardAddress: CardAddress? = null,
        isBounceProvisioned: Boolean = false
    ): CardState
}
