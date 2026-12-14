package com.bhinneka.capai

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

@OptIn(UnstableApi::class)
@Composable
fun EditorScreen(model: EditorViewModel = viewModel()) {
    var showExport by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) {
        model.import(it)
    }
    val pickVideos = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }
    val timeline = model.timeline
    val hasClips = timeline.clips.isNotEmpty()
    val busy = model.exporter.isBusy

    // Layar tetap menyala selama ekspor.
    val view = LocalView.current
    DisposableEffect(busy) {
        view.keepScreenOn = busy
        onDispose { view.keepScreenOn = false }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) model.pause()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("CapAI", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showSettings = true }) { Text("Pengaturan") }
                Button(
                    onClick = {
                        model.pause()
                        model.exporter.reset()
                        showExport = true
                    },
                    enabled = hasClips,
                ) { Text("Ekspor") }
            }

            Box(
                Modifier.weight(1f).fillMaxWidth().background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                if (hasClips) {
                    AndroidView(
                        factory = {
                            PlayerView(it).apply {
                                useController = false
                                player = model.player
                            }
                        },
                        onRelease = { it.player = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Button(onClick = pickVideos) { Text("Pilih video dari HP") }
                }
            }

            model.message?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${formatTimecode(model.positionMs)} / ${formatTimecode(timeline.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 8.dp),
                )
                TextButton(onClick = model::togglePlay, enabled = hasClips) {
                    Text(if (model.isPlaying) "Jeda" else "Putar")
                }
                Row {
                    ToolButton("↶ Urung", model.history.canUndo, model::undo)
                    ToolButton("↷ Ulang", model.history.canRedo, model::redo)
                }
            }

            TimelineView(model)

            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                ToolButton("+ Video", true, pickVideos)
                ToolButton("Pisah", hasClips, model::split)
                ToolButton("Potong awal", hasClips, model::trimStart)
                ToolButton("Potong akhir", hasClips, model::trimEnd)
                ToolButton("Hapus", hasClips, model::deleteCurrent)
                ToolButton("◀ Geser", timeline.clips.size > 1) { model.moveCurrent(-1) }
                ToolButton("Geser ▶", timeline.clips.size > 1) { model.moveCurrent(1) }
            }
        }
    }

    if (showExport) ExportDialog(model) { showExport = false }
    if (showSettings) {
        SettingsDialog(model.updater) { showSettings = false }
    } else if (!showExport && model.updater.shouldPrompt) {
        UpdatePrompt(model.updater) {
            model.pause()
            showSettings = true
        }
    }
}

@Composable
private fun ToolButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) { Text(label, maxLines = 1) }
}

@Composable
private fun ExportDialog(model: EditorViewModel, close: () -> Unit) {
    var quality by rememberSaveable { mutableStateOf(ExportQuality.P1080) }
    val exporter = model.exporter
    AlertDialog(
        // Selama ekspor berjalan dialog tidak bisa ditutup tanpa sengaja.
        onDismissRequest = { if (!exporter.isBusy) close() },
        title = { Text("Ekspor video") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportQuality.entries.forEach { option ->
                        FilterChip(
                            selected = quality == option,
                            onClick = { quality = option },
                            enabled = !exporter.isBusy,
                            label = { Text(option.label) },
                        )
                    }
                }
                ExportStatus(exporter.state)
            }
        },
        confirmButton = {
            if (exporter.state is ExportState.Running) {
                TextButton(onClick = exporter::cancel) { Text("Batalkan") }
            } else {
                Button(onClick = { exporter.start(model.timeline, quality) }, enabled = !exporter.isBusy) {
                    Text("Mulai")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = close, enabled = !exporter.isBusy) { Text("Tutup") }
        },
    )
}

@Composable
private fun ExportStatus(state: ExportState) {
    when (state) {
        ExportState.Idle -> Unit
        is ExportState.Running -> {
            LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
            Text("Mengekspor ${state.percent}% · ${formatElapsed(state.elapsedMs)}")
        }
        ExportState.Saving -> Text("Menyimpan ke Galeri…")
        is ExportState.Done -> Text(
            "Tersimpan di Movies/CapAI\n" +
                "Waktu: ${formatElapsed(state.elapsedMs)} · ${formatSize(state.sizeBytes)}\n" +
                "Encoder: ${state.encoder ?: "tidak dipakai (disalin tanpa encode ulang)"}" +
                if (state.convertedToSdr) "\nVideo HDR diubah ke SDR." else "",
        )
        is ExportState.Failed -> Text(state.message, color = MaterialTheme.colorScheme.error)
    }
}
