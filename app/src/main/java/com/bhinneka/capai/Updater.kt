package com.bhinneka.capai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val RELEASES = "https://github.com/bhinneka45/CapAI/releases"

data class UpdateInfo(val versionCode: Long, val versionName: String, val notes: String)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    data class Ready(val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Memeriksa, mengunduh, dan memasang versi terbaru dari halaman Releases. */
class Updater(private val context: Context, private val scope: CoroutineScope) {

    private val preferences = context.getSharedPreferences("pembaruan", Context.MODE_PRIVATE)

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    var autoCheck by mutableStateOf(preferences.getBoolean("otomatis", true))
        private set
    private var dismissed by mutableStateOf(false)

    val shouldPrompt: Boolean get() = !dismissed && state is UpdateState.Available

    fun changeAutoCheck(enabled: Boolean) {
        autoCheck = enabled
        preferences.edit().putBoolean("otomatis", enabled).apply()
    }

    fun dismissPrompt() {
        dismissed = true
    }

    /** [silent] dipakai saat aplikasi dibuka: tanpa internet tidak perlu menampilkan galat. */
    fun check(silent: Boolean = false) {
        if (state is UpdateState.Checking || state is UpdateState.Downloading) return
        state = UpdateState.Checking
        scope.launch {
            state = try {
                val info = withContext(Dispatchers.IO) { fetchInfo() }
                if (info.versionCode > BuildConfig.VERSION_CODE) UpdateState.Available(info) else UpdateState.UpToDate
            } catch (e: Exception) {
                if (silent) UpdateState.Idle else UpdateState.Failed("Gagal memeriksa: ${e.message}")
            }
        }
    }

    fun download(info: UpdateInfo) {
        if (state is UpdateState.Downloading) return
        dismissed = true
        state = UpdateState.Downloading(0)
        scope.launch {
            state = try {
                UpdateState.Ready(withContext(Dispatchers.IO) { fetchApk(info) })
            } catch (e: Exception) {
                UpdateState.Failed("Gagal mengunduh: ${e.message}")
            }
        }
    }

    /** Android selalu meminta persetujuan pengguna sebelum memasang. */
    fun install(file: File) {
        try {
            if (!context.packageManager.canRequestPackageInstalls()) {
                // Izinkan sekali, lalu kembali dan tekan "Pasang" lagi.
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                return
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) {
            state = UpdateState.Failed("Pemasang tidak bisa dibuka: ${e.message}")
        }
    }

    private fun open(address: String): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.useCaches = false
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            val code = connection.responseCode
            connection.disconnect()
            throw IOException("server menjawab $code")
        }
        return connection
    }

    private fun fetchInfo(): UpdateInfo {
        val connection = open("$RELEASES/latest/download/version.json")
        return try {
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            UpdateInfo(json.getLong("versionCode"), json.getString("versionName"), json.optString("notes"))
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun fetchApk(info: UpdateInfo): File {
        val folder = File(context.cacheDir, "updates").apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val file = File(folder, "CapAI-${info.versionCode}.apk")
        val connection = open("$RELEASES/download/build-${info.versionCode}/CapAI.apk")
        try {
            val total = connection.contentLengthLong
            var received = 0L
            var shown = 0
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        received += count
                        val percent = if (total > 0) (received * 100 / total).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            withContext(Dispatchers.Main) { state = UpdateState.Downloading(percent) }
                        }
                    }
                }
            }
            if (total > 0 && received != total) throw IOException("unduhan terpotong")
        } finally {
            connection.disconnect()
        }
        val archive = context.packageManager.getPackageArchiveInfo(file.path, 0)
        if (archive?.packageName != context.packageName) {
            file.delete()
            throw IOException("berkas yang diterima bukan APK CapAI")
        }
        return file
    }
}
