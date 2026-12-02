package com.twintake.camera.gl

import android.opengl.EGL14
import android.opengl.EGLSurface
import android.view.Surface

/**
 * A drawable window backed by an Android Surface (preview or encoder input).
 *
 * Defensive by design: creation never throws (an invalid Surface yields EGL_NO_SURFACE), and
 * [makeCurrent]/[swap] return false instead of throwing when the surface is gone. The render thread
 * checks [isValid] and the makeCurrent result before every draw, so a Surface destroyed/resized by a
 * Compose AndroidView toggle can never crash the GL thread with an uncaught IllegalStateException.
 */
class WindowSurface(private val core: EglCore, private val surface: Surface) {

    private var eglSurface: EGLSurface =
        if (surface.isValid) core.createWindowSurface(surface) else EGL14.EGL_NO_SURFACE

    var width: Int = 0
        private set
    var height: Int = 0
        private set

    /** True only when both the Android Surface and the EGL window are alive. */
    val isValid: Boolean
        get() = eglSurface != EGL14.EGL_NO_SURFACE && surface.isValid

    /** Make this window current; returns false (no throw) if the surface is no longer drawable. */
    fun makeCurrent(): Boolean {
        if (!isValid) return false
        if (!core.makeCurrent(eglSurface)) return false
        val w = IntArray(1)
        val h = IntArray(1)
        EGL14.eglQuerySurface(core.displayHandle, eglSurface, EGL14.EGL_WIDTH, w, 0)
        EGL14.eglQuerySurface(core.displayHandle, eglSurface, EGL14.EGL_HEIGHT, h, 0)
        width = w[0]
        height = h[0]
        return width > 0 && height > 0
    }

    fun swap(presentationTimeNs: Long): Boolean {
        if (!isValid) return false
        return try {
            core.setPresentationTime(eglSurface, presentationTimeNs)
            core.swapBuffers(eglSurface)
        } catch (e: Exception) {
            false
        }
    }

    fun release() {
        if (eglSurface != EGL14.EGL_NO_SURFACE) {
            runCatching { core.releaseSurface(eglSurface) }
            eglSurface = EGL14.EGL_NO_SURFACE
        }
    }
}
