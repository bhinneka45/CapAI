package com.bhinneka.capai

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bhinneka.capai.EditorViewModel.Selection

@Composable
fun EditorScreen(model: EditorViewModel = viewModel()) {
    var showExport by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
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
    BackHandler(model.inEditor) {
        if (model.selection != Selection.None) model.select(Selection.None) else model.closeEditor()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding()) {
            if (model.inEditor) {
                Editor(
                    model,
                    openSettings = {
                        model.pause()
                        showSettings = true
                    },
                    openExport = {
                        model.pause()
                        model.exporter.reset()
                        showExport = true
                    },
                )
            } else {
                HomeScreen(model) { showSettings = true }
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
private fun Editor(model: EditorViewModel, openSettings: () -> Unit, openExport: () -> Unit) {
    val addVideos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) {
        model.import(it)
    }
    val pickVideos = {
        addVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }
    val pickOverlay = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) model.addOverlay(uri)
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.setMusic(uri)
    }
    // null: dialog tertutup; 0: teks baru; selain itu id teks yang diubah.
    var textDialog by rememberSaveable { mutableStateOf<Long?>(null) }
    var volumeOfMusic by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    var showSpeed by rememberSaveable { mutableStateOf(false) }
    var showTransition by rememberSaveable { mutableStateOf(false) }
    var showOverlaySize by rememberSaveable { mutableStateOf(false) }
    // null: tertutup; 0: stiker baru; selain itu id stiker yang diubah.
    var stickerDialog by rememberSaveable { mutableStateOf<Long?>(null) }
    val timeline = model.timeline
    val hasClips = timeline.clips.isNotEmpty()

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SmallIcon(R.drawable.ic_back, "Kembali ke beranda", onClick = model::closeEditor)
            SmallIcon(R.drawable.ic_settings, "Pengaturan", onClick = openSettings)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = openExport, enabled = hasClips) {
                Text(model.exportSettings.quality.label)
            }
            Button(onClick = openExport, enabled = hasClips, modifier = Modifier.padding(end = 8.dp)) {
                Text("Ekspor")
            }
        }

        Box(
            Modifier.weight(1f).fillMaxWidth().background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (hasClips) Preview(model) else Button(onClick = pickVideos) { Text("Pilih video dari HP") }
        }

        model.message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Text(
                "${formatTimecode(model.positionMs)} / ${formatTimecode(timeline.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp),
            )
            SmallIcon(
                if (model.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                if (model.isPlaying) "Jeda" else "Putar",
                enabled = hasClips,
                modifier = Modifier.align(Alignment.Center),
                onClick = model::togglePlay,
            )
            Row(Modifier.align(Alignment.CenterEnd)) {
                SmallIcon(R.drawable.ic_undo, "Urungkan", model.history.canUndo, onClick = model::undo)
                SmallIcon(R.drawable.ic_redo, "Ulangi", model.history.canRedo, onClick = model::redo)
            }
        }

        TimelineView(model)

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val back = @Composable {
                Tool(R.drawable.ic_back, "Selesai") { model.select(Selection.None) }
            }
            when (val selection = model.selection) {
                Selection.None -> {
                    Tool(R.drawable.ic_edit, "Edit", hasClips) {
                        timeline.locate(model.positionMs)?.let {
                            model.select(Selection.ClipItem(timeline.clips[it.index].id))
                        }
                    }
                    Tool(R.drawable.ic_music, "Audio", hasClips) { pickAudio.launch(arrayOf("audio/*")) }
                    Tool(R.drawable.ic_text, "Teks", hasClips) {
                        model.pause()
                        textDialog = 0L
                    }
                    Tool(R.drawable.ic_sticker, "Stiker", hasClips) {
                        model.pause()
                        stickerDialog = 0L
                    }
                    Tool(R.drawable.ic_overlay, "Lapis", hasClips) {
                        model.pause()
                        pickOverlay.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    }
                    Tool(R.drawable.ic_volume, "Suara video", hasClips) { volumeOfMusic = false }
                    Tool(R.drawable.ic_add, "Video", onClick = pickVideos)
                }
                is Selection.ClipItem -> {
                    back()
                    Tool(R.drawable.ic_split, "Pisah", onClick = model::split)
                    Tool(R.drawable.ic_trim_start, "Potong awal", onClick = model::trimStart)
                    Tool(R.drawable.ic_trim_end, "Potong akhir", onClick = model::trimEnd)
                    Tool(R.drawable.ic_speed, "Kecepatan") { showSpeed = true }
                    Tool(
                        R.drawable.ic_transition,
                        "Transisi",
                        timeline.clips.indexOfFirst { it.id == selection.id } in 0 until timeline.clips.lastIndex,
                    ) { showTransition = true }
                    Tool(R.drawable.ic_filter, "Filter") { showFilter = true }
                    Tool(R.drawable.ic_volume, "Suara video") { volumeOfMusic = false }
                    Tool(R.drawable.ic_delete, "Hapus", onClick = model::deleteSelected)
                }
                is Selection.Text -> {
                    back()
                    Tool(R.drawable.ic_edit, "Ubah") { textDialog = selection.id }
                    Tool(R.drawable.ic_delete, "Hapus", onClick = model::deleteSelected)
                }
                is Selection.Sticker -> {
                    back()
                    Tool(R.drawable.ic_edit, "Ubah") { stickerDialog = selection.id }
                    Tool(R.drawable.ic_delete, "Hapus", onClick = model::deleteSelected)
                }
                is Selection.Overlay -> {
                    back()
                    Tool(R.drawable.ic_edit, "Ukuran") { showOverlaySize = true }
                    Tool(R.drawable.ic_delete, "Hapus", onClick = model::deleteSelected)
                }
                Selection.Music -> {
                    back()
                    Tool(R.drawable.ic_music, "Ganti") { pickAudio.launch(arrayOf("audio/*")) }
                    Tool(R.drawable.ic_volume, "Volume") { volumeOfMusic = true }
                    Tool(R.drawable.ic_delete, "Hapus", onClick = model::deleteSelected)
                }
            }
        }
    }

    textDialog?.let { id ->
        val existing = timeline.texts.firstOrNull { it.id == id }
        TextDialog(existing, close = { textDialog = null }) { content, color, size ->
            if (existing == null) {
                model.addText(content, color, size)
            } else if (content.isNotBlank()) {
                model.updateText(id) { it.copy(content = content.trim(), color = color, size = size) }
            }
            textDialog = null
        }
    }
    stickerDialog?.let { id ->
        val existing = timeline.stickers.firstOrNull { it.id == id }
        StickerDialog(existing, close = { stickerDialog = null }) { shape, color, size ->
            if (existing == null) {
                model.addSticker(shape, color, size)
            } else {
                model.updateSticker(id) { it.copy(shape = shape, color = color, size = size) }
            }
            stickerDialog = null
        }
    }
    if (showOverlaySize) {
        val id = (model.selection as? Selection.Overlay)?.id
        val item = timeline.overlays.firstOrNull { it.id == id }
        if (item == null) {
            showOverlaySize = false
        } else {
            OverlaySizeDialog(item.size, close = { showOverlaySize = false }) { size ->
                model.updateOverlay(item.id) { it.copy(size = size) }
                showOverlaySize = false
            }
        }
    }
    if (showTransition) {
        val current = (model.selection as? Selection.ClipItem)?.id
        TransitionDialog(
            current = timeline.clips.firstOrNull { it.id == current }?.transition ?: TransitionType.NONE,
            close = { showTransition = false },
        ) {
            model.setTransition(it)
            showTransition = false
        }
    }
    if (showSpeed) {
        val current = (model.selection as? Selection.ClipItem)?.id
        SpeedDialog(
            current = timeline.clips.firstOrNull { it.id == current }?.speed ?: 1f,
            close = { showSpeed = false },
        ) {
            model.setSpeed(it)
            showSpeed = false
        }
    }
    if (showFilter) {
        val current = (model.selection as? Selection.ClipItem)?.id
        FilterDialog(
            current = timeline.clips.firstOrNull { it.id == current }?.filter ?: FilterType.NONE,
            close = { showFilter = false },
        ) { filter, all ->
            model.setFilter(filter, all)
            showFilter = false
        }
    }
    volumeOfMusic?.let { music ->
        VolumeDialog(
            title = if (music) "Volume musik" else "Suara asli video",
            initial = if (music) timeline.music?.volume ?: 1f else timeline.videoVolume,
            close = { volumeOfMusic = null },
        ) {
            if (music) model.setMusicVolume(it) else model.setVideoVolume(it)
            volumeOfMusic = null
        }
    }
}

@Composable
fun SmallIcon(
    @DrawableRes icon: Int,
    description: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Icon(painterResource(icon), contentDescription = description)
    }
}

@Composable
private fun Tool(@DrawableRes icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier
            .alpha(if (enabled) 1f else 0.35f)
            .clickable(enabled = enabled, onClick = onClick)
            .widthIn(min = 68.dp)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null)
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun VolumeDialog(title: String, initial: Float, close: () -> Unit, apply: (Float) -> Unit) {
    var value by remember { mutableFloatStateOf(initial) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column {
                Text("${(value * 100).toInt()}%")
                Slider(value = value, onValueChange = { value = it })
            }
        },
        confirmButton = { Button(onClick = { apply(value) }) { Text("Terapkan") } },
        dismissButton = { TextButton(onClick = close) { Text("Batal") } },
    )
}
