package com.bhinneka.capai

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.IOException

data class LoadedProject(val timeline: Timeline, val problem: String? = null)

/** Satu proyek yang tersimpan otomatis di penyimpanan privat aplikasi. */
class ProjectStore(private val context: Context) {
    private val file = File(context.filesDir, "proyek.json")
    private val atomic = AtomicFile(file)

    fun save(timeline: Timeline) {
        val stream = atomic.startWrite()
        try {
            stream.write(ProjectCodec.encode(timeline).toByteArray())
            atomic.finishWrite(stream)
        } catch (e: IOException) {
            atomic.failWrite(stream)
            throw e
        }
    }

    /** Menyalin proyek tersimpan sebelum ada editan baru yang menimpanya. */
    fun backup() {
        runCatching { if (file.exists()) file.copyTo(File(context.filesDir, "proyek.cadangan.json"), overwrite = true) }
    }

    fun load(): LoadedProject {
        val text = try {
            atomic.readFully().decodeToString()
        } catch (e: IOException) {
            return LoadedProject(Timeline())
        }
        val saved = ProjectCodec.decode(text)
        if (saved == null) {
            // Disisihkan, bukan dihapus, supaya masih bisa diperiksa.
            file.copyTo(File(context.filesDir, "proyek.rusak.json"), overwrite = true)
            return LoadedProject(Timeline(), "Proyek tersimpan tidak bisa dibaca.")
        }
        val available = saved.clips.filter { canRead(Uri.parse(it.uri)) }
        val missing = saved.clips.size - available.size
        val music = saved.music?.takeIf { canRead(Uri.parse(it.uri)) }
        val problems = listOfNotNull(
            "$missing klip hilang: videonya sudah dihapus atau tidak bisa diakses.".takeIf { missing > 0 },
            "Musik proyek tidak bisa diakses lagi.".takeIf { saved.music != null && music == null },
        )
        return LoadedProject(
            saved.copy(clips = available, music = music),
            problems.joinToString("\n").ifEmpty { null },
        )
    }

    private fun canRead(uri: Uri): Boolean = try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (e: Exception) {
        false
    }
}
