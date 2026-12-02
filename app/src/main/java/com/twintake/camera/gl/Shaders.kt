package com.twintake.camera.gl

import android.opengl.GLES11Ext
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * One external-OES program handles every draw: crop/warp/mirror via the texture matrix, optional
 * radial lens blur (creative, recorded), optional high-zoom sharpen (detail enhancement), and an
 * optional rounded-rect mask for the front-camera PiP. Overlays (grid/level/etc.) are NOT here —
 * they live in Compose and are never recorded.
 */
class FrameProgram {

    private var program = 0
    private var aPosition = 0
    private var aTexCoord = 0
    private var uTexMatrix = 0
    private var uTexel = 0
    private var uSharpen = 0
    private var uBlur = 0
    private var uRounded = 0
    private var uRadius = 0
    private var uResolution = 0
    private var uSolid = 0
    private var uSolidColor = 0
    private var uWarmth = 0
    private var uTint = 0
    private var uSat = 0
    private var uContrast = 0
    private var uBright = 0

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            // x, y, u, v  — unit quad, texcoords 0..1
            put(floatArrayOf(-1f, -1f, 0f, 0f))
            put(floatArrayOf(1f, -1f, 1f, 0f))
            put(floatArrayOf(-1f, 1f, 0f, 1f))
            put(floatArrayOf(1f, 1f, 1f, 1f))
            position(0)
        }

    fun init() {
        program = GlUtil.buildProgram(VERTEX, FRAGMENT)
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
        uTexel = GLES20.glGetUniformLocation(program, "uTexel")
        uSharpen = GLES20.glGetUniformLocation(program, "uSharpen")
        uBlur = GLES20.glGetUniformLocation(program, "uBlur")
        uRounded = GLES20.glGetUniformLocation(program, "uRounded")
        uRadius = GLES20.glGetUniformLocation(program, "uRadius")
        uResolution = GLES20.glGetUniformLocation(program, "uResolution")
        uSolid = GLES20.glGetUniformLocation(program, "uSolid")
        uSolidColor = GLES20.glGetUniformLocation(program, "uSolidColor")
        uWarmth = GLES20.glGetUniformLocation(program, "uWarmth")
        uTint = GLES20.glGetUniformLocation(program, "uTint")
        uSat = GLES20.glGetUniformLocation(program, "uSat")
        uContrast = GLES20.glGetUniformLocation(program, "uContrast")
        uBright = GLES20.glGetUniformLocation(program, "uBright")
    }

    /**
     * Set the Photographic Styles grade uniforms (persist across draws until changed). Applied only to
     * texture samples (solid overlays return early), so the guide rect / overlays are never graded.
     * Called once per frame by the renderer; cheap (5 uniform floats).
     */
    fun setGrade(g: com.twintake.camera.domain.StyleGrade) {
        GLES20.glUseProgram(program)
        GLES20.glUniform1f(uWarmth, g.warmth)
        GLES20.glUniform1f(uTint, g.tint)
        GLES20.glUniform1f(uSat, g.saturation)
        GLES20.glUniform1f(uContrast, g.contrast)
        GLES20.glUniform1f(uBright, g.brightness)
    }

    fun draw(textureId: Int, texMatrix: FloatArray, texelW: Float, texelH: Float,
             sharpen: Float, blur: Float, rounded: Boolean, radius: Float,
             resW: Float = 1f, resH: Float = 1f) {
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

        quad.position(0)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aPosition)
        quad.position(2)
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aTexCoord)

        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0)
        GLES20.glUniform2f(uTexel, texelW, texelH)
        GLES20.glUniform1f(uSharpen, sharpen)
        GLES20.glUniform1f(uBlur, blur)
        GLES20.glUniform1f(uRounded, if (rounded) 1f else 0f)
        GLES20.glUniform1f(uRadius, radius)          // corner radius in WINDOW pixels
        GLES20.glUniform2f(uResolution, resW, resH)  // window size in pixels (for aspect-correct SDF)
        GLES20.glUniform1f(uSolid, 0f)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPosition)
        GLES20.glDisableVertexAttribArray(aTexCoord)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
    }

    /** Draw the unit quad as a flat color (used for the zoom tracking box). Caller sets viewport. */
    fun drawSolid(r: Float, g: Float, b: Float, a: Float) {
        GLES20.glUseProgram(program)
        quad.position(0)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aPosition)
        quad.position(2)
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aTexCoord)
        GLES20.glUniform1f(uSolid, 1f)
        GLES20.glUniform1f(uRounded, 0f)   // solid overlays (guide rect) are never SDF-clipped
        GLES20.glUniform4f(uSolidColor, r, g, b, a)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glUniform1f(uSolid, 0f)
        GLES20.glDisableVertexAttribArray(aPosition)
        GLES20.glDisableVertexAttribArray(aTexCoord)
    }

    fun release() {
        if (program != 0) GLES20.glDeleteProgram(program)
        program = 0
    }

    companion object {
        private const val VERTEX = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            varying vec2 vLocal;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
                vLocal = aTexCoord.xy;
            }
        """

        private const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            varying vec2 vLocal;
            uniform samplerExternalOES uTexture;
            uniform vec2 uTexel;
            uniform float uSharpen;
            uniform float uBlur;
            uniform float uRounded;
            uniform float uRadius;
            uniform vec2 uResolution;
            uniform float uSolid;
            uniform vec4 uSolidColor;
            uniform float uWarmth;
            uniform float uTint;
            uniform float uSat;
            uniform float uContrast;
            uniform float uBright;

            vec4 sample(vec2 uv) { return texture2D(uTexture, uv); }

            void main() {
                if (uSolid > 0.5) { gl_FragColor = uSolidColor; return; }
                vec4 c = sample(vTexCoord);
                if (uBlur > 0.001) {
                    // Radial lens-style blur: center stays sharp, edges soften.
                    float d = distance(vLocal, vec2(0.5));
                    float r = uBlur * smoothstep(0.12, 0.62, d) * 14.0;
                    vec2 px = uTexel * r;
                    vec4 sum = c;
                    sum += sample(vTexCoord + vec2( px.x, 0.0));
                    sum += sample(vTexCoord + vec2(-px.x, 0.0));
                    sum += sample(vTexCoord + vec2(0.0,  px.y));
                    sum += sample(vTexCoord + vec2(0.0, -px.y));
                    sum += sample(vTexCoord + vec2( px.x,  px.y) * 0.7);
                    sum += sample(vTexCoord + vec2(-px.x,  px.y) * 0.7);
                    sum += sample(vTexCoord + vec2( px.x, -px.y) * 0.7);
                    sum += sample(vTexCoord + vec2(-px.x, -px.y) * 0.7);
                    c = sum / 9.0;
                } else if (uSharpen > 0.001) {
                    // Unsharp mask for detail-enhanced digital zoom.
                    vec2 px = uTexel;
                    vec4 n = sample(vTexCoord + vec2(0.0, px.y));
                    vec4 s = sample(vTexCoord - vec2(0.0, px.y));
                    vec4 e = sample(vTexCoord + vec2(px.x, 0.0));
                    vec4 w = sample(vTexCoord - vec2(px.x, 0.0));
                    float k = uSharpen * 0.6;
                    c = clamp(c * (1.0 + 4.0 * k) - (n + s + e + w) * k, 0.0, 1.0);
                }
                // Photographic Styles grade (Iteration 17): warmth/tint -> saturation -> contrast/bright.
                // Neutral (all 0) is a no-op. Applied to preview AND recording (WYSIWYG).
                if (abs(uWarmth) + abs(uTint) + abs(uSat) + abs(uContrast) + abs(uBright) > 0.001) {
                    c.r *= 1.0 + uWarmth * 0.18;
                    c.b *= 1.0 - uWarmth * 0.18;
                    c.g *= 1.0 + uTint * 0.12;
                    c.r *= 1.0 - uTint * 0.06;
                    c.b *= 1.0 - uTint * 0.06;
                    float luma = dot(c.rgb, vec3(0.299, 0.587, 0.114));
                    c.rgb = mix(vec3(luma), c.rgb, clamp(1.0 + uSat, 0.0, 2.0));
                    c.rgb = (c.rgb - 0.5) * (1.0 + uContrast * 0.5) + 0.5 + uBright * 0.25;
                    c.rgb = clamp(c.rgb, 0.0, 1.0);
                }
                if (uRounded > 0.5) {
                    // Window-space rounded-rect SDF (gl_FragCoord is in window pixels, y-up), so the
                    // corners are circular regardless of window aspect AND independent of the cover
                    // virtual-viewport overflow. Discarded fragments keep the TRANSPARENT clear color
                    // (alpha 0), so the rounded corners genuinely reveal the main preview behind them.
                    vec2 halfSize = uResolution * 0.5;
                    vec2 p = abs(gl_FragCoord.xy - halfSize) - (halfSize - vec2(uRadius));
                    float dist = length(max(p, 0.0)) - uRadius;
                    if (dist > 0.0) discard;
                }
                gl_FragColor = vec4(c.rgb, 1.0);
            }
        """
    }
}

/**
 * Minimal textured-quad blit (sampler2D) for copying an offscreen [FrameTarget] to an output window
 * (Iteration 18). No crop/warp/grade — the source FBO already contains the upright graded crop; the
 * caller sets the cover-clip viewport. Cheap (single sample), so 4K encoder blits cost far less than
 * re-sampling the external OES camera texture with sharpen/grade.
 */
class BlitProgram {
    private var program = 0
    private var aPosition = 0
    private var aTexCoord = 0
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 0f, 0f))
            put(floatArrayOf(1f, -1f, 1f, 0f))
            put(floatArrayOf(-1f, 1f, 0f, 1f))
            put(floatArrayOf(1f, 1f, 1f, 1f))
            position(0)
        }

    fun init() {
        program = GlUtil.buildProgram(VERT, FRAG)
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
    }

    fun draw(textureId: Int) {
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        quad.position(0)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aPosition)
        quad.position(2)
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aTexCoord)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPosition)
        GLES20.glDisableVertexAttribArray(aTexCoord)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    fun release() { if (program != 0) GLES20.glDeleteProgram(program); program = 0 }

    companion object {
        private const val VERT = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            varying vec2 vTexCoord;
            void main() { gl_Position = aPosition; vTexCoord = aTexCoord.xy; }
        """
        private const val FRAG = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D uTexture;
            void main() { gl_FragColor = texture2D(uTexture, vTexCoord); }
        """
    }
}

object GlUtil {
    fun buildProgram(vertex: String, fragment: String): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, vertex)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw RuntimeException("program link failed: $log")
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return program
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw RuntimeException("shader compile failed: $log")
        }
        return shader
    }

    fun createOesTexture(): Int {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex[0])
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return tex[0]
    }
}
