package com.bharatbussim.game.ui

import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

/**
 * High-performance OpenGL ES 3.0 EGLConfigChooser.
 *
 * Mobile TBDR GPUs (Adreno/Mali/PowerVR) waste substantial tile memory bandwidth if FBO 0 is
 * allocated with 4x MSAA while High/Ultra render the 3D scene to an offscreen single-sample
 * HDR FBO and blit a fullscreen composite quad. We therefore prefer a crisp RGBA8 + 24-bit
 * depth ES 3.0 surface with 0x MSAA by default (with optional 2x MSAA only when explicitly
 * requested and cheap).
 */
internal class MsaaEglConfigChooser(
    private val preferCheap2xMsaa: Boolean = false
) : GLSurfaceView.EGLConfigChooser {

    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val es3NoMsaa = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 8,
            EGL10.EGL_DEPTH_SIZE, 24,
            EGL10.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL10.EGL_NONE
        )
        val es3Cheap2xMsaa = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 8,
            EGL10.EGL_DEPTH_SIZE, 24,
            EGL10.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL10.EGL_SAMPLE_BUFFERS, 1,
            EGL10.EGL_SAMPLES, 2,
            EGL10.EGL_NONE
        )
        val es2NoMsaa = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 8,
            EGL10.EGL_DEPTH_SIZE, 24,
            EGL10.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL10.EGL_NONE
        )
        val fallback16Bit = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_DEPTH_SIZE, 16,
            EGL10.EGL_NONE
        )

        val attempts = if (preferCheap2xMsaa) {
            arrayOf(es3Cheap2xMsaa, es3NoMsaa, es2NoMsaa, fallback16Bit)
        } else {
            arrayOf(es3NoMsaa, es2NoMsaa, fallback16Bit)
        }

        val numConfig = IntArray(1)
        val configs = arrayOfNulls<EGLConfig>(1)
        for (spec in attempts) {
            if (egl.eglChooseConfig(display, spec, configs, 1, numConfig) && numConfig[0] > 0) {
                val cfg = configs[0]
                if (cfg != null) return cfg
            }
        }
        throw IllegalArgumentException("No matching EGLConfig found for OpenGL ES 3.0")
    }
}
