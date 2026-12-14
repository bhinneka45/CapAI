package com.bhinneka.capai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private const val WARNING = "Editan yang belum diekspor akan hilang saat pembaruan dipasang."

@Composable
fun SettingsDialog(updater: Updater, close: () -> Unit) {
    val state = updater.state
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Pengaturan") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Versi ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Cek pembaruan saat dibuka", Modifier.weight(1f))
                    Switch(checked = updater.autoCheck, onCheckedChange = updater::changeAutoCheck)
                }
                when (state) {
                    UpdateState.Idle -> Unit
                    UpdateState.Checking -> Text("Memeriksa…")
                    UpdateState.UpToDate -> Text("Sudah versi terbaru.")
                    is UpdateState.Available -> Text(
                        "Ada build ${state.info.versionCode}: ${state.info.notes}\n\n$WARNING",
                    )
                    is UpdateState.Downloading -> {
                        LinearProgressIndicator(
                            progress = { state.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("Mengunduh ${state.percent}%")
                    }
                    is UpdateState.Ready -> Text("Unduhan selesai. $WARNING")
                    is UpdateState.Failed -> Text(state.message, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateState.Available -> Button(onClick = { updater.download(state.info) }) { Text("Unduh") }
                is UpdateState.Ready -> Button(onClick = { updater.install(state.file) }) { Text("Pasang") }
                else -> Button(
                    onClick = { updater.check() },
                    enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading,
                ) { Text("Cek pembaruan") }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Tutup") } },
    )
}

@Composable
fun UpdatePrompt(updater: Updater, openSettings: () -> Unit) {
    AlertDialog(
        onDismissRequest = updater::dismissPrompt,
        title = { Text("Pembaruan tersedia") },
        text = { Text((updater.state as? UpdateState.Available)?.info?.notes.orEmpty()) },
        confirmButton = {
            Button(
                onClick = {
                    openSettings()
                    updater.dismissPrompt()
                },
            ) { Text("Lihat") }
        },
        dismissButton = { TextButton(onClick = updater::dismissPrompt) { Text("Nanti") } },
    )
}
