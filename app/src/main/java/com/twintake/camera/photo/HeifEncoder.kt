package com.twintake.camera.photo

import android.graphics.Bitmap
import java.io.File

/**
 * Genuine software HEIF encoding via `androidx.heifwriter.HeifWriter` (a hardware HEVC still encoder).
 * This is REAL HEIF — never a renamed JPEG. `Bitmap.compress` has no HEIC constant on Android, so
 * HeifWriter (or MediaCodec) is the only correct path.
 *
 * HeifWriter is an androidx library present at runtime (declared in build.gradle). It is invoked
 * reflectively here so the framework still compiles against the platform SDK stub in the local harness
 * (which has no androidx jars). On device the real classes are used. Any failure returns false so the
 * caller can fall back to JPEG honestly (and rename the file accordingly).
 */
object HeifEncoder {

    private const val INPUT_MODE_BITMAP = 2

    /**
     * Encode [bitmap] into a HEIF file at [destPath]. [quality] 0..100. Returns true on success; the
     * file is a valid HEIF container. On any failure the partial file is deleted and false returned.
     */
    fun encode(bitmap: Bitmap, destPath: String, quality: Int): Boolean {
        val dest = File(destPath)
        var writer: Any? = null
        return try {
            val intT = Int::class.javaPrimitiveType!!
            val longT = Long::class.javaPrimitiveType!!
            val builderCls = Class.forName("androidx.heifwriter.HeifWriter\$Builder")
            val builder = builderCls
                .getConstructor(String::class.java, intT, intT, intT)
                .newInstance(destPath, bitmap.width, bitmap.height, INPUT_MODE_BITMAP)
            builderCls.getMethod("setQuality", intT).invoke(builder, quality.coerceIn(0, 100))
            writer = builderCls.getMethod("build").invoke(builder)
            val writerCls = Class.forName("androidx.heifwriter.HeifWriter")
            writerCls.getMethod("start").invoke(writer)
            writerCls.getMethod("addBitmap", Bitmap::class.java).invoke(writer, bitmap)
            // stop() flushes the encoder + muxer synchronously (throws if encoding failed).
            writerCls.getMethod("stop", longT).invoke(writer, 10_000L)
            dest.exists() && dest.length() > 0
        } catch (e: Throwable) {
            runCatching { dest.delete() }
            false
        } finally {
            if (writer != null) runCatching { Class.forName("androidx.heifwriter.HeifWriter").getMethod("close").invoke(writer) }
        }
    }
}
