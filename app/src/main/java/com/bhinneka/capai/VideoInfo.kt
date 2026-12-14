package com.bhinneka.capai

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri

/** True kalau trek video memakai transfer HDR (PQ untuk HDR10/HDR10+, atau HLG). */
fun isHdrVideo(context: Context, uri: Uri): Boolean {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(context, uri, null)
        (0 until extractor.trackCount).any { index ->
            val format = extractor.getTrackFormat(index)
            format.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") &&
                format.containsKey(MediaFormat.KEY_COLOR_TRANSFER) &&
                format.getInteger(MediaFormat.KEY_COLOR_TRANSFER).let {
                    it == MediaFormat.COLOR_TRANSFER_ST2084 || it == MediaFormat.COLOR_TRANSFER_HLG
                }
        }
    } catch (e: Exception) {
        false // Hanya untuk keterangan di layar, jadi kegagalan membaca tidak menghentikan ekspor.
    } finally {
        extractor.release()
    }
}
