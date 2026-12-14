package com.bhinneka.capai

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Gambar kecil untuk timeline, dibuat hanya saat terlihat di layar. */
class Thumbnails(private val context: Context, private val scope: CoroutineScope) {

    /** Naik setiap ada gambar baru, supaya timeline digambar ulang. */
    var version by mutableIntStateOf(0)
        private set

    private val cache = LruCache<String, ImageBitmap>(300)
    private val pending = HashSet<String>()
    private val oneAtATime = Mutex()

    fun get(uri: String, second: Long): ImageBitmap? {
        val key = "$uri@$second"
        cache.get(key)?.let { return it }
        if (pending.add(key)) {
            scope.launch {
                val image = oneAtATime.withLock { withContext(Dispatchers.IO) { decode(uri, second) } }
                if (image != null) {
                    cache.put(key, image)
                    pending.remove(key)
                    version++
                }
                // Yang gagal tetap di "pending" supaya tidak dicoba terus-menerus.
            }
        }
        return null
    }

    private fun decode(uri: String, second: Long): ImageBitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uri))
            retriever.getScaledFrameAtTime(
                second * 1_000_000,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                160,
                160,
            )?.asImageBitmap()
        } catch (e: Exception) {
            null
        } finally {
            retriever.release()
        }
    }
}
