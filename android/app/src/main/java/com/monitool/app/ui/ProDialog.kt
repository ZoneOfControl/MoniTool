package com.monitool.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monitool.app.i18n.S

/** What Pro adds, the price from Google Play and the purchase button. */
@Composable
fun ProDialog(isPro: Boolean, price: String?, onBuy: () -> Unit, onRestore: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("MoniTool Pro") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (isPro) S.proActive else S.proOnce, fontSize = 14.sp)
                S.proFeatures.forEach { Text("• $it", fontSize = 14.sp, color = Color.Unspecified) }
                if (!isPro) Text(S.restoreHint, fontSize = 12.sp, color = C.dim)
            }
        },
        confirmButton = {
            if (isPro) TextButton(onDismiss) { Text("OK") }
            else TextButton(onBuy) { Text(price?.let(S::buyFor) ?: S.buy) }
        },
        dismissButton = {
            if (!isPro) TextButton({ onRestore() }) { Text(S.restore) }
        },
    )
}
