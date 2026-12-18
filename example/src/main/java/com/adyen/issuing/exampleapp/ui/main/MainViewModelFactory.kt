/*
 * Copyright (c) 2025 Adyen N.V.
 *
 * This file is open source and available under the MIT license. See the LICENSE file for more info.
 *
 * Created by davidw on 8/5/2024.
 */

package com.adyen.issuing.exampleapp.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import com.adyen.issuing.card.reveal.ExperimentalCardRevealApi
import com.adyen.issuing.exampleapp.AppContainer
import com.adyen.issuing.exampleapp.cardreveal.sdk.CardRevealSdkRepository
import com.adyen.issuing.exampleapp.cardreveal.sessions.CardRevealSessionsRepository
import com.adyen.issuing.exampleapp.common.ResumedActivityProvider
import com.adyen.issuing.exampleapp.provisioning.sdk.ProvisioningSdkRepository
import com.adyen.issuing.exampleapp.provisioning.sessions.ProvisioningSessionsRepository

/**
 * Wires both example integrations from [AppContainer] into one retained [MainViewModel].
 *
 * Both variants are created for the comparison switch. For a new integration, start with the
 * Sessions repositories; your app does not need the direct-SDK repositories or runtime selector.
 *
 * Each ViewModel gets its own stateful repositories and resumed-Activity provider. Your app may
 * use dependency injection instead; preserve the separation between app-scoped backend adapters
 * and screen/session state, and never retain an Activity in an app-scoped dependency.
 */
@OptIn(ExperimentalCardRevealApi::class)
@Suppress("UNCHECKED_CAST")
class MainViewModelFactory(private val appContainer: AppContainer) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        require(modelClass.isAssignableFrom(MainViewModel::class.java)) {
            "Unknown ViewModel class: ${modelClass.name}"
        }
        val activityProvider = ResumedActivityProvider()
        return MainViewModel(
            paymentInstrumentId = appContainer.paymentInstrumentId,
            savedState = extras.createSavedStateHandle(),
            activityProvider = activityProvider,
            provisioningSdkRepository = ProvisioningSdkRepository(
                sdkBackend = appContainer.sdkBackend,
                activityProvider = activityProvider::requireActivity
            ),
            provisioningSessionsRepository = ProvisioningSessionsRepository(
                applicationContext = appContainer.applicationContext,
                applicationCertificateBytes = appContainer.applicationCertificateBytes,
                sessionsBackend = appContainer.sessionsBackend,
                activityProvider = activityProvider::requireActivity
            ),
            cardRevealSdkRepository = CardRevealSdkRepository(appContainer.cardRevealSdkBackend),
            cardRevealSessionsRepository = CardRevealSessionsRepository(
                applicationContext = appContainer.applicationContext,
                applicationCertificateBytes = appContainer.applicationCertificateBytes,
                backend = appContainer.sessionsBackend
            )
        ) as T
    }
}
