package com.adyen.issuing.exampleapp.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adyen.issuing.exampleapp.R

@Composable
fun CardLabel(label: String) {
    Text(
        text = label,
        modifier = Modifier
            .padding(horizontal = 24.dp, vertical = 8.dp),
        fontSize = 18.sp,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center
    )
}

@Composable
fun CardLabel(@StringRes stringResourceId: Int) {
    CardLabel(label = stringResource(id = stringResourceId))
}

@Composable
fun ErrorState(message: String, onRetryClicked: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CardLabel(message)
        Button(onClick = onRetryClicked) {
            Text(stringResource(R.string.retry))
        }
    }
}
