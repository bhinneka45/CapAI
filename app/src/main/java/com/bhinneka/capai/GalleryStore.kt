package com.bhinneka.capai

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Menyalin hasil ekspor ke Galeri (Movies/CapAI) tanpa izin penyimpanan. */
fun saveToGallery(context: Context, source: File): Uri {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, source.name)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CapAI")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val target = resolver.insert(collection, values)
        ?: throw IOException("Galeri menolak membuat berkas")
    try {
        val output = resolver.openOutputStream(target) ?: throw IOException("Berkas tidak bisa ditulis")
        output.use { out -> source.inputStream().use { it.copyTo(out, 1 shl 20) } }
        resolver.update(target, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        return target
    } catch (e: Exception) {
        resolver.delete(target, null, null)
        throw e
    }
}
