package com.adyen.issuing.exampleapp.ui.provisioning

import com.adyen.issuing.exampleapp.common.IntegrationVariant
import com.adyen.issuing.exampleapp.provisioning.ProvisioningRepository
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import com.adyen.issuing.mobile.provisioning.client.data.CardAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Example ownership of Wallet eligibility and provisioning for one card.
 *
 * Confine calls to the main thread and use a screen-owned scope such as `viewModelScope`. Load
 * eligibility only once an Activity is resumed, because the SDKs resolve the host on demand.
 * One provisioning attempt runs at a time, and a Sessions tamper result blocks further operations
 * until reauthentication creates fresh state.
 */
class ProvisioningStateHolder(
    private val scope: CoroutineScope,
    private val paymentInstrumentId: String,
    private val sdkRepository: ProvisioningRepository,
    private val sessionsRepository: ProvisioningRepository
) {
    private val mutableState = MutableStateFlow<CardState>(CardState.Loading)
    val state: StateFlow<CardState> = mutableState.asStateFlow()
    private var fetchJob: Job? = null
    private var provisionJob: Job? = null

    val isBusy: Boolean get() = provisionJob?.isActive == true

    // The repository flag is set before backend revocation finishes, while the state is still Loading.
    // Checking it stops a reload from cancelling the check before SessionInvalidated is published.
    val isSessionInvalidated: Boolean
        get() = mutableState.value == CardState.SessionInvalidated || sessionsRepository.isSessionInvalidated

    /** True when [provision] would start an attempt. */
    val canProvision: Boolean
        get() = !isBusy && mutableState.value == CardState.NotAddedToWallet && !isSessionInvalidated

    init {
        scope.launch {
            sessionsRepository.sessionInvalidation.collect { invalidated ->
                if (invalidated) mutableState.value = CardState.SessionInvalidated
            }
        }
    }

    /** Starts the first eligibility check. Later calls are ignored, so rotation does not repeat it. */
    fun loadOnce(variant: IntegrationVariant) {
        if (fetchJob == null) fetch(variant)
    }

    /** Reloads eligibility after a retry or integration switch. Ignored while provisioning or invalidated. */
    fun reload(variant: IntegrationVariant) {
        if (isBusy || isSessionInvalidated) return
        mutableState.value = CardState.Loading
        fetch(variant)
    }

    /**
     * Starts provisioning when the card is eligible. Fails in this example because the fake backends
     * supply no real card data.
     *
     * @param cardDisplayName Card label shown in Wallet, not the cardholder's name.
     * @param cardAddress Optional cardholder address required by your provisioning flow.
     * @param isBounceProvisioned True when Google Wallet started this attempt. Capture it before calling,
     * so a later launch cannot change it. Resuming an inactive token ignores it.
     */
    fun provision(
        variant: IntegrationVariant,
        cardDisplayName: String,
        cardAddress: CardAddress?,
        isBounceProvisioned: Boolean
    ) {
        if (!canProvision) return
        mutableState.value = CardState.Provisioning
        provisionJob = scope.launch {
            mutableState.value = try {
                repository(variant).provisionCard(
                    paymentInstrumentId,
                    cardDisplayName,
                    cardAddress,
                    isBounceProvisioned
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                CardState.Error("Could not provision the card")
            }
        }
    }

    private fun repository(variant: IntegrationVariant) =
        if (variant == IntegrationVariant.SDK) sdkRepository else sessionsRepository

    private fun fetch(variant: IntegrationVariant) {
        fetchJob?.cancel()
        fetchJob = scope.launch {
            mutableState.value = try {
                repository(variant).getCardState(paymentInstrumentId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                CardState.Error("Could not check the card state")
            }
        }
    }
}
