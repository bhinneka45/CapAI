package com.bhinneka.capai

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ExportDialog(model: EditorViewModel, close: () -> Unit) {
    val exporter = model.exporter
    val settings = model.exportSettings
    val editable = !exporter.isBusy
    AlertDialog(
        // Selama ekspor berjalan dialog tidak bisa ditutup tanpa sengaja.
        onDismissRequest = { if (!exporter.isBusy) close() },
        title = { Text("Ekspor video") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Choices("Resolusi", ExportQuality.entries, settings.quality, { it.label }, editable) {
                    model.changeExportSettings(settings.copy(quality = it))
                }
                Choices("Batas fps", ExportFps.entries, settings.fps, { it.label }, editable) {
                    model.changeExportSettings(settings.copy(fps = it))
                }
                Choices("Kualitas", ExportBitrate.entries, settings.bitrate, { it.label }, editable) {
                    model.changeExportSettings(settings.copy(bitrate = it))
                }
                settings.estimatedBytes(model.timeline)?.let {
                    Text("Perkiraan ukuran: ${formatSize(it)}", style = MaterialTheme.typography.bodySmall)
                }
                ExportStatus(exporter.state)
            }
        },
        confirmButton = {
            if (exporter.state is ExportState.Running) {
                TextButton(onClick = exporter::cancel) { Text("Batalkan") }
            } else {
                Button(onClick = { exporter.start(model.timeline, settings) }, enabled = editable) {
                    Text("Mulai")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = close, enabled = editable) { Text("Tutup") }
        },
    )
}

@Composable
private fun <T> Choices(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    enabled: Boolean,
    select: (T) -> Unit,
) {
    Text(title, style = MaterialTheme.typography.labelMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { select(option) },
                enabled = enabled,
                label = { Text(label(option)) },
            )
        }
    }
}

@Composable
private fun ExportStatus(state: ExportState) {
    when (state) {
        ExportState.Idle -> Unit
        is ExportState.Running -> {
            LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
            Text("Mengekspor ${state.percent}% · ${formatElapsed(state.elapsedMs)}")
        }
        ExportState.Saving -> Text("Memeriksa hasil dan menyimpan…")
        is ExportState.Done -> Text(
            "Tersimpan di Movies/CapAI\n" +
                "Waktu: ${formatElapsed(state.elapsedMs)} · ${formatSize(state.sizeBytes)}\n" +
                "Encoder: ${state.encoder ?: "tidak dipakai (disalin tanpa encode ulang)"}" +
                (if (state.convertedToSdr) "\nVideo HDR diubah ke SDR." else "") +
                state.resolution?.let { "\nResolusi: $it" }.orEmpty(),
        )
        is ExportState.Failed -> Text(state.message, color = MaterialTheme.colorScheme.error)
    }
}
