/*
 * Copyright (c) 2025 Adyen N.V.
 *
 * This file is open source and available under the MIT license. See the LICENSE file for more info.
 *
 * Created by davidw on 8/5/2024.
 */

package com.adyen.issuing.exampleapp.ui.main

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.adyen.issuing.exampleapp.cardreveal.CardRevealRepository
import com.adyen.issuing.exampleapp.common.IntegrationVariant
import com.adyen.issuing.exampleapp.common.ResumedActivityProvider
import com.adyen.issuing.exampleapp.provisioning.ProvisioningRepository
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import com.adyen.issuing.exampleapp.ui.cardreveal.CardRevealStateHolder
import com.adyen.issuing.exampleapp.ui.provisioning.ProvisioningStateHolder
import com.adyen.issuing.mobile.provisioning.client.data.CardAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates Wallet provisioning and Card Reveal for one card across Activity recreation.
 *
 * Each feature owns its state in [provisioning] and [cardReveal]. This ViewModel adds the rules
 * between them: one sensitive operation at a time, session invalidation from either feature blocks
 * both, and Google Wallet launches. The integration selector is for comparison only; a production
 * app normally uses one integration.
 */
class MainViewModel(
    paymentInstrumentId: String,
    provisioningSdkRepository: ProvisioningRepository,
    provisioningSessionsRepository: ProvisioningRepository,
    private val activityProvider: ResumedActivityProvider,
    cardRevealSdkRepository: CardRevealRepository,
    cardRevealSessionsRepository: CardRevealRepository,
    private val savedState: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    val provisioning = ProvisioningStateHolder(
        viewModelScope,
        paymentInstrumentId,
        provisioningSdkRepository,
        provisioningSessionsRepository
    )

    val cardReveal = CardRevealStateHolder(
        viewModelScope,
        paymentInstrumentId,
        cardRevealSdkRepository,
        cardRevealSessionsRepository
    )

    // Source of the most recent launch, used as the bounce flag for the next provisioning attempt.
    private var isBounceProvisioning: Boolean
        get() = savedState[LAUNCHED_FROM_WALLET] ?: false
        set(value) {
            savedState[LAUNCHED_FROM_WALLET] = value
        }

    /** True after a Google Wallet launch until the host shows the card screen and calls [onCardScreenShown]. */
    val showCardScreenRequested: StateFlow<Boolean> = savedState.getStateFlow(SHOW_CARD_SCREEN_REQUESTED, false)

    private val mutableIntegrationVariant = MutableStateFlow(IntegrationVariant.SESSIONS)
    val integrationVariant: StateFlow<IntegrationVariant> = mutableIntegrationVariant.asStateFlow()

    init {
        viewModelScope.launch {
            provisioning.state.collect { state ->
                if (state == CardState.SessionInvalidated) cardReveal.invalidateSession()
            }
        }
    }

    /**
     * Records a new launch of the host. Call from `onNewIntent`, and from `onCreate` only when there is
     * no saved state; use [onRecreated] when the Activity is recreated with the same intent.
     *
     * A Google Wallet launch clears revealed values and asks the host to show the card screen.
     * The launch source selects the flow, not authorization. Never trust intent extras as card data;
     * identify the card from your authenticated session.
     *
     * @param isBounceProvisioning True when Google Wallet started the app to add a card.
     */
    fun onLaunch(isBounceProvisioning: Boolean) {
        this.isBounceProvisioning = isBounceProvisioning
        savedState[SHOW_CARD_SCREEN_REQUESTED] = isBounceProvisioning
        if (isBounceProvisioning) {
            cardReveal.hide()
        }
    }

    /**
     * Keeps saved launch metadata on recreation, including an unconsumed card-screen request.
     * A redelivered intent is not a new launch. Fall back to it only when no launch metadata was saved.
     */
    fun onRecreated(isBounceProvisioning: Boolean) {
        if (!savedState.contains(LAUNCHED_FROM_WALLET)) onLaunch(isBounceProvisioning)
    }

    /** Marks the current Wallet launch's request to show the card screen as handled. */
    fun onCardScreenShown() {
        savedState[SHOW_CARD_SCREEN_REQUESTED] = false
    }

    /** Registers the current host and starts the first eligibility check once an Activity is resumed. */
    fun onHostResumed(activity: Activity) {
        activityProvider.onResume(activity)
        cardReveal.onResume()
        provisioning.loadOnce(mutableIntegrationVariant.value)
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
        if (variant == mutableIntegrationVariant.value || isBusy() || isSessionInvalidated()) return
        cardReveal.hide()
        mutableIntegrationVariant.value = variant
        provisioning.reload(variant)
    }

    fun retry() {
        if (isBusy() || isSessionInvalidated()) return
        provisioning.reload(mutableIntegrationVariant.value)
    }

    fun revealCardDetails() {
        if (!provisioning.isBusy && !isSessionInvalidated()) {
            cardReveal.revealCardDetails(mutableIntegrationVariant.value)
        }
    }

    fun revealPin() {
        if (!provisioning.isBusy && !isSessionInvalidated()) {
            cardReveal.revealPin(mutableIntegrationVariant.value)
        }
    }

    fun changePin() {
        if (!provisioning.isBusy && !isSessionInvalidated()) {
            cardReveal.changePin(mutableIntegrationVariant.value)
        }
    }

    /**
     * Starts provisioning with the latest launch source as the bounce flag. Clears revealed values first,
     * so none are left behind the Google Wallet screens.
     */
    fun provisionCard(cardDisplayName: String = "Adyen Business Card", cardAddress: CardAddress? = null) {
        if (cardReveal.isBusy || isSessionInvalidated() || !provisioning.canProvision) return
        cardReveal.hide()
        provisioning.provision(mutableIntegrationVariant.value, cardDisplayName, cardAddress, isBounceProvisioning)
    }

    override fun onCleared() {
        cardReveal.onPause()
        super.onCleared()
    }

    private fun isBusy() = provisioning.isBusy || cardReveal.isBusy

    private fun isSessionInvalidated() = provisioning.isSessionInvalidated || cardReveal.isSessionInvalidated

    private companion object {
        const val LAUNCHED_FROM_WALLET = "launchedFromWallet"
        const val SHOW_CARD_SCREEN_REQUESTED = "showCardScreenRequested"
    }
}
