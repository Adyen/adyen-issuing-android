/*
 * Copyright (c) 2025 Adyen N.V.
 *
 * This file is open source and available under the MIT license. See the LICENSE file for more info.
 *
 * Created by davidw on 8/5/2024.
 */

package com.adyen.issuing.exampleapp.ui.main

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.adyen.issuing.exampleapp.cardreveal.CardRevealRepository
import com.adyen.issuing.exampleapp.common.IntegrationVariant
import com.adyen.issuing.exampleapp.common.ResumedActivityProvider
import com.adyen.issuing.exampleapp.provisioning.ProvisioningRepository
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import com.adyen.issuing.exampleapp.ui.cardreveal.CardRevealStateHolder
import com.adyen.issuing.mobile.provisioning.client.data.CardAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates Wallet provisioning and Card Reveal for one card across Activity recreation.
 *
 * Sessions is selected by default; the example selector switches both feature groups together.
 * Your production app normally chooses one integration rather than exposing this comparison UI.
 * Backend adapters, repositories and this ViewModel are illustrative, not prescribed architecture.
 *
 * Forward host resume/pause events so provisioning resolves a live Activity and revealed values
 * are cleared when the screen loses visibility. Operations are serialized to avoid repeated taps
 * or switching integrations mid-request. Session invalidation blocks both feature groups.
 * Reauthentication should create fresh screen/session state.
 */
class MainViewModel(
    private val paymentInstrumentId: String,
    private val provisioningSdkRepository: ProvisioningRepository,
    private val provisioningSessionsRepository: ProvisioningRepository,
    private val activityProvider: ResumedActivityProvider,
    cardRevealSdkRepository: CardRevealRepository,
    cardRevealSessionsRepository: CardRevealRepository
) : ViewModel() {

    val cardReveal = CardRevealStateHolder(
        viewModelScope,
        paymentInstrumentId,
        cardRevealSdkRepository,
        cardRevealSessionsRepository
    )
    private var fetchJob: Job? = null
    private var provisionJob: Job? = null

    private val mutableCardState = MutableStateFlow<CardState>(CardState.Loading)
    val cardState: StateFlow<CardState> = mutableCardState.asStateFlow()

    private val mutableIntegrationVariant = MutableStateFlow(IntegrationVariant.SESSIONS)
    val integrationVariant: StateFlow<IntegrationVariant> = mutableIntegrationVariant.asStateFlow()

    init {
        viewModelScope.launch {
            provisioningSessionsRepository.sessionInvalidation.collect { invalidated ->
                if (invalidated) {
                    cardReveal.invalidateSession()
                    mutableCardState.value = CardState.SessionInvalidated
                }
            }
        }
    }

    /** Registers the current host and starts the first eligibility check once an Activity is resumed. */
    fun onHostResumed(activity: Activity) {
        activityProvider.onResume(activity)
        cardReveal.onResume()
        if (fetchJob == null) fetchState()
    }

    /** Releases this host and wipes revealed data and PIN entry, including when pausing for rotation. */
    fun onHostPaused(activity: Activity) {
        activityProvider.onPause(activity)
        cardReveal.onPause()
    }

    /**
     * Selects the integration for both provisioning and Card Reveal, clears sensitive UI and
     * reloads Wallet eligibility. Ignored during provisioning, Card Reveal or session invalidation.
     */
    fun onIntegrationVariantSelected(variant: IntegrationVariant) {
        if (
            variant == mutableIntegrationVariant.value ||
            provisionJob?.isActive == true ||
            cardReveal.isBusy ||
            isSessionInvalidated()
        ) {
            return
        }
        cardReveal.hide()
        mutableIntegrationVariant.value = variant
        mutableCardState.value = CardState.Loading
        fetchState()
    }

    fun retry() {
        if (provisionJob?.isActive == true || cardReveal.isBusy || isSessionInvalidated()) return
        mutableCardState.value = CardState.Loading
        fetchState()
    }

    // The repository flag is set before backend revocation finishes, while the card state is still Loading.
    // Checking it stops a variant switch from cancelling the fetch before SessionInvalidated is published.
    private fun isSessionInvalidated() = mutableCardState.value == CardState.SessionInvalidated ||
        provisioningSessionsRepository.isSessionInvalidated ||
        cardReveal.isSessionInvalidated

    fun revealCardDetails() {
        if (provisionJob?.isActive != true && !isSessionInvalidated()) {
            cardReveal.revealCardDetails(mutableIntegrationVariant.value)
        }
    }

    fun revealPin() {
        if (provisionJob?.isActive != true && !isSessionInvalidated()) {
            cardReveal.revealPin(mutableIntegrationVariant.value)
        }
    }

    fun changePin() {
        if (provisionJob?.isActive != true && !isSessionInvalidated()) {
            cardReveal.changePin(mutableIntegrationVariant.value)
        }
    }

    override fun onCleared() {
        cardReveal.onPause()
        super.onCleared()
    }

    /**
     * Initializes the selected provisioning integration and loads Wallet eligibility.
     * Direct SDK mode fetches activation data; Sessions mode creates a scoped session.
     */
    private fun fetchState() {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            try {
                val cardState = when (mutableIntegrationVariant.value) {
                    IntegrationVariant.SDK -> provisioningSdkRepository.getCardState(paymentInstrumentId)
                    IntegrationVariant.SESSIONS -> provisioningSessionsRepository.getCardState(
                        paymentInstrumentId
                    )
                }
                if (cardState == CardState.SessionInvalidated) cardReveal.invalidateSession()
                mutableCardState.emit(cardState)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableCardState.emit(CardState.Error("Could not check the card state"))
            }
        }
    }

    /**
     * Starts provisioning only when the selected integration reports the card eligible.
     *
     * This will fail in this example app due to the lack of live backend data which is needed to
     * construct valid Opaque Payment Card data.
     *
     * @param cardDisplayName Card label shown in Wallet, not the cardholder's name.
     * @param cardAddress Optional cardholder address required by your provisioning flow.
     */
    fun provisionCard(cardDisplayName: String = "Adyen Business Card", cardAddress: CardAddress? = null) {
        if (
            provisionJob?.isActive == true ||
            cardReveal.isBusy ||
            mutableCardState.value != CardState.NotAddedToWallet ||
            isSessionInvalidated()
        ) {
            return
        }
        cardReveal.hide()
        mutableCardState.value = CardState.Provisioning
        provisionJob = viewModelScope.launch {
            try {
                val state = when (mutableIntegrationVariant.value) {
                    IntegrationVariant.SDK -> provisioningSdkRepository.provisionCard(
                        paymentInstrumentId,
                        cardDisplayName,
                        cardAddress
                    )

                    IntegrationVariant.SESSIONS -> provisioningSessionsRepository.provisionCard(
                        paymentInstrumentId,
                        cardDisplayName,
                        cardAddress
                    )
                }
                mutableCardState.emit(state)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableCardState.emit(CardState.Error("Could not provision the card"))
            }
        }
    }
}
