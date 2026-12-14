package com.bhinneka.capai

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.PassthroughShaderProgram

/**
 * Batas fps tanpa menyimpan tekstur sendiri. Efek bawaan Media3 1.11 gagal pada ekspor
 * lebih dari satu klip (androidx/media#3534).
 */
@OptIn(UnstableApi::class)
class FrameLimitEffect(private val fps: Int) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        object : PassthroughShaderProgram() {
            private val limiter = FrameLimiter(fps)

            override fun queueInputFrame(
                glObjectsProvider: GlObjectsProvider,
                inputTexture: GlTextureInfo,
                presentationTimeUs: Long,
            ) {
                if (limiter.keep(presentationTimeUs)) {
                    super.queueInputFrame(glObjectsProvider, inputTexture, presentationTimeUs)
                } else {
                    inputListener.onInputFrameProcessed(inputTexture)
                    inputListener.onReadyToAcceptInputFrame()
                }
            }

            override fun signalEndOfCurrentInputStream() {
                limiter.reset()
                super.signalEndOfCurrentInputStream()
            }

            override fun flush() {
                limiter.reset()
                super.flush()
            }
        }
}
