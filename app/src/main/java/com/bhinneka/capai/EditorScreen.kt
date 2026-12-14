package com.bhinneka.capai

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

@Composable
fun EditorScreen(model: EditorViewModel = viewModel()) {
    var quality by rememberSaveable { mutableStateOf(ExportQuality.P1080) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) model.open(uri)
    }
    val pickVideo = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }

    // Layar tetap menyala selama ekspor supaya hasil uji kecepatan tidak terganggu.
    val view = LocalView.current
    DisposableEffect(model.isBusy) {
        view.keepScreenOn = model.isBusy
        onDispose { view.keepScreenOn = false }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("CapAI 0.1.1", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = pickVideo, enabled = !model.isBusy) { Text("Impor video") }
            }

            Box(
                Modifier.weight(1f).fillMaxWidth().background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val uri = model.videoUri
                if (uri == null) {
                    Button(onClick = pickVideo) { Text("Pilih video dari HP") }
                } else {
                    VideoPreview(uri.toString(), paused = model.isBusy)
                }
            }

            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportQuality.entries.forEach { option ->
                        FilterChip(
                            selected = quality == option,
                            onClick = { quality = option },
                            enabled = !model.isBusy,
                            label = { Text(option.label) },
                        )
                    }
                }
                ExportStatus(model.exportState)
                if (model.exportState is ExportState.Running) {
                    OutlinedButton(onClick = model::cancel, modifier = Modifier.fillMaxWidth()) {
                        Text("Batalkan")
                    }
                } else {
                    Button(
                        onClick = { model.export(quality) },
                        enabled = model.videoUri != null && !model.isBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Ekspor") }
                }
            }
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

@OptIn(UnstableApi::class)
@Composable
private fun VideoPreview(uri: String, paused: Boolean) {
    val context = LocalContext.current
    var error by remember(uri) { mutableStateOf<String?>(null) }
    val player = remember { ExoPlayer.Builder(context).build() }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "Video tidak bisa diputar: ${e.errorCodeName}"
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    DisposableEffect(player, uri) {
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        onDispose { player.stop() }
    }

    // Jeda saat mengekspor (encoder dan decoder dipakai penuh) atau saat aplikasi ditinggalkan.
    DisposableEffect(player, paused) {
        if (paused) player.pause()
        onDispose { }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    AndroidView(
        factory = { PlayerView(it).apply { this.player = player } },
        modifier = Modifier.fillMaxSize(),
    )
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
