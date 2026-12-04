/*
 * Copyright (c) 2025 Adyen N.V.
 *
 * This file is open source and available under the MIT license. See the LICENSE file for more info.
 *
 * Created by davidw on 8/5/2024.
 */

package com.adyen.issuing.exampleapp

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
 * When adapting this to your own screen, keep the resumed-host callbacks and sensitive-state
 * cleanup: pausing clears revealed data and PIN entry, including during rotation. `FLAG_SECURE`
 * blocks platform screenshots and non-secure displays; it does not replace backend authorization
 * or protect against a compromised device.
 *
 * Only the navigation destination is saved. Never put PAN, CVC, PINs or session tokens in
 * saved instance state, navigation arguments, analytics or crash reports. Leaving PIN entry
 * clears its digits; submitting returns to the main screen without hiding the operation's outcome.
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
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val cardState by viewModel.cardState.collectAsState()
            val integrationVariant by viewModel.integrationVariant.collectAsState()
            val revealState by viewModel.cardReveal.state.collectAsState()
            // Only the destination is saved. PIN digits are never saved and are cleared on pause.
            var showChangePin by rememberSaveable { mutableStateOf(false) }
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
}
