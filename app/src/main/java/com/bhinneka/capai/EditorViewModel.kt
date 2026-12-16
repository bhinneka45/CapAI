package com.bhinneka.capai

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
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

    /** Bagian timeline yang sedang dipilih; menentukan isi toolbar bawah. */
    sealed interface Selection {
        data object None : Selection
        data class ClipItem(val id: Long) : Selection
        data class Text(val id: Long) : Selection
        data class Sticker(val id: Long) : Selection
        data class Overlay(val id: Long) : Selection
        data object Music : Selection
    }

    /** Filter klip yang sedang tampil di pratinjau. */
    var previewFilter by mutableStateOf(FilterType.NONE)
        private set

    /** Rasio gambar video yang sedang diputar (lebar per tinggi), 0 kalau belum diketahui. */
    var videoRatio by mutableFloatStateOf(0f)
        private set

    var inEditor by mutableStateOf(false)
        private set
    var selection by mutableStateOf<Selection>(Selection.None)
        private set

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
    // Pergantian klip di daftar putar membuat pemutar sesaat menunggu (buffering) sampai decoder klip berikutnya siap.
    // Prewarming menyiapkan decoder klip berikutnya lebih dulu, dan preload mengisi buffernya.
    val player: ExoPlayer = ExoPlayer.Builder(
        application,
        object : androidx.media3.exoplayer.DefaultRenderersFactory(application) {
            // Buffer audio lebih panjang supaya jeda kecil di sambungan klip tidak terdengar sebagai suara putus.
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): androidx.media3.exoplayer.audio.AudioSink =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioTrackBufferSizeProvider(
                        androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider.Builder()
                            .setMinPcmBufferDurationUs(AUDIO_BUFFER_US.toInt())
                            .build(),
                    )
                    .build()
        }.experimentalSetEnableMediaCodecVideoRendererPrewarming(true),
    ).build().apply {
        preloadConfiguration = androidx.media3.exoplayer.ExoPlayer.PreloadConfiguration(PRELOAD_US)
    }
    /** Pemutar video lapis; suaranya dibisukan dan gambarnya tampil di atas pratinjau. */
    val overlayPlayer: ExoPlayer = ExoPlayer.Builder(application).build().apply { volume = 0f }
    var activeOverlay by mutableStateOf<OverlayClip?>(null)
        private set
    private var loadedOverlay: OverlayClip? = null
    private var lastOverlaySeek = 0L

    private val musicPlayer: ExoPlayer = ExoPlayer.Builder(application).build().apply {
        // Seek ke titik terdekat jauh lebih cepat pada MP3 tanpa indeks.
        setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
    }

    var exportSettings by mutableStateOf(ExportSettings())
        private set

    private val store = ProjectStore(application)
    private val preferences = application.getSharedPreferences("ekspor", Context.MODE_PRIVATE)
    private var nextId = 1L
    private var restoring: Job? = null
    private var scrubbing = false
    private var musicActive = false
    private var lastMusicSeek = 0L

    init {
        if (updater.autoCheck) updater.check(silent = true)
        exportSettings = loadSettings()
        restoring = restoreProject()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                refreshPlaying()
                if (!playing) syncPosition()
                syncMusic()
            }

            override fun onPlaybackStateChanged(playbackState: Int) = refreshPlaying()

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = refreshPlaying()

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = applyPreviewFilter()

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                message = "Video tidak bisa diputar: ${error.errorCodeName}"
            }
        })
        viewModelScope.launch {
            while (isActive) {
                if (player.isPlaying && !scrubbing) {
                    syncPosition()
                    syncMusic()
                    syncOverlay()
                }
                delay(33)
            }
        }
    }

    private fun restoreProject() = viewModelScope.launch {
        val loaded = withContext(Dispatchers.IO) { store.load() }
        message = loaded.problem
        if (loaded.timeline.clips.isEmpty()) return@launch
        val ids = loaded.timeline.clips.map { it.id } + loaded.timeline.texts.map { it.id } +
            loaded.timeline.stickers.map { it.id } + loaded.timeline.overlays.map { it.id }
        nextId = ids.max() + 1
        // Tidak disimpan ulang: klip yang hilang sementara tetap ada di berkas sampai ada editan baru.
        history = History(loaded.timeline)
        updateMusic()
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

    fun openEditor() {
        inEditor = true
    }

    fun closeEditor() {
        pause()
        selection = Selection.None
        inEditor = false
    }

    /** Menghapus proyek lama (tidak bisa diurungkan) dan memulai dari video pilihan. */
    fun newProject(uris: List<Uri>) {
        if (uris.isEmpty() || exporter.isBusy) return
        viewModelScope.launch {
            restoring?.join()
            pause()
            history = History()
            selection = Selection.None
            positionMs = 0
            updateMusic()
            reload(0)
            save()
            import(uris)
        }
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
        inEditor = true
        viewModelScope.launch {
            restoring?.join()
            uris.forEach(::keepAccess)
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

    /** Supaya berkas masih bisa dibuka setelah aplikasi ditutup. */
    private fun keepAccess(uri: Uri) {
        runCatching {
            getApplication<Application>().contentResolver
                .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun select(next: Selection) {
        selection = next
    }

    fun split() = edit(timeline.split(positionMs, nextId++), positionMs)

    fun trimStart() {
        // Sesudah dipotong, posisi pindah ke awal klip yang sama.
        val cursor = timeline.locate(positionMs) ?: return
        edit(timeline.trimStart(positionMs), timeline.startOf(cursor.index))
    }

    fun trimEnd() = edit(timeline.trimEnd(positionMs), positionMs)

    /** Hasil tarik ujung klip di timeline. */
    fun trimClip(index: Int, startMs: Long, endMs: Long) {
        val next = timeline.trimClip(index, startMs, endMs)
        val startChanged = next.clips.getOrNull(index)?.startMs != timeline.clips.getOrNull(index)?.startMs
        apply(next, if (startChanged) next.startOf(index) else positionMs)
    }

    fun moveClip(from: Int, to: Int) {
        val next = timeline.move(from, to)
        if (next !== timeline) apply(next, next.startOf(to))
    }

    fun deleteSelected() {
        val next = when (val current = selection) {
            is Selection.ClipItem -> timeline.delete(timeline.clips.indexOfFirst { it.id == current.id })
            is Selection.Text -> timeline.removeText(current.id)
            is Selection.Sticker -> timeline.removeSticker(current.id)
            is Selection.Overlay -> timeline.removeOverlay(current.id)
            Selection.Music -> timeline.copy(music = null)
            Selection.None -> return
        }
        selection = Selection.None
        apply(next, positionMs)
    }

    fun addText(content: String, color: Int, size: Float) {
        if (content.isBlank() || timeline.clips.isEmpty()) return
        val total = timeline.durationMs
        val start = positionMs.coerceAtMost((total - TEXT_DURATION_MS).coerceAtLeast(0))
        val text = TextItem(nextId++, content.trim(), start, minOf(start + TEXT_DURATION_MS, total), color = color, size = size)
        apply(timeline.copy(texts = timeline.texts + text), start)
        selection = Selection.Text(text.id)
    }

    fun updateText(id: Long, edit: (TextItem) -> TextItem) = apply(timeline.updateText(id, edit), positionMs)

    fun setMusic(uri: Uri) {
        if (exporter.isBusy) return
        pause()
        keepAccess(uri)
        viewModelScope.launch {
            val music = withContext(Dispatchers.IO) { loadMusic(getApplication(), uri) }
            if (music == null) {
                message = "Berkas musik itu tidak bisa dibaca."
            } else {
                apply(timeline.copy(music = music), positionMs)
                selection = Selection.Music
            }
        }
    }

    /** Filter untuk klip yang dipilih, atau semua klip kalau [all]. */
    fun setFilter(filter: FilterType, all: Boolean) {
        val current = selection as? Selection.ClipItem ?: return
        val index = timeline.clips.indexOfFirst { it.id == current.id }
        apply(if (all) timeline.setFilterForAll(filter) else timeline.setFilter(index, filter), positionMs)
    }

    /** Warna pratinjau mengikuti klip yang tampil; ekspor memakai efek Media3 sendiri. */
    private fun applyPreviewFilter() {
        val clip = timeline.clips.getOrNull(player.currentMediaItemIndex)
        previewFilter = clip?.filter ?: FilterType.NONE
        val speed = clip?.speed ?: 1f
        if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
    }

    fun addSticker(shape: StickerShape, color: Int, size: Float) {
        if (timeline.clips.isEmpty()) return
        val total = timeline.durationMs
        val start = positionMs.coerceAtMost((total - STICKER_DURATION_MS).coerceAtLeast(0))
        val sticker = StickerItem(nextId++, shape, start, minOf(start + STICKER_DURATION_MS, total), color = color, size = size)
        apply(timeline.copy(stickers = timeline.stickers + sticker), start)
        selection = Selection.Sticker(sticker.id)
    }

    fun updateSticker(id: Long, edit: (StickerItem) -> StickerItem) = apply(timeline.updateSticker(id, edit), positionMs)

    fun setTransition(type: TransitionType) {
        val current = selection as? Selection.ClipItem ?: return
        val index = timeline.clips.indexOfFirst { it.id == current.id }
        apply(timeline.setTransition(index, type), positionMs)
    }

    fun addOverlay(uri: Uri) {
        if (timeline.clips.isEmpty() || exporter.isBusy) return
        pause()
        viewModelScope.launch {
            keepAccess(uri)
            val id = nextId++
            val clip = withContext(Dispatchers.IO) { loadClip(getApplication(), uri, id) }
            if (clip == null) {
                message = "Video itu tidak bisa dibaca."
                return@launch
            }
            val next = timeline.addOverlay(clip, id, positionMs)
            if (next == null) {
                message = "Tidak ada tempat untuk video lapis di sini. Geser garis putih ke bagian yang kosong."
            } else {
                apply(next, positionMs)
                selection = Selection.Overlay(id)
            }
        }
    }

    fun updateOverlay(id: Long, edit: (OverlayClip) -> OverlayClip) = apply(timeline.updateOverlay(id, edit), positionMs)

    /** Menyamakan pemutar video lapis dengan posisi timeline. [force] memaksa pindah posisi (saat digeser/seek). */
    private fun syncOverlay(force: Boolean = false) {
        val item = timeline.overlays.firstOrNull { it.isVisibleAt(positionMs) }
        activeOverlay = item
        if (item == null) {
            if (overlayPlayer.playWhenReady) overlayPlayer.pause()
            return
        }
        val target = item.sourceTime(positionMs).coerceIn(0, item.sourceDurationMs)
        val now = android.os.SystemClock.elapsedRealtime()
        if (loadedOverlay?.id != item.id || loadedOverlay?.uri != item.uri) {
            overlayPlayer.setMediaItem(MediaItem.fromUri(item.uri))
            overlayPlayer.prepare()
            overlayPlayer.seekTo(target)
            lastOverlaySeek = now
        } else if (force || (now - lastOverlaySeek > MUSIC_RESYNC_COOLDOWN_MS &&
                kotlin.math.abs(overlayPlayer.currentPosition - target) > MUSIC_DRIFT_MS)
        ) {
            overlayPlayer.seekTo(target)
            lastOverlaySeek = now
        }
        loadedOverlay = item
        overlayPlayer.playWhenReady = isPlaying
    }

    fun setSpeed(speed: Float) {
        val current = selection as? Selection.ClipItem ?: return
        val index = timeline.clips.indexOfFirst { it.id == current.id }
        apply(timeline.setSpeed(index, speed), positionMs)
    }

    fun setVideoVolume(volume: Float) = apply(timeline.copy(videoVolume = volume), positionMs)

    fun setMusicVolume(volume: Float) {
        val music = timeline.music ?: return
        apply(timeline.copy(music = music.copy(volume = volume)), positionMs)
    }

    fun undo() = restore(history.undo())

    fun redo() = restore(history.redo())

    fun togglePlay() {
        if (isPlaying) {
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
        // Posisi pemutar dihitung di video sumber, jadi dikali kecepatan klip.
        player.seekTo(cursor.index, (cursor.offsetMs * timeline.clips[cursor.index].speed).toLong())
        applyPreviewFilter()
        syncOverlay(force = true)
    }

    private fun edit(next: Timeline, newPosition: Long) {
        if (next == timeline) {
            message = "Geser garis putih agak ke tengah klip dulu."
        } else {
            apply(next, newPosition)
        }
    }

    private fun apply(next: Timeline, newPosition: Long) {
        if (exporter.isBusy || next == timeline) return
        message = null
        val clipsChanged = next.clips != timeline.clips
        history = history.push(next)
        save()
        updateMusic()
        // Pemutar video hanya disusun ulang kalau klipnya berubah.
        if (clipsChanged) reload(newPosition) else refresh()
    }

    private fun restore(next: History) {
        if (exporter.isBusy || next === history) return
        message = null
        val clipsChanged = next.present.clips != timeline.clips
        history = next
        selection = Selection.None
        save()
        updateMusic()
        if (clipsChanged) reload(positionMs) else refresh()
    }

    private fun refresh() {
        exporter.reset()
        player.volume = timeline.videoVolume
        applyPreviewFilter()
        syncMusic()
        syncOverlay(force = true)
    }

    private fun updateMusic() {
        musicActive = false
        val music = timeline.music
        val loaded = musicPlayer.currentMediaItem?.localConfiguration?.uri?.toString()
        if (music == null) {
            musicPlayer.clearMediaItems()
        } else {
            if (music.uri != loaded) {
                musicPlayer.setMediaItem(MediaItem.fromUri(music.uri))
                musicPlayer.prepare()
            }
            musicPlayer.volume = music.volume
        }
    }

    /**
     * Musik dimulai sekali dari posisi video lalu dibiarkan berjalan sendiri. Koreksi hanya
     * dilakukan kalau selisihnya besar dan musik sudah siap; seek berulang membuat suara putus.
     */
    private fun syncMusic() {
        val music = timeline.music
        if (music == null || !isPlaying || positionMs >= music.durationMs) {
            musicPlayer.pause()
            musicActive = false
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!musicActive) {
            musicActive = true
            lastMusicSeek = now
            musicPlayer.seekTo(positionMs)
            musicPlayer.play()
        } else if (musicPlayer.playbackState == Player.STATE_READY &&
            now - lastMusicSeek > MUSIC_RESYNC_COOLDOWN_MS &&
            kotlin.math.abs(musicPlayer.currentPosition - positionMs) > MUSIC_DRIFT_MS
        ) {
            lastMusicSeek = now
            musicPlayer.seekTo(positionMs)
        }
    }

    /** Menyusun ulang daftar putar setelah timeline berubah. */
    private fun reload(newPosition: Long) {
        exporter.reset()
        player.pause()
        player.volume = timeline.videoVolume
        applyPreviewFilter()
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

    /**
     * Penutup transisi dihitung langsung dari pemutar pada setiap frame layar. Memakai [positionMs]
     * yang diperbarui tiap 33 ms membuat pemudarannya melompat-lompat dan terasa tersendat.
     */
    fun liveFade(): Fade? {
        val index = player.currentMediaItemIndex
        val clip = timeline.clips.getOrNull(index) ?: return null
        val offset = (player.currentPosition / clip.speed).toLong().coerceIn(0, clip.durationMs)
        return timeline.fadeAt(index, offset)
    }

    /**
     * Tombol dan musik mengikuti niat memutar, bukan status sesaat pemutar. Di sambungan klip pemutar
     * menunggu sebentar; kalau itu dianggap berhenti, tombol berkedip dan musik ikut terputus.
     */
    private fun refreshPlaying() {
        isPlaying = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
        if (activeOverlay != null) overlayPlayer.playWhenReady = isPlaying
    }

    private fun syncPosition() {
        if (scrubbing || timeline.clips.isEmpty()) return
        if (player.playbackState == Player.STATE_ENDED) {
            positionMs = timeline.durationMs
            return
        }
        val index = player.currentMediaItemIndex
        if (index in timeline.clips.indices) {
            val clip = timeline.clips[index]
            val offset = (player.currentPosition / clip.speed).toLong().coerceIn(0, clip.durationMs)
            positionMs = timeline.startOf(index) + offset
        }
    }

    override fun onCleared() {
        exporter.release()
        player.release()
        musicPlayer.release()
        overlayPlayer.release()
    }

    private companion object {
        const val END_TOLERANCE_MS = 50L
        const val TEXT_DURATION_MS = 3_000L
        const val STICKER_DURATION_MS = 3_000L
        const val PRELOAD_US = 3_000_000L
        const val AUDIO_BUFFER_US = 1_000_000L
        const val MUSIC_DRIFT_MS = 600L
        const val MUSIC_RESYNC_COOLDOWN_MS = 3_000L
    }
}
