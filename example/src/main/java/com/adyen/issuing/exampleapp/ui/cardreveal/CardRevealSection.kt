package com.adyen.issuing.exampleapp.ui.cardreveal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult

/**
 * Displays reveal outcomes and forwards user actions without owning their sensitive arrays.
 *
 * [onHide] must remove the result from state and close it, not just hide the text. The state owner
 * must do the same on backgrounding and navigation. Compose creates immutable display strings
 * that cannot be explicitly wiped, so never save this state or capture it in telemetry.
 * [onChangePin] opens masked entry; it does not itself submit a PIN change.
 */
@Composable
fun CardRevealSection(
    state: CardRevealUiState,
    enabled: Boolean,
    onRevealCard: () -> Unit,
    onRevealPin: () -> Unit,
    onChangePin: () -> Unit,
    onHide: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val actionsEnabled = enabled && !state.busy
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RevealButton("Reveal card", actionsEnabled, onRevealCard)
            RevealButton("Reveal PIN", actionsEnabled, onRevealPin)
            RevealButton("Change PIN", actionsEnabled, onChangePin)
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        when (val result = state.result) {
            is RevealResult.CardDetails -> {
                // Compose needs immutable display text. These temporary copies cannot be wiped;
                // remove the entire result from composition on hide/pause, and never save it.
                Text("PAN: ${result.pan.concatToString()}")
                Text("CVC: ${result.cvc.concatToString()}")
                Text("Expiry: ${result.month}/${result.year}")
            }
            is RevealResult.Pin -> Text("PIN: ${result.pin.concatToString()}")
            RevealResult.PinChanged -> Text("PIN changed")
            RevealResult.PinChangeAccepted -> Text("PIN change request accepted")
            RevealResult.SessionInvalidated -> Text("Unable to continue. Sign in again to start a new session.")
            is RevealResult.Error -> Text(result.message)
            null -> Unit
        }
        if (state.result != null) TextButton(onClick = onHide) { Text("Hide") }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.RevealButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        Text(label, maxLines = 1)
    }
}

@Preview(showBackground = true)
@Composable
fun CardRevealSectionPreview() {
    CardRevealSection(
        state = CardRevealUiState(),
        enabled = true,
        onRevealCard = {},
        onRevealPin = {},
        onChangePin = {},
        onHide = {}
    )
}
