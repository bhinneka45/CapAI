package com.bhinneka.capai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Membaca frame video secara berurutan dengan decoder perangkat keras, lalu menggambarnya lewat GPU menjadi
 * bitmap ukuran [outWidth] x [outHeight]. Konversi warna dan format (termasuk 10-bit) diurus GPU, jadi tidak
 * bergantung pada susunan byte decoder. Hanya bisa maju: [frameAt] harus dipanggil dengan waktu yang tidak
 * mundur. Semua kerja GL berjalan di thread sendiri supaya tidak mengganggu GL milik Transformer.
 */
class SequentialFrameDecoder(
    private val context: Context,
    private val uri: Uri,
    private val startMs: Long,
    private val outWidth: Int,
    private val outHeight: Int,
) : AutoCloseable {
    private val glThread = HandlerThread("capai-overlay-gl").apply { start() }
    private val glHandler = Handler(glThread.looper)
    private val callbackThread = HandlerThread("capai-overlay-cb").apply { start() }
    private val callbackHandler = Handler(callbackThread.looper)

    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private var rotation = 0
    private val info = MediaCodec.BufferInfo()
    private var inputDone = false
    private var outputDone = false
    private var pendingIndex = -1
    private var pendingUs = 0L
    private var last: Bitmap? = null

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var texture = 0
    private var program = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    @Volatile private var frameLatch = CountDownLatch(1)
    private val transform = FloatArray(16)
    private val vertices = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val pixels = ByteBuffer.allocateDirect(outWidth * outHeight * 4).order(ByteOrder.nativeOrder())
    private val argb = IntArray(outWidth * outHeight)

    init {
        try {
            onGl {
                setupEgl()
                setupGl()
                val track = openTrack()
                val format = extractor.getTrackFormat(track)
                // Putaran sudah dimasukkan MediaCodec ke matriks SurfaceTexture; menerapkannya lagi membuat gambar miring 90 derajat.
                rotation = 0
                buildVertices()
                val st = SurfaceTexture(texture)
                st.setOnFrameAvailableListener({ frameLatch.countDown() }, callbackHandler)
                surfaceTexture = st
                surface = Surface(st)
                val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                codec = decoder
                decoder.configure(format, surface, null, 0)
                decoder.start()
                extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun <T> onGl(block: () -> T): T {
        var result: Result<T>? = null
        val done = CountDownLatch(1)
        glHandler.post {
            result = runCatching(block)
            done.countDown()
        }
        done.await()
        return result!!.getOrThrow()
    }

    private fun openTrack(): Int {
        extractor.setDataSource(context, uri, null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        } ?: throw IllegalStateException("Tidak ada trek video")
        extractor.selectTrack(track)
        return track
    }

    private fun setupEgl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "EGL display tidak ada" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL gagal dimulai" }
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) { "EGL config tidak ada" }
        eglContext = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        eglSurface = EGL14.eglCreatePbufferSurface(
            display, configs[0], intArrayOf(EGL14.EGL_WIDTH, outWidth, EGL14.EGL_HEIGHT, outHeight, EGL14.EGL_NONE), 0,
        )
        check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)) { "EGL gagal dipakai" }
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] != 0) { "Shader gagal: " + GLES20.glGetShaderInfoLog(shader) }
        return shader
    }

    private fun setupGl() {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        texture = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val vertex = compile(
            GLES20.GL_VERTEX_SHADER,
            "uniform mat4 uST; attribute vec4 aPos; attribute vec2 aTex; varying vec2 vTex;" +
                "void main(){ gl_Position = aPos; vTex = (uST * vec4(aTex, 0.0, 1.0)).xy; }",
        )
        val fragment = compile(
            GLES20.GL_FRAGMENT_SHADER,
            "#extension GL_OES_EGL_image_external : require\n" +
                "precision mediump float; varying vec2 vTex; uniform samplerExternalOES sTexture;" +
                "void main(){ gl_FragColor = texture2D(sTexture, vTex); }",
        )
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] != 0) { "Program GL gagal ditautkan" }
    }

    /** Empat sudut (kiri-bawah, kanan-bawah, kiri-atas, kanan-atas) beserta titik sampel di video sumber menurut putarannya. */
    private fun buildVertices() {
        val corners = arrayOf(floatArrayOf(-1f, -1f, 0f, 1f), floatArrayOf(1f, -1f, 1f, 1f), floatArrayOf(-1f, 1f, 0f, 0f), floatArrayOf(1f, 1f, 1f, 0f))
        vertices.clear()
        for (corner in corners) {
            val du = corner[2]
            val dv = corner[3]
            // (fx, fy): titik di video sumber dengan asal di kiri-atas.
            val fx: Float
            val fy: Float
            when (rotation) {
                90 -> { fx = dv; fy = 1f - du }
                180 -> { fx = 1f - du; fy = 1f - dv }
                270 -> { fx = 1f - dv; fy = du }
                else -> { fx = du; fy = dv }
            }
            vertices.put(corner[0]).put(corner[1]).put(fx).put(1f - fy)
        }
        vertices.position(0)
    }

    private fun feedInput() {
        if (inputDone) return
        val decoder = codec ?: return
        val index = decoder.dequeueInputBuffer(0)
        if (index < 0) return
        val buffer = decoder.getInputBuffer(index) ?: return
        val size = extractor.readSampleData(buffer, 0)
        if (size < 0) {
            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
        } else {
            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
            extractor.advance()
        }
    }

    /** Frame terakhir yang waktunya tidak melewati [targetMs] (waktu di video sumber); null kalau belum ada. */
    fun frameAt(targetMs: Long): Bitmap? = onGl {
        val decoder = codec ?: return@onGl last
        val targetUs = targetMs * 1000
        var candidate = -1
        var guard = 0
        while (guard++ < MAX_STEPS) {
            if (pendingIndex >= 0) {
                if (pendingUs <= targetUs) {
                    if (candidate >= 0) decoder.releaseOutputBuffer(candidate, false)
                    candidate = pendingIndex
                    pendingIndex = -1
                } else {
                    break
                }
            }
            if (outputDone) break
            feedInput()
            val index = decoder.dequeueOutputBuffer(info, 10_000)
            if (index < 0) continue
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            if (info.size == 0) {
                decoder.releaseOutputBuffer(index, false)
                continue
            }
            pendingIndex = index
            pendingUs = info.presentationTimeUs
        }
        if (candidate >= 0) {
            frameLatch = CountDownLatch(1)
            decoder.releaseOutputBuffer(candidate, true)
            if (frameLatch.await(1500, TimeUnit.MILLISECONDS)) {
                surfaceTexture?.updateTexImage()
                last = draw()
            }
        }
        last
    }

    private fun draw(): Bitmap {
        surfaceTexture?.getTransformMatrix(transform)
        GLES20.glViewport(0, 0, outWidth, outHeight)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uST"), 1, false, transform, 0)
        val position = GLES20.glGetAttribLocation(program, "aPos")
        val tex = GLES20.glGetAttribLocation(program, "aTex")
        vertices.position(0)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(position)
        vertices.position(2)
        GLES20.glVertexAttribPointer(tex, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(tex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        pixels.clear()
        GLES20.glReadPixels(0, 0, outWidth, outHeight, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        // Hasil GL mulai dari baris paling bawah, jadi dibalik saat dipindah ke bitmap.
        for (y in 0 until outHeight) {
            val from = (outHeight - 1 - y) * outWidth * 4
            for (x in 0 until outWidth) {
                val i = from + x * 4
                val r = pixels.get(i).toInt() and 0xFF
                val g = pixels.get(i + 1).toInt() and 0xFF
                val b = pixels.get(i + 2).toInt() and 0xFF
                argb[y * outWidth + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(argb, outWidth, outHeight, Bitmap.Config.ARGB_8888)
    }

    override fun close() {
        val release = Runnable {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { surface?.release() }
            runCatching { surfaceTexture?.release() }
            runCatching { extractor.release() }
            if (display != EGL14.EGL_NO_DISPLAY) {
                runCatching {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
                    EGL14.eglTerminate(display)
                }
            }
            codec = null
            display = EGL14.EGL_NO_DISPLAY
        }
        val done = CountDownLatch(1)
        if (glHandler.post { release.run(); done.countDown() }) done.await(3, TimeUnit.SECONDS)
        glThread.quitSafely()
        callbackThread.quitSafely()
    }

    private companion object {
        const val MAX_STEPS = 20_000
    }
}
