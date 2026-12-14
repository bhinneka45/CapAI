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
    data class Done(val elapsedMs: Long, val sizeBytes: Long, val encoder: String?) : ExportState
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

        val app = getApplication<Application>()
        val output = File(app.cacheDir, "CapAI_${System.currentTimeMillis()}.mp4")
        outputFile = output

        val videoEffects = quality.shortSide
            ?.let { listOf(Presentation.createForShortSide(it)) }
            ?: emptyList()
        val item = EditedMediaItem.Builder(MediaItem.fromUri(uri))
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val startedAt = SystemClock.elapsedRealtime()
        val builder = Transformer.Builder(app)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finish(output, exportResult, SystemClock.elapsedRealtime() - startedAt)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    fail("Ekspor gagal: ${exportException.errorCodeName}")
                }
            })
        if (quality.shortSide != null) builder.setVideoMimeType(MimeTypes.VIDEO_H264)

        exportState = ExportState.Running(0, 0)
        try {
            transformer = builder.build().also { it.start(item, output.absolutePath) }
        } catch (e: RuntimeException) {
            fail("Ekspor tidak bisa dimulai: ${e.message}")
            return
        }

        progressJob = viewModelScope.launch {
            val holder = ProgressHolder()
            var percent = 0
            while (isActive) {
                val current = transformer ?: break
                if (current.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    percent = holder.progress
                }
                exportState = ExportState.Running(percent, SystemClock.elapsedRealtime() - startedAt)
                delay(200)
            }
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

    private fun finish(output: File, result: ExportResult, elapsedMs: Long) {
        progressJob?.cancel()
        transformer = null
        exportState = ExportState.Saving
        val size = output.length()
        viewModelScope.launch {
            exportState = try {
                withContext(Dispatchers.IO) { saveToGallery(getApplication(), output) }
                ExportState.Done(elapsedMs, size, result.videoEncoderName)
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
