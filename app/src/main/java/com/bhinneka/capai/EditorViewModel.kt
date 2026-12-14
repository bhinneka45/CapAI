package com.bhinneka.capai

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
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

@OptIn(UnstableApi::class)
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    var videoUri by mutableStateOf<Uri?>(null)
        private set
    var exportState by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    private var transformer: Transformer? = null
    private var progressJob: Job? = null
    private var outputFile: File? = null

    val isBusy: Boolean
        get() = exportState is ExportState.Running || exportState is ExportState.Saving

    fun open(uri: Uri) {
        if (isBusy) return
        videoUri = uri
        exportState = ExportState.Idle
    }

    fun export(quality: ExportQuality) {
        val uri = videoUri ?: return
        if (isBusy) return

        val output = File(getApplication<Application>().cacheDir, "CapAI_${System.currentTimeMillis()}.mp4")
        outputFile = output
        val job = ExportJob(uri, quality, output, SystemClock.elapsedRealtime())
        exportState = ExportState.Running(0, 0)

        progressJob = viewModelScope.launch {
            job.inputIsHdr = withContext(Dispatchers.IO) { isHdrVideo(getApplication(), uri) }
            startAttempt(job, 0)
            val holder = ProgressHolder()
            var percent = 0
            while (isActive) {
                val current = transformer
                percent = if (current?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    holder.progress
                } else {
                    percent
                }
                if (exportState is ExportState.Running) {
                    exportState = ExportState.Running(percent, SystemClock.elapsedRealtime() - job.startedAt)
                }
                delay(200)
            }
        }
    }

    private class ExportJob(
        val uri: Uri,
        val quality: ExportQuality,
        val output: File,
        val startedAt: Long,
    ) {
        var inputIsHdr = false
        val errors = mutableListOf<String>()
    }

    /**
     * Cara ekspor yang dicoba berurutan. Encoder H.264 tidak menerima HDR, jadi setiap
     * encode ulang meminta HDR diubah ke SDR (tidak berpengaruh pada video SDR).
     * Cara kedua dipakai kalau cara pertama gagal di HP tertentu.
     */
    private fun attemptsFor(quality: ExportQuality): List<Attempt> {
        val openGl = Attempt(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL, encodeH264 = true)
        val mediaCodec = Attempt(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC, encodeH264 = true)
        return if (quality.shortSide == null) {
            // "Asli": salin dulu apa adanya supaya HDR tetap utuh.
            listOf(Attempt(Composition.HDR_MODE_KEEP_HDR, encodeH264 = false), openGl, mediaCodec)
        } else {
            listOf(openGl, mediaCodec)
        }
    }

    private data class Attempt(val hdrMode: Int, val encodeH264: Boolean)

    private fun startAttempt(job: ExportJob, index: Int) {
        val attempts = attemptsFor(job.quality)
        val attempt = attempts[index]
        job.output.delete()

        val videoEffects = job.quality.shortSide
            ?.let { listOf(Presentation.createForShortSide(it)) }
            ?: emptyList()
        val item = EditedMediaItem.Builder(MediaItem.fromUri(job.uri))
            .setEffects(Effects(emptyList(), videoEffects))
            .build()
        val composition = Composition.Builder(EditedMediaItemSequence.withAudioAndVideoFrom(listOf(item)))
            .setHdrMode(attempt.hdrMode)
            .build()

        fun onAttemptFailed(reason: String) {
            job.errors += reason
            if (index + 1 < attempts.size) {
                startAttempt(job, index + 1)
            } else {
                fail("Ekspor gagal.\n" + job.errors.distinct().joinToString("\n"))
            }
        }

        val builder = Transformer.Builder(getApplication<Application>())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finish(job, exportResult)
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
        if (attempt.encodeH264) builder.setVideoMimeType(MimeTypes.VIDEO_H264)

        try {
            transformer = builder.build().also { it.start(composition, job.output.absolutePath) }
        } catch (e: RuntimeException) {
            onAttemptFailed("Tidak bisa dimulai: ${e.message}")
        }
    }

    fun cancel() {
        if (exportState !is ExportState.Running) return
        progressJob?.cancel()
        transformer?.cancel()
        transformer = null
        outputFile?.delete()
        exportState = ExportState.Idle
    }

    private fun finish(job: ExportJob, result: ExportResult) {
        val output = job.output
        val elapsedMs = SystemClock.elapsedRealtime() - job.startedAt
        val convertedToSdr = job.inputIsHdr && result.videoEncoderName != null
        progressJob?.cancel()
        transformer = null
        exportState = ExportState.Saving
        val size = output.length()
        viewModelScope.launch {
            exportState = try {
                withContext(Dispatchers.IO) { saveToGallery(getApplication(), output) }
                ExportState.Done(elapsedMs, size, result.videoEncoderName, convertedToSdr)
            } catch (e: Exception) {
                ExportState.Failed("Gagal menyimpan ke Galeri: ${e.message}")
            } finally {
                output.delete()
            }
        }
    }

    private fun fail(message: String) {
        progressJob?.cancel()
        transformer = null
        outputFile?.delete()
        exportState = ExportState.Failed(message)
    }

    override fun onCleared() {
        transformer?.cancel()
        outputFile?.delete()
    }
}
