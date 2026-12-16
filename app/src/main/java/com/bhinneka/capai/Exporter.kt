package com.bhinneka.capai

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.util.Size
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val percent: Int, val elapsedMs: Long) : ExportState
    data object Saving : ExportState
    data class Done(
        val elapsedMs: Long,
        val sizeBytes: Long,
        val encoder: String?,
        val convertedToSdr: Boolean,
        val resolution: String?,
    ) : ExportState
    data class Failed(val message: String) : ExportState
}

/** Menggabungkan klip timeline menjadi satu MP4 lalu menyimpannya ke Galeri. */
@OptIn(UnstableApi::class)
class Exporter(private val context: Context, private val scope: CoroutineScope) {

    var state by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    val isBusy: Boolean
        get() = state is ExportState.Running || state is ExportState.Saving

    private var transformer: Transformer? = null
    private var progressJob: Job? = null
    private var outputFile: File? = null

    private class Task(
        val timeline: Timeline,
        val settings: ExportSettings,
        val output: File,
        val startedAt: Long,
    ) {
        val clips: List<Clip> get() = timeline.clips
        val errors = mutableListOf<String>()
    }

    /** [videoMimeType] null berarti disalin tanpa encode. */
    private data class Attempt(val hdrMode: Int, val videoMimeType: String?, val inAppMuxer: Boolean = false)

    fun reset() {
        if (!isBusy) state = ExportState.Idle
    }

    fun start(timeline: Timeline, settings: ExportSettings) {
        if (isBusy || timeline.clips.isEmpty()) return
        val output = File(context.cacheDir, "CapAI_${System.currentTimeMillis()}.mp4")
        outputFile = output
        val task = Task(timeline, settings, output, SystemClock.elapsedRealtime())
        state = ExportState.Running(0, 0)
        startAttempt(task, 0)

        progressJob = scope.launch {
            val holder = ProgressHolder()
            var percent = 0
            while (isActive) {
                if (transformer?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    percent = holder.progress
                }
                if (state is ExportState.Running) {
                    state = ExportState.Running(percent, SystemClock.elapsedRealtime() - task.startedAt)
                }
                delay(200)
            }
        }
    }

    fun cancel() {
        if (state !is ExportState.Running) return
        release()
        outputFile?.delete()
        state = ExportState.Idle
    }

    fun release() {
        progressJob?.cancel()
        transformer?.cancel()
        transformer = null
    }

    /**
     * Cara ekspor yang dicoba berurutan. Video HDR diubah ke SDR; video biasa tidak
     * dilewatkan jalur ubah warna sama sekali. HEVC menjadi cadangan kalau H.264 gagal
     * atau menghasilkan gambar hitam.
     */
    private fun attemptsFor(task: Task): List<Attempt> {
        val hdr = task.clips.any { it.isHdr }
        val mode = if (hdr) {
            Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
        } else {
            Composition.HDR_MODE_KEEP_HDR
        }
        return buildList {
            if (task.settings.allowsCopy(task.timeline)) add(Attempt(Composition.HDR_MODE_KEEP_HDR, null))
            add(Attempt(mode, MimeTypes.VIDEO_H264))
            // Galat "Invalid Nal units" muncul acak, dan ikut gagal di HEVC, jadi dugaannya ada di muxer bawaan
            // Android. Percobaan kedua memakai muxer MP4 milik Media3.
            add(Attempt(mode, MimeTypes.VIDEO_H264, inAppMuxer = true))
            if (hdr) {
                add(Attempt(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC, MimeTypes.VIDEO_H264))
            }
            add(Attempt(mode, MimeTypes.VIDEO_H265, inAppMuxer = true))
        }
    }

    private fun composition(task: Task, attempt: Attempt): Composition {
        val first = task.clips.first()
        val (width, height) = outputSize(first.width, first.height, task.settings.quality.shortSide)
        // Semua klip disamakan ukurannya; yang rasionya beda diberi bingkai hitam.
        val timeline = task.timeline
        val encode = attempt.videoMimeType != null
        // Volume diatur hanya kalau memang perlu, supaya audio asli tidak diolah sia-sia.
        val mixing = encode && (timeline.music != null || timeline.videoVolume != 1f)
        val items = task.clips.mapIndexed { index, clip ->
            val media = MediaItem.Builder().setUri(clip.uri)
            if (clip.isTrimmed) {
                media.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs)
                        .build(),
                )
            }
            val videoEffects = buildList<Effect> {
                if (!encode) return@buildList
                val limit = task.settings.fps.limit
                // Setelah dipercepat, frame datang lebih rapat dari fps asli.
                if (limit != null && clip.fps * clip.speed > limit) add(FrameLimitEffect(limit))
                addAll(clip.filter.effects())
                add(Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT))
                val start = timeline.startOf(index)
                val end = start + clip.durationMs
                val texts = timeline.texts.filter { it.startMs < end && it.endMs > start }
                val stickers = timeline.stickers.filter { it.startMs < end && it.endMs > start }
                val hasFade = (clip.transition != TransitionType.NONE && index < task.clips.lastIndex) ||
                    (index > 0 && task.clips[index - 1].transition != TransitionType.NONE)
                // Penutup transisi paling akhir supaya menutupi teks dan stiker juga.
                val layers = buildList<TextureOverlay> {
                    if (texts.isNotEmpty() || stickers.isNotEmpty()) add(TimelineTextOverlay(start, texts, stickers, width, height))
                    if (hasFade) add(FadeOverlay(timeline, index, width, height))
                }
                if (layers.isNotEmpty()) add(OverlayEffect(layers))
            }
            val audioEffects = if (mixing) listOf(volume(timeline.videoVolume)) else emptyList()
            EditedMediaItem.Builder(media.build())
                .setEffects(Effects(audioEffects, videoEffects))
                .apply { if (encode && clip.speed != 1f) setSpeed(ConstantSpeed(clip.speed)) }
                .build()
        }
        val sequences = mutableListOf(EditedMediaItemSequence.withAudioAndVideoFrom(items))
        timeline.music?.takeIf { encode }?.let { music ->
            val media = MediaItem.Builder()
                .setUri(music.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setEndPositionMs(minOf(music.durationMs, timeline.durationMs))
                        .build(),
                )
                .build()
            val item = EditedMediaItem.Builder(media)
                .setRemoveVideo(true)
                .setEffects(Effects(listOf(volume(music.volume)), emptyList()))
                .build()
            sequences += EditedMediaItemSequence.withAudioFrom(listOf(item))
        }
        val overlays = if (encode) usableOverlays(timeline) else emptyList()
        if (overlays.isNotEmpty()) sequences += overlaySequence(overlays)
        return Composition.Builder(sequences)
            .setHdrMode(attempt.hdrMode)
            .apply { if (overlays.isNotEmpty()) setVideoCompositorSettings(OverlayCompositor(overlays, width, height)) }
            .build()
    }

    /** Video lapis berurutan tanpa tumpang tindih: yang menimpa lapis sebelumnya dimundurkan awalnya. */
    private fun usableOverlays(timeline: Timeline): List<OverlayClip> {
        var cursor = 0L
        return timeline.overlays.sortedBy { it.startMs }.mapNotNull { item ->
            val start = maxOf(item.startMs, cursor)
            val end = minOf(item.endMs, timeline.durationMs)
            if (end - start < Timeline.MIN_CLIP_MS) {
                null
            } else {
                cursor = end
                item.copy(startMs = start, endMs = end, sourceStartMs = item.sourceStartMs + (start - item.startMs))
            }
        }
    }

    private fun overlaySequence(overlays: List<OverlayClip>): EditedMediaItemSequence {
        val builder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
        var cursor = 0L
        overlays.forEach { item ->
            if (item.startMs > cursor) builder.addGap((item.startMs - cursor) * 1000)
            val media = MediaItem.Builder()
                .setUri(item.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(item.sourceTime(item.startMs))
                        .setEndPositionMs(item.sourceTime(item.endMs))
                        .build(),
                )
                .build()
            builder.addItem(EditedMediaItem.Builder(media).setRemoveAudio(true).build())
            cursor = item.endMs
        }
        return builder.build()
    }

    /** Menaruh video lapis di posisi dan ukurannya; di luar waktu tampilnya dibuat transparan. */
    private class OverlayCompositor(
        private val overlays: List<OverlayClip>,
        private val outputWidth: Int,
        private val outputHeight: Int,
    ) : VideoCompositorSettings {
        override fun getOutputSize(inputSizes: List<Size>): Size = Size(outputWidth, outputHeight)

        override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
            if (inputId == 0) return StaticOverlaySettings.Builder().build()
            val time = presentationTimeUs / 1000
            val item = overlays.firstOrNull { time >= it.startMs && time < it.endMs }
                ?: return StaticOverlaySettings.Builder().setAlphaScale(0f).build()
            // Bingkai video lapis direntangkan memenuhi layar lalu diskalakan; rasionya dijaga lewat skala Y.
            val scaleX = item.size
            val scaleY = item.size * outputWidth / outputHeight * item.height / item.width
            return StaticOverlaySettings.Builder()
                .setScale(scaleX, scaleY)
                .setBackgroundFrameAnchor(item.x * 2f - 1f, 1f - item.y * 2f)
                .build()
        }
    }

    /** Menyetel kekerasan suara sekaligus menyeragamkan ke stereo supaya bisa dicampur. */
    private fun volume(gain: Float): AudioProcessor = ChannelMixingAudioProcessor().apply {
        for (channels in 1..2) {
            putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(channels, 2).scaleBy(gain))
        }
    }

    private fun startAttempt(task: Task, index: Int) {
        val attempts = attemptsFor(task)
        val attempt = attempts[index]
        task.output.delete()

        fun onAttemptFailed(reason: String) {
            task.errors += reason
            if (index + 1 < attempts.size) {
                startAttempt(task, index + 1)
            } else {
                fail("Ekspor gagal setelah ${attempts.size} percobaan.\n" + task.errors.distinct().joinToString("\n"))
            }
        }

        val builder = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finish(task, exportResult, ::onAttemptFailed)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    val cause = exportException.cause?.message?.take(120).orEmpty()
                    onAttemptFailed("${exportException.errorCodeName} $cause".trim())
                }
            })
        if (attempt.inAppMuxer) builder.setMuxerFactory(InAppMp4Muxer.Factory())
        if (attempt.videoMimeType != null) {
            builder.setVideoMimeType(attempt.videoMimeType)
            task.settings.videoBitrate(task.clips)?.let { bitrate ->
                builder.setEncoderFactory(
                    DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(
                            VideoEncoderSettings.Builder().setBitrate(bitrate).build(),
                        )
                        .build(),
                )
            }
        }

        try {
            transformer = builder.build().also {
                it.start(composition(task, attempt), task.output.absolutePath)
            }
        } catch (e: RuntimeException) {
            onAttemptFailed("Tidak bisa dimulai: ${e.message}")
        }
    }

    private fun finish(task: Task, result: ExportResult, retry: (String) -> Unit) {
        val elapsedMs = SystemClock.elapsedRealtime() - task.startedAt
        transformer = null
        state = ExportState.Saving
        scope.launch {
            val black = withContext(Dispatchers.IO) {
                hasBlackFrames(context, task.output.absolutePath, Timeline(task.clips))
            }
            if (black) {
                val problem = "Hasil hitam (${result.videoEncoderName ?: "salinan"}, ${result.width}x${result.height})"
                CrashLog.record(context, "Ekspor", problem)
                state = ExportState.Running(0, elapsedMs)
                retry(problem)
                return@launch
            }
            progressJob?.cancel()
            val size = task.output.length()
            state = try {
                withContext(Dispatchers.IO) { saveToGallery(context, task.output) }
                ExportState.Done(
                    elapsedMs,
                    size,
                    result.videoEncoderName,
                    convertedToSdr = task.clips.any { it.isHdr } && result.videoEncoderName != null,
                    resolution = resolutionNote(task, result),
                )
            } catch (e: Exception) {
                ExportState.Failed("Gagal menyimpan ke Galeri: ${e.message}")
            } finally {
                task.output.delete()
            }
        }
    }

    /** Encoder boleh menurunkan resolusi diam-diam, jadi ukuran sebenarnya selalu ditampilkan. */
    private fun resolutionNote(task: Task, result: ExportResult): String? {
        if (result.width <= 0 || result.height <= 0) return null
        val first = task.clips.first()
        val wanted = outputSize(first.width, first.height, task.settings.quality.shortSide)
        val actual = "${minOf(result.width, result.height)}x${maxOf(result.width, result.height)}"
        val lowered = result.videoEncoderName != null &&
            minOf(result.width, result.height) < minOf(wanted.first, wanted.second)
        return if (lowered) "$actual (diturunkan oleh encoder HP)" else actual
    }

    private fun fail(message: String) {
        progressJob?.cancel()
        transformer = null
        outputFile?.delete()
        CrashLog.record(context, "Ekspor", message)
        state = ExportState.Failed(message)
    }
}
