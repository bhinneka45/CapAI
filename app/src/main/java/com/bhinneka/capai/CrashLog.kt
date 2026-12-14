package com.bhinneka.capai

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Catatan galat yang hanya tersimpan di HP; dikirim hanya kalau pengguna membagikannya. */
object CrashLog {
    private const val LIMIT = 40_000

    private fun file(context: Context) = File(context.filesDir, "galat.txt")

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(app, "Crash", error.stackTraceToString())
            previous?.uncaughtException(thread, error)
        }
    }

    fun record(context: Context, kind: String, detail: String) {
        // Pencatat galat tidak boleh menimbulkan galat baru.
        runCatching {
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val entry = "== $kind · $time ==\n" +
                "CapAI ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
                "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n" +
                detail.take(LIMIT / 4) + "\n\n"
            file(context).writeText(keepNewest(entry, read(context), LIMIT))
        }
    }

    fun read(context: Context): String =
        runCatching { file(context).readText() }.getOrDefault("")

    fun clear(context: Context) {
        file(context).delete()
    }
}

/** Catatan terbaru di atas; yang paling lama terpotong lebih dulu. */
fun keepNewest(entry: String, older: String, limit: Int): String = (entry + older).take(limit)
