package com.github.damontecres.wholphin.ui.chili

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

/** Leave focus with the remote controls and keep the spinner unobstructed. */
@Composable
internal fun ChiliVideoWait(message: Int?) {
    if (message == null) return
    Box(Modifier.fillMaxSize().padding(top = 120.dp), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(message),
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.background(Color.Black.copy(alpha = .8f), RoundedCornerShape(8.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}
