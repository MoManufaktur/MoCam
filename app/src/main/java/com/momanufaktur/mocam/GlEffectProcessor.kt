package com.momanufaktur.mocam

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import kotlin.math.abs

/**
 * OpenGL-Pipeline zwischen Kamera und Ausgaben (Vorschau + Videoencoder).
 * Wendet den Farbfilter an und brennt das Logo direkt in jedes Bild ein –
 * die Vorschau zeigt also exakt das, was aufgenommen wird.
 *
 * Das Logo wird im Koordinatensystem des aufrechten Bildes platziert
 * (0..1, Ursprung oben links) und für jede Ausgabe über die Sensorkoordinaten
 * zurückgerechnet. Dadurch landet es in Vorschau und Video an derselben Stelle.
 */
/** Einstellungen, die Vorschau- und Video-Prozessor gemeinsam lesen. */
class FxState {
    @Volatile var filter: Filter = Filters.ALL[0]
    /** Filter auch auf Logo, Bauchbinde und Gesichts-Objekte anwenden. */
    @Volatile var tintOverlays = false
    @Volatile var logoEnabled = false
    @Volatile var logoCx = 0.82f
    @Volatile var logoCy = 0.08f
    @Volatile var logoW = 0.28f
    @Volatile var logoAlpha = 1f
    /** Drehung Sensor -> aufrechtes Bild (meist 90 hinten, 270 vorne). */
    @Volatile var rotationDegrees = 90
    @Volatile var isFront = false
    /** Frontkamera spiegeln (links/rechts, wie ein Spiegel). */
    @Volatile var frontMirror = false
    @Volatile var previewFix = 0
    /** Video: Ausrichtung des Logos (0..7) und Spiegel-Korrektur des Bildes. */
    @Volatile var videoFix = 0
    @Volatile var videoFlip = false
    /** #6 Bauchbinde: Startzeit (uptimeMillis, 0 = aus) und Dauer. */
    @Volatile var lowerStartMs = 0L
    /** Bauchbinde dauerhaft einbrennen (ganze Aufnahme) */
    @Volatile var lowerAlways = false
    @Volatile var lowerDurationMs = 5000L
    @Volatile var lowerX = 0.04f
    /** #5 Zebra-Streifen (nur Vorschau). */
    @Volatile var zebra = false
    /** #3 Fokus-Peaking (nur Vorschau). */
    @Volatile var peaking = false
    @Volatile var lowerY = 0.86f
    @Volatile var lowerW = 0.80f
    /** #5 Zeitraffer: nur jedes n-te Bild ins Video, Zeitstempel zusammengeschoben. */
    @Volatile var timelapseFactor = 0
    @Volatile var timelapseActive = false
    @Volatile var timelapseGen = 0

    // ---- Hintergrund ersetzen (wie Zoom) ----
    /** 0 = aus, 1 = weichzeichnen, 2 = Foto, 3 = Video */
    @Volatile var bgMode = 0
    /** Stärke des Weichzeichners 0..1 */
    @Volatile var bgBlur = 0.5f
    /** Ausrichtung der Personen-Maske (0..7, wie die Grundeinstellung) – nur falls sie auf einem Gerät falsch sitzt */
    @Volatile var maskFix = 0
    @Volatile var bgImage: android.graphics.Bitmap? = null
    @Volatile var bgImageGen = 0
    @Volatile var bgVideoPath: String? = null
    @Volatile var bgVideoGen = 0
    /** Personen-Maske (1 Byte je Pixel, 255 = Person), Zeilen von oben nach unten im aufrechten Bild */
    @Volatile var mask: ByteBuffer? = null
    @Volatile var maskW = 0
    @Volatile var maskH = 0
    @Volatile var maskGen = 0
    @Volatile var maskTime = 0L
    val segBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Segmentierung (ML Kit), von der App gesetzt: Bild rein, Maske über Callback zurück (null = Fehler). */
    @Volatile var segmenter: ((android.graphics.Bitmap, (ByteBuffer?, Int, Int) -> Unit) -> Unit)? = null

    // ---- Gesichts-Effekte (Objekte + Sprechblase), gleiches Koordinatensystem wie die Maske ----
    @Volatile var faceEnabled = false
    /** Erkennung: bekommt ein aufrechtes Bild (gehört danach ihr), setzt faceBusy zurück. */
    @Volatile var faceDetector: ((android.graphics.Bitmap) -> Unit)? = null
    val faceBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile var faceTime = 0L
    @Volatile var faceLayer: android.graphics.Bitmap? = null
    @Volatile var faceLayerGen = 0
    @Volatile var faceLayerOn = false
    @Volatile var bubbleBmp: android.graphics.Bitmap? = null
    @Volatile var bubbleGen = 0
    @Volatile var bubbleOn = false
    /** x, y, Breite, Höhe (0..1) im aufrechten Erkennungsbild */
    @Volatile var bubbleRect = floatArrayOf(0f, 0f, 0f, 0f)
    /** Sprechblasen-Text zusätzlich spiegeln (falls er auf einem Gerät verkehrt herum steht) */
    @Volatile var bubbleFlipFix = false
    /** Vierteldrehungen vom Erkennungsbild in die aufrechte Objekt-Ebene (automatisch gelernt) */
    @Volatile var faceRot = 0
    /** Gleiche Drehung je Kamera – auch für Looks (Schnee fällt nach unten, Stempel steht richtig) */
    @Volatile var upRotFront = 3
    @Volatile var upRotBack = 0
    /** Ausrichtung der Looks je Kamera (Vierteldrehungen); wird beim Aufnehmen am Videobild gelernt */
    @Volatile var lookRotFront = 3
    @Volatile var lookRotBack = 1
    /** Meldung an die App, wenn eine Ausrichtung gelernt wurde (zum Speichern) */
    @Volatile var onLookRot: ((Boolean, Int) -> Unit)? = null

    // ---- Looks (Kino, Retro, Jahreszeiten, Stil) ----
    @Volatile var look: Looks.Params? = null
    /** Personen-Maske auch ohne Hintergrund-Austausch berechnen (Partikel hinter der Person) */
    @Volatile var maskNeeded = false
}

/**
 * @param burnLogo true = Video-Prozessor: brennt Logo (und Spiegel) ein.
 *                 false = Vorschau-Prozessor: nur Filter (Logo liegt dort als Bildschirm-Ebene).
 */
class GlEffectProcessor(private val state: FxState, private val burnLogo: Boolean) : SurfaceProcessor {

    private val thread = HandlerThread("MoCamGL").apply { start() }
    private val handler = Handler(thread.looper)
    val executor: Executor = Executor { handler.post(it) }

    /** Wird (auf dem GL-Thread) mit der Eingangsauflösung aufgerufen. */
    @Volatile var onInputSize: ((Int, Int) -> Unit)? = null

    // ---- Zustand: gemeinsam für Vorschau- und Video-Prozessor (FxState) ----
    var filter: Filter get() = state.filter; set(v) { state.filter = v }
    var tintOverlays: Boolean get() = state.tintOverlays; set(v) { state.tintOverlays = v }
    var logoEnabled: Boolean get() = state.logoEnabled; set(v) { state.logoEnabled = v }
    var logoCx: Float get() = state.logoCx; set(v) { state.logoCx = v }
    var logoCy: Float get() = state.logoCy; set(v) { state.logoCy = v }
    var logoW: Float get() = state.logoW; set(v) { state.logoW = v }
    var logoAlpha: Float get() = state.logoAlpha; set(v) { state.logoAlpha = v }
    var rotationDegrees: Int get() = state.rotationDegrees; set(v) { state.rotationDegrees = v }
    var isFront: Boolean get() = state.isFront; set(v) { state.isFront = v }
    var frontMirror: Boolean get() = state.frontMirror; set(v) { state.frontMirror = v }
    var previewFix: Int get() = state.previewFix; set(v) { state.previewFix = v }
    var videoFix: Int get() = state.videoFix; set(v) { state.videoFix = v }
    var videoFlip: Boolean get() = state.videoFlip; set(v) { state.videoFlip = v }

    @Volatile private var logoAspect = 1f // Höhe / Breite
    @Volatile private var hasLogo = false
    @Volatile private var hasLower = false
    @Volatile private var lowerAspect = 0.2f
    private var lowerTex = 0
    private var tlGen = -1
    private var tlCount = 0L
    private var tlRendered = 0L
    private var tlBase = 0L
    private var uLower = 0
    private var uLowerRect = 0
    private var uLowerAlpha = 0
    private var uZebra = 0
    private var uPeak = 0
    private var uTexel = 0

    // Hintergrund
    private var uBgMode = 0
    private var uMask = 0
    private var uMaskFix = 0
    private var uBgImg = 0
    private var uBgVid = 0
    private var uBgVidTex = 0
    private var uBgScale = 0
    private var uBlurR = 0
    private var maskTex = 0
    private var faceTex = 0
    private var bubbleTex = 0
    private var localFaceGen = -1
    private var localBubbleGen = -1
    private var uFace = 0
    private var uFaceTex = 0
    private var uBubOn = 0
    private var uBubTex = 0
    private var uBub = 0
    private var uBubFlip = 0
    private var uFaceRot = 0
    private var bgImgTex = 0
    private var bgVidTex = 0
    private var localMaskGen = -1
    private var localImgGen = -1
    private var bgImgAspect = 1f
    private var localVidGen = -1
    private var bgPlayer: android.media.MediaPlayer? = null
    private var bgVidSt: SurfaceTexture? = null
    private var bgVidSurface: Surface? = null
    private var bgVidAspect = 1f
    private val bgVidMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var segProgram = 0
    private var segFbo = 0
    private var segTex = 0
    private var segW = 0
    private var segH = 0

    // ---- EGL / GL ----
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
    private var glReady = false
    private var released = false

    private var program = 0
    private var aPos = 0
    private var aUv = 0
    private var uAdd = 0
    private var uTex = 0
    private var uCam = 0
    private var uColor = 0
    private var uOff = 0
    private var uTintAll = 0
    private var uLogo = 0
    private var uHasLogo = 0
    private var uRot = 0
    private var uRect = 0
    private var uAlpha = 0
    private var uPMin = 0
    private var uFix = 0
    private var uWantMirror = 0
    private var uPRange = 0
    private var logoTex = 0

    private class Input(val st: SurfaceTexture, val surface: Surface, val tex: Int, val w: Int, val h: Int)

    private var input: Input? = null
    private val outputs = LinkedHashMap<SurfaceOutput, EGLSurface>()

    private val stMatrix = FloatArray(16)
    private val addMatrix = FloatArray(16)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val colorCm = FloatArray(9)

    private val quadPos = floatBuffer(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    private val quadUv = floatBuffer(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)


    // ------------------------------------------------------------------
    // SurfaceProcessor
    // ------------------------------------------------------------------

    override fun onInputSurface(request: SurfaceRequest) {
        if (released || !glReady) {
            request.willNotProvideSurface()
            return
        }
        makeCurrentPbuffer()
        val tex = createOesTexture()
        val st = SurfaceTexture(tex)
        val res = request.resolution
        st.setDefaultBufferSize(res.width, res.height)
        val surface = Surface(st)
        val holder = Input(st, surface, tex, res.width, res.height)

        request.provideSurface(surface, executor) {
            st.setOnFrameAvailableListener(null)
            st.release()
            surface.release()
            if (!released) {
                makeCurrentPbuffer()
                GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
            }
            if (input === holder) input = null
        }
        st.setOnFrameAvailableListener({ onFrame(holder) }, handler)
        input = holder
        onInputSize?.invoke(res.width, res.height)
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        if (released || !glReady) {
            surfaceOutput.close()
            return
        }
        val surface = surfaceOutput.getSurface(executor) { event ->
            val out = event.surfaceOutput
            val egl = outputs.remove(out)
            lookFbos.remove(out)?.let {
                GLES20.glDeleteFramebuffers(1, intArrayOf(it[0]), 0); GLES20.glDeleteTextures(1, intArrayOf(it[1]), 0)
            }
            if (egl != null && !released) {
                makeCurrentPbuffer()
                EGL14.eglDestroySurface(display, egl)
            }
            out.close()
        }
        val egl = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (egl == null || egl == EGL14.EGL_NO_SURFACE) {
            Log.e(TAG, "eglCreateWindowSurface fehlgeschlagen: 0x" + Integer.toHexString(EGL14.eglGetError()))
            surfaceOutput.close()
            return
        }
        outputs[surfaceOutput] = egl
    }

    // ------------------------------------------------------------------
    // Öffentliche API
    // ------------------------------------------------------------------

    fun setLogo(bitmap: Bitmap?) {
        handler.post {
            if (released || !glReady) return@post
            makeCurrentPbuffer()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, logoTex)
            if (bitmap != null && !bitmap.isRecycled) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
                logoAspect = bitmap.height.toFloat() / bitmap.width.toFloat()
                hasLogo = true
            } else {
                uploadTransparentPixel()
                hasLogo = false
            }
        }
    }

    /** #6 Bauchbinde als Textur (nur der Video-Prozessor zeichnet sie). */
    fun setLowerThird(bitmap: Bitmap?) {
        handler.post {
            if (released || !glReady) return@post
            makeCurrentPbuffer()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lowerTex)
            if (bitmap != null && !bitmap.isRecycled) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
                lowerAspect = bitmap.height.toFloat() / bitmap.width.toFloat()
                hasLower = true
            } else {
                uploadTransparentPixel()
                hasLower = false
            }
        }
    }

    fun release() {
        handler.post {
            if (released) return@post
            released = true
            if (glReady) {
                makeCurrentPbuffer()
                for ((out, egl) in outputs) {
                    EGL14.eglDestroySurface(display, egl)
                    out.close()
                }
                outputs.clear()
                input?.let {
                    it.st.setOnFrameAvailableListener(null)
                    it.st.release()
                    it.surface.release()
                }
                input = null
                releaseBgVideo()
                GLES20.glDeleteProgram(program)
                if (segProgram != 0) GLES20.glDeleteProgram(segProgram)
                GLES20.glDeleteTextures(2, intArrayOf(logoTex, lowerTex), 0)
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, pbuffer)
                EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
                EGL14.eglTerminate(display)
            }
            thread.quitSafely()
        }
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    private fun onFrame(holder: Input) {
        if (released || input !== holder) return
        makeCurrentPbuffer()
        try {
            holder.st.updateTexImage()
        } catch (e: Exception) {
            Log.w(TAG, "updateTexImage", e)
            return
        }
        holder.st.getTransformMatrix(stMatrix)
        var timestamp = holder.st.timestamp

        // #5 Zeitraffer (nur Video-Prozessor): Bilder auslassen, Zeit auf 30 fps zusammenschieben
        if (burnLogo) {
            val f = state.timelapseFactor
            if (f > 1 && state.timelapseActive) {
                if (tlGen != state.timelapseGen) {
                    tlGen = state.timelapseGen
                    tlCount = 0L
                    tlRendered = 0L
                    tlBase = timestamp
                }
                val skip = tlCount % f != 0L
                tlCount++
                if (skip) return
                timestamp = tlBase + tlRendered * 33_333_333L
                tlRendered++
            }
        }

        prepareBackground()
        prepareFace()
        for ((out, egl) in outputs) {
            if (!EGL14.eglMakeCurrent(display, egl, egl, context)) continue
            out.updateTransformMatrix(addMatrix, identity)
            val lk = state.look
            if (lk != null && lookProg.program != 0) {
                val fb = fboFor(out)
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0])
                GLES20.glViewport(0, 0, out.size.width, out.size.height)
                draw(holder, out, overlays = false)
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                GLES20.glViewport(0, 0, out.size.width, out.size.height)
                drawLook(out, fb[1], lk)
            } else {
                GLES20.glViewport(0, 0, out.size.width, out.size.height)
                draw(holder, out)
            }
            EGLExt.eglPresentationTimeANDROID(display, egl, timestamp)
            EGL14.eglSwapBuffers(display, egl)
        }
        maybeSegment(holder)
    }

    // ------------------------------------------------------------------
    // Hintergrund ersetzen
    // ------------------------------------------------------------------

    /** Maske, Foto und Video-Hintergrund bei Änderung hochladen (GL-Thread, Pbuffer aktiv). */
    private fun prepareBackground() {
        if (state.bgMode == 0) {
            if (bgPlayer != null) releaseBgVideo()
            if (!state.maskNeeded) return
        }
        if (localMaskGen != state.maskGen) {
            localMaskGen = state.maskGen
            val m = state.mask
            if (m != null && state.maskW > 0 && state.maskH > 0) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex)
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
                m.position(0)
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, state.maskW, state.maskH, 0,
                    GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, m)
            }
        }
        if (localImgGen != state.bgImageGen) {
            localImgGen = state.bgImageGen
            val b = state.bgImage
            if (b != null && !b.isRecycled) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgImgTex)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
                bgImgAspect = b.width.toFloat() / b.height
            }
        }
        if (state.bgMode == 3) {
            if (localVidGen != state.bgVideoGen || bgPlayer == null) {
                localVidGen = state.bgVideoGen
                releaseBgVideo()
                state.bgVideoPath?.let { startBgVideo(it) }
            }
            try { bgVidSt?.updateTexImage(); bgVidSt?.getTransformMatrix(bgVidMatrix) } catch (_: Exception) { }
        } else if (bgPlayer != null) releaseBgVideo()
    }

    /** Objekt-Ebene und Sprechblase bei Änderung hochladen (GL-Thread, Pbuffer aktiv). */
    private fun prepareFace() {
        if (!state.faceEnabled) return
        if (localFaceGen != state.faceLayerGen) {
            localFaceGen = state.faceLayerGen
            val b = state.faceLayer
            if (b != null && !b.isRecycled) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, faceTex)
                try { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0) } catch (_: Exception) { }
            }
        }
        if (localBubbleGen != state.bubbleGen) {
            localBubbleGen = state.bubbleGen
            val b = state.bubbleBmp
            if (b != null && !b.isRecycled) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bubbleTex)
                try { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0) } catch (_: Exception) { }
            }
        }
    }

    private fun startBgVideo(path: String) {
        try {
            val st = SurfaceTexture(bgVidTex)
            val surface = Surface(st)
            val p = android.media.MediaPlayer()
            p.setDataSource(path)
            p.setSurface(surface)
            p.isLooping = true
            p.setVolume(0f, 0f)
            p.prepare()
            if (p.videoHeight > 0) bgVidAspect = p.videoWidth.toFloat() / p.videoHeight
            p.start()
            bgPlayer = p; bgVidSt = st; bgVidSurface = surface
        } catch (e: Exception) {
            Log.w(TAG, "Hintergrund-Video", e)
        }
    }

    private fun releaseBgVideo() {
        try { bgPlayer?.release() } catch (_: Exception) { }
        bgPlayer = null
        bgVidSurface?.release(); bgVidSurface = null
        bgVidSt?.release(); bgVidSt = null
    }

    /**
     * Etwa 15-mal pro Sekunde ein kleines, aufrechtes Bild (ca. 144×256) für die Personen-Erkennung
     * erzeugen. Der Prozessor, der gerade läuft, übernimmt das (Vorschau oder Video).
     */
    private fun maybeSegment(holder: Input) {
        val now = android.os.SystemClock.uptimeMillis()
        val segFn = state.segmenter
        val wantSeg = segFn != null && (state.bgMode != 0 || state.maskNeeded) && now - state.maskTime >= 66 && !state.segBusy.get()
        val faceFn = state.faceDetector
        val wantFace = faceFn != null && state.faceEnabled && now - state.faceTime >= 50 && !state.faceBusy.get()
        if (!wantSeg && !wantFace) return
        val doSeg = wantSeg && state.segBusy.compareAndSet(false, true)
        val doFace = wantFace && state.faceBusy.compareAndSet(false, true)
        if (!doSeg && !doFace) return
        makeCurrentPbuffer()
        val rot = ((rotationDegrees % 360) + 360) % 360
        val portrait = (rot == 90 || rot == 270) == (holder.w >= holder.h)
        // Gesichter brauchen mehr Auflösung als die Personen-Maske
        val long = if (state.faceEnabled) 512 else 256
        val shortSide = (long * minOf(holder.w, holder.h).toFloat() / maxOf(holder.w, holder.h)).toInt().coerceAtLeast(16)
        val w = if (portrait) shortSide else long
        val h = if (portrait) long else shortSide
        if (segFbo == 0 || segW != w || segH != h) createSegFbo(w, h)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, segFbo)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(segProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, holder.tex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(segProgram, "uCam"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(segProgram, "uTex"), 1, false, stMatrix, 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(segProgram, "uRot"), rot.toFloat())
        val sPos = GLES20.glGetAttribLocation(segProgram, "aPos")
        val sUv = GLES20.glGetAttribLocation(segProgram, "aUv")
        GLES20.glEnableVertexAttribArray(sPos)
        GLES20.glVertexAttribPointer(sPos, 2, GLES20.GL_FLOAT, false, 0, quadPos)
        GLES20.glEnableVertexAttribArray(sUv)
        GLES20.glVertexAttribPointer(sUv, 2, GLES20.GL_FLOAT, false, 0, quadUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(sPos)
        GLES20.glDisableVertexAttribArray(sUv)
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        // Bitmap bauen (Zeilen von unten nach oben → umdrehen) und erkennen lassen
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        buf.position(0)
        bmp.copyPixelsFromBuffer(buf)
        val upright = android.graphics.Bitmap.createBitmap(bmp, 0, 0, w, h,
            android.graphics.Matrix().apply { postScale(1f, -1f) }, false)
        bmp.recycle()
        if (doFace) {
            val forFace = if (doSeg) upright.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else upright
            try { faceFn!!(forFace) } catch (e: Exception) { state.faceBusy.set(false) }
        }
        if (!doSeg) return
        val seg = segFn!!
        val segImg = if (long > 256) {
            val s = android.graphics.Bitmap.createScaledBitmap(upright, maxOf(16, w / 2), maxOf(16, h / 2), true)
            upright.recycle()
            s
        } else upright
        try {
            seg(segImg) { m, mw, mh ->
                if (m != null) {
                    state.mask = m; state.maskW = mw; state.maskH = mh; state.maskGen++
                }
                state.maskTime = android.os.SystemClock.uptimeMillis()
                state.segBusy.set(false)
            }
        } catch (e: Exception) {
            state.segBusy.set(false)
        }
    }

    private fun createSegFbo(w: Int, h: Int) {
        if (segFbo != 0) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(segFbo), 0)
            GLES20.glDeleteTextures(1, intArrayOf(segTex), 0)
        }
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        segTex = t[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, segTex)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        val f = IntArray(1)
        GLES20.glGenFramebuffers(1, f, 0)
        segFbo = f[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, segFbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, segTex, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        segW = w; segH = h
    }

    // ------------------------------------------------------------------
    // Looks: zweiter Durchgang über das fertige Bild
    // ------------------------------------------------------------------

    private val lookProg = LookProgram()
    /** je Ausgabe: Framebuffer, Textur, Breite, Höhe */
    private val lookFbos = HashMap<SurfaceOutput, IntArray>()

    private fun fboFor(out: SurfaceOutput): IntArray {
        val w = out.size.width; val h = out.size.height
        lookFbos[out]?.let { if (it[2] == w && it[3] == h) return it
            GLES20.glDeleteFramebuffers(1, intArrayOf(it[0]), 0); GLES20.glDeleteTextures(1, intArrayOf(it[1]), 0) }
        val tex = Looks.tex2D()
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        val f = IntArray(1); GLES20.glGenFramebuffers(1, f, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, f[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return intArrayOf(f[0], tex, w, h).also { lookFbos[out] = it }
    }

    // Werte des letzten draw() für Logo/Bauchbinde (Overlay-Durchgang nach dem Look)
    private var ovShow = false
    private val ovRect = FloatArray(4)
    private var ovAlpha = 1f
    private var ovFix = 0
    private var ovLa = 0f
    private val ovLowerRect = FloatArray(4)

    /**
     * Steht Text aus der Effekt-Ebene (Sprechblase, VHS-Stempel) im fertigen Video spiegelverkehrt?
     * Vergleicht die Ausrichtung der Ebene (am Bildinhalt, inkl. aller Spiegelungen der Kamera-Abbildung)
     * mit der Ausrichtung des Videobildes, in dem das Logo richtig herum steht. Unterschiedliches
     * Vorzeichen der Determinante = gespiegelt → Text vorab spiegeln.
     */
    private fun videoTextFlip(k: Int): Boolean {
        val rot = ((rotationDegrees % 360) + 360) % 360
        val gpuMirror = (isFront && frontMirror) != videoFlip
        fun layer(u: Float, v: Float): FloatArray {
            val up = uprightAt(if (gpuMirror) 1f - u else u, v, rot)
            val m = dih(up[0], up[1], state.maskFix)
            return dih(m[0], m[1], k)
        }
        fun out(u: Float, v: Float) = dih(u, 1f - v, videoFix)
        fun det(a: FloatArray, b: FloatArray, c: FloatArray) =
            (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
        val dl = det(layer(0f, 0f), layer(1f, 0f), layer(0f, 1f))
        val dd = det(out(0f, 0f), out(1f, 0f), out(0f, 1f))
        return dl * dd < 0f
    }

    /**
     * Im Video steht das Logo nachweislich richtig herum (Ausgabe-Koordinate d). Daraus ergibt sich,
     * wie viele Vierteldrehungen die inhaltsbezogene Look-Ebene braucht, damit „unten“ wirklich unten ist.
     */
    private fun learnLookRotation() {
        val rot = ((rotationDegrees % 360) + 360) % 360
        val gpuMirror = (isFront && frontMirror) != videoFlip
        fun layer(u: Float, v: Float): FloatArray {
            val up = uprightAt(if (gpuMirror) 1f - u else u, v, rot)
            return dih(up[0], up[1], state.maskFix)
        }
        fun out(u: Float, v: Float) = dih(u, 1f - v, videoFix)
        val l0 = layer(0f, 0f); val lu = layer(1f, 0f); val lv = layer(0f, 1f)
        val d0 = out(0f, 0f); val du = out(1f, 0f); val dv = out(0f, 1f)
        // Jacobi-Matrizen nach (u, v)
        val a = lu[0] - l0[0]; val b = lv[0] - l0[0]; val c = lu[1] - l0[1]; val d = lv[1] - l0[1]
        val e = du[0] - d0[0]; val f = dv[0] - d0[0]; val g = du[1] - d0[1]; val h = dv[1] - d0[1]
        val det = e * h - f * g
        if (abs(det) < 1e-6f) return
        // „nach unten“ im Video (0, 1) → (u, v) → Ebene
        val su = -f / det; val sv = e / det
        val wx = a * su + b * sv; val wy = c * su + d * sv
        val k = if (abs(wy) >= abs(wx)) { if (wy > 0) 0 else 2 } else { if (wx > 0) 1 else 3 }
        val cur = if (isFront) state.lookRotFront else state.lookRotBack
        if (k != cur) {
            if (isFront) state.lookRotFront = k else state.lookRotBack = k
            state.onLookRot?.invoke(isFront, k)
        }
    }

    /** Umkehrung von dih() */
    private fun dihInv(x: Float, y: Float, k: Int): FloatArray {
        var a = x; var b = y
        repeat(k % 4) { val t = a; a = b; b = 1f - t }
        if (k >= 4) a = 1f - a
        return floatArrayOf(a, b)
    }

    private fun drawLook(out: SurfaceOutput, sceneTex: Int, p: Looks.Params) {
        val rot = ((rotationDegrees % 360) + 360) % 360
        val mirrored = if (burnLogo) videoTextFlip(if (isFront) state.lookRotFront else state.lookRotBack) else (isFront && frontMirror)
        val gpuMirror = burnLogo && ((isFront && frontMirror) != videoFlip)
        val k = if (isFront) state.lookRotFront else state.lookRotBack
        val mf = state.maskFix
        // Ausgabe-uv → aufrechtes Bild (am Bildinhalt ausgerichtet wie Maske/Gesichter)
        fun tAt(u: Float, v: Float): FloatArray {
            val up = uprightAt(if (gpuMirror) 1f - u else u, v, rot)
            val m = dih(up[0], up[1], mf)
            return dih(m[0], m[1], k)
        }
        val c = arrayOf(tAt(0f, 0f), tAt(1f, 0f), tAt(0f, 1f), tAt(1f, 1f))
        val minX = c.minOf { it[0] }; val maxX = c.maxOf { it[0] }
        val minY = c.minOf { it[1] }; val maxY = c.maxOf { it[1] }
        val rx = (maxX - minX).coerceAtLeast(1e-4f); val ry = (maxY - minY).coerceAtLeast(1e-4f)
        fun n(t: FloatArray) = floatArrayOf((t[0] - minX) / rx, (t[1] - minY) / ry)
        val n00 = n(c[0]); val n10 = n(c[1]); val n01 = n(c[2])
        val a = floatArrayOf(n10[0] - n00[0], n10[1] - n00[1], n01[0] - n00[0], n01[1] - n00[1])
        val alongU = abs(a[0]) > 0.5f
        val size = if (alongU) floatArrayOf(out.size.width.toFloat(), out.size.height.toFloat())
                   else floatArrayOf(out.size.height.toFloat(), out.size.width.toFloat())
        // aufrechtes Bild t → Masken-Koordinate
        fun mAt(tx: Float, ty: Float): FloatArray { val tt = floatArrayOf(minX + tx * rx, minY + ty * ry); return dihInv(tt[0], tt[1], k) }
        val m00 = mAt(0f, 0f); val m10 = mAt(1f, 0f); val m01 = mAt(0f, 1f)
        val ma = floatArrayOf(m10[0] - m00[0], m10[1] - m00[1], m01[0] - m00[0], m01[1] - m00[1])
        val time = (android.os.SystemClock.uptimeMillis() % 1_000_000L) / 1000f
        val maskOn = p.needsMask && localMaskGen >= 0 && state.mask != null
        lookProg.draw(sceneTex, p, a, n00, size, time, mirrored != state.bubbleFlipFix, maskTex, maskOn, ma, m00)
        lookProg.drawOverlay(logoTex, ovShow, ovRect, ovAlpha, ovFix, lowerTex, ovLa, ovLowerRect,
            if (state.tintOverlays && !filter.isIdentity) filter else null)
    }

    private fun draw(holder: Input, out: SurfaceOutput, overlays: Boolean = true) {
        GLES20.glUseProgram(program)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, holder.tex)
        GLES20.glUniform1i(uCam, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, logoTex)
        GLES20.glUniform1i(uLogo, 1)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lowerTex)
        GLES20.glUniform1i(uLower, 2)

        GLES20.glUniformMatrix4fv(uTex, 1, false, stMatrix, 0)
        GLES20.glUniformMatrix4fv(uAdd, 1, false, addMatrix, 0)

        // Hintergrund
        val bgMode = state.bgMode
        GLES20.glActiveTexture(GLES20.GL_TEXTURE3)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex)
        GLES20.glUniform1i(uMask, 3)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE4)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgImgTex)
        GLES20.glUniform1i(uBgImg, 4)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE5)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, bgVidTex)
        GLES20.glUniform1i(uBgVid, 5)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE6)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, faceTex)
        GLES20.glUniform1i(uFaceTex, 6)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE7)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bubbleTex)
        GLES20.glUniform1i(uBubTex, 7)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val faceOn = state.faceEnabled && state.faceLayerOn && localFaceGen >= 0
        GLES20.glUniform1f(uFace, if (faceOn) 1f else 0f)
        GLES20.glUniform1f(uFaceRot, (state.faceRot % 4).toFloat())
        val bubOn = state.faceEnabled && state.bubbleOn && localBubbleGen >= 0
        GLES20.glUniform1f(uBubOn, if (bubOn) 1f else 0f)
        if (bubOn) {
            val r = state.bubbleRect
            GLES20.glUniform4f(uBub, r[0], r[1], r[2].coerceAtLeast(1e-4f), r[3].coerceAtLeast(1e-4f))
            // Ausgabe gespiegelt? Vorschau: Bildschirm-Spiegel der App; Video: aus der tatsächlichen Abbildung berechnet
            val outMirrored = if (burnLogo) videoTextFlip(state.faceRot) else (isFront && frontMirror)
            GLES20.glUniform1f(uBubFlip, if (outMirrored != state.bubbleFlipFix) 1f else 0f)
        }
        val effMode = when {
            bgMode == 2 && state.bgImage == null -> 0
            bgMode == 3 && bgPlayer == null -> 0
            else -> bgMode
        }
        GLES20.glUniform1f(uBgMode, effMode.toFloat())
        GLES20.glUniform1f(uMaskFix, state.maskFix.toFloat())
        GLES20.glUniformMatrix4fv(uBgVidTex, 1, false, bgVidMatrix, 0)
        GLES20.glUniform1f(uBlurR, 4f + 40f * state.bgBlur)
        run {
            // Hintergrund formatfüllend (wie „cover“) über das aufrechte Ausgabebild legen
            val fx = if (burnLogo) videoFix else 0
            val d00 = dih(0f, 1f, fx); val d10 = dih(1f, 1f, fx)
            val alongX = abs(d10[0] - d00[0]) >= abs(d10[1] - d00[1])
            val ow = if (alongX) out.size.width else out.size.height
            val oh = if (alongX) out.size.height else out.size.width
            val a = ow.toFloat() / oh
            val b = if (effMode == 3) bgVidAspect else bgImgAspect
            if (b > a) GLES20.glUniform2f(uBgScale, a / b, 1f) else GLES20.glUniform2f(uBgScale, 1f, b / a)
        }

        val f = filter
        f.columnMajor(colorCm)
        GLES20.glUniformMatrix3fv(uColor, 1, false, colorCm, 0)
        GLES20.glUniform3f(uOff, f.off[0], f.off[1], f.off[2])
        GLES20.glUniform1f(uTintAll, if (state.tintOverlays && !f.isIdentity) 1f else 0f)

        val rot = ((rotationDegrees % 360) + 360) % 360
        GLES20.glUniform1f(uRot, rot.toFloat())

        // Sichtbaren Bildausschnitt dieser Ausgabe im aufrechten Koordinatensystem bestimmen
        // (bezieht sich immer auf das gewählte Format 9:16, 1:1 …).
        val p00 = uprightAt(0f, 0f, rot)
        val p10 = uprightAt(1f, 0f, rot)
        val p01 = uprightAt(0f, 1f, rot)
        val p11x = p10[0] + p01[0] - p00[0]
        val p11y = p10[1] + p01[1] - p00[1]
        val minX = minOf(minOf(p00[0], p10[0]), minOf(p01[0], p11x))
        val maxX = maxOf(maxOf(p00[0], p10[0]), maxOf(p01[0], p11x))
        val minY = minOf(minOf(p00[1], p10[1]), minOf(p01[1], p11y))
        val maxY = maxOf(maxOf(p00[1], p10[1]), maxOf(p01[1], p11y))
        val rangeX = (maxX - minX).coerceAtLeast(1e-4f)
        val rangeY = (maxY - minY).coerceAtLeast(1e-4f)
        GLES20.glUniform2f(uPMin, minX, minY)
        GLES20.glUniform2f(uPRange, rangeX, rangeY)

        // Grundeinstellung für diese Ausgabe (Vorschau oder Video-Aufnahme)
        // Vorschau: nur Filter – Logo und Spiegel macht dort die Bildschirm-Ebene der App.
        // Video: Logo und Spiegel werden hier eingebrannt, ausgerichtet mit der Video-Grundeinstellung.
        val isVideo = burnLogo
        if (isVideo) learnLookRotation()
        val fix = if (isVideo) videoFix else 0
        GLES20.glUniform1f(uFix, fix.toFloat())
        val mirrorVideo = (isFront && frontMirror) != videoFlip
        GLES20.glUniform1f(uWantMirror, if (isVideo && mirrorVideo) 1f else 0f)

        val show = isVideo && logoEnabled && hasLogo
        GLES20.glUniform1f(uHasLogo, if (show && overlays) 1f else 0f)
        ovShow = show; ovFix = fix
        if (show) {
            // Seitenverhältnis in echten Pixeln der Ausgabe, im korrigierten (angezeigten) Bild
            val d00 = dih(0f, 1f, fix)
            val d10 = dih(1f, 1f, fix)
            val uAlongX = abs(d10[0] - d00[0]) >= abs(d10[1] - d00[1])
            val upW = if (uAlongX) out.size.width else out.size.height
            val upH = if (uAlongX) out.size.height else out.size.width
            val upright = upW.toFloat() / upH.toFloat()
            val w = logoW
            val h = w * logoAspect * upright
            GLES20.glUniform4f(uRect, logoCx - w / 2f, logoCy - h / 2f, w, h)
            GLES20.glUniform1f(uAlpha, logoAlpha)
            ovRect[0] = logoCx - w / 2f; ovRect[1] = logoCy - h / 2f; ovRect[2] = w; ovRect[3] = h; ovAlpha = logoAlpha
        }

        // #6 Bauchbinde (nur Video, nur in den ersten Sekunden der Aufnahme)
        val la = if (burnLogo && hasLower) (if (state.lowerAlways) 1f else LowerThird.alphaNow(state.lowerStartMs, state.lowerDurationMs)) else 0f
        GLES20.glUniform1f(uLowerAlpha, if (overlays) la else 0f)
        ovLa = la
        GLES20.glUniform1f(uZebra, if (!burnLogo && state.zebra) 1f else 0f)
        GLES20.glUniform1f(uPeak, if (!burnLogo && state.peaking) 1f else 0f)
        GLES20.glUniform2f(uTexel, 1f / holder.w, 1f / holder.h)
        if (la > 0f) {
            val upright = out.size.width.toFloat() / out.size.height.toFloat()
            val w = state.lowerW
            val h = w * lowerAspect * upright
            GLES20.glUniform4f(uLowerRect, state.lowerX, state.lowerY - h, w, h)
            ovLowerRect[0] = state.lowerX; ovLowerRect[1] = state.lowerY - h; ovLowerRect[2] = w; ovLowerRect[3] = h
        }

        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quadPos)
        GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 0, quadUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aUv)
    }

    /**
     * Gleiche Abbildung wie im Shader: Ausgabe-Koordinate (u, v) -> aufrechtes Bild (0..1).
     */
    private fun uprightAt(u: Float, v: Float, rot: Int): FloatArray {
        val sx = addMatrix[0] * u + addMatrix[4] * v + addMatrix[12]
        val sy = addMatrix[1] * u + addMatrix[5] * v + addMatrix[13]
        val ix = 1f - sx
        val iy = sy
        return when {
            rot in 46..134 -> floatArrayOf(1f - iy, ix)
            rot in 135..224 -> floatArrayOf(1f - ix, 1f - iy)
            rot >= 225 -> floatArrayOf(iy, 1f - ix)
            else -> floatArrayOf(ix, iy)
        }
    }

    /** Drehen/Spiegeln im Einheitsquadrat – identisch zur Shader-Funktion dih(). */
    private fun dih(x: Float, y: Float, k: Int): FloatArray {
        var a = if (k >= 4) 1f - x else x
        var b = y
        repeat(k % 4) { val t = a; a = 1f - b; b = t }
        return floatArrayOf(a, b)
    }

    // ------------------------------------------------------------------
    // GL-Setup
    // ------------------------------------------------------------------

    private fun initGl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
            Log.e(TAG, "eglInitialize fehlgeschlagen")
            return
        }
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, num, 0) || num[0] == 0) {
            Log.e(TAG, "Keine passende EGL-Konfiguration")
            return
        }
        config = configs[0]
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        pbuffer = EGL14.eglCreatePbufferSurface(
            display, config,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
        )
        makeCurrentPbuffer()

        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aUv = GLES20.glGetAttribLocation(program, "aUv")
        uAdd = GLES20.glGetUniformLocation(program, "uAdd")
        uTex = GLES20.glGetUniformLocation(program, "uTex")
        uCam = GLES20.glGetUniformLocation(program, "uCam")
        uColor = GLES20.glGetUniformLocation(program, "uColor")
        uOff = GLES20.glGetUniformLocation(program, "uOff")
        uTintAll = GLES20.glGetUniformLocation(program, "uTintAll")
        uLogo = GLES20.glGetUniformLocation(program, "uLogo")
        uHasLogo = GLES20.glGetUniformLocation(program, "uHasLogo")
        uRot = GLES20.glGetUniformLocation(program, "uRot")
        uRect = GLES20.glGetUniformLocation(program, "uRect")
        uAlpha = GLES20.glGetUniformLocation(program, "uAlpha")
        uPMin = GLES20.glGetUniformLocation(program, "uPMin")
        uFix = GLES20.glGetUniformLocation(program, "uFix")
        uWantMirror = GLES20.glGetUniformLocation(program, "uWantMirror")
        uPRange = GLES20.glGetUniformLocation(program, "uPRange")

        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        logoTex = t[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, logoTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        uploadTransparentPixel()

        val t2 = IntArray(1)
        GLES20.glGenTextures(1, t2, 0)
        lowerTex = t2[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lowerTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        uploadTransparentPixel()
        uLower = GLES20.glGetUniformLocation(program, "uLower")
        uLowerRect = GLES20.glGetUniformLocation(program, "uLowerRect")
        uLowerAlpha = GLES20.glGetUniformLocation(program, "uLowerAlpha")
        uZebra = GLES20.glGetUniformLocation(program, "uZebra")
        uPeak = GLES20.glGetUniformLocation(program, "uPeak")
        uTexel = GLES20.glGetUniformLocation(program, "uTexel")
        uBgMode = GLES20.glGetUniformLocation(program, "uBgMode")
        uMask = GLES20.glGetUniformLocation(program, "uMask")
        uMaskFix = GLES20.glGetUniformLocation(program, "uMaskFix")
        uBgImg = GLES20.glGetUniformLocation(program, "uBgImg")
        uBgVid = GLES20.glGetUniformLocation(program, "uBgVid")
        uBgVidTex = GLES20.glGetUniformLocation(program, "uBgVidTex")
        uBgScale = GLES20.glGetUniformLocation(program, "uBgScale")
        uBlurR = GLES20.glGetUniformLocation(program, "uBlurR")
        uFace = GLES20.glGetUniformLocation(program, "uFace")
        uFaceTex = GLES20.glGetUniformLocation(program, "uFaceTex")
        uBubOn = GLES20.glGetUniformLocation(program, "uBubOn")
        uBubTex = GLES20.glGetUniformLocation(program, "uBubTex")
        uBub = GLES20.glGetUniformLocation(program, "uBub")
        uBubFlip = GLES20.glGetUniformLocation(program, "uBubFlip")
        uFaceRot = GLES20.glGetUniformLocation(program, "uFaceRot")
        faceTex = newTex2D()
        uploadTransparentPixel()
        bubbleTex = newTex2D()
        uploadTransparentPixel()
        maskTex = newTex2D()
        // Startwert: überall „Person“ → Bild bleibt unverändert, bis die erste Maske da ist
        val white = ByteBuffer.allocateDirect(1).order(ByteOrder.nativeOrder()).put(0, 255.toByte())
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, 1, 1, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, white)
        bgImgTex = newTex2D()
        uploadTransparentPixel()
        bgVidTex = createOesTexture()
        segProgram = buildProgram(VERTEX_SHADER, SEG_SHADER)
        if (!lookProg.init()) Log.w(TAG, "Looks nicht verfügbar (Shader)")
        glReady = program != 0
    }

    private fun newTex2D(): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    private fun uploadTransparentPixel() {
        val px = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px
        )
    }

    private fun makeCurrentPbuffer() {
        EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
    }

    private fun createOesTexture(): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val v = compile(GLES20.GL_VERTEX_SHADER, vs)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        if (v == 0 || f == 0) return 0
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            Log.e(TAG, "Link-Fehler: " + GLES20.glGetProgramInfoLog(p))
            GLES20.glDeleteProgram(p)
            return 0
        }
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            Log.e(TAG, "Shader-Fehler: " + GLES20.glGetShaderInfoLog(s))
            GLES20.glDeleteShader(s)
            return 0
        }
        return s
    }

    // GL erst starten, wenn ALLE Felder oben angelegt sind (sonst kann der GL-Thread schneller sein
    // als der Konstruktor und auf noch nicht angelegte Felder zugreifen → Absturz beim Start)
    init {
        handler.post { initGl() }
    }

    companion object {
        private const val TAG = "MoCamGL"
        private const val EGL_RECORDABLE_ANDROID = 0x3142

        private fun floatBuffer(vararg v: Float): FloatBuffer =
            ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(v); position(0)
            }

        private const val VERTEX_SHADER = """
attribute vec4 aPos;
attribute vec2 aUv;
uniform mat4 uAdd;
varying vec2 vS;
varying vec2 vSm;
varying vec2 vUv;
void main() {
    gl_Position = aPos;
    vS = (uAdd * vec4(aUv, 0.0, 1.0)).xy;
    // gleicher Punkt, im Ausgabebild links/rechts gespiegelt
    vSm = (uAdd * vec4(1.0 - aUv.x, aUv.y, 0.0, 1.0)).xy;
    vUv = aUv;
}
"""

        /** Kleines aufrechtes Bild für die Personen-Erkennung (gleiche Sensor-Umrechnung wie unten). */
        private const val SEG_SHADER = """#extension GL_OES_EGL_image_external : require
precision mediump float;
varying vec2 vS;
varying vec2 vSm;
varying vec2 vUv;
uniform samplerExternalOES uCam;
uniform mat4 uTex;
uniform float uRot;
vec2 toSensor(vec2 p) {
    vec2 img = p;
    if (uRot > 45.0 && uRot < 135.0) img = vec2(p.y, 1.0 - p.x);
    else if (uRot >= 135.0 && uRot < 225.0) img = vec2(1.0 - p.x, 1.0 - p.y);
    else if (uRot >= 225.0) img = vec2(1.0 - p.y, p.x);
    return vec2(1.0 - img.x, img.y);
}
void main() {
    vec2 p = vec2(vUv.x, 1.0 - vUv.y);
    vec2 tc = (uTex * vec4(toSensor(p), 0.0, 1.0)).xy;
    gl_FragColor = vec4(texture2D(uCam, tc).rgb, 1.0);
}
"""

        private const val FRAGMENT_SHADER = """#extension GL_OES_EGL_image_external : require
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vS;
varying vec2 vSm;
varying vec2 vUv;
uniform samplerExternalOES uCam;
uniform sampler2D uLogo;
uniform mat4 uTex;
uniform mat3 uColor;
uniform vec3 uOff;
uniform float uTintAll;
uniform float uHasLogo;
uniform float uRot;
uniform vec4 uRect;
uniform vec2 uPMin;
uniform vec2 uPRange;
uniform float uAlpha;
uniform float uFix;
uniform float uWantMirror;
uniform sampler2D uLower;
uniform vec4 uLowerRect;
uniform float uLowerAlpha;
uniform float uZebra;
uniform float uPeak;
uniform vec2 uTexel;
uniform float uBgMode;
uniform sampler2D uMask;
uniform float uMaskFix;
uniform sampler2D uBgImg;
uniform samplerExternalOES uBgVid;
uniform mat4 uBgVidTex;
uniform vec2 uBgScale;
uniform float uBlurR;
uniform float uFace;
uniform sampler2D uFaceTex;
uniform float uBubOn;
uniform sampler2D uBubTex;
uniform vec4 uBub;
uniform float uBubFlip;
uniform float uFaceRot;

// Sensor-Koordinate -> aufrechtes Bild (auf dem Mate 20 Pro ermittelt)
vec2 toUpright(vec2 s) {
    vec2 img = vec2(1.0 - s.x, s.y);
    if (uRot > 45.0 && uRot < 135.0) return vec2(1.0 - img.y, img.x);
    if (uRot >= 135.0 && uRot < 225.0) return vec2(1.0 - img.x, 1.0 - img.y);
    if (uRot >= 225.0) return vec2(img.y, 1.0 - img.x);
    return img;
}

// Umkehrung: aufrechtes Bild -> Sensor-Koordinate
vec2 toSensor(vec2 p) {
    vec2 img = p;
    if (uRot > 45.0 && uRot < 135.0) img = vec2(p.y, 1.0 - p.x);
    else if (uRot >= 135.0 && uRot < 225.0) img = vec2(1.0 - p.x, 1.0 - p.y);
    else if (uRot >= 225.0) img = vec2(1.0 - p.y, p.x);
    return vec2(1.0 - img.x, img.y);
}

// Umkehrung von dih()
vec2 dihInv(vec2 a, float k) {
    float r = mod(k, 4.0);
    if (r > 0.5) a = vec2(a.y, 1.0 - a.x);
    if (r > 1.5) a = vec2(a.y, 1.0 - a.x);
    if (r > 2.5) a = vec2(a.y, 1.0 - a.x);
    if (k > 3.5) a.x = 1.0 - a.x;
    return a;
}

// Drehen (k % 4) * 90° und ab k >= 4 spiegeln – Grundeinstellung pro Ausgabe
vec2 dih(vec2 a, float k) {
    if (k > 3.5) a.x = 1.0 - a.x;
    float r = mod(k, 4.0);
    if (r > 0.5) a = vec2(1.0 - a.y, a.x);
    if (r > 1.5) a = vec2(1.0 - a.y, a.x);
    if (r > 2.5) a = vec2(1.0 - a.y, a.x);
    return a;
}

void main() {
    // Das Video wird auf diesem Gerät bereits aufrecht gespeichert: Position im Bild = Ausgabe-
    // Koordinate (0..1, oben links). Grundeinstellung uFix optional obendrauf.
    vec2 d = dih(vec2(vUv.x, 1.0 - vUv.y), uFix);

    // Kamerabild unverändert übernehmen – nur bei Bedarf links/rechts tauschen
    vec2 sCam = (uWantMirror > 0.5) ? vSm : vS;
    vec2 tc = (uTex * vec4(sCam, 0.0, 1.0)).xy;

    vec3 c = texture2D(uCam, tc).rgb;
    if (uTintAll < 0.5) c = clamp(uColor * c + uOff, 0.0, 1.0);
    // Hintergrund ersetzen: Personen-Maske (aufrechtes Bild) -> Kamera vorn, Ersatz dahinter
    if (uBgMode > 0.5) {
        float m = texture2D(uMask, dih(toUpright(sCam), uMaskFix)).r;
        m = smoothstep(0.35, 0.75, m);
        vec3 bg;
        if (uBgMode < 1.5) {
            vec3 acc = vec3(0.0);
            for (int i = 0; i < 12; i++) {
                float an = float(i) * 0.5236;
                vec2 o = vec2(cos(an), sin(an)) * uTexel * uBlurR;
                acc += texture2D(uCam, tc + o).rgb + texture2D(uCam, tc + o * 0.5).rgb;
            }
            bg = acc / 24.0;
            if (uTintAll < 0.5) bg = clamp(uColor * bg + uOff, 0.0, 1.0);
        } else {
            vec2 bu = (d - 0.5) * uBgScale + 0.5;
            if (uBgMode < 2.5) bg = texture2D(uBgImg, bu).rgb;
            else bg = texture2D(uBgVid, (uBgVidTex * vec4(bu.x, 1.0 - bu.y, 0.0, 1.0)).xy).rgb;
        }
        c = mix(bg, c, m);
    }
    // Gesichts-Effekte: Objekt-Ebene und Sprechblase im Koordinatensystem der Erkennung
    if (uFace > 0.5 || uBubOn > 0.5) {
        vec2 mm = dih(dih(toUpright(sCam), uMaskFix), uFaceRot);
        if (uFace > 0.5 && mm.x >= 0.0 && mm.x <= 1.0 && mm.y >= 0.0 && mm.y <= 1.0) {
            vec4 s = texture2D(uFaceTex, mm);
            c = c * (1.0 - s.a) + s.rgb;
        }
        if (uBubOn > 0.5) {
            vec2 bu = (mm - uBub.xy) / uBub.zw;
            if (bu.x >= 0.0 && bu.x <= 1.0 && bu.y >= 0.0 && bu.y <= 1.0) {
                bu.y = bu.y * 0.5 + (uBubFlip > 0.5 ? 0.5 : 0.0);
                vec4 b = texture2D(uBubTex, bu);
                c = c * (1.0 - b.a) + b.rgb;
            }
        }
    }
    // #3 Fokus-Peaking: scharfe Kanten rot markieren (nur Anzeige)
    if (uPeak > 0.5) {
        vec3 w = vec3(0.299, 0.587, 0.114);
        float l0 = dot(texture2D(uCam, tc).rgb, w);
        float lx = dot(texture2D(uCam, tc + vec2(uTexel.x * 1.5, 0.0)).rgb, w);
        float ly = dot(texture2D(uCam, tc + vec2(0.0, uTexel.y * 1.5)).rgb, w);
        float g = abs(lx - l0) + abs(ly - l0);
        if (g > 0.10) c = mix(c, vec3(1.0, 0.1, 0.1), 0.85);
    }
    // #5 Zebra: überbelichtete Stellen schraffieren (nur Anzeige)
    if (uZebra > 0.5) {
        float lum = dot(c, vec3(0.299, 0.587, 0.114));
        if (lum > 0.95 && mod(gl_FragCoord.x + gl_FragCoord.y, 16.0) < 8.0) c = vec3(0.1);
    }
    if (uHasLogo > 0.5) {
        vec2 luv = (d - uRect.xy) / uRect.zw;
        if (luv.x >= 0.0 && luv.x <= 1.0 && luv.y >= 0.0 && luv.y <= 1.0) {
            vec4 l = texture2D(uLogo, luv);
            float a = l.a * uAlpha;
            c = c * (1.0 - a) + l.rgb * uAlpha;
        }
    }
    if (uLowerAlpha > 0.0) {
        vec2 bu = (d - uLowerRect.xy) / uLowerRect.zw;
        if (bu.x >= 0.0 && bu.x <= 1.0 && bu.y >= 0.0 && bu.y <= 1.0) {
            vec4 b = texture2D(uLower, bu);
            c = c * (1.0 - b.a * uLowerAlpha) + b.rgb * uLowerAlpha;
        }
    }
    // Option „alles einfärben“: Filter erst am Ende – trifft dann auch Logo, Bauchbinde, Gesichts-Objekte
    if (uTintAll > 0.5) c = clamp(uColor * c + uOff, 0.0, 1.0);
    gl_FragColor = vec4(c, 1.0);
}
"""
    }
}
