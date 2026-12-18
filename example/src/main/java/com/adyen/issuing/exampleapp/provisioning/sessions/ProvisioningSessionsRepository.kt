package com.adyen.issuing.exampleapp.provisioning.sessions

import android.app.Activity
import android.content.Context
import com.adyen.issuing.exampleapp.common.backend.SessionsBackend
import com.adyen.issuing.exampleapp.provisioning.ProvisioningRepository
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import com.adyen.issuing.mobile.provisioning.client.data.CardAddress
import com.adyen.issuing.mobile.provisioning.sessions.CardholderAddress
import com.adyen.issuing.mobile.provisioning.sessions.ProvisioningSession
import com.adyen.issuing.mobile.provisioning.sessions.ProvisioningSessionConfiguration
import com.adyen.issuing.mobile.provisioning.sessions.SessionEnvironment
import com.adyen.issuing.mobile.provisioning.sessions.SessionToken
import com.adyen.issuing.mobile.provisioning.sessions.results.ProvisionResult
import com.adyen.issuing.mobile.provisioning.sessions.results.ProvisioningSessionCreateResult
import com.adyen.issuing.mobile.provisioning.sessions.results.ProvisioningState
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Demonstrates Sessions-based provisioning without a per-step OPC backend callback.
 *
 * [getCardState] creates a [ProvisioningSession] scoped to one payment instrument and checks Wallet
 * eligibility. [provisionCard] reuses that session for the same instrument. The token provider
 * obtains a fresh token on every invocation; caching the SDK session is not caching its tokens.
 *
 * A `TamperError` blocks further operations and requests revocation of the user's backend session.
 * Keep operations blocked if revocation fails and arrange reliable revocation on your backend.
 * After reauthentication, create fresh application state rather than resetting the blocked flag.
 *
 * @param applicationContext Application context, not an Activity.
 * @param applicationCertificateBytes DER-encoded application certificate issued by Adyen for your app.
 * @param sessionsBackend Your authenticated token and revocation adapter.
 * @param activityProvider Resolves the currently resumed Activity without retaining a destroyed host.
 * @param environment Must match the backend session host; select Live explicitly for production.
 */
class ProvisioningSessionsRepository(
    private val applicationContext: Context,
    private val applicationCertificateBytes: ByteArray,
    private val sessionsBackend: SessionsBackend,
    private val activityProvider: () -> Activity,
    private val environment: SessionEnvironment = SessionEnvironment.Test
) : ProvisioningRepository {
    private var cardProvisioningSession: ProvisioningSession? = null
    private var cachedPaymentInstrumentId: String? = null
    private val mutableSessionInvalidation = MutableStateFlow(false)
    override val sessionInvalidation = mutableSessionInvalidation.asStateFlow()
    override val isSessionInvalidated: Boolean get() = mutableSessionInvalidation.value

    override suspend fun getCardState(paymentInstrumentId: String): CardState {
        if (isSessionInvalidated) return CardState.SessionInvalidated
        cardProvisioningSession = null
        cachedPaymentInstrumentId = null
        val creationResult = ProvisioningSession.create(
            context = applicationContext,
            configuration = ProvisioningSessionConfiguration(
                appCertificate = applicationCertificateBytes,
                paymentInstrumentIds = setOf(paymentInstrumentId),
                environment = environment
            ),
            activityProvider = activityProvider,
            tokenProvider = { paymentInstrumentIds ->
                // Do not cache tokens. The SDK calls this provider whenever it needs a fresh one.
                SessionToken(sessionsBackend.fetchToken(paymentInstrumentIds))
            }
        )
        val session = when (creationResult) {
            is ProvisioningSessionCreateResult.Success -> creationResult.session
            is ProvisioningSessionCreateResult.Failure.ApplicationCertificateError ->
                return CardState.Error("Invalid application certificate")
            is ProvisioningSessionCreateResult.Failure -> return CardState.Error("Could not create session")
        }
        cardProvisioningSession = session
        cachedPaymentInstrumentId = paymentInstrumentId
        return when (session.provisioningState(paymentInstrumentId)) {
            ProvisioningState.CanProvision -> CardState.NotAddedToWallet
            ProvisioningState.Provisioned -> CardState.AddedToWallet
            ProvisioningState.CannotProvision.WalletNotSupported -> CardState.NotSupported
            is ProvisioningState.CannotProvision.TamperError -> invalidateSession()
            is ProvisioningState.CannotProvision.SessionTokenRetrievalFailed ->
                CardState.Error("Could not retrieve a session token. Configure your Sessions backend.")
            is ProvisioningState.CannotProvision ->
                CardState.Error("Could not check provisioning state. Check your integration or contact support.")
        }
    }

    override suspend fun provisionCard(
        paymentInstrumentId: String,
        cardDisplayName: String,
        cardAddress: CardAddress?,
        isBounceProvisioned: Boolean
    ): CardState {
        if (isSessionInvalidated) return CardState.SessionInvalidated
        val session = cardProvisioningSession
        if (session == null || cachedPaymentInstrumentId != paymentInstrumentId) {
            return CardState.Error("Call getCardState for this payment instrument before provisioning")
        }
        return when (
            session.provisionCard(
                paymentInstrumentId = paymentInstrumentId,
                cardDisplayName = cardDisplayName,
                isBounceProvisioned = isBounceProvisioned,
                cardholderAddress = cardAddress?.let {
                    CardholderAddress(
                        addressLine1 = it.addressLine1,
                        addressLine2 = it.addressLine2,
                        locality = it.locality,
                        administrativeArea = it.administrativeArea,
                        countryCode = it.countryCode,
                        postalCode = it.postalCode,
                        phoneNumber = it.phoneNumber,
                        cardholderName = it.cardholderName
                    )
                }
            )
        ) {
            is ProvisionResult.Success, ProvisionResult.Failure.AlreadyProvisioned -> CardState.AddedToWallet
            ProvisionResult.Failure.ProvisioningCancelled -> CardState.NotAddedToWallet
            ProvisionResult.Failure.ProvisioningAlreadyInProgress ->
                CardState.Error(
                    "Another provisioning or wallet-creation operation is in progress. Wait for it to finish."
                )
            is ProvisionResult.Failure.TamperError -> invalidateSession()
            is ProvisionResult.Failure ->
                CardState.Error("Could not provision the card. Check your integration or contact support.")
        }
    }

    private suspend fun invalidateSession(): CardState {
        mutableSessionInvalidation.value = true
        cardProvisioningSession = null
        cachedPaymentInstrumentId = null
        // UI cleanup must not cancel backend revocation after a detected threat.
        withContext(NonCancellable) {
            try {
                sessionsBackend.invalidateSession()
            } catch (_: Exception) {
                // Remain blocked even if revocation fails. Production backends must arrange reliable revocation.
            }
        }
        return CardState.SessionInvalidated
    }
}
