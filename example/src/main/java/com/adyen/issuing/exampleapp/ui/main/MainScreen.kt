/*
 * Copyright (c) 2025 Adyen N.V.
 *
 * This file is open source and available under the MIT license. See the LICENSE file for more info.
 *
 * Created by davidw on 8/5/2024.
 */

package com.adyen.issuing.exampleapp.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adyen.issuing.exampleapp.R
import com.adyen.issuing.exampleapp.common.IntegrationVariant
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import com.adyen.issuing.exampleapp.ui.cardreveal.CardRevealSection
import com.adyen.issuing.exampleapp.ui.cardreveal.CardRevealUiState
import com.adyen.issuing.exampleapp.ui.components.AdyenCardDisplay
import com.adyen.issuing.exampleapp.ui.components.CardLabel
import com.adyen.issuing.exampleapp.ui.components.ErrorState
import com.adyen.issuing.exampleapp.ui.components.Loading
import com.adyen.issuing.exampleapp.ui.provisioning.GoogleWalletButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    lastFour: String,
    card: CardState,
    onAddToWalletClicked: () -> Unit,
    selectedVariant: IntegrationVariant,
    onVariantSelected: (IntegrationVariant) -> Unit,
    onRetryClicked: () -> Unit,
    revealState: CardRevealUiState = CardRevealUiState(),
    revealSessionInvalidated: Boolean = false,
    onRevealCard: () -> Unit = {},
    onRevealPin: () -> Unit = {},
    onChangePin: () -> Unit = {},
    onHideReveal: () -> Unit = {}
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                // ExampleAppTheme already pads the window for the status bar.
                windowInsets = WindowInsets(0.dp),
                title = {
                    Text(stringResource(R.string.main_screen_title))
                }
            )
        }
    ) { padding ->

        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Only the content scrolls on small screens; the selector stays pinned to the bottom.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 16.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CardDetails(lastFour = lastFour)
                Spacer(Modifier.height(16.dp))
                AdyenCardDisplay(lastFour = lastFour)
                Spacer(Modifier.height(32.dp))
                // Display the appropriate UI based on the card state.
                // If the card is not added to the wallet, show the "Add to Google Wallet" button.
                // If the card is already added, show a label indicating that.
                // If the card is provisioning, show the button but disable it (or show a loading indicator).
                when (card) {
                    CardState.NotAddedToWallet -> GoogleWalletButton(
                        enabled = !revealState.busy && !revealSessionInvalidated,
                        onClick = onAddToWalletClicked
                    )
                    CardState.Provisioning -> GoogleWalletButton(enabled = false, onClick = {})
                    CardState.AddedToWallet -> CardLabel(R.string.already_added_to_google_pay)
                    CardState.Disabled -> CardLabel(R.string.disabled)
                    CardState.NotSupported -> CardLabel(R.string.does_not_support_google_pay)
                    CardState.Loading -> Loading()
                    CardState.SessionInvalidated ->
                        CardLabel("Unable to continue. Sign in again to start a new session.")
                    is CardState.Error -> ErrorState(card.message ?: "An error occurred", onRetryClicked)
                }
                Spacer(Modifier.height(20.dp))
                CardRevealSection(
                    state = revealState,
                    enabled = card != CardState.Provisioning &&
                        card != CardState.SessionInvalidated &&
                        !revealSessionInvalidated,
                    onRevealCard = onRevealCard,
                    onRevealPin = onRevealPin,
                    onChangePin = onChangePin,
                    onHide = onHideReveal
                )
                if (revealSessionInvalidated && revealState.result == null) {
                    Text("Unable to continue. Sign in again to start a new session.")
                }
            }
            IntegrationVariantSelector(
                modifier = Modifier.padding(vertical = 16.dp),
                selectedVariant = selectedVariant,
                enabled = card != CardState.Provisioning &&
                    card != CardState.SessionInvalidated &&
                    !revealState.busy &&
                    !revealSessionInvalidated,
                onVariantSelected = onVariantSelected
            )
        }
    }
}

@Composable
private fun ColumnScope.CardDetails(modifier: Modifier = Modifier, lastFour: String) {
    Column(
        modifier = modifier
            .padding(start = 30.dp)
            .align(Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.manage_card_label),
            style = TextStyle(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        )
        Text(
            text = stringResource(R.string.account, lastFour)
        )
    }
}

@Composable
fun IntegrationVariantSelector(
    modifier: Modifier = Modifier,
    selectedVariant: IntegrationVariant,
    enabled: Boolean = true,
    onVariantSelected: (IntegrationVariant) -> Unit
) {
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .padding(horizontal = 40.dp)
            .fillMaxWidth()
    ) {
        IntegrationVariant.entries.forEachIndexed { index, integrationVariant ->
            SegmentedButton(
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = IntegrationVariant.entries.size
                ),
                onClick = { onVariantSelected(integrationVariant) },
                enabled = enabled,
                selected = integrationVariant == selectedVariant,
                label = {
                    Text(
                        text = stringResource(integrationVariant.labelResource),
                        maxLines = 1
                    )
                }
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
fun MainScreenPreview() {
    MainScreen(
        lastFour = "1234",
        card = CardState.NotAddedToWallet,
        onAddToWalletClicked = {},
        selectedVariant = IntegrationVariant.SDK,
        onVariantSelected = {},
        onRetryClicked = {}
    )
}
