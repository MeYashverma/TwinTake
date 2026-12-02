package com.twintake.camera.gl

import android.opengl.GLES20

/**
 * An offscreen color render target (texture + FBO). Used (Iteration 18) to render the graded/zoomed
 * back crop ONCE per frame, then cheap-blit it to both 4K encoders — halving the expensive external-OES
 * sampling + sharpen/grade passes at 4K. Creation never throws; [isValid] gates use so the renderer
 * falls back to direct draws if the driver rejects the FBO.
 */
class FrameTarget(val width: Int, val height: Int) {
    var texture: Int = 0
        private set
    private var fbo: Int = 0
    var isValid: Boolean = false
        private set

    init {
        runCatching {
            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            val fb = IntArray(1)
            GLES20.glGenFramebuffers(1, fb, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
            val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            if (status == GLES20.GL_FRAMEBUFFER_COMPLETE) {
                texture = tex[0]; fbo = fb[0]; isValid = true
            } else {
                GLES20.glDeleteTextures(1, tex, 0); GLES20.glDeleteFramebuffers(1, fb, 0)
            }
        }
    }

    /** Bind as the current draw target. Caller restores the window/pbuffer afterwards. */
    fun bind() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glViewport(0, 0, width, height)
    }

    fun release() {
        if (fbo != 0) runCatching { GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0) }
        if (texture != 0) runCatching { GLES20.glDeleteTextures(1, intArrayOf(texture), 0) }
        fbo = 0; texture = 0; isValid = false
    }
}
