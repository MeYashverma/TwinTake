package com.twintake.camera.gl

import android.opengl.EGL14
import android.opengl.EGLSurface
import android.view.Surface

/** A drawable window backed by an Android Surface (preview or encoder input). */
class WindowSurface(private val core: EglCore, surface: Surface) {

    private var eglSurface: EGLSurface = core.createWindowSurface(surface)
    var width: Int = 0
        private set
    var height: Int = 0
        private set

    fun makeCurrent() {
        core.makeCurrent(eglSurface)
        val w = IntArray(1)
        val h = IntArray(1)
        EGL14.eglQuerySurface(core.displayHandle, eglSurface, EGL14.EGL_WIDTH, w, 0)
        EGL14.eglQuerySurface(core.displayHandle, eglSurface, EGL14.EGL_HEIGHT, h, 0)
        width = w[0]
        height = h[0]
    }

    fun swap(presentationTimeNs: Long): Boolean {
        core.setPresentationTime(eglSurface, presentationTimeNs)
        return core.swapBuffers(eglSurface)
    }

    fun release() {
        core.releaseSurface(eglSurface)
        eglSurface = EGL14.EGL_NO_SURFACE
    }
}
