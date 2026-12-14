package com.bhinneka.capai

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    var history by mutableStateOf(History())
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    val timeline: Timeline get() = history.present
    val exporter = Exporter(application, viewModelScope)
    val thumbnails = Thumbnails(application, viewModelScope)
    val updater = Updater(application, viewModelScope)
    val player: ExoPlayer = ExoPlayer.Builder(application).build()

    var exportSettings by mutableStateOf(ExportSettings())
        private set

    private val store = ProjectStore(application)
    private val preferences = application.getSharedPreferences("ekspor", Context.MODE_PRIVATE)
    private var nextId = 1L
    private var restoring: Job? = null
    private var scrubbing = false

    init {
        if (updater.autoCheck) updater.check(silent = true)
        exportSettings = loadSettings()
        restoring = restoreProject()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) syncPosition()
            }

            override fun onPlayerError(error: PlaybackException) {
                message = "Video tidak bisa diputar: ${error.errorCodeName}"
            }
        })
        viewModelScope.launch {
            while (isActive) {
                if (player.isPlaying && !scrubbing) syncPosition()
                delay(33)
            }
        }
    }

    private fun restoreProject() = viewModelScope.launch {
        val loaded = withContext(Dispatchers.IO) { store.load() }
        message = loaded.problem
        if (loaded.timeline.clips.isEmpty()) return@launch
        nextId = loaded.timeline.clips.maxOf { it.id } + 1
        // Tidak disimpan ulang: klip yang hilang sementara tetap ada di berkas sampai ada editan baru.
        history = History(loaded.timeline)
        reload(0)
    }

    private fun save() {
        try {
            store.save(timeline)
        } catch (e: IOException) {
            message = "Proyek gagal disimpan: ${e.message}"
            CrashLog.record(getApplication(), "Simpan proyek", e.stackTraceToString())
        }
    }

    /** Mengosongkan timeline. Masih bisa dibatalkan dengan Urungkan. */
    fun newProject() {
        if (timeline.clips.isNotEmpty()) apply(Timeline(), 0)
    }

    fun changeExportSettings(settings: ExportSettings) {
        exportSettings = settings
        preferences.edit()
            .putString("resolusi", settings.quality.name)
            .putString("fps", settings.fps.name)
            .putString("bitrate", settings.bitrate.name)
            .apply()
    }

    private fun loadSettings(): ExportSettings {
        val defaults = ExportSettings()
        fun read(key: String) = preferences.getString(key, null)
        return ExportSettings(
            ExportQuality.entries.firstOrNull { it.name == read("resolusi") } ?: defaults.quality,
            ExportFps.entries.firstOrNull { it.name == read("fps") } ?: defaults.fps,
            ExportBitrate.entries.firstOrNull { it.name == read("bitrate") } ?: defaults.bitrate,
        )
    }

    fun import(uris: List<Uri>) {
        if (uris.isEmpty() || exporter.isBusy) return
        pause()
        viewModelScope.launch {
            restoring?.join()
            // Supaya video masih bisa dibuka setelah aplikasi ditutup.
            uris.forEach { uri ->
                runCatching {
                    getApplication<Application>().contentResolver
                        .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            val ids = uris.map { nextId++ }
            val loaded = withContext(Dispatchers.IO) {
                uris.zip(ids).mapNotNull { (uri, id) -> loadClip(getApplication(), uri, id) }
            }
            val skipped = uris.size - loaded.size
            message = if (skipped > 0) "$skipped video tidak bisa dibaca dan dilewati." else null
            if (loaded.isNotEmpty()) {
                val insertAt = timeline.durationMs
                apply(timeline.add(loaded), insertAt)
            }
        }
    }

    fun split() = apply(timeline.split(positionMs, nextId++), positionMs)

    fun trimStart() {
        // Sesudah dipotong, posisi pindah ke awal klip yang sama.
        val cursor = timeline.locate(positionMs) ?: return
        apply(timeline.trimStart(positionMs), timeline.startOf(cursor.index))
    }

    fun trimEnd() = apply(timeline.trimEnd(positionMs), positionMs)

    fun deleteCurrent() {
        val cursor = timeline.locate(positionMs) ?: return
        apply(timeline.delete(cursor.index), timeline.startOf(cursor.index))
    }

    /** Memindahkan klip di posisi sekarang satu langkah ke kiri (-1) atau kanan (+1). */
    fun moveCurrent(step: Int) {
        val cursor = timeline.locate(positionMs) ?: return
        val target = cursor.index + step
        val next = timeline.move(cursor.index, target)
        if (next !== timeline) apply(next, next.startOf(target) + cursor.offsetMs)
    }

    fun undo() = restore(history.undo())

    fun redo() = restore(history.redo())

    fun togglePlay() {
        if (player.isPlaying) {
            pause()
        } else if (timeline.clips.isNotEmpty() && !exporter.isBusy) {
            if (positionMs >= timeline.durationMs - END_TOLERANCE_MS) seek(0)
            player.play()
        }
    }

    fun pause() = player.pause()

    fun startScrub() {
        scrubbing = true
        pause()
        player.setScrubbingModeEnabled(true)
    }

    fun endScrub() {
        if (!scrubbing) return
        scrubbing = false
        player.setScrubbingModeEnabled(false)
        seek(positionMs)
    }

    fun seek(target: Long) {
        positionMs = target.coerceIn(0, timeline.durationMs)
        val cursor = timeline.locate(positionMs) ?: return
        player.seekTo(cursor.index, cursor.offsetMs)
    }

    private fun apply(next: Timeline, newPosition: Long) {
        if (exporter.isBusy) return
        if (next == timeline) {
            message = "Geser garis putih agak ke tengah klip dulu."
            return
        }
        message = null
        history = history.push(next)
        save()
        reload(newPosition)
    }

    private fun restore(next: History) {
        if (exporter.isBusy || next === history) return
        message = null
        history = next
        save()
        reload(positionMs)
    }

    /** Menyusun ulang daftar putar setelah timeline berubah. */
    private fun reload(newPosition: Long) {
        exporter.reset()
        player.pause()
        player.setMediaItems(
            timeline.clips.map { clip ->
                MediaItem.Builder()
                    .setUri(clip.uri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(clip.startMs)
                            .setEndPositionMs(clip.endMs)
                            .build(),
                    )
                    .build()
            },
        )
        player.prepare()
        seek(newPosition)
    }

    private fun syncPosition() {
        if (scrubbing || timeline.clips.isEmpty()) return
        if (player.playbackState == Player.STATE_ENDED) {
            positionMs = timeline.durationMs
            return
        }
        val index = player.currentMediaItemIndex
        if (index in timeline.clips.indices) {
            val offset = player.currentPosition.coerceIn(0, timeline.clips[index].durationMs)
            positionMs = timeline.startOf(index) + offset
        }
    }

    override fun onCleared() {
        exporter.release()
        player.release()
    }

    private companion object {
        const val END_TOLERANCE_MS = 50L
    }
}
