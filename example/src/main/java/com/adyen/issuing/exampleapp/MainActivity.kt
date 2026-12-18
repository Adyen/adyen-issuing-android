/*
 * Copyright (c) 2025 Adyen N.V.
 *
 * This file is open source and available under the MIT license. See the LICENSE file for more info.
 *
 * Created by davidw on 8/5/2024.
 */

package com.adyen.issuing.exampleapp

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.adyen.issuing.exampleapp.ui.cardreveal.ChangePinScreen
import com.adyen.issuing.exampleapp.ui.main.MainScreen
import com.adyen.issuing.exampleapp.ui.main.MainViewModel
import com.adyen.issuing.exampleapp.ui.main.MainViewModelFactory
import com.adyen.issuing.exampleapp.ui.theme.ExampleAppTheme

/**
 * Connects the card UI to the retained ViewModel and the current Activity lifecycle.
 *
 * Keep the resume/pause forwarding when adapting this: pausing clears revealed data and PIN entry,
 * including during rotation, and provisioning resolves the resumed Activity on demand. Only the
 * navigation destination is saved; never save PAN, CVC, PINs or session tokens.
 *
 * Google Wallet starts this Activity with [ACTION_INITIATE_PROVISIONING] for bounce provisioning.
 * The action selects the flow but does not authenticate the user. See the
 * [bounce provisioning guide](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/network-token-provisioning/bounce-provisioning/).
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        MainViewModelFactory((application as ExampleApplication).appContainer)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onHostResumed(this)
    }

    override fun onPause() {
        viewModel.onHostPaused(this)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isWalletLaunch = intent?.action == ACTION_INITIATE_PROVISIONING
        // Recreation redelivers the intent. Saved flow metadata retains pending navigation without
        // replaying a consumed Wallet request and closing a restored PIN screen.
        if (savedInstanceState == null) {
            viewModel.onLaunch(isWalletLaunch)
        } else {
            viewModel.onRecreated(isWalletLaunch)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val cardState by viewModel.provisioning.state.collectAsState()
            val integrationVariant by viewModel.integrationVariant.collectAsState()
            val revealState by viewModel.cardReveal.state.collectAsState()
            // Only the destination is saved. PIN digits are never saved and are cleared on pause.
            var showChangePin by rememberSaveable { mutableStateOf(false) }
            // Each Wallet launch shows the card screen once, so recreation keeps a restored PIN screen open.
            val showCardScreenRequested by viewModel.showCardScreenRequested.collectAsState()
            LaunchedEffect(showCardScreenRequested) {
                if (showCardScreenRequested) {
                    showChangePin = false
                    viewModel.onCardScreenShown()
                }
            }
            val closeChangePin = {
                viewModel.cardReveal.hide()
                showChangePin = false
            }
            ExampleAppTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (showChangePin) {
                        BackHandler(onBack = closeChangePin)
                        ChangePinScreen(
                            pinLength = revealState.pinLength,
                            integrationLabel = stringResource(integrationVariant.labelResource),
                            onDigit = viewModel.cardReveal::enterDigit,
                            onDelete = viewModel.cardReveal::deleteDigit,
                            onSubmit = {
                                viewModel.changePin()
                                // Return without hide() so the main screen shows the outcome.
                                showChangePin = false
                            },
                            onCancel = closeChangePin
                        )
                    } else {
                        MainScreen(
                            card = cardState,
                            // Static last-four matching the hardcoded demo payment instrument.
                            // Replace with a value from the card data API if dynamic card display is needed.
                            lastFour = "8952",
                            onAddToWalletClicked = viewModel::provisionCard,
                            selectedVariant = integrationVariant,
                            onVariantSelected = viewModel::onIntegrationVariantSelected,
                            onRetryClicked = viewModel::retry,
                            revealState = revealState,
                            revealSessionInvalidated = viewModel.cardReveal.isSessionInvalidated,
                            onRevealCard = viewModel::revealCardDetails,
                            onRevealPin = viewModel::revealPin,
                            onChangePin = {
                                // Clear revealed details before leaving them behind the PIN screen.
                                viewModel.cardReveal.hide()
                                showChangePin = true
                            },
                            onHideReveal = viewModel.cardReveal::hide
                        )
                    }
                }
            }
        }
    }

    /**
     * Handles a launch delivered to the running Activity, for example when Google Wallet starts bounce
     * provisioning while the app is already open. Update the stored intent so later reads see this launch.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.onLaunch(intent.action == ACTION_INITIATE_PROVISIONING)
    }

    private companion object {
        /** Intent action Google Wallet uses to start bounce provisioning in the issuer app. */
        const val ACTION_INITIATE_PROVISIONING =
            "com.google.android.gms.tapandpay.issuer.ACTION_INITIATE_PROVISIONING"
    }
}
