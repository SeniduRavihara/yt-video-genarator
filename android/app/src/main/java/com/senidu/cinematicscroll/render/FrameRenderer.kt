package com.senidu.cinematicscroll.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.Surface
import com.senidu.cinematicscroll.Quality
import com.senidu.cinematicscroll.visibleTiles
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil

/**
 * Draws video frames onto the encoder's surface with the GPU. The tall story is cut into
 * tiles that are painted once each, so long stories use little memory.
 * Must be created, used and released on one thread.
 */
class FrameRenderer(surface: Surface, private val art: StoryArt, private val quality: Quality) {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private val artHeight = ceil(art.height * quality.scale).toInt()
    private val textures = mutableMapOf<Int, Int>()
    private val bitmap: Bitmap
    private val quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        // One extra row above and below lets neighbouring tiles blend without a visible seam.
        bitmap = Bitmap.createBitmap(quality.width, TILE + 2, Bitmap.Config.ARGB_8888)
        try {
            openEgl(surface)
            program = createProgram()
        } catch (error: Throwable) {
            release()
            throw error
        }
    }

    fun drawFrame(top: Float, timeNanos: Long) {
        val background = art.look.background
        GLES20.glViewport(0, 0, quality.width, quality.height)
        GLES20.glClearColor(
            (background shr 16 and 255) / 255f, (background shr 8 and 255) / 255f, (background and 255) / 255f, 1f,
        )
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        val visible = visibleTiles(top, quality.height, TILE, artHeight)
        textures.keys.filter { it !in visible }.forEach { index ->
            GLES20.glDeleteTextures(1, intArrayOf(textures.remove(index)!!), 0)
        }
        for (index in visible) {
            val texture = textures.getOrPut(index) { paintTile(index) }
            drawTile(texture, index * TILE - top)
        }
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "The phone's graphics chip could not draw a frame." }
        EGLExt.eglPresentationTimeANDROID(display, window, timeNanos)
        check(EGL14.eglSwapBuffers(display, window)) { "The video encoder stopped accepting frames." }
    }

    private fun paintTile(index: Int): Int {
        bitmap.eraseColor(art.look.background)
        val canvas = Canvas(bitmap)
        canvas.scale(quality.scale, quality.scale)
        art.draw(canvas, (index * TILE - 1) / quality.scale, bitmap.height / quality.scale)

        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return id[0]
    }

    private fun drawTile(texture: Int, y: Float) {
        val upper = 1f - 2f * y / quality.height
        val lower = 1f - 2f * (y + TILE) / quality.height
        val v0 = 1f / (TILE + 2)
        val v1 = (TILE + 1f) / (TILE + 2)
        quad.clear()
        // x, y, u, v for each corner of a triangle strip.
        quad.put(floatArrayOf(-1f, upper, 0f, v0, 1f, upper, 1f, v0, -1f, lower, 0f, v1, 1f, lower, 1f, v1))
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        quad.position(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(0)
        quad.position(2)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun openEgl(surface: Surface) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "Could not start the graphics chip." }
        val configs = arrayOfNulls<EGLConfig>(1)
        val found = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, found, 0) && found[0] > 0) {
            "This phone cannot draw into its video encoder."
        }
        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        check(context != EGL14.EGL_NO_CONTEXT) { "Could not open the graphics chip." }
        window = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(window != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, window, window, context)) {
            "Could not connect the graphics chip to the video encoder."
        }
    }

    private fun createProgram(): Int {
        fun shader(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "Graphics setup failed: ${GLES20.glGetShaderInfoLog(shader)}" }
            return shader
        }
        val id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, shader(GLES20.GL_VERTEX_SHADER, """
            attribute vec2 position; attribute vec2 uv; varying highp vec2 at;
            void main() { gl_Position = vec4(position, 0.0, 1.0); at = uv; }"""))
        GLES20.glAttachShader(id, shader(GLES20.GL_FRAGMENT_SHADER, """
            precision mediump float; varying highp vec2 at; uniform sampler2D picture;
            void main() { gl_FragColor = texture2D(picture, at); }"""))
        GLES20.glBindAttribLocation(id, 0, "position")
        GLES20.glBindAttribLocation(id, 1, "uv")
        GLES20.glLinkProgram(id)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "Graphics setup failed: ${GLES20.glGetProgramInfoLog(id)}" }
        return id
    }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            // The display is shared with the app's own UI, so it is not terminated.
            display = EGL14.EGL_NO_DISPLAY
        }
        bitmap.recycle()
    }

    private companion object {
        const val TILE = 1024
    }
}
