package com.bhinneka.capai

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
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
        val clips: List<Clip>,
        val settings: ExportSettings,
        val output: File,
        val startedAt: Long,
    ) {
        val errors = mutableListOf<String>()
    }

    private data class Attempt(val hdrMode: Int, val encode: Boolean)

    fun reset() {
        if (!isBusy) state = ExportState.Idle
    }

    fun start(timeline: Timeline, settings: ExportSettings) {
        if (isBusy || timeline.clips.isEmpty()) return
        val output = File(context.cacheDir, "CapAI_${System.currentTimeMillis()}.mp4")
        outputFile = output
        val task = Task(timeline.clips, settings, output, SystemClock.elapsedRealtime())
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
     * Cara ekspor yang dicoba berurutan. Encoder H.264 tidak menerima HDR, jadi setiap
     * encode ulang meminta HDR diubah ke SDR (tidak berpengaruh pada video SDR).
     */
    private fun attemptsFor(task: Task): List<Attempt> {
        val openGl = Attempt(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL, encode = true)
        val mediaCodec = Attempt(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC, encode = true)
        return if (task.settings.allowsCopy(task.clips)) {
            listOf(Attempt(Composition.HDR_MODE_KEEP_HDR, encode = false), openGl, mediaCodec)
        } else {
            listOf(openGl, mediaCodec)
        }
    }

    private fun composition(task: Task, attempt: Attempt): Composition {
        val first = task.clips.first()
        val (width, height) = outputSize(first.width, first.height, task.settings.quality.shortSide)
        // Semua klip disamakan ukurannya; yang rasionya beda diberi bingkai hitam.
        val videoEffects = buildList<Effect> {
            if (!attempt.encode) return@buildList
            task.settings.fps.limit?.let { add(FrameDropEffect.createDefaultFrameDropEffect(it.toFloat())) }
            add(Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT))
        }
        val items = task.clips.map { clip ->
            val media = MediaItem.Builder().setUri(clip.uri)
            if (clip.isTrimmed) {
                media.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs)
                        .build(),
                )
            }
            EditedMediaItem.Builder(media.build())
                .setEffects(Effects(emptyList(), videoEffects))
                .build()
        }
        return Composition.Builder(EditedMediaItemSequence.withAudioAndVideoFrom(items))
            .setHdrMode(attempt.hdrMode)
            .build()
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
                fail("Ekspor gagal.\n" + task.errors.distinct().joinToString("\n"))
            }
        }

        val builder = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finish(task, exportResult)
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
        if (attempt.encode) {
            builder.setVideoMimeType(MimeTypes.VIDEO_H264)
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

    private fun finish(task: Task, result: ExportResult) {
        val elapsedMs = SystemClock.elapsedRealtime() - task.startedAt
        val convertedToSdr = task.clips.any { it.isHdr } && result.videoEncoderName != null
        progressJob?.cancel()
        transformer = null
        state = ExportState.Saving
        val size = task.output.length()
        scope.launch {
            state = try {
                withContext(Dispatchers.IO) { saveToGallery(context, task.output) }
                ExportState.Done(elapsedMs, size, result.videoEncoderName, convertedToSdr)
            } catch (e: Exception) {
                ExportState.Failed("Gagal menyimpan ke Galeri: ${e.message}")
            } finally {
                task.output.delete()
            }
        }
    }

    private fun fail(message: String) {
        progressJob?.cancel()
        transformer = null
        outputFile?.delete()
        CrashLog.record(context, "Ekspor", message)
        state = ExportState.Failed(message)
    }
}
