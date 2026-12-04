package com.monitool.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monitool.app.AppViewModel.Update
import com.monitool.app.BuildConfig

/** «Доступна нова версія»: the notes from GitHub, then download progress, then Android's installer. */
@Composable
fun UpdateDialog(u: Update, onUpdate: () -> Unit, onLater: () -> Unit) {
    val r = u.release
    AlertDialog(
        onDismissRequest = { if (u !is Update.Downloading) onLater() },
        containerColor = Color(0xFF1C1626),
        title = { Text("Доступна нова версія", color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${BuildConfig.VERSION_NAME} → ${r.version}", color = C.cpu, fontSize = 16.sp)
                if (r.notes.isNotBlank()) Text(
                    r.notes.lines().filterNot { it.startsWith("Co-Authored-By") }.joinToString("\n").trim(),
                    color = C.dim, fontSize = 13.sp,
                    modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                )
                when (u) {
                    is Update.Downloading -> {
                        LinearProgressIndicator({ u.progress }, Modifier.fillMaxWidth(), color = C.cpu, trackColor = Color(0x33FFFFFF))
                        Text("Завантаження ${(u.progress * 100).toInt()}% з ${r.size / 1_048_576} МБ", color = C.dim, fontSize = 12.sp)
                    }
                    is Update.Ready -> Text("Завантажено. Підтвердіть встановлення у вікні Android: налаштування й ПК збережуться.",
                        color = C.dim, fontSize = 12.sp)
                    is Update.Failed -> Text(u.message, color = C.warn, fontSize = 13.sp)
                    is Update.Available -> Text("${r.size / 1_048_576} МБ з GitHub", color = C.dim, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onUpdate, enabled = u !is Update.Downloading) {
                Text(when (u) {
                    is Update.Ready -> "Встановити"
                    is Update.Failed -> "Ще раз"
                    else -> "Оновити"
                }, color = if (u is Update.Downloading) C.dim else C.cpu, fontSize = 16.sp)
            }
        },
        dismissButton = {
            TextButton(onLater) { Text(if (u is Update.Downloading) "Скасувати" else "Пізніше", color = C.dim) }
        },
    )
}
