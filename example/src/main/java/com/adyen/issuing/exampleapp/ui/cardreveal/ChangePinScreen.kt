package com.adyen.issuing.exampleapp.ui.cardreveal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.adyen.issuing.exampleapp.R

private const val PIN_LENGTH = 4

/**
 * Masked four-digit PIN entry with no plaintext text field, clipboard or saved digit state.
 *
 * Keep digits in a wipeable state owner and pass only [pinLength] here. [onDigit] and [onDelete]
 * update that owner. [onCancel] must clear entry before navigating away; [onSubmit] transfers a
 * dedicated PIN copy to the repository and clears entry. Also clear on Activity pause and use
 * a secure window, as demonstrated by [com.adyen.issuing.exampleapp.MainActivity].
 *
 * A locally complete four-digit entry only enables submission; the SDK/backend still validates
 * the PIN. Do not display completion until the selected integration's result supports it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangePinScreen(
    pinLength: Int,
    integrationLabel: String,
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Change PIN") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
                // ExampleAppTheme already pads the window for the status bar.
                windowInsets = WindowInsets(0.dp),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Keep submit visible while allowing the keypad to scroll in short or landscape windows.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Choose a new PIN", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Enter four digits · $integrationLabel",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(32.dp))
                PinDots(pinLength)
                Spacer(Modifier.height(40.dp))
                Keypad(
                    digitsEnabled = pinLength < PIN_LENGTH,
                    deleteEnabled = pinLength > 0,
                    onDigit = onDigit,
                    onDelete = onDelete
                )
            }
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onSubmit,
                enabled = pinLength == PIN_LENGTH,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("Change PIN")
            }
        }
    }
}

@Composable
private fun PinDots(pinLength: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        repeat(PIN_LENGTH) { index ->
            val color = MaterialTheme.colorScheme.primary
            Box(
                Modifier
                    .size(16.dp)
                    .border(2.dp, color, CircleShape)
                    .then(if (index < pinLength) Modifier.background(color, CircleShape) else Modifier)
            )
        }
    }
}

@Composable
private fun Keypad(digitsEnabled: Boolean, deleteEnabled: Boolean, onDigit: (Char) -> Unit, onDelete: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("123", "456", "789").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { digit -> Key(digit.toString(), digitsEnabled) { onDigit(digit) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Spacer(Modifier.size(KEY_SIZE))
            Key("0", digitsEnabled) { onDigit('0') }
            Box(Modifier.size(KEY_SIZE), contentAlignment = Alignment.Center) {
                TextButton(onClick = onDelete, enabled = deleteEnabled) { Text("Delete") }
            }
        }
    }
}

private val KEY_SIZE = 72.dp

@Composable
private fun Key(label: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        modifier = Modifier.size(KEY_SIZE)
    ) {
        Text(label, style = MaterialTheme.typography.titleLarge)
    }
}

@Preview(showBackground = true)
@Composable
fun ChangePinScreenPreview() {
    ChangePinScreen(
        pinLength = 2,
        integrationLabel = "Sessions Library",
        onDigit = {},
        onDelete = {},
        onSubmit = {},
        onCancel = {}
    )
}
